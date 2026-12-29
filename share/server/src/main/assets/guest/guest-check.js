/*
 * Funktionspruefung vor allen anderen Skripten (Paket 4.7). Bewusst ohne neuere Syntax, damit auch alte Browser die Datei
 * lesen. Fehlt etwas Noetiges, zeigt die Seite eine Meldung aus index.html und die uebrigen Skripte tun nichts. Die
 * Einladung bleibt dann in der Adresse, damit sie sich in einen anderen Browser kopieren laesst.
 */
(function () {
  "use strict";

  var supported = !!(
    window.fetch &&
    window.Promise &&
    window.Map &&
    window.Uint8Array &&
    window.crypto &&
    window.crypto.getRandomValues &&
    window.atob &&
    window.FileReader &&
    window.history &&
    window.history.replaceState &&
    Array.from &&
    Object.assign &&
    window.NodeList &&
    window.NodeList.prototype.forEach
  );
  if (supported) return;
  window.emberlightUnsupported = true;
  var message = document.getElementById("old-browser");
  if (message) message.removeAttribute("hidden");
})();
