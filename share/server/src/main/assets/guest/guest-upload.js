/*
 * Gäste-Upload im Browser (ADR 0014, ADR 0015, ADR 0019, ADR 0026; Paket 3.5b und 4.7). Auswahl und Ablage am PC, Warteschlange mit zwei
 * gleichzeitigen Uploads, Fortschritt je Datei (XHR), Vorabprüfung von Format, Größe und freiem Speicher, Wiederholung bei
 * Busy- und Netzfehlern, „Erneut“ und selbsttätiges Weitermachen, Warnung beim Verlassen, Standort-Rückfrage pro Datei. Nutzt guest-core.js und die Schnittstelle `core.space` aus
 * guest-space.js. Daten nur als Text (textContent). Breiten nur über `element.style` (CSP ohne unsafe-inline).
 * Die Signaturen stehen in `formats.json` und müssen zu ContentInspector passen (Test GuestFormatsParityTest).
 */
(function () {
  "use strict";

  if (window.emberlightUnsupported) return;

  var core = window.emberlightGuest;
  var t = core.text;
  var space = core.space;

  // Zwei gleichzeitige Uploads je Gast (ADR 0013, Grenzwerte). Die Server-Grenze liegt ebenfalls bei zwei je Teilnehmer.
  var CONCURRENCY = 2;
  // Netzfehler, 408 und 5xx: Wartezeit vor dem nächsten Versuch. Drei Wiederholungen, danach ist Schluss.
  var NETWORK_BACKOFF_MS = [1000, 3000, 10000];
  // 429 und 503 mit Retry-After (ohne Fehlermeldung wiederholt). Ohne Angabe 5 s, höchstens 60 s je Warten.
  var RETRY_AFTER_DEFAULT_S = 5;
  var RETRY_AFTER_MAX_S = 60;
  var BUSY_WAITS_MAX = 10;
  var HEAD_BYTES = 32;
  // Senden in Stücken (ADR 0026): Dateien über einem Stück lassen sich pausieren und nach Abbruch fortsetzen.
  var CHUNK_BYTES = 4 * 1024 * 1024;
  // Ohne Byte-Fortschritt oder Antwort erscheint nach dieser Zeit der Hinweis. Abgebrochen wird dadurch nichts.
  var STALL_HINT_MS = 15000;
  // So lange darf das Senden ganz stehen, dann neuer Versuch. Wer langsam, aber stetig sendet, wird nie abgebrochen.
  var SEND_IDLE_MS = 45000;
  // Alles ist gesendet, die Antwort fehlt. Sonst hinge der Upload nach einem Netzwechsel.
  var REPLY_TIMEOUT_MS = 120000;
  var REQUEST_TIMEOUT_MS = 30000;
  // Der Abschluss prüft die ganze Datei auf dem Handy des Gastgebers.
  var COMPLETE_TIMEOUT_MS = 10 * 60 * 1000;
  // Wiedererkennen nach Neuladen: Größe plus Prüfsumme von Anfang und Ende.
  var FINGERPRINT_BYTES = 64 * 1024;
  // So oft beginnt ein Upload von vorn (Teilstand weg oder Prüfsumme falsch), bevor er als fehlgeschlagen gilt.
  var RESTARTS_MAX = 2;
  var ID_PATTERN = /^[A-Za-z0-9_-]{22}$/;

  var ST = {
    CHECKING: "checking",
    WAITING: "waiting",
    UPLOADING: "uploading",
    RETRYING: "retrying",
    LOCATION: "location",
    PAUSED: "paused",
    DONE: "done",
    DUPLICATE: "duplicate",
    REJECTED: "rejected",
    ABORTED: "aborted",
    FAILED: "failed"
  };
  // Läuft oder startet von selbst.
  var ACTIVE = [ST.WAITING, ST.UPLOADING, ST.RETRYING];
  var PENDING = ACTIVE.concat([ST.LOCATION, ST.PAUSED]);
  var COUNTED = PENDING.concat([ST.DONE, ST.DUPLICATE, ST.FAILED]);
  var FINAL = [ST.DONE, ST.DUPLICATE, ST.REJECTED, ST.ABORTED, ST.FAILED];

  var REJECT_KEYS = {
    format: "uploadRejectFormat",
    size: "uploadRejectSize",
    space: "uploadRejectSpace",
    unavailable: "uploadRejectUnavailable"
  };
  // Fehler, bei denen dieselbe Datei nie durchkommt. Dort gibt es keinen Knopf „Erneut“.
  var NOT_RETRYABLE = ["payload_too_large", "unsupported_media_type", "bad_filename", "unreadable"];
  var ERROR_KEYS = {
    payload_too_large: "uploadErrorTooLarge",
    unsupported_media_type: "uploadErrorFormat",
    storage_full: "uploadErrorStorageFull",
    device_storage_low: "uploadErrorDeviceStorage",
    forbidden: "uploadErrorForbidden",
    network: "uploadErrorNetwork",
    request_timeout: "uploadErrorNetwork",
    incomplete_body: "uploadErrorNetwork",
    busy: "uploadErrorBusy",
    bad_filename: "uploadErrorFilename",
    unreadable: "uploadErrorUnreadable",
    host_unproven: "uploadErrorUnproven",
    too_many_open_uploads: "uploadErrorBusy"
  };

  function byId(id) {
    return document.getElementById(id);
  }

  var el = {
    section: byId("upload-section"),
    pick: byId("upload-pick"),
    input: byId("file-input"),
    zone: byId("drop-zone"),
    notice: byId("upload-notice"),
    total: byId("upload-total"),
    totalBar: byId("upload-total-bar"),
    totalFill: byId("upload-total-fill"),
    keepOpen: byId("upload-keepopen"),
    resume: byId("upload-resume"),
    retryAll: byId("upload-retry-all"),
    pauseAll: byId("upload-pause-all"),
    queue: byId("upload-queue"),
    stalled: byId("upload-stalled"),
    locationScrim: byId("location-scrim"),
    locationDialog: byId("location-dialog"),
    locationName: byId("location-name"),
    locationKeep: byId("location-keep"),
    locationSkip: byId("location-skip")
  };

  var rules = null;
  var items = [];
  var rows = {};
  var nextUid = 1;
  // Stopp der Warteschlange: "storage_full", "device_storage_low" oder "closed". `null`, wenn sie läuft.
  var halted = null;
  var questions = [];
  var dialogItem = null;
  var releaseTrap = null;
  var guarding = false;
  // Zuletzt ein Byte gesendet oder eine Antwort bekommen, gleich für welche Datei.
  var lastContact = 0;
  var stallTimer = null;

  // Regeln für die Signaturprüfung. Ohne sie wird nichts gesendet (fail closed).
  var rulesReady = fetch("/formats.json", { cache: "no-store", credentials: "omit" })
    .then(function (response) {
      if (!response.ok) throw new Error("formats.json");
      return response.json();
    })
    .then(function (loaded) {
      if (!loaded || !Array.isArray(loaded.signatures) || !loaded.ftyp) throw new Error("formats.json ungültig");
      rules = loaded;
    })
    .catch(function () {
      rules = null;
    });

  // Signaturprüfung

  function hexBytes(hex) {
    var out = [];
    for (var i = 0; i + 1 < hex.length; i += 2) out.push(parseInt(hex.substr(i, 2), 16));
    return out;
  }

  function asciiBytes(text) {
    var out = [];
    for (var i = 0; i < text.length; i++) out.push(text.charCodeAt(i) & 0xff);
    return out;
  }

  function matchesAt(head, check) {
    var expected = check.hex !== undefined ? hexBytes(check.hex) : asciiBytes(check.ascii);
    if (check.offset + expected.length > head.length) return false;
    for (var i = 0; i < expected.length; i++) {
      if (head[check.offset + i] !== expected[i]) return false;
    }
    return true;
  }

  function asciiAt(head, offset, length) {
    if (offset + length > head.length) return null;
    var text = "";
    for (var i = 0; i < length; i++) text += String.fromCharCode(head[offset + i]);
    return text;
  }

  /** Erkennt das Format an den ersten Bytes (Regeln aus formats.json). `null` bei unbekanntem Format. */
  function identify(head) {
    if (!rules) return null;
    for (var i = 0; i < rules.signatures.length; i++) {
      var signature = rules.signatures[i];
      var matched = signature.checks.every(function (check) {
        return matchesAt(head, check);
      });
      if (matched) return { mime: signature.mime, kind: signature.kind };
    }
    var ftyp = rules.ftyp;
    if (!matchesAt(head, ftyp)) return null;
    var brand = asciiAt(head, ftyp.brandOffset, 4);
    if (brand === null || !Object.prototype.hasOwnProperty.call(ftyp.brands, brand)) return null;
    var entry = ftyp.brands[brand];
    return { mime: entry.mime, kind: entry.kind };
  }

  /** `Blob.arrayBuffer` fehlt älteren Browsern (z. B. Safari vor 14), `FileReader` nicht. */
  function readBytes(blob) {
    if (blob.arrayBuffer) {
      return blob.arrayBuffer().then(function (buffer) {
        return new Uint8Array(buffer);
      });
    }
    return new Promise(function (resolve, reject) {
      var reader = new FileReader();
      reader.onload = function () {
        resolve(new Uint8Array(reader.result));
      };
      reader.onerror = function () {
        reject(reader.error);
      };
      reader.readAsArrayBuffer(blob);
    });
  }

  function readHead(file) {
    return readBytes(file.slice(0, HEAD_BYTES));
  }

  // Prüfsumme (CRC32 wie java.util.zip.CRC32). `crypto.subtle` gibt es ohne sicheren Kontext nicht.

  var CRC_TABLE = (function () {
    var table = [];
    for (var n = 0; n < 256; n++) {
      var c = n;
      for (var k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
      table.push(c);
    }
    return table;
  })();

  function crc32(previous, bytes) {
    var crc = previous ^ -1;
    for (var i = 0; i < bytes.length; i++) crc = (crc >>> 8) ^ CRC_TABLE[(crc ^ bytes[i]) & 255];
    return (crc ^ -1) >>> 0;
  }

  function hex32(value) {
    return ("0000000" + value.toString(16)).slice(-8);
  }

  function fingerprintOf(file) {
    return readBytes(file.slice(0, FINGERPRINT_BYTES)).then(function (head) {
      return readBytes(file.slice(Math.max(0, file.size - FINGERPRINT_BYTES))).then(function (tail) {
        return hex32(crc32(0, head)) + "-" + hex32(crc32(0, tail));
      });
    });
  }

  function chunked(item) {
    return item.size > CHUNK_BYTES && !item.oneShot;
  }

  // Hilfen

  function parseJson(text) {
    try {
      var value = JSON.parse(text);
      return value && typeof value === "object" ? value : {};
    } catch (ignored) {
      return {};
    }
  }

  /** Sekunden aus `Retry-After`, `null` ohne Angabe. Begrenzt, damit ein Gerät nicht ewig wartet. */
  function retryAfterSeconds(xhr) {
    var raw = xhr.getResponseHeader("Retry-After");
    if (raw === null) return null;
    var seconds = parseInt(raw, 10);
    if (!(seconds >= 0)) return RETRY_AFTER_DEFAULT_S;
    return Math.min(seconds, RETRY_AFTER_MAX_S);
  }

  function hasFiles(event) {
    var types = event.dataTransfer && event.dataTransfer.types;
    return !!types && Array.prototype.indexOf.call(types, "Files") !== -1;
  }

  function countState(list) {
    return items.filter(function (item) {
      return list.indexOf(item.state) !== -1;
    }).length;
  }

  function pendingBytes() {
    return items.reduce(function (sum, item) {
      return PENDING.indexOf(item.state) !== -1 ? sum + item.size : sum;
    }, 0);
  }

  function percentOf(item) {
    if (!(item.size > 0)) return 0;
    return Math.min(99, Math.floor((item.sent * 100) / item.size));
  }

  function clearTimer(item) {
    if (item.timer !== null) {
      clearTimeout(item.timer);
      item.timer = null;
    }
  }

  // Vorabprüfung und Aufnahme

  function rejectItem(item, reason, limit) {
    item.state = ST.REJECTED;
    item.reason = reason;
    item.limit = limit || 0;
    renderRow(item);
  }

  /** Prüft Format, Größe und freien Speicher, bevor etwas gesendet wird (Summe der Auswahl zählt mit). */
  function checkItem(item) {
    if (!rules || !space.session()) {
      rejectItem(item, "unavailable");
      return Promise.resolve();
    }
    return readHead(item.file).then(
      function (head) {
        var format = identify(head);
        if (!format) {
          rejectItem(item, "format");
          return;
        }
        var limits = space.limits();
        var limit = format.kind === "video" ? limits.videoMaxBytes : limits.imageMaxBytes;
        if (!(limit > 0)) {
          rejectItem(item, "unavailable");
          return;
        }
        if (item.size > limit) {
          rejectItem(item, "size", limit);
          return;
        }
        if (item.size > limits.freeBytes - pendingBytes()) {
          rejectItem(item, "space");
          return;
        }
        item.mime = format.mime;
        item.kind = format.kind;
        if (!chunked(item)) {
          item.state = ST.WAITING;
          renderRow(item);
          return undefined;
        }
        return fingerprintOf(item.file).then(function (fingerprint) {
          if (item.state !== ST.CHECKING) return;
          item.fingerprint = fingerprint;
          item.state = ST.WAITING;
          renderRow(item);
        }, function () {
          rejectItem(item, "unavailable");
        });
      },
      function () {
        rejectItem(item, "unavailable");
      }
    );
  }

  /** Nimmt die Auswahl in die Warteschlange auf. Jede Datei wird einzeln geprüft, bevor sie gesendet wird. */
  function addFiles(fileList) {
    if (!fileList || fileList.length === 0 || !space.session()) return;
    var added = Array.prototype.map.call(fileList, function (file) {
      var item = {
        uid: nextUid++,
        file: file,
        name: file.name || t("uploadUnnamed"),
        size: file.size,
        state: ST.CHECKING,
        mime: null,
        kind: null,
        sent: 0,
        keepLocation: false,
        networkRetries: 0,
        busyWaits: 0,
        timer: null,
        xhr: null,
        // Seit wann eine Anfrage dieser Datei ohne Fortschritt und Antwort ist. `null`: nichts zu überwachen.
        quietSince: null,
        // Senden in Stücken: Kennung beim Gastgeber, bestätigter Stand und Prüfsumme bis `crcAt`.
        fingerprint: null,
        uploadId: null,
        offset: 0,
        crc: 0,
        crcAt: 0,
        run: null,
        restarts: 0,
        oneShot: false,
        resumed: false,
        verifying: false,
        mediaId: null,
        locationKept: false,
        reason: null,
        limit: 0
      };
      items.push(item);
      renderRow(item);
      return item;
    });
    updateTotals();
    setNotice("");
    rulesReady
      .then(function () {
        // Direkt nach dem Laden kennt die Seite die Grenzen des Space noch nicht. Dann erst fragen, statt abzulehnen.
        return space.limits().videoMaxBytes > 0 ? undefined : space.refresh();
      })
      .then(function () {
        return added.reduce(function (chain, item) {
          return chain.then(function () {
            return checkItem(item);
          });
        }, Promise.resolve());
      })
      .then(function () {
        var rejected = added.filter(function (item) {
          return item.state === ST.REJECTED;
        }).length;
        if (rejected > 0) setNotice(core.plural("uploadRejectedCount", rejected));
        pump();
      });
  }

  // Warteschlange

  /** Startet wartende Dateien, solange weniger als zwei laufen. Ohne Stopp und ohne Sitzung passiert nichts. */
  function pump() {
    if (halted === null && space.session()) {
      var running = countState([ST.UPLOADING]);
      for (var i = 0; i < items.length && running < CONCURRENCY; i++) {
        if (items[i].state === ST.WAITING && !twinRunning(items[i])) {
          start(items[i]);
          running += 1;
        }
      }
    }
    updateTotals();
  }

  /** Zwei gleiche Dateien teilten sich denselben Upload. Die zweite wartet, bis die erste fertig ist. */
  function twinRunning(item) {
    return items.some(function (other) {
      return (
        other !== item &&
        item.fingerprint !== null &&
        other.fingerprint === item.fingerprint &&
        other.size === item.size &&
        (other.state === ST.UPLOADING || other.state === ST.RETRYING)
      );
    });
  }

  function start(item) {
    var session = space.session();
    if (!session) return;
    if (chunked(item)) {
      startChunked(item, session);
      return;
    }
    item.state = ST.UPLOADING;
    item.sent = 0;
    var run = { token: session.token };
    item.run = run;
    renderRow(item);
    // Vor jedem Upload eine frische Frage an den Gastgeber (ADR 0027).
    proveThen(item, run, true, function () {
      sendWhole(item, session);
    });
  }

  function proveThen(item, run, fresh, next) {
    // Schon die Frage an den Gastgeber kann hängen, auch dann erscheint der Hinweis.
    if (item.quietSince === null) item.quietSince = Date.now();
    core.proveHost(run.token, fresh).then(
      function () {
        if (item.run === run) next();
      },
      function (failure) {
        if (item.run !== run) return;
        if (failure && failure.unproven) fail(item, "host_unproven");
        else onNetworkFailure(item);
      }
    );
  }

  function sendWhole(item, session) {
    var xhr = new XMLHttpRequest();
    item.xhr = xhr;
    xhr.open("POST", "/api/v1/media", true);
    xhr.responseType = "text";
    xhr.setRequestHeader("Authorization", "Bearer " + session.token);
    xhr.setRequestHeader("Content-Type", "application/octet-stream");
    xhr.setRequestHeader("X-Emberlight-Filename", encodeURIComponent(item.name));
    if (item.keepLocation) xhr.setRequestHeader("X-Emberlight-Keep-Location", "1");
    var sending = watch(item, xhr, item.size, item.size <= CHUNK_BYTES);
    xhr.upload.onprogress = function (event) {
      if (item.xhr !== xhr || !event.lengthComputable) return;
      sending(event.loaded);
      item.sent = event.loaded;
      updateProgress(item);
      updateTotals();
    };
    xhr.onload = function () {
      if (item.xhr !== xhr) return;
      item.xhr = null;
      noteContact(item);
      onResponse(item, xhr);
    };
    xhr.onerror = function () {
      if (item.xhr !== xhr) return;
      item.xhr = null;
      onNetworkFailure(item);
    };
    xhr.ontimeout = xhr.onerror;
    try {
      xhr.send(item.file);
    } catch (ignored) {
      item.xhr = null;
      onNetworkFailure(item);
    }
  }

  // Stehende Uploads (ADR 0026)

  function noteContact(item) {
    lastContact = Date.now();
    item.quietSince = null;
  }

  /**
   * Überwacht eine sendende Anfrage. Liefert die Funktion für `upload.onprogress`. Steht das Senden [SEND_IDLE_MS], gilt
   * die Anfrage als Netzfehler. Ist alles gesendet, wartet `boundedReply` noch [REPLY_TIMEOUT_MS] auf die Antwort.
   */
  function watch(item, xhr, total, boundedReply) {
    var timer = null;
    var sent = 0;
    if (item.quietSince === null) item.quietSince = Date.now();
    function arm(ms) {
      timer = setTimeout(function () {
        if (item.xhr !== xhr) return;
        item.xhr = null;
        xhr.abort();
        onNetworkFailure(item);
      }, ms);
    }
    arm(SEND_IDLE_MS);
    xhr.onloadend = function () {
      clearTimeout(timer);
    };
    return function (loaded) {
      if (loaded <= sent) return;
      sent = loaded;
      lastContact = Date.now();
      item.quietSince = lastContact;
      clearTimeout(timer);
      if (loaded < total) arm(SEND_IDLE_MS);
      else if (boundedReply) arm(REPLY_TIMEOUT_MS);
      updateStall();
    };
  }

  /** Zeigt den Hinweis, solange eine Datei sendet oder neu versucht und seit [STALL_HINT_MS] nichts durchkommt. */
  function updateStall() {
    var busy = items.filter(function (item) {
      return item.state === ST.UPLOADING || item.state === ST.RETRYING;
    });
    var now = Date.now();
    var stalled =
      now - lastContact >= STALL_HINT_MS &&
      busy.some(function (item) {
        return !item.verifying && item.quietSince !== null && now - item.quietSince >= STALL_HINT_MS;
      });
    if (busy.length > 0 && stallTimer === null) stallTimer = setInterval(updateStall, 1000);
    if (busy.length === 0 && stallTimer !== null) {
      clearInterval(stallTimer);
      stallTimer = null;
    }
    if (stalled !== el.stalled.hidden) return;
    el.stalled.hidden = !stalled;
    space.renderLost();
    if (stalled) core.announce(el.stalled.textContent.replace(/\s+/g, " ").trim());
  }

  // Senden in Stücken (ADR 0026)

  /**
   * Eine Anfrage eines Laufs. `run` wechselt bei Abbruch, Pause und Neustart, verspätete Antworten werden dann ignoriert.
   */
  function request(item, run, options, onload) {
    proveThen(item, run, options.fresh === true, function () {
      transmit(item, run, options, onload);
    });
  }

  function transmit(item, run, options, onload) {
    var xhr = new XMLHttpRequest();
    item.xhr = xhr;
    xhr.open(options.method, options.url, true);
    xhr.responseType = "text";
    if (options.timeout) xhr.timeout = options.timeout;
    var sending = options.bytes ? watch(item, xhr, options.bytes, true) : null;
    if (options.quiet) item.quietSince = null;
    else if (item.quietSince === null) item.quietSince = Date.now();
    xhr.setRequestHeader("Authorization", "Bearer " + run.token);
    xhr.setRequestHeader("Content-Type", options.type);
    if (options.onprogress) {
      xhr.upload.onprogress = function (event) {
        if (item.run !== run || item.xhr !== xhr || !event.lengthComputable) return;
        sending(event.loaded);
        options.onprogress(event);
      };
    }
    xhr.onload = function () {
      if (item.run !== run) return;
      item.xhr = null;
      noteContact(item);
      onload(xhr, parseJson(xhr.responseText));
    };
    xhr.onerror = xhr.ontimeout = function () {
      if (item.run !== run) return;
      item.xhr = null;
      onNetworkFailure(item);
    };
    try {
      xhr.send(options.body);
    } catch (ignored) {
      item.xhr = null;
      onNetworkFailure(item);
    }
  }

  function startChunked(item, session) {
    var run = { token: session.token };
    item.run = run;
    item.state = ST.UPLOADING;
    item.sent = item.offset;
    renderRow(item);
    var body = JSON.stringify({ name: item.name, size: item.size, fingerprint: item.fingerprint });
    var options = { method: "POST", url: "/api/v1/uploads", type: "application/json", body: body, timeout: REQUEST_TIMEOUT_MS, fresh: true };
    request(item, run, options, function (xhr, data) {
      if (xhr.status === 200 && ID_PATTERN.test(data.uploadId) && data.offset >= 0 && data.offset <= item.size) {
        // Steht beim Gastgeber schon etwas, ist es ein Fortsetzen (auch nach dem Neuladen der Seite).
        if (data.offset > 0 && !item.resumed) {
          item.resumed = true;
          core.announce(t("uploadAnnounceResumed", { name: item.name, percent: Math.floor((data.offset * 100) / item.size) }));
        }
        item.uploadId = data.uploadId;
        item.offset = data.offset;
        item.sent = data.offset;
        nextStep(item, run);
      } else if (xhr.status === 404 || xhr.status === 405) {
        // Ein Gastgeber ohne diese Route: der Upload in einem Stück bleibt der Rückfall.
        item.oneShot = true;
        item.run = null;
        item.state = ST.WAITING;
        pump();
      } else {
        onResponse(item, xhr);
      }
    });
  }

  /** Prüfsumme bis `target` nachziehen. Liest stückweise, nie die ganze Datei in den Arbeitsspeicher. */
  function advanceCrc(item, run, target) {
    if (item.crcAt > target) {
      item.crc = 0;
      item.crcAt = 0;
    }
    if (item.crcAt >= target || item.run !== run) return Promise.resolve();
    var end = Math.min(target, item.crcAt + CHUNK_BYTES);
    return readBytes(item.file.slice(item.crcAt, end)).then(function (bytes) {
      if (item.run !== run) return undefined;
      if (bytes.length !== end - item.crcAt) throw new Error("Datei geändert");
      item.crc = crc32(item.crc, bytes);
      item.crcAt = end;
      return advanceCrc(item, run, target);
    });
  }

  function nextStep(item, run) {
    // Nach dem Neuladen liest die Seite erst den schon gesendeten Teil für die Prüfsumme.
    item.verifying = item.offset - item.crcAt > CHUNK_BYTES;
    if (item.verifying) renderRow(item);
    advanceCrc(item, run, item.offset).then(
      function () {
        if (item.run !== run) return;
        item.verifying = false;
        renderRow(item);
        if (item.offset >= item.size) completeUpload(item, run);
        else sendChunk(item, run);
      },
      function () {
        if (item.run === run) fail(item, "unreadable");
      }
    );
  }

  function sendChunk(item, run) {
    var from = item.offset;
    var options = {
      method: "PUT",
      url: "/api/v1/uploads/" + item.uploadId + "?offset=" + from,
      type: "application/octet-stream",
      body: item.file.slice(from, Math.min(item.size, from + CHUNK_BYTES)),
      bytes: Math.min(item.size, from + CHUNK_BYTES) - from,
      onprogress: function (event) {
        item.sent = from + event.loaded;
        updateProgress(item);
        renderStatus(item);
        updateTotals();
      }
    };
    request(item, run, options, function (xhr, data) {
      if (xhr.status === 200 && data.offset > from && data.offset <= item.size) {
        item.offset = data.offset;
        item.sent = data.offset;
        item.networkRetries = 0;
        item.busyWaits = 0;
        nextStep(item, run);
      } else {
        onChunkProblem(item, run, xhr, data);
      }
    });
  }

  function completeUpload(item, run) {
    var options = {
      method: "POST",
      url: "/api/v1/uploads/" + item.uploadId + "/complete",
      type: "application/json",
      body: JSON.stringify({ crc32: hex32(item.crc), keepLocation: item.keepLocation }),
      timeout: COMPLETE_TIMEOUT_MS,
      // Hier prüft der Gastgeber die ganze Datei. Stille ist dabei kein Zeichen für eine verlorene Verbindung.
      quiet: true
    };
    request(item, run, options, function (xhr, data) {
      if (xhr.status === 200 || xhr.status === 201) finish(item, data, xhr.status === 200 && data.duplicate === true);
      else onChunkProblem(item, run, xhr, data);
    });
  }

  function onChunkProblem(item, run, xhr, data) {
    var status = xhr.status;
    if (status === 409 && (data.error === "wrong_offset" || data.error === "incomplete_upload")) {
      // Der Gastgeber nennt den Stand. Bleibt er ohne Fortschritt falsch, begrenzt das die Zahl der Versuche.
      if (data.offset >= 0 && data.offset <= item.size && data.offset !== item.offset) {
        item.offset = data.offset;
        item.sent = data.offset;
        nextStep(item, run);
      } else {
        restart(item);
      }
    } else if (status === 409 && data.error === "upload_busy") {
      busyRetry(item, retryAfterSeconds(xhr) || RETRY_AFTER_DEFAULT_S);
    } else if (status === 404 || (status === 422 && data.error === "checksum_mismatch")) {
      restart(item);
    } else if (status === 400 && data.error === "incomplete_body") {
      onNetworkFailure(item);
    } else {
      onResponse(item, xhr);
    }
  }

  function forgetUpload(item) {
    item.uploadId = null;
    item.offset = 0;
    item.sent = 0;
    item.crc = 0;
    item.crcAt = 0;
    item.resumed = false;
  }

  function restart(item) {
    item.run = null;
    forgetUpload(item);
    item.restarts += 1;
    if (item.restarts > RESTARTS_MAX) {
      fail(item, "generic");
      return;
    }
    item.state = ST.WAITING;
    renderRow(item);
    pump();
  }

  /** Gibt den Teilstand beim Gastgeber frei. Gelingt das nicht, verfällt er dort von selbst. */
  function discardUpload(item) {
    var session = space.session();
    var id = item.uploadId;
    forgetUpload(item);
    if (!id || !session) return;
    core.api("DELETE", "/api/v1/uploads/" + id, session.token).catch(function () {});
  }

  function onResponse(item, xhr) {
    var status = xhr.status;
    var data = parseJson(xhr.responseText);
    if (status === 201 || status === 200) {
      finish(item, data, status === 200 && data.duplicate === true);
      return;
    }
    if (status === 410) {
      closedByServer(data.endedAt);
      return;
    }
    if (status === 422 && data.error === "location_not_removable") {
      askLocation(item);
      return;
    }
    if (status === 507) {
      halt(data.error === "device_storage_low" ? "device_storage_low" : "storage_full");
      fail(item, data.error === "device_storage_low" ? "device_storage_low" : "storage_full");
      return;
    }
    var after = retryAfterSeconds(xhr);
    if (status === 429 || (status === 503 && after !== null)) {
      busyRetry(item, after === null ? RETRY_AFTER_DEFAULT_S : after);
      return;
    }
    if (status === 408 || status >= 500) {
      onNetworkFailure(item);
      return;
    }
    if (status === 401 || status === 403) {
      fail(item, "forbidden");
      return;
    }
    if (status === 413) {
      fail(item, "payload_too_large", data.limit);
      return;
    }
    fail(item, typeof data.error === "string" ? data.error : "generic");
  }

  function finish(item, data, duplicate) {
    item.sent = item.size;
    item.mediaId = typeof data.id === "string" && ID_PATTERN.test(data.id) ? data.id : null;
    item.locationKept = data.locationKept === true;
    item.state = duplicate ? ST.DUPLICATE : ST.DONE;
    renderRow(item);
    core.announce(
      duplicate ? t("uploadAnnounceDuplicate", { name: item.name }) : t("uploadAnnounceDone", { name: item.name })
    );
    space.refresh();
    space.reloadList();
    pump();
  }

  function busyRetry(item, seconds) {
    item.busyWaits += 1;
    if (item.busyWaits > BUSY_WAITS_MAX) {
      fail(item, "busy");
      return;
    }
    scheduleRetry(item, seconds * 1000);
  }

  function onNetworkFailure(item) {
    core.distrust();
    if (item.networkRetries >= NETWORK_BACKOFF_MS.length) {
      fail(item, "network");
      // Die Abfrage merkt so den Verlust. Kommt die Verbindung zurück, ruft sie connectionBack() auf.
      space.pollNow();
      return;
    }
    var delay = NETWORK_BACKOFF_MS[item.networkRetries];
    item.networkRetries += 1;
    scheduleRetry(item, delay);
  }

  function scheduleRetry(item, delayMs) {
    clearTimer(item);
    item.run = null;
    item.state = ST.RETRYING;
    item.sent = item.offset;
    item.timer = setTimeout(function () {
      item.timer = null;
      if (item.state === ST.RETRYING) item.state = ST.WAITING;
      pump();
    }, delayMs);
    renderRow(item);
    updateTotals();
  }

  function fail(item, code, limit) {
    clearTimer(item);
    item.xhr = null;
    item.run = null;
    item.state = ST.FAILED;
    item.reason = code;
    item.limit = limit || 0;
    renderRow(item);
    core.announce(t("uploadAnnounceFailed", { name: item.name }));
    pump();
  }

  /** Stoppt die Warteschlange (507). Laufende Uploads enden von selbst, neue starten nicht. */
  function halt(code) {
    halted = code;
    setNotice(t(code === "device_storage_low" ? "uploadHaltDevice" : "uploadHaltStorage"));
    core.announce(t(code === "device_storage_low" ? "uploadHaltDevice" : "uploadHaltStorage"));
    items.forEach(renderRow);
  }

  function closedByServer(endedAt) {
    halted = "closed";
    cancelAll();
    space.endedByServer(typeof endedAt === "string" ? endedAt : null);
  }

  // Standort-Rückfrage (ADR 0015): pro Datei, nie für alle zusammen

  function askLocation(item) {
    clearTimer(item);
    item.xhr = null;
    item.run = null;
    item.state = ST.LOCATION;
    renderRow(item);
    questions.push(item);
    showNextQuestion();
    updateTotals();
  }

  function showNextQuestion() {
    if (dialogItem !== null || questions.length === 0) return;
    dialogItem = questions.shift();
    el.locationName.textContent = dialogItem.name;
    el.locationScrim.hidden = false;
    releaseTrap = core.trapFocus(el.locationDialog, function () {
      answerLocation(false);
    });
    el.locationSkip.focus();
    core.announce(t("uploadAnnounceLocation", { name: dialogItem.name }));
  }

  function closeDialog() {
    if (releaseTrap) {
      releaseTrap();
      releaseTrap = null;
    }
    el.locationScrim.hidden = true;
    dialogItem = null;
  }

  function answerLocation(keep) {
    var item = dialogItem;
    if (item === null) return;
    closeDialog();
    if (keep) {
      item.keepLocation = true;
      item.state = ST.WAITING;
    } else {
      item.state = ST.ABORTED;
      discardUpload(item);
    }
    renderRow(item);
    showNextQuestion();
    pump();
    el.queue.focus();
  }

  // Abbrechen, Ausblenden, Fortsetzen

  function stopItem(item) {
    clearTimer(item);
    var xhr = item.xhr;
    item.xhr = null;
    item.run = null;
    item.verifying = false;
    item.quietSince = null;
    if (xhr) {
      try {
        xhr.abort();
      } catch (ignored) {
        // Der Upload ist schon beendet.
      }
    }
  }

  function abortItem(item) {
    if (PENDING.indexOf(item.state) === -1) return;
    if (item.state === ST.LOCATION) {
      questions = questions.filter(function (queued) {
        return queued !== item;
      });
      if (dialogItem === item) closeDialog();
    }
    stopItem(item);
    item.state = ST.ABORTED;
    discardUpload(item);
    renderRow(item);
    showNextQuestion();
    pump();
    el.queue.focus();
  }

  /** Alles abbrechen, was noch läuft oder wartet. Ein Gast, der den Space verlässt, sendet nichts mehr. */
  function cancelAll() {
    items.forEach(function (item) {
      if (PENDING.indexOf(item.state) !== -1 || item.state === ST.CHECKING) {
        stopItem(item);
        item.state = ST.ABORTED;
        renderRow(item);
      }
    });
    questions = [];
    closeDialog();
    halted = null;
    updateTotals();
  }

  function dismissItem(item) {
    if (FINAL.indexOf(item.state) === -1) return;
    discardUpload(item);
    items = items.filter(function (existing) {
      return existing !== item;
    });
    var row = rows[item.uid];
    if (row) {
      if (row.li.parentNode) row.li.parentNode.removeChild(row.li);
      delete rows[item.uid];
    }
    updateTotals();
    el.pick.focus();
  }

  function resume() {
    if (halted === null || halted === "closed") return;
    halted = null;
    setNotice("");
    items.forEach(renderRow);
    pump();
  }

  // Pause und Fortsetzen

  function pauseItems(list) {
    var paused = list.filter(function (item) {
      return ACTIVE.indexOf(item.state) !== -1;
    });
    paused.forEach(function (item) {
      stopItem(item);
      item.state = ST.PAUSED;
      item.sent = item.offset;
      renderRow(item);
    });
    if (paused.length === 1) core.announce(t("uploadAnnouncePaused", { name: paused[0].name }));
    else if (paused.length > 1) core.announce(t("uploadAnnouncePausedAll"));
    pump();
  }

  function resumeItems(list) {
    list.forEach(function (item) {
      if (item.state !== ST.PAUSED) return;
      item.networkRetries = 0;
      item.busyWaits = 0;
      item.state = ST.WAITING;
      renderRow(item);
    });
    pump();
  }

  // Wiederholen

  function canRetry(item) {
    if (item.state === ST.FAILED) return NOT_RETRYABLE.indexOf(item.reason) === -1;
    return item.state === ST.REJECTED && item.reason === "unavailable";
  }

  /** Setzt eine fehlgeschlagene Datei zurück in die Warteschlange. Die Auswahl bleibt erhalten, nichts wird neu gewählt. */
  function requeue(item) {
    var unchecked = item.state === ST.REJECTED;
    item.quietSince = null;
    item.networkRetries = 0;
    item.busyWaits = 0;
    item.sent = item.offset;
    item.restarts = 0;
    item.reason = null;
    item.state = unchecked ? ST.CHECKING : ST.WAITING;
    renderRow(item);
    if (!unchecked) return;
    rulesReady
      .then(function () {
        return checkItem(item);
      })
      .then(pump);
  }

  /** „Erneut“ für eine Datei oder für alle. Ein Stopp wegen Speicher endet damit, der Server prüft ihn neu. */
  function retry(list) {
    var candidates = list.filter(canRetry);
    if (candidates.length === 0 || halted === "closed" || !space.session()) return;
    halted = null;
    setNotice("");
    candidates.forEach(requeue);
    items.forEach(renderRow);
    pump();
    el.queue.focus();
  }

  /**
   * Netz oder Seite sind zurück: Wartende Wiederholungen starten sofort, und was am Netz gescheitert ist, läuft von selbst
   * weiter. Andere Fehler bleiben stehen, dafür gibt es den Knopf.
   */
  function connectionBack() {
    if (halted === "closed" || !space.session()) return;
    var resumed = false;
    items.forEach(function (item) {
      if (item.state === ST.RETRYING) {
        clearTimer(item);
        item.state = ST.WAITING;
        renderRow(item);
      } else if (item.state === ST.FAILED && (item.reason === "network" || item.reason === "host_unproven")) {
        requeue(item);
        resumed = true;
      }
    });
    if (resumed) {
      setNotice(t("uploadBack"));
      core.announce(t("uploadBack"));
    }
    pump();
  }

  // Warnung beim Verlassen: Die Auswahl lebt nur in dieser Seite.

  function warnBeforeLeaving(event) {
    event.preventDefault();
    event.returnValue = "";
  }

  function updateUnloadGuard() {
    var needed = items.some(function (item) {
      if (item.state === ST.CHECKING || PENDING.indexOf(item.state) !== -1) return true;
      return item.state === ST.FAILED && item.reason === "network";
    });
    if (needed === guarding) return;
    guarding = needed;
    if (needed) window.addEventListener("beforeunload", warnBeforeLeaving);
    else window.removeEventListener("beforeunload", warnBeforeLeaving);
  }

  // Anzeige

  function setNotice(message) {
    el.notice.textContent = message || "";
  }

  function statusText(item) {
    switch (item.state) {
      case ST.CHECKING:
        return t("uploadChecking");
      case ST.WAITING:
        return halted !== null && halted !== "closed" ? t("uploadHalted") : t("uploadWaiting");
      case ST.UPLOADING:
        if (item.verifying) return t("uploadChecking");
        return t(item.resumed ? "uploadRunningResumed" : "uploadRunning", { percent: percentOf(item) });
      case ST.PAUSED:
        return chunked(item) ? t("uploadPausedAt", { percent: percentOf(item) }) : t("uploadPaused");
      case ST.RETRYING:
        return t("uploadRetrying");
      case ST.LOCATION:
        return t("uploadLocation");
      case ST.DONE:
        return item.locationKept ? t("uploadDoneLocation") : t("uploadDone");
      case ST.DUPLICATE:
        return t("uploadDuplicate");
      case ST.REJECTED:
        return t(REJECT_KEYS[item.reason] || "uploadRejectUnavailable", { limit: core.formatBytes(item.limit) });
      case ST.ABORTED:
        return t("uploadAborted");
      case ST.FAILED:
        return t(ERROR_KEYS[item.reason] || "uploadErrorGeneric", { limit: core.formatBytes(item.limit) });
      default:
        return "";
    }
  }

  function actionsFor(item) {
    if (item.state === ST.DUPLICATE) return ["open", "dismiss"];
    if (canRetry(item)) return ["retry", "dismiss"];
    if (FINAL.indexOf(item.state) !== -1) return ["dismiss"];
    if (item.state === ST.CHECKING || item.state === ST.DONE) return [];
    if (item.state === ST.PAUSED) return ["continue", "cancel"];
    if (chunked(item) && ACTIVE.indexOf(item.state) !== -1) return ["pause", "cancel"];
    return ["cancel"];
  }

  function buildButton(label, onClick) {
    var button = document.createElement("button");
    button.type = "button";
    button.className = "secondary";
    button.textContent = label;
    button.addEventListener("click", onClick);
    return button;
  }

  function renderRow(item) {
    var row = rows[item.uid];
    if (!row) {
      var li = document.createElement("li");
      li.className = "q-item";
      var name = document.createElement("p");
      name.className = "q-name";
      var status = document.createElement("p");
      status.className = "q-status";
      var bar = document.createElement("div");
      bar.className = "bar";
      bar.setAttribute("role", "progressbar");
      bar.setAttribute("aria-valuemin", "0");
      bar.setAttribute("aria-valuemax", "100");
      bar.setAttribute("aria-valuenow", "0");
      bar.setAttribute("aria-label", item.name);
      var fill = document.createElement("i");
      bar.appendChild(fill);
      var actions = document.createElement("div");
      actions.className = "q-actions";
      li.appendChild(name);
      li.appendChild(status);
      li.appendChild(bar);
      li.appendChild(actions);
      el.queue.appendChild(li);
      row = { li: li, name: name, status: status, bar: bar, fill: fill, actions: actions, actionsKey: null };
      rows[item.uid] = row;
    }
    row.name.textContent = item.name + " (" + core.formatBytes(item.size) + ")";
    row.status.textContent = statusText(item);
    row.li.setAttribute("data-state", item.state);
    row.bar.hidden = item.state !== ST.UPLOADING && !(item.state === ST.PAUSED && chunked(item));
    updateProgress(item);
    var key = actionsFor(item).join(",");
    if (key !== row.actionsKey) {
      var hadFocus = row.actions.contains(document.activeElement);
      row.actionsKey = key;
      row.actions.textContent = "";
      actionsFor(item).forEach(function (action) {
        if (action === "retry") {
          var again = buildButton(t("uploadRetry"), function () { retry([item]); });
          again.setAttribute("aria-label", t("uploadRetryNamed", { name: item.name }));
          row.actions.appendChild(again);
        }
        if (action === "pause") row.actions.appendChild(buildButton(t("uploadPause"), function () { pauseItems([item]); }));
        if (action === "continue") row.actions.appendChild(buildButton(t("uploadResume"), function () { resumeItems([item]); }));
        if (action === "cancel") row.actions.appendChild(buildButton(t("uploadCancel"), function () { abortItem(item); }));
        if (action === "dismiss") row.actions.appendChild(buildButton(t("uploadDismiss"), function () { dismissItem(item); }));
        if (action === "open") {
          row.actions.appendChild(buildButton(t("uploadOpenItem"), function () { space.focusItem(item.mediaId); }));
        }
      });
      // Die Tastatur bleibt in der Zeile, wenn der gedrückte Knopf ersetzt wird.
      if (hadFocus && row.actions.firstChild) row.actions.firstChild.focus();
    }
  }

  /** Nur der Text der Zeile, für Fortschritt ohne neue Knöpfe. */
  function renderStatus(item) {
    var row = rows[item.uid];
    if (row) row.status.textContent = statusText(item);
  }

  function updateProgress(item) {
    var row = rows[item.uid];
    if (!row) return;
    var percent = percentOf(item);
    row.fill.style.width = percent + "%";
    row.bar.setAttribute("aria-valuenow", String(percent));
  }

  function updateTotals() {
    var counted = items.filter(function (item) {
      return COUNTED.indexOf(item.state) !== -1;
    });
    var totalBytes = 0;
    var doneBytes = 0;
    var doneCount = 0;
    counted.forEach(function (item) {
      totalBytes += item.size;
      if (item.state === ST.DONE || item.state === ST.DUPLICATE) {
        doneCount += 1;
        doneBytes += item.size;
      } else if (item.state === ST.UPLOADING || item.state === ST.PAUSED) {
        doneBytes += item.sent;
      }
    });
    var overall = totalBytes > 0 ? Math.min(100, Math.floor((doneBytes * 100) / totalBytes)) : 0;
    el.total.textContent = counted.length > 0 ? core.plural("uploadTotal", counted.length, { done: doneCount }) : "";
    el.totalFill.style.width = overall + "%";
    el.totalBar.setAttribute("aria-valuenow", String(overall));
    el.totalBar.hidden = counted.length === 0;
    var active = countState(ACTIVE.concat([ST.LOCATION])) > 0;
    el.keepOpen.hidden = !active;
    var running = countState(ACTIVE);
    var paused = countState([ST.PAUSED]);
    el.pauseAll.hidden = halted !== null || running + paused === 0;
    el.pauseAll.textContent = t(running > 0 ? "uploadPauseAll" : "uploadResumeAll");
    el.resume.hidden = halted === null || halted === "closed";
    el.queue.hidden = items.length === 0;
    el.retryAll.hidden = halted === "closed" || !space.session() || items.filter(canRetry).length < 2;
    updateUnloadGuard();
    updateStall();
  }

  function updateAvailability() {
    var usable = rules !== null;
    el.pick.disabled = !usable;
    el.input.disabled = !usable;
    el.zone.classList.toggle("is-disabled", !usable);
    if (!usable) setNotice(t("uploadUnavailable"));
  }

  function bind() {
    el.pick.addEventListener("click", function () {
      el.input.click();
    });
    el.input.addEventListener("change", function () {
      addFiles(el.input.files);
      el.input.value = "";
    });
    el.zone.addEventListener("dragover", function (event) {
      if (!hasFiles(event)) return;
      event.preventDefault();
      el.zone.classList.add("is-over");
    });
    el.zone.addEventListener("dragleave", function () {
      el.zone.classList.remove("is-over");
    });
    el.zone.addEventListener("drop", function (event) {
      if (!hasFiles(event)) return;
      event.preventDefault();
      el.zone.classList.remove("is-over");
      addFiles(event.dataTransfer.files);
    });
    // Eine Datei, die daneben fällt, soll den Browser nicht zum Öffnen der Datei bringen.
    window.addEventListener("dragover", function (event) {
      if (hasFiles(event)) event.preventDefault();
    });
    window.addEventListener("drop", function (event) {
      if (hasFiles(event)) event.preventDefault();
    });
    el.resume.addEventListener("click", resume);
    el.pauseAll.addEventListener("click", function () {
      if (countState(ACTIVE) > 0) pauseItems(items);
      else resumeItems(items);
    });
    el.retryAll.addEventListener("click", function () {
      retry(items);
    });
    window.addEventListener("online", connectionBack);
    window.addEventListener("pageshow", function (event) {
      if (event.persisted) connectionBack();
    });
    document.addEventListener("visibilitychange", function () {
      if (!document.hidden) connectionBack();
    });
    el.locationKeep.addEventListener("click", function () {
      answerLocation(true);
    });
    el.locationSkip.addEventListener("click", function () {
      answerLocation(false);
    });
  }

  if (el.section) {
    bind();
    updateTotals();
    // Bis die Regeln da sind, bleibt die Auswahl gesperrt (der Knopf ist im HTML zunächst deaktiviert).
    rulesReady.then(function () {
      updateAvailability();
      updateTotals();
    });
  }

  core.upload = {
    ready: function () {
      return rulesReady;
    },
    identify: identify,
    cancelAll: cancelAll,
    connectionBack: connectionBack,
    stalled: function () {
      return !el.stalled.hidden;
    }
  };
})();
