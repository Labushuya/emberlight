// Browser-Test: Hinweis bei stehendem Upload (ADR 0026). Die Anfrage bleibt ohne Antwort, wie nach einem WLAN-Wechsel
// des Gasts. Die Seite erklärt das nach rund 15 s, bricht nichts ab und macht danach von selbst weiter.

import assert from "node:assert/strict";
import { test } from "node:test";
import { openSpace } from "./lib/guest.mjs";
import { expectNoProblems, loadConfig, useBrowser } from "./lib/setup.mjs";
import { queue, selectFiles, sleep, waitForItem } from "./lib/upload.mjs";

const config = loadConfig();
const browser = useBrowser();

const shown = "!!document.getElementById('upload-stalled')?.offsetParent";

async function openUpload(locale) {
  const page = await browser.page({ width: 390, height: 844, locale });
  await openSpace(page, config, config.session);
  await page.waitFor("!document.getElementById('upload-pick').disabled", { what: "Auswahl bereit" });
  return page;
}

async function hangsThenContinues({ locale, pattern, file, name, text }) {
  const page = await openUpload(locale);
  try {
    let hang = true;
    let sent = 0;
    await page.intercept(pattern, () => {
      sent += 1;
      return hang ? "hang" : "continue";
    });
    const started = Date.now();
    await selectFiles(page, [file]);
    await waitForItem(page, name, "uploading");
    assert.equal(await page.eval(shown), false, "nicht sofort");
    await page.waitFor(shown, { what: "Hinweis bei stehendem Upload", timeout: 25000 });
    const after = Math.round((Date.now() - started) / 1000);
    assert.ok(after >= 14, `Hinweis nach ${after} s`);
    assert.match(await page.eval("document.getElementById('upload-stalled').textContent.replace(/\\s+/g, ' ').trim()"), text);
    assert.equal((await queue(page))[0].state, "uploading", "der Hinweis bricht nichts ab");
    assert.equal(sent, 1);

    hang = false;
    await waitForItem(page, name, "done", 150000);
    assert.equal(await page.eval(shown), false, "Hinweis wieder weg");
    console.log(`Messung: ${name} Hinweis nach ${after} s, fertig nach ${Math.round((Date.now() - started) / 1000)} s`);
    expectNoProblems(page, name);
  } finally {
    await page.close();
  }
}

test("Kleine Datei ohne Antwort: Hinweis, danach von selbst weiter", () =>
  hangsThenContinues({
    locale: "de-DE",
    pattern: "*/api/v1/media",
    file: config.fixtures.klein,
    name: "klein.jpg",
    text: /^Keine Verbindung zum Gastgeber\. Bist du noch mit dem WLAN des Gastgebers verbunden\? .*Es geht danach von selbst weiter\.$/,
  }));

test("Stehendes Stück: Hinweis, neuer Versuch vor Ablauf von zwei Minuten", () =>
  hangsThenContinues({
    locale: "en-US",
    pattern: "*/api/v1/uploads/*?offset=*",
    file: config.fixtures.video,
    name: "video.mp4",
    text: /^No connection to the host\. Are you still connected to the host's Wi-Fi\? .*It will continue by itself after that\.$/,
  }));

test("Langsam, aber stetig: kein Hinweis und kein Abbruch", async () => {
  const page = await openUpload("en-US");
  try {
    await page.throttleUpload(config.slowBytesPerSecond);
    const started = Date.now();
    await selectFiles(page, [config.fixtures.langsam]);
    await waitForItem(page, "langsam.jpg", "uploading");
    let seen = false;
    while ((await queue(page))[0].state === "uploading") {
      seen ||= await page.eval(shown);
      await sleep(500);
    }
    const seconds = Math.round((Date.now() - started) / 1000);
    assert.equal((await queue(page))[0].state, "done");
    assert.equal(seen, false, "kein Hinweis während des Sendens");
    assert.ok(seconds > 20, `lief ${seconds} s`);
    console.log(`Messung: langsamer Upload ${seconds} s bei ${Math.round(config.slowBytesPerSecond / 1024)} KiB/s ohne Hinweis`);
    expectNoProblems(page, "langsam");
  } finally {
    await page.close();
  }
});
