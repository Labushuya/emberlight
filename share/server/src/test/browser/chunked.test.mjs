// Browser-Test: Senden in Stücken mit Pause, Netzabbruch und Neuladen (ADR 0026). Seite ohne sicheren Kontext. Die
// Prüfsumme der gespeicherten Datei vergleicht der JVM-Test nach dem Lauf.

import assert from "node:assert/strict";
import { test } from "node:test";
import { openSpace } from "./lib/guest.mjs";
import { control, expectNoProblems, loadConfig, useBrowser } from "./lib/setup.mjs";
import { clickItemButton, queue, selectFiles, sleep, waitForItem } from "./lib/upload.mjs";

const config = loadConfig();
const browser = useBrowser();
const CHUNK = 4 * 1024 * 1024;

async function openUpload() {
  const page = await browser.page({ width: 390, height: 844, locale: "en-US" });
  await openSpace(page, config, config.session);
  await page.waitFor("!document.getElementById('upload-pick').disabled", { what: "Auswahl bereit" });
  return page;
}

/** Stände, ab denen die Seite seit dem letzten Leeren gesendet hat. */
const offsets = (page) =>
  page.networkLog.filter((e) => e.method === "PUT").map((e) => Number(new URL(e.url).searchParams.get("offset")));

async function until(check, what, timeout = 60000) {
  const started = Date.now();
  while (!(await check())) {
    if (Date.now() - started > timeout) throw new Error(`Zeitüberschreitung: ${what}`);
    await sleep(100);
  }
}

test("Große Datei: Pause, Netzabbruch und Neuladen, jedes Mal weiter ab dem gesendeten Stand", async () => {
  let page = await openUpload();
  try {
    assert.equal(await page.eval("window.isSecureContext"), false);
    const rate = config.bytesPerSecond;
    await page.throttleUpload(rate);
    await selectFiles(page, [config.fixtures.video]);

    // 1. Pause
    await until(() => offsets(page).some((offset) => offset >= CHUNK), "erstes Stück bestätigt");
    assert.equal(await clickItemButton(page, "video.mp4", "Pause"), true, "Knopf „Pause“");
    await waitForItem(page, "video.mp4", "paused");
    assert.match((await queue(page))[0].status, /^Paused at \d+ %$/);
    const sent = offsets(page).length;
    await sleep(1500);
    assert.equal(offsets(page).length, sent, "in der Pause geht nichts raus");
    page.networkLog.length = 0;
    assert.equal(await clickItemButton(page, "video.mp4", "Continue"), true, "Knopf „Fortsetzen“");
    await until(() => offsets(page).length > 0, "weitergesendet");
    assert.ok(offsets(page)[0] >= CHUNK, `nach der Pause ab ${offsets(page)[0]}`);

    // 2. Netzabbruch
    const before = Math.max(...offsets(page));
    await until(() => offsets(page).some((offset) => offset > before), "nächstes Stück");
    await control("stop-server");
    await waitForItem(page, "video.mp4", "retrying", 30000);
    page.networkLog.length = 0;
    await control("start-server");
    await until(() => offsets(page).length > 0, "nach dem Abbruch weitergesendet", 90000);
    assert.ok(offsets(page)[0] >= CHUNK, `nach dem Abbruch ab ${offsets(page)[0]}`);

    // 3. Neuladen: Die Auswahl ist weg, dieselbe Datei wird wiedererkannt.
    page.networkLog.length = 0;
    await page.goto(`${config.base}/`);
    // Erst wenn der Space wieder offen ist, sieht ein Mensch die Auswahl. Vorher ginge sie ins Leere.
    await page.waitFor(
      "!document.getElementById('space-section').hidden && !document.getElementById('upload-pick').disabled",
      { what: "nach dem Neuladen bereit" },
    );
    assert.equal((await queue(page)).length, 0);
    await selectFiles(page, [config.fixtures.video]);
    const reselected = Date.now();
    await until(() => offsets(page).length > 0, "nach dem Neuladen weitergesendet").catch(async (failure) => {
      console.log("Messung: " + JSON.stringify(await queue(page)) + JSON.stringify(page.networkLog.slice(-8)));
      throw failure;
    });
    console.log(`Messung: ${Math.round((Date.now() - reselected) / 1000)} s vom erneuten Wählen bis zum nächsten Stück, ab ${offsets(page)[0]}`);
    assert.ok(offsets(page)[0] >= CHUNK, `nach dem Neuladen ab ${offsets(page)[0]}`);
    await page.waitFor("document.querySelector('#upload-queue .q-status').textContent.startsWith('Resuming')", {
      what: "Anzeige „wird fortgesetzt“",
    });
    await waitForItem(page, "video.mp4", "done", 180000);
    assert.equal(offsets(page).includes(0), false, "nie wieder von vorn");
    expectNoProblems(page, "Stücke");
  } finally {
    await control("start-server").catch(() => {});
    await page.close();
  }
});

test("Alle pausieren und fortsetzen, Abbrechen verwirft den Teilstand beim Gastgeber", async () => {
  const page = await openUpload();
  try {
    await page.throttleUpload(2 * 1024 * 1024);
    await selectFiles(page, [config.fixtures.zweites, config.fixtures.drittes]);
    await waitForItem(page, "zweites.mp4", "uploading");
    await waitForItem(page, "drittes.mp4", "uploading");
    await until(() => offsets(page).length >= 2, "beide senden");
    await page.eval("document.getElementById('upload-pause-all').focus(); document.getElementById('upload-pause-all').click()");
    await waitForItem(page, "zweites.mp4", "paused");
    await waitForItem(page, "drittes.mp4", "paused");
    assert.equal(await page.eval("document.getElementById('upload-pause-all').textContent"), "Resume all");
    assert.equal(await page.eval("document.activeElement.id"), "upload-pause-all", "Fokus bleibt");

    assert.equal(await clickItemButton(page, "drittes.mp4", "Cancel"), true);
    await waitForItem(page, "drittes.mp4", "aborted");
    // Der Teilstand verschwindet beim Gastgeber, erst in der Pause, dann während des Sendens. Beides beginnt neu.
    await control("drop-partials");
    page.networkLog.length = 0;
    await page.eval("document.getElementById('upload-pause-all').click()");
    await until(() => offsets(page).some((offset) => offset >= CHUNK), "zweites Stück läuft");
    assert.equal(offsets(page)[0], 0, "nach der Pause von vorn");
    await control("drop-partials");
    page.networkLog.length = 0;
    await until(() => offsets(page).includes(0), "nach dem Verlust von selbst von vorn");
    await waitForItem(page, "zweites.mp4", "done", 60000);
    assert.equal(await page.eval("document.getElementById('upload-pause-all').hidden"), true);
    expectNoProblems(page, "Alle pausieren");
  } finally {
    await page.close();
  }
});
