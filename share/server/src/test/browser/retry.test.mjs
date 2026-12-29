// Browser-Test: „Erneut“, selbsttätiges Weitermachen nach Netzverlust und Warnung beim Verlassen (Paket 4.7, AP 1).
// Der Server hört auf einer privaten Adresse, die Seite hat also wie im Betrieb keinen sicheren Kontext.

import assert from "node:assert/strict";
import { test } from "node:test";
import { openSpace } from "./lib/guest.mjs";
import { control, expectNoProblems, loadConfig, useBrowser } from "./lib/setup.mjs";
import { clickItemButton, queue, selectFiles, sleep, waitForItem } from "./lib/upload.mjs";

const config = loadConfig();
const browser = useBrowser();

async function openUpload() {
  const page = await browser.page({ width: 390, height: 844, locale: "en-US" });
  await openSpace(page, config, config.session);
  await page.waitFor("!document.getElementById('upload-pick').disabled", { what: "Auswahl bereit" });
  return page;
}

/** `true`, wenn die Seite vor dem Verlassen warnen würde. */
const guarded = (page) => page.eval("!window.dispatchEvent(new Event('beforeunload', { cancelable: true }))");

test("60 Sekunden ohne Gastgeber: der Upload endet ohne neue Auswahl erfolgreich", async () => {
  const page = await openUpload();
  try {
    assert.equal(await page.eval("window.isSecureContext"), false, "Seite ohne sicheren Kontext");
    assert.equal(await guarded(page), false, "ohne Upload keine Warnung");
    await page.throttleUpload(100 * 1024);
    await selectFiles(page, [config.fixtures.netz]);
    await waitForItem(page, "netz.jpg", "uploading");
    assert.equal(await guarded(page), true, "Warnung beim Verlassen während des Uploads");
    assert.equal(await page.eval("document.getElementById('upload-keepopen').hidden"), false, "Hinweis Display an");

    const lostAt = Date.now();
    await control("stop-server");
    await waitForItem(page, "netz.jpg", "failed", 60000);
    const failed = (await queue(page))[0];
    assert.match(failed.status, /turn off mobile data/, "Hinweis auf mobile Daten");
    assert.ok(failed.buttons.includes("Retry"), "Knopf „Erneut“");
    assert.equal(await guarded(page), true, "Warnung auch, solange die Datei auf das Netz wartet");

    await sleep(Math.max(0, 60000 - (Date.now() - lostAt)));
    await control("start-server");
    await waitForItem(page, "netz.jpg", "done", 90000);
    assert.equal(await guarded(page), false, "nach dem Ende keine Warnung");
    console.log(`Messung: Netzverlust ${Math.round((Date.now() - lostAt) / 1000)} s bis fertig`);
  } finally {
    await control("start-server").catch(() => {});
    await page.close();
  }
});

test("Erneut je Datei und für alle fehlgeschlagenen, auch per Tastatur erreichbar", async () => {
  const page = await openUpload();
  try {
    let refuse = true;
    await page.intercept("*/api/v1/media", () => (refuse ? { status: 400, body: { error: "kaputt" } } : "continue"));
    await selectFiles(page, [config.fixtures.eins, config.fixtures.zwei]);
    await waitForItem(page, "eins.jpg", "failed");
    await waitForItem(page, "zwei.jpg", "failed");
    assert.equal(await page.eval("document.getElementById('upload-retry-all').hidden"), false, "Knopf für alle");
    const label = await page.eval(
      "[...document.querySelectorAll('#upload-queue button')].find((b) => b.textContent === 'Retry').getAttribute('aria-label')",
    );
    assert.match(label, /^Retry: /, "Name der Datei im Knopf für Bedienhilfen");

    refuse = false;
    assert.equal(await clickItemButton(page, "eins.jpg", "Retry"), true);
    await waitForItem(page, "eins.jpg", "done");
    assert.equal((await queue(page)).find((item) => item.name.startsWith("zwei.jpg")).state, "failed", "nur eine Datei");
    assert.equal(await page.eval("document.getElementById('upload-retry-all').hidden"), true, "bei einer Datei reicht ihr Knopf");

    refuse = true;
    await selectFiles(page, [config.fixtures.eins]);
    await waitForItem(page, "eins.jpg", "done");
    await page.eval("window.dispatchEvent(new Event('online'))");
    await sleep(500);
    assert.equal((await queue(page)).find((item) => item.name.startsWith("zwei.jpg")).state, "failed", "kein Netzfehler, bleibt stehen");
    await page.waitFor("!document.getElementById('upload-retry-all').hidden", { what: "zweite fehlgeschlagene Datei" });
    refuse = false;
    await page.eval("document.getElementById('upload-retry-all').click()");
    await page.waitFor(
      "[...document.querySelectorAll('#upload-queue .q-item')].every((li) => ['done', 'duplicate'].includes(li.dataset.state))",
      { what: "alle erledigt", timeout: 30000 },
    );
    assert.equal(await page.eval("document.activeElement.id"), "upload-queue", "Fokus bleibt in der Warteschlange");
    expectNoProblems(page, "Erneut");
  } finally {
    await page.close();
  }
});
