/*
 * Isolated semantic observer/executor for the Android host's batch-download learning flow.
 * The page cannot access this native-messaging port. The protocol accepts only fixed commands;
 * it never evaluates caller-supplied code, selectors, URLs, or form values.
 */
(() => {
  "use strict";
  let port;
  try { port = browser.runtime.connectNative("infiniteAutomation"); } catch (_) { return; }

  let active = false;
  let captureId = null;
  let sequence = 0;

  function roleOf(node) {
    const explicit = node.getAttribute("role");
    if (explicit) return explicit.slice(0, 32);
    const tag = node.tagName.toLowerCase();
    if (tag === "a") return "link";
    if (tag === "button") return "button";
    if (tag === "img") return "img";
    return tag;
  }

  function descriptor(node) {
    const image = node.tagName === "IMG" ? node : node.querySelector("img");
    const label = node.getAttribute("aria-label") || node.getAttribute("title") ||
      (node.tagName === "IMG" ? node.getAttribute("alt") : null);
    const testId = node.getAttribute("data-testid");
    return {
      tag: node.tagName.toLowerCase(),
      role: roleOf(node),
      accessibleName: label ? label.trim().slice(0, 100) : null,
      testId: testId ? testId.trim().slice(0, 80) : null,
      imageAlt: image && image.getAttribute("alt") ? image.getAttribute("alt").trim().slice(0, 100) : null,
      containsImage: !!image
    };
  }

  function pageState() {
    return {
      ready: document.readyState === "complete" || document.readyState === "interactive",
      dialogPresent: !!document.querySelector('[role="dialog"],dialog[open]'),
      historyAvailable: history.length > 1
    };
  }

  function report(kind, payload) {
    if (!active || !captureId) return;
    port.postMessage({ type: "observation", captureId, sequence: ++sequence, kind, ...payload });
  }

  function onClick(event) {
    if (!active || !event.isTrusted || !(event instanceof MouseEvent)) return;
    const raw = event.target instanceof Element ? event.target : null;
    if (!raw || raw.closest("input,textarea,select,[contenteditable='true'],[contenteditable='']")) return;
    const node = raw.closest("button,a,[role='button'],[role='link'],img");
    if (!node) return;
    const target = descriptor(node);
    if (!target.accessibleName && !target.testId && !target.imageAlt && !target.containsImage) return;
    const isBack = /\\b(back|close|return)\\b/i.test((target.accessibleName || "") + " " + (target.testId || ""));
    report(isBack ? "back" : "activate", { target });
  }

  function onPageState() { report("page-state", { pageState: pageState() }); }
  document.addEventListener("click", onClick, true);
  window.addEventListener("pageshow", onPageState, true);
  window.addEventListener("popstate", onPageState, true);
  window.addEventListener("hashchange", onPageState, true);

  function matches(node, wanted) {
    const actual = descriptor(node);
    return actual.tag === wanted.tag &&
      actual.role === wanted.role &&
      actual.accessibleName === wanted.accessibleName &&
      actual.testId === wanted.testId &&
      actual.imageAlt === wanted.imageAlt &&
      actual.containsImage === wanted.containsImage;
  }

  function resolveTarget(wanted) {
    if (!wanted || typeof wanted !== "object") return null;
    const candidates = document.querySelectorAll("button,a,[role='button'],[role='link'],img");
    const found = [];
    for (const node of candidates) if (matches(node, wanted)) found.push(node);
    return found.length === 1 ? found[0] : null;
  }

  port.onMessage.addListener(message => {
    if (!message || typeof message !== "object") return;
    if (message.command === "capture-start" && typeof message.captureId === "string") {
      active = true;
      captureId = message.captureId.slice(0, 80);
      sequence = 0;
      report("page-state", { pageState: pageState() });
      port.postMessage({ type: "command-result", captureId, command: "capture-start", ok: true });
      return;
    }
    if (message.command === "capture-stop") {
      const stoppedId = captureId;
      active = false;
      captureId = null;
      port.postMessage({ type: "command-result", captureId: stoppedId, command: "capture-stop", ok: true });
      return;
    }
    if (message.command === "activate" && active && message.captureId === captureId) {
      const node = resolveTarget(message.target);
      if (!node) {
        port.postMessage({ type: "command-result", captureId, command: "activate", ok: false, reason: "Target was missing or ambiguous." });
        return;
      }
      // Synthetic activation may be rejected by a site requiring a trusted user gesture.
      // The host must wait for an actual native download completion before advancing.
      node.click();
      port.postMessage({ type: "command-result", captureId, command: "activate", ok: true });
    }
  });
})();
