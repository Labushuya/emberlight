// Browser-Test: Nachweis des Gastgebers (ADR 0027). Unter derselben Adresse antwortet eine falsche Gegenstelle. Der
// JVM-Test prüft danach, dass bei ihr weder Token noch Datei ankamen. Dazu Testvektoren für sha256.js (RFC 4231).

import assert from "node:assert/strict";
import { test } from "node:test";
import { openSpace } from "./lib/guest.mjs";
import { control, expectNoProblems, loadConfig, useBrowser } from "./lib/setup.mjs";
import { queue, selectFiles, sleep, waitForItem } from "./lib/upload.mjs";

const config = loadConfig();
const browser = useBrowser();

// RFC 4231, Fälle 1, 2, 3, 4, 6 und 7: Schlüssel und Daten als Bytes (Wiederholung [Byte, Anzahl]) oder Text.
const VECTORS = [
  [[0x0b, 20], "Hi There", "b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7"],
  ["Jefe", "what do ya want for nothing?", "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843"],
  [[0xaa, 20], [0xdd, 50], "773ea91e36800e46854db8ebd09181a72959098b3ef8c122d9635514ced565fe"],
  ["\u0001\u0002\u0003\u0004\u0005\u0006\u0007\u0008\u0009\u000a\u000b\u000c\u000d\u000e\u000f\u0010\u0011\u0012\u0013\u0014\u0015\u0016\u0017\u0018\u0019", [0xcd, 50], "82558a389a443c0ea4cc819899f2083a85f0faa3e578f8077a2e3ff46729665b"],
  [[0xaa, 131], "Test Using Larger Than Block-Size Key - Hash Key First", "60e431591ee0b67f0d8a26aacbf5b77f8e0bc6213728c5140546040f0ee37f54"],
  [[0xaa, 131], "This is a test using a larger than block-size key and a larger than block-size data. The key needs to be hashed before being used by the HMAC algorithm.", "9b09ffa71b942fcb27635fbcd5b0e944bfdc63644f0713938a7f51535c3a35e2"],
];

test("sha256.js: Testvektoren für SHA-256 und HMAC-SHA-256", async () => {
  const page = await browser.page({ width: 390, height: 844, locale: "en-US" });
  try {
    await page.goto(`${config.base}/`);
    const results = await page.eval(`${JSON.stringify(VECTORS)}.map(([key, data]) => {
      const bytes = (value) => (Array.isArray(value) ? new Array(value[1]).fill(value[0]) : value);
      return window.sha256.hmac(bytes(key), bytes(data));
    })`);
    assert.deepEqual(results, VECTORS.map((vector) => vector[2]));
    assert.equal(await page.eval("window.sha256('abc')"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    expectNoProblems(page, "Vektoren");
  } finally {
    await page.close();
  }
});

test("Falsche Gegenstelle: nichts wird gesendet, Erklärung; beim echten Gastgeber läuft es weiter", async () => {
  const page = await browser.page({ width: 390, height: 844, locale: "en-US" });
  try {
    await openSpace(page, config, config.session);
    await page.waitFor("!document.getElementById('upload-pick').disabled && !document.getElementById('list-empty').hidden", {
      what: "bereit",
    });
    assert.equal(await page.eval("window.isSecureContext"), false);
    assert.equal(await page.eval("document.getElementById('unproven').hidden"), true);

    await control("start-impostor");
    // Der letzte Nachweis gilt 5 Sekunden. Danach fragt jede Anfrage neu.
    await sleep(6000);
    await selectFiles(page, [config.fixtures.video, config.fixtures.foto]);
    await waitForItem(page, "video.mp4", "failed", 30000);
    await waitForItem(page, "foto.jpg", "failed", 30000);
    for (const item of await queue(page)) assert.match(item.status, /^Not sent/);
    await page.eval("window.emberlightGuest.space.pollNow()");
    await page.waitFor("!document.getElementById('unproven').hidden", { what: "Erklärung" });
    assert.match(await page.eval("document.getElementById('unproven').textContent"), /could not prove/);
    await sleep(1000);

    await control("stop-impostor");
    await page.eval("window.emberlightGuest.space.pollNow()");
    await page.waitFor("document.getElementById('unproven').hidden", { what: "Erklärung weg", timeout: 30000 });
    await waitForItem(page, "video.mp4", "done", 60000);
    await waitForItem(page, "foto.jpg", "done", 60000);
    expectNoProblems(page, "Nachweis");
  } finally {
    await control("stop-impostor").catch(() => {});
    await page.close();
  }
});

test("Fremde alte Sitzung mit neuer Einladung: kein Token, Beitritt möglich, alte Sitzung ersetzt", async () => {
  const page = await browser.page({ width: 390, height: 844, locale: "en-US" });
  try {
    await page.enableNetwork();
    await page.goto(`${config.base}/i18n/en.json`);
    const foreign = { ...config.session, spaceId: "A".repeat(22), participantId: "B".repeat(22), token: "C".repeat(43) };
    const key = `emberlight.guest:${config.base}:${foreign.spaceId}`;
    await page.eval(`localStorage.clear(); localStorage.setItem(${JSON.stringify(key)}, ${JSON.stringify(JSON.stringify(foreign))})`);
    page.apiEvents.length = 0;
    await page.goto(`${config.base}/#i=${config.invite}`);
    await page.waitFor("!document.getElementById('join-section').hidden", { what: "Beitritt", timeout: 30000 });
    assert.equal(page.apiEvents.length, 0, "keine Anfrage mit dem fremden Token");
    assert.equal(await page.eval("document.getElementById('unproven').hidden"), true);
    await page.eval("document.getElementById('name').value = 'Neu'; document.getElementById('join-button').click()");
    await page.waitFor("!document.getElementById('space-section').hidden", { what: "im Space" });
    assert.equal(await page.eval(`localStorage.getItem(${JSON.stringify(key)})`), null, "alte Sitzung ersetzt");
    expectNoProblems(page, "fremde Sitzung");
  } finally {
    await page.close();
  }
});
