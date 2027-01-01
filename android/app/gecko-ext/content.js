/*
 * Appended after extension/composer.mjs (export keywords stripped) at build time, so `adapters` and
 * `fillAndMaybeSubmit` are in scope. Runs in the extension's isolated world on the provider hosts listed in
 * manifest.json: the page cannot see this port. The app (GeckoProviderHost) pushes one request at a time and gets
 * one answer per request id. Nothing here navigates, clicks or fills by itself.
 */
(function () {
  "use strict";
  var port;
  try { port = browser.runtime.connectNative("infiniteHost"); } catch (e) { return; }
  function post(id, result) { port.postMessage(Object.assign({ id: id }, result)); }
  function health() {
    var b = document.body;
    return { t: b ? (b.innerText || "").trim().length : 0, e: b ? b.querySelectorAll("*").length : 0 };
  }
  port.onMessage.addListener(function (msg) {
    if (!msg || typeof msg.id !== "string") return;
    if (msg.kind === "health") { post(msg.id, { state: "health", health: health() }); return; }
    var adapter = adapters[msg.provider];
    if (msg.kind === "image") {
      inspectImage(adapter, msg.target).then(r => post(msg.id, r), () => post(msg.id, {state: "image-miss"})); return;
    }
    if (msg.kind === "hover") {
      underOrb(adapter, msg.target).then(r => post(msg.id, r), () => post(msg.id, {state: "hover", kind: "none"})); return;
    }
    if (!adapter) { post(msg.id, { state: "stop", reason: "Unknown provider." }); return; }
    if (!msg.target || typeof msg.target !== "object") {
      post(msg.id, { state: "stop", reason: "Place the orb inside the empty prompt box and confirm." }); return;
    }
    fillAndMaybeSubmit(adapter, String(msg.prompt || ""), !!msg.submit, !!msg.probe, msg.target).then(
      function (r) { post(msg.id, r); },
      function (e) { post(msg.id, { state: "stop", reason: String((e && e.message) || e) }); }
    );
  });
})();
