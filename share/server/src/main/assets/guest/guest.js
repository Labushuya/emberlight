/*
 * Gäste-Seite, Beitritt und Einstieg (ADR 0018, W1). Keine Abhängigkeiten, kein Build. Alle Daten werden nur als Text
 * ausgegeben (textContent oder value). HTML-Einfügefunktionen gibt es hier nicht (geprüft in den Tests). Der Kern liegt in
 * guest-core.js, die Space-Ansicht in guest-space.js. Die Ladereihenfolge steht in index.html.
 */
(function () {
  "use strict";

  if (window.emberlightUnsupported) return;

  var core = window.emberlightGuest;
  var text = core.text;
  var INVITE_FRAGMENT = /^#i=([A-Za-z0-9_-]{43})$/;
  var INVITE_V2_FRAGMENT = /^#e2=([A-Za-z0-9_-]{1,2048})$/;
  // Eingebettete Ansichten (Android WebView, bekannte Apps, iOS ohne „Safari“ in der Kennung). Nur ein Hinweis.
  var EMBEDDED_AGENT = /; wv\)|FBAN|FBAV|Instagram|Line\/|MicroMessenger|(iPhone|iPad|iPod)(?!.*Safari)/;

  // Das Einladungsgeheimnis lebt nur in dieser Variable. Es steht nie im Speicher des Browsers.
  var invite = null;
  // Name und Farbe aus der Vorschau. Sie gehen mit in die gespeicherte Sitzung (für die Ende-Ansicht nach Neuladen).
  var previewName = "";
  var previewAccent = null;

  var el = {
    heading: document.getElementById("heading"),
    joinForm: document.getElementById("join-form"),
    name: document.getElementById("name"),
    nameError: document.getElementById("name-error"),
    joinButton: document.getElementById("join-button"),
    preview: document.getElementById("preview"),
    unreachable: document.getElementById("unreachable"),
    rejoinButton: document.getElementById("rejoin-button")
  };

  function setNameError(message) {
    el.nameError.textContent = message || "";
    el.nameError.hidden = !message;
  }

  /** Vorschau vor dem Beitritt: „Du trittst ‚<Name>‘ bei“ in der Akzentfarbe. Name nur als Text (ADR 0018). */
  function showPreview(data) {
    el.preview.textContent = text("previewJoin", { name: data.spaceName });
    el.preview.style.color = core.accentPattern.test(data.accentColor) ? data.accentColor : "";
    el.preview.hidden = false;
  }

  function hidePreview() {
    el.preview.textContent = "";
    el.preview.style.color = "";
    el.preview.hidden = true;
  }

  /** Merkt das Ende aus einer gespeicherten Sitzung und zeigt die Ende-Ansicht. */
  function endedFromStored(stored) {
    var record = {
      spaceId: stored.spaceId,
      spaceName: stored.spaceName || "",
      endsAt: stored.endsAt || null
    };
    core.saveEnd(record);
    core.forgetSession(stored.spaceId);
    core.space.showEnded(record);
  }

  function openStored(stored, participant) {
    core.space.open({
      spaceId: stored.spaceId,
      participantId: participant.participantId,
      displayName: participant.displayName,
      token: stored.token,
      spaceName: stored.spaceName || "",
      accentColor: stored.accentColor || null,
      endsAt: stored.endsAt || null
    });
  }

  // Wartezeiten zwischen den Versuchen der Sitzungsprüfung in Millisekunden: erst kurz, dann alle fünf Sekunden.
  var RESUME_BACKOFF_MS = [500, 1000, 2000, 4000];
  var RESUME_STEADY_MS = 5000;
  // Nach so vielen Millisekunden ohne Erfolg zeigt die Seite den Hinweis zum Gastgeber und den Knopf „Neu beitreten“.
  var UNREACHABLE_AFTER_MS = 30000;
  // Die laufende Sitzungsprüfung. „Neu beitreten“ bricht sie ab (`cancelled`).
  var activeRun = null;

  /**
   * Prüft gespeicherte Sitzungen mit `GET /api/v1/me`. Gibt `true` zurück, wenn die Seite den Space oder das Ende zeigt
   * (oder die Prüfung abgebrochen ist), `false`, wenn der Beitritt an der Reihe ist.
   * Eine Sitzung wird nur bei 401 oder bei einem eindeutig fremden Space verworfen (ADR 0018). Vorübergehende Fehler
   * (503, 429, 5xx, Netzfehler, unlesbare Antwort) wiederholt die Seite mit Wartezeit. Dabei zeigt sie nie den QR-Hinweis,
   * solange die Sitzung besteht. Nach 30 Sekunden ohne Erfolg kommt der Hinweis zum Gastgeber mit „Neu beitreten“.
   */
  function resumeStored() {
    var entries = core.storedSessions();
    if (entries.length === 0) return Promise.resolve(false);
    var stored = entries[0].value;
    var ended = core.endRecord(stored.spaceId);
    if (ended) {
      core.forgetSession(stored.spaceId);
      core.space.showEnded(ended);
      return Promise.resolve(true);
    }
    core.trust(stored);
    var run = { stored: stored, cancelled: false, clock: null };
    activeRun = run;
    run.clock = setTimeout(function () {
      if (activeRun === run && !run.cancelled) showUnreachable();
    }, UNREACHABLE_AFTER_MS);
    return checkStored(run, 0).then(function (handled) {
      finishRun(run);
      return handled;
    });
  }

  /** Beendet die Prüfung: Frist und Hinweis weg. */
  function finishRun(run) {
    clearTimeout(run.clock);
    if (activeRun === run) {
      activeRun = null;
      hideUnreachable();
    }
  }

  function showUnreachable() {
    el.unreachable.hidden = false;
    core.announce(text("unreachableHint"));
  }

  function hideUnreachable() {
    el.unreachable.hidden = true;
  }

  function checkStored(run, attempt) {
    if (run.cancelled) return Promise.resolve(true);
    var stored = run.stored;
    return core.api("GET", "/api/v1/me", stored.token).then(
      function (result) {
        if (run.cancelled) return true;
        var status = result.status;
        var data = result.data;
        if (status === 200 && !result.unreadable && data && typeof data.spaceId === "string") {
          if (data.spaceId === stored.spaceId) {
            openStored(stored, data);
            return true;
          }
          // Ein anderer Space ist eindeutig und kein vorübergehender Fehler. Die Sitzung geht, die Seite zeigt den Beitritt.
          core.forgetSession(stored.spaceId);
          return false;
        }
        if (status === 410) {
          endedFromStored(stored);
          return true;
        }
        if (status === 401) {
          core.forgetSession(stored.spaceId);
          return false;
        }
        if (status === 429 || status >= 500 || status === 200) {
          // Auch ein 200 ohne lesbare Space-ID ist vorübergehend: Die Antwort ist unbrauchbar, die Sitzung bleibt.
          return retryStored(run, attempt, "connecting");
        }
        if (status === 403) {
          // Der Server lehnt Ort oder Adresse ab (nicht im WLAN des Gastgebers, andere Adresse). Die Sitzung bleibt.
          return retryStored(run, attempt, "network");
        }
        // Alles andere ist unerwartet. Die Sitzung bleibt, die Seite prüft weiter.
        return retryStored(run, attempt, "generic");
      },
      function (failure) {
        if (failure && failure.unproven) {
          // Mit neuer Einladung führt der Beitritt weiter. Die alte Sitzung bleibt, bis er gelingt. Gesendet wird sie nie.
          if (failure.unproven === "unknown" && invite) {
            document.getElementById("unproven").hidden = true;
            return false;
          }
          showUnreachable();
        }
        return retryStored(run, attempt, "connecting");
      }
    );
  }

  /** Zeigt den Grund in der Statuszeile (nur wenn er sich ändert) und prüft nach der Wartezeit erneut. */
  function retryStored(run, attempt, reason) {
    if (run.cancelled) return Promise.resolve(true);
    var message = reason === "network" ? text("network") : reason === "generic" ? text("genericError") : text("connecting");
    if (core.el.status.textContent !== message) core.setStatus(message);
    var delay = attempt < RESUME_BACKOFF_MS.length ? RESUME_BACKOFF_MS[attempt] : RESUME_STEADY_MS;
    return new Promise(function (resolve) {
      setTimeout(resolve, delay);
    }).then(function () {
      return checkStored(run, attempt + 1);
    });
  }

  /**
   * „Neu beitreten“: verwirft nach Bestätigung nur die lokal gespeicherte Sitzung, ohne Serveraufruf. Danach zeigt die
   * Seite den Beitritt (mit Einladung im Fragment) oder den QR-Hinweis.
   */
  function rejoin() {
    var run = activeRun;
    if (!run) return;
    if (!window.confirm(text("rejoinConfirm"))) return;
    if (activeRun !== run) return;
    run.cancelled = true;
    finishRun(run);
    core.forgetSession(run.stored.spaceId);
    core.setStatus("");
    if (invite) {
      core.showSection("join");
      el.name.focus();
      previewInvite();
    } else {
      core.showSection("none");
      core.setStatus(text("noInvite"));
    }
  }

  /**
   * Prüft das Geheimnis vor dem Beitritt (ADR 0018). Erst bei Erfolg zeigt die Seite Name und Farbe. Bei 403 ist die
   * Einladung verbraucht, bei 429 bleibt sie für einen späteren Versuch erhalten.
   */
  function previewInvite() {
    hidePreview();
    return core.api("POST", "/api/v1/join/preview", null, { inviteSecret: invite })
      .then(function (result) {
        if (result.status === 200 && result.data && typeof result.data.spaceName === "string") {
          previewName = result.data.spaceName;
          previewAccent = core.accentPattern.test(result.data.accentColor) ? result.data.accentColor : null;
          showPreview(result.data);
          return;
        }
        if (result.status === 429) {
          core.showSection("none");
          core.setStatus(text("rateLimited", { seconds: result.retryAfter || "" }));
          return;
        }
        invite = null;
        core.showSection("none");
        if (result.status === 403) core.setStatus(text("inviteInvalid"));
        else if (result.status === 410) core.setStatus(text("spaceClosed"));
        else core.setStatus(text("genericError"));
      })
      .catch(function () {
        core.setStatus(text("network"));
      });
  }

  function join(name) {
    el.joinButton.disabled = true;
    setNameError("");
    return core.api("POST", "/api/v1/join", null, { inviteSecret: invite, displayName: name })
      .then(function (result) {
        if (result.status === 201 && result.data) {
          invite = null;
          var joined = {
            spaceId: result.data.spaceId,
            participantId: result.data.participantId,
            displayName: result.data.displayName,
            token: result.data.token,
            spaceName: previewName,
            accentColor: previewAccent,
            endsAt: null
          };
          // Der Beitritt ersetzt ältere Sitzungen dieser Adresse, sonst bliebe nach dem Neuladen die alte vorn.
          core.storedSessions().forEach(function (entry) {
            core.forgetSession(entry.value.spaceId);
          });
          core.saveSession(joined);
          hidePreview();
          core.space.open(joined);
          core.setStatus(text("joinedAs", { name: joined.displayName }));
          return;
        }
        showJoinError(result);
      })
      .catch(function () {
        core.setStatus(text("network"));
      })
      .then(function () {
        el.joinButton.disabled = false;
      });
  }

  function showJoinError(result) {
    var data = result.data || {};
    if (result.status === 403) {
      invite = null;
      core.showSection("none");
      core.setStatus(text("inviteInvalid"));
    } else if (result.status === 409 && data.error === "name_taken") {
      setNameError(text("nameTaken", { suggestion: data.suggestion || "" }));
      el.name.value = data.suggestion || "";
      el.name.focus();
    } else if (result.status === 409) {
      core.showSection("none");
      core.setStatus(text("spaceFull"));
    } else if (result.status === 422) {
      var reason = data.reason === "too_long" ? "nameTooLong" : data.reason === "forbidden_character" ? "nameForbidden" : "nameEmpty";
      setNameError(text(reason));
      el.name.focus();
    } else if (result.status === 429) {
      core.setStatus(text("rateLimited", { seconds: result.retryAfter || "" }));
    } else if (result.status === 410) {
      invite = null;
      core.showSection("none");
      core.setStatus(text("spaceClosed"));
    } else {
      core.setStatus(text("genericError"));
    }
  }

  /**
   * Holt das Einladungsgeheimnis aus dem QR-Format 2 (ADR 0023). Liest nur den Aufbau. Die Signatur prüft die Seite nicht
   * (ohne sicheren Kontext fehlt `crypto.subtle`), deshalb nutzt sie weder Namen noch Ende aus dem Code und nennt nichts
   * davon geprüft. Ob das Geheimnis gilt, entscheidet der Server. `null` bei jedem abweichenden Aufbau.
   */
  function secretFromV2(encoded) {
    var standard = encoded.replace(/-/g, "+").replace(/_/g, "/");
    var data;
    try {
      data = window.atob(standard);
    } catch (ignored) {
      return null;
    }
    // Nur die kanonische Schreibweise.
    if (window.btoa(data).replace(/=+$/, "") !== standard) return null;
    var at = 0;
    function byte() {
      return at < data.length ? data.charCodeAt(at++) : -1;
    }
    function skipField(min, max) {
      var length = byte();
      if (length < min || length > max) return false;
      at += length;
      return true;
    }
    var wifi = byte();
    if (wifi === 1) {
      if (!skipField(1, 32) || !skipField(8, 63)) return null;
      var security = byte();
      if (security < 0 || security > 3) return null;
    } else if (wifi !== 0) {
      return null;
    }
    at += 2; // TLS-Port
    var secret = data.substr(at, 32);
    at += 32;
    if (byte() !== 4) return null; // unkomprimierter P-256-Punkt
    at += 64 + 4; // Rest des Schlüssels, Ende
    if (!skipField(1, 80) || !skipField(0, 48)) return null;
    if (secret.length !== 32 || at >= data.length) return null; // die Signatur muss folgen
    return window.btoa(secret).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  }

  function boot() {
    var fragment = window.location.hash || "";
    var match = INVITE_FRAGMENT.exec(fragment);
    if (match) invite = match[1];
    var second = INVITE_V2_FRAGMENT.exec(fragment);
    if (second) invite = secretFromV2(second[1]);
    // Das Geheimnis verlässt die Adresse sofort. Es bleibt nicht in Verlauf oder Lesezeichen (ADR 0018).
    if (fragment) window.history.replaceState(null, "", window.location.pathname + window.location.search);

    el.rejoinButton.addEventListener("click", rejoin);

    el.joinForm.addEventListener("submit", function (event) {
      event.preventDefault();
      var name = el.name.value.trim();
      if (!name) {
        setNameError(text("nameEmpty"));
        el.name.focus();
        return;
      }
      if (!invite) {
        core.showSection("none");
        core.setStatus(text("noInvite"));
        return;
      }
      join(name);
    });

    core.loadTexts().then(function () {
      core.applyTexts();
      document.getElementById("embedded-hint").hidden = !EMBEDDED_AGENT.test(navigator.userAgent || "");
      // Eine gespeicherte Sitzung gewinnt. Ein Fragment wird dann ignoriert (ADR 0018).
      return resumeStored().then(function (resumed) {
        if (resumed) return;
        if (invite) {
          core.showSection("join");
          el.name.focus();
          previewInvite();
          return;
        }
        // Ohne Einladung zeigt die Seite ein gemerktes Ende des Space, sonst den Hinweis zum Scannen.
        var ended = core.lastEnded();
        if (ended) {
          core.space.showEnded(ended);
          return;
        }
        core.showSection("none");
        core.setStatus(text("noInvite"));
      });
    });
  }

  boot();
})();
