// Browser-Test: Einstieg über `#i=` und `#e2=`, alte Browser, eingebettete Ansichten (Paket 4.7, AP 2).

import assert from "node:assert/strict";
import { test } from "node:test";
import { expectNoProblems, loadConfig, useBrowser } from "./lib/setup.mjs";

const config = loadConfig();
const browser = useBrowser();

async function open(fragment, prepare) {
  const page = await browser.page({ width: 390, height: 844, locale: "en-US" });
  if (prepare) await prepare(page);
  await page.goto(`${config.base}/i18n/en.json`);
  await page.eval("localStorage.clear()");
  await page.goto(`${config.base}/${fragment}`);
  return page;
}

const visible = (page, id) => page.eval(`!document.getElementById('${id}').hidden`);

// Der Gastname darf keine Sonderzeichen enthalten.
for (const [name, guest, fragment] of [
  ["#i=", "Gast Eins", `#i=${config.invite}`],
  ["#e2= mit WLAN", "Gast Zwei", config.withWifi],
  ["#e2= ohne WLAN", "Gast Drei", config.withoutWifi],
]) {
  test(`Beitritt mit ${name} auf einer Seite ohne sicheren Kontext`, async () => {
    const page = await open(fragment);
    try {
      await page.waitFor("!document.getElementById('preview').hidden", { what: "Vorschau vom Server" });
      // Der Name kommt vom Server, nie aus dem ungeprüften Code.
      assert.match(await page.eval("document.getElementById('preview').textContent"), new RegExp(config.spaceName));
      assert.equal(await page.eval("location.hash"), "", "Geheimnis sofort aus der Adresse");
      await page.eval(`document.getElementById('name').value = ${JSON.stringify(guest)};
        document.getElementById('join-button').click();`);
      await page.waitFor("!document.getElementById('space-section').hidden", { what: "im Space" });
      assert.equal(await visible(page, "embedded-hint"), false, "kein Hinweis im normalen Browser");
      expectNoProblems(page, name);
    } finally {
      await page.close();
    }
  });
}

test("Verstümmelter #e2=-Code: nur der Hinweis zum Scannen", async () => {
  for (const fragment of ["#e2=AAAA", config.withWifi.slice(0, 60), "#e2=%%%", `${config.withoutWifi}!`]) {
    const page = await open(fragment);
    try {
      await page.waitFor("document.getElementById('status').textContent.startsWith('Scan')", { what: fragment });
      assert.equal(await visible(page, "join-section"), false);
      expectNoProblems(page, fragment);
    } finally {
      await page.close();
    }
  }
});

test("Zu alter Browser: Klartext, keine Skriptfehler, Einladung bleibt in der Adresse", async () => {
  const page = await open(`#i=${config.invite}`, (p) => p.onNewDocument("window.fetch = undefined;"));
  try {
    await page.waitFor("!document.getElementById('old-browser').hidden", { what: "Meldung" });
    assert.match(await page.eval("document.getElementById('old-browser').textContent"), /zu alt[\s\S]*too old/);
    assert.equal(await visible(page, "join-section"), false);
    assert.equal(await page.eval("location.hash"), `#i=${config.invite}`);
    expectNoProblems(page, "alter Browser");
  } finally {
    await page.close();
  }
});

test("Eingebettete Ansicht: Hinweis auf Safari oder Chrome", async () => {
  const agent =
    "Mozilla/5.0 (Linux; Android 14; Testgerät; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/130.0 Mobile Safari/537.36";
  const page = await open(`#i=${config.invite}`, (p) => p.send("Emulation.setUserAgentOverride", { userAgent: agent }));
  try {
    await page.waitFor("!document.getElementById('embedded-hint').hidden", { what: "Hinweis" });
    assert.match(await page.eval("document.getElementById('embedded-hint').textContent"), /Safari (or|oder) Chrome/);
    expectNoProblems(page, "eingebettet");
  } finally {
    await page.close();
  }
});
