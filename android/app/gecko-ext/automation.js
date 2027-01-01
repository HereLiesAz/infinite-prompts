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
  let targetingId = null;
  let replayId = null;

  function roleOf(node) {
    const explicit = node.getAttribute("role");
    if (explicit) return explicit.trim().toLowerCase().slice(0, 32);
    const tag = node.tagName.toLowerCase();
    if (tag === "a") return "link";
    if (tag === "button") return "button";
    if (tag === "img") return "img";
    return tag;
  }

  function semanticPart(node) {
    const label = node.getAttribute("aria-label") || node.getAttribute("title") ||
      (node.tagName === "IMG" ? node.getAttribute("alt") : null);
    const testId = node.getAttribute("data-testid");
    return {
      tag: node.tagName.toLowerCase(),
      role: roleOf(node),
      accessibleName: label ? label.trim().slice(0, 100) : null,
      testId: testId ? testId.trim().slice(0, 80) : null
    };
  }

  function descriptor(node) {
    const image = node.tagName === "IMG" ? node : node.querySelector("img");
    const ancestors = [];
    const semanticTags = new Set(["a", "button", "img", "div", "span", "main", "section", "li", "ul", "article", "figure", "nav"]);
    for (let parent = node.parentElement; parent && ancestors.length < 4; parent = parent.parentElement) {
      if (semanticTags.has(parent.tagName.toLowerCase())) ancestors.push(semanticPart(parent));
    }
    return {
      ...semanticPart(node),
      imageAlt: image && image.getAttribute("alt") ? image.getAttribute("alt").trim().slice(0, 100) : null,
      containsImage: !!image,
      ancestors
    };
  }

  function isImageChoice(target) {
    return !!target && (target.tag === "img" || target.role === "img" ||
      (target.tag === "a" && target.containsImage));
  }

  function isInteractiveControl(target) {
    return !!target && (target.tag === "button" || target.tag === "a" ||
      target.role === "button" || target.role === "link");
  }

  function isNavigationControl(target) {
    return !!target && /\b(gallery|images|collection|library|portfolio|photos|media|browse|view)\b/i.test(
      (target.accessibleName || "") + " " + (target.testId || "")
    ) && isInteractiveControl(target);
  }

  function isMenuControl(target) {
    return !!target && /\b(more|menu|options|actions)\b/i.test(
      (target.accessibleName || "") + " " + (target.testId || "")
    ) && isInteractiveControl(target);
  }

  function isReturnControl(target) {
    return !!target && /\b(back|close|return)\b/i.test((target.accessibleName || "") + " " + (target.testId || "")) &&
      (target.tag === "button" || target.tag === "a" || target.role === "button" || target.role === "link");
  }

  function pageState() {
    return {
      ready: document.readyState === "complete" || document.readyState === "interactive",
      dialogPresent: !!document.querySelector('[role="dialog"],dialog[open]'),
      historyAvailable: history.length > 1,
      singleImageView: (() => {
        const images = document.querySelectorAll("img");
        if (images.length !== 1) return false;
        const rect = images[0].getBoundingClientRect();
        return rect.width >= innerWidth * 0.5 && rect.height >= innerHeight * 0.4;
      })(),
      menuPresent: !!document.querySelector('[role="menu"],[aria-expanded="true"]')
    };
  }

  let lastPageStateKey = null;

  function report(kind, payload) {
    if (!active || !captureId) return;
    port.postMessage({ type: "observation", captureId, sequence: ++sequence, kind, ...payload });
  }

  function reportPageState() {
    const state = pageState();
    const key = [state.ready, state.dialogPresent, state.historyAvailable, state.singleImageView, state.menuPresent].join(":");
    if (key === lastPageStateKey) return;
    lastPageStateKey = key;
    report("page-state", { pageState: state });
  }

  function scheduleSettledPageState() {
    let previousKey = null;
    let stableSamples = 0;
    let attempts = 0;
    const poll = () => {
      if (!active || !captureId) return;
      const state = pageState();
      const key = [state.ready, state.dialogPresent, state.historyAvailable, state.singleImageView, state.menuPresent].join(":");
      if (key === previousKey) stableSamples++;
      else { previousKey = key; stableSamples = 0; }
      attempts++;
      if (stableSamples >= 2 || attempts >= 20) reportPageState();
      else setTimeout(poll, 200);
    };
    setTimeout(poll, 350);
  }

  function reportUserInterference(event) {
    if (!replayId || !event.isTrusted) return false;
    event.preventDefault();
    event.stopImmediatePropagation();
    port.postMessage({ type: "user-interference", replayId });
    return true;
  }

  function onPointerDown(event) { reportUserInterference(event); }
  function onKeyDown(event) { reportUserInterference(event); }

  function onClick(event) {
    if (!event.isTrusted || !(event instanceof MouseEvent)) return;
    if (reportUserInterference(event)) return;
    if (!active) return;
    const raw = event.target instanceof Element ? event.target : null;
    if (!raw || raw.closest("input,textarea,select,[contenteditable='true'],[contenteditable='']")) return;
    const node = raw.closest("button,a,[role='button'],[role='link']") || raw.closest("img,[role='img']");
    if (!node) return;
    const target = descriptor(node);
    // Labels are optional: a user click can still identify a unique unlabeled button through its semantic ancestry.
    const isBack = /\b(back|close|return)\b/i.test((target.accessibleName || "") + " " + (target.testId || ""));
    report(isBack ? "back" : "activate", { target });
    // Wait for the coarse page state to settle; emit at most one changed state for this click.
    scheduleSettledPageState();
  }

  function onPageState() { reportPageState(); }
  document.addEventListener("click", onClick, true);
  document.addEventListener("pointerdown", onPointerDown, true);
  document.addEventListener("keydown", onKeyDown, true);
  window.addEventListener("pageshow", onPageState, true);
  window.addEventListener("popstate", onPageState, true);
  window.addEventListener("hashchange", onPageState, true);

  function validSemanticPart(part) {
    if (!part || typeof part !== "object" ||
        Object.keys(part).some(key => !["tag", "role", "accessibleName", "testId"].includes(key))) return false;
    const tags = ["a", "button", "img", "div", "span", "main", "section", "li", "ul", "article", "figure", "nav"];
    const roles = tags.concat(["group", "list", "listitem", "region", "dialog", "navigation", "presentation", "generic",
      "menuitem", "gridcell", "option", "tab", "checkbox", "radio", "switch", "heading", "none"]);
    return tags.includes(part.tag) && roles.includes(part.role) &&
      (part.accessibleName === null || (typeof part.accessibleName === "string" && part.accessibleName.length <= 100)) &&
      (part.testId === null || (typeof part.testId === "string" && part.testId.length <= 80));
  }

  function validSemanticTarget(target) {
    return !!target && typeof target === "object" &&
      Object.keys(target).every(key => ["tag", "role", "accessibleName", "testId", "imageAlt", "containsImage", "ancestors"].includes(key)) &&
      validSemanticPart({ tag: target.tag, role: target.role, accessibleName: target.accessibleName, testId: target.testId }) &&
      (target.imageAlt === null || (typeof target.imageAlt === "string" && target.imageAlt.length <= 100)) &&
      typeof target.containsImage === "boolean" && Array.isArray(target.ancestors) &&
      target.ancestors.length <= 4 && target.ancestors.every(validSemanticPart);
  }

  function matches(node, wanted) {
    const actual = descriptor(node);
    if (actual.tag !== wanted.tag ||
        actual.role !== wanted.role ||
        actual.accessibleName !== wanted.accessibleName ||
        actual.testId !== wanted.testId ||
        actual.imageAlt !== wanted.imageAlt ||
        actual.containsImage !== wanted.containsImage ||
        !Array.isArray(wanted.ancestors) ||
        actual.ancestors.length !== wanted.ancestors.length) return false;
    return actual.ancestors.every((part, index) => {
      const expected = wanted.ancestors[index];
      return part.tag === expected.tag && part.role === expected.role &&
        part.accessibleName === expected.accessibleName && part.testId === expected.testId;
    });
  }

  function resolveTarget(wanted) {
    if (!validSemanticTarget(wanted)) return null;
    const candidates = document.querySelectorAll("button,a,[role='button'],[role='link'],img,[role='img']");
    const found = [];
    for (const node of candidates) if (matches(node, wanted)) found.push(node);
    return found.length === 1 ? found[0] : null;
  }

  port.onMessage.addListener(message => {
    if (!message || typeof message !== "object" || typeof message.command !== "string") return;
    if (message.command === "capture-start" && typeof message.captureId === "string" && message.captureId.length <= 80) {
      active = true;
      captureId = message.captureId;
      sequence = 0;
      lastPageStateKey = null;
      reportPageState();
      port.postMessage({ type: "command-result", captureId, command: "capture-start", ok: true });
      return;
    }
    if (message.command === "capture-stop" && message.captureId === captureId) {
      const stoppedId = captureId;
      active = false;
      captureId = null;
      port.postMessage({ type: "command-result", captureId: stoppedId, command: "capture-stop", ok: true });
      return;
    }
    if (message.command === "targeting-start" && typeof message.targetingId === "string" && message.targetingId.length <= 80) {
      targetingId = message.targetingId;
      port.postMessage({ type: "command-result", targetingId, command: "targeting-start", ok: true });
      return;
    }
    if (message.command === "targeting-stop" && message.targetingId === targetingId) {
      const stoppedId = targetingId;
      targetingId = null;
      port.postMessage({ type: "command-result", targetingId: stoppedId, command: "targeting-stop", ok: true });
      return;
    }
    if (message.command === "inspect-at-point" && targetingId && message.targetingId === targetingId) {
      const requestId = typeof message.requestId === "string" ? message.requestId.slice(0, 80) : "";
      const x = Number(message.x);
      const y = Number(message.y);
      if (!requestId || !Number.isFinite(x) || !Number.isFinite(y) || x < 0 || x >= 1 || y < 0 || y >= 1) {
        port.postMessage({ type: "target-result", targetingId, requestId, ok: false });
        return;
      }
      const raw = document.elementFromPoint(Math.floor(x * innerWidth), Math.floor(y * innerHeight));
      const node = raw instanceof Element
        ? (raw.closest("button,a,[role='button'],[role='link']") || raw.closest("img,[role='img']"))
        : null;
      const target = node ? descriptor(node) : null;
      const isTargetable = isImageChoice(target) ||
        (target && (target.tag === "button" || target.tag === "a" || target.role === "button" || target.role === "link"));
      if (!isTargetable) {
        port.postMessage({ type: "target-result", targetingId, requestId, ok: false });
        return;
      }
      const candidates = document.querySelectorAll("button,a,[role='button'],[role='link'],img,[role='img']");
      let matchesCount = 0;
      for (const candidate of candidates) if (matches(candidate, target)) matchesCount++;
      if (matchesCount !== 1) {
        port.postMessage({ type: "target-result", targetingId, requestId, ok: false, ambiguous: true });
        return;
      }
      port.postMessage({ type: "target-result", targetingId, requestId, ok: true, target, targetType: isImageChoice(target) ? "image" : "control" });
      return;
    }
    if (message.command === "replay-start" && typeof message.replayId === "string" && message.replayId.length <= 80) {
      replayId = message.replayId;
      port.postMessage({ type: "command-result", replayId, command: "replay-start", ok: true });
      return;
    }
    if (message.command === "wait-for-page-state" && replayId && message.replayId === replayId) {
      const requestId = typeof message.requestId === "string" ? message.requestId.slice(0, 80) : "";
      const expected = message.expectedState;
      if (!requestId || !expected || typeof expected.ready !== "boolean" ||
          typeof expected.dialogPresent !== "boolean" || typeof expected.historyAvailable !== "boolean" ||
          typeof expected.singleImageView !== "boolean" || typeof expected.menuPresent !== "boolean" ||
          Object.keys(expected).some(key => !["ready", "dialogPresent", "historyAvailable", "singleImageView", "menuPresent"].includes(key))) {
        port.postMessage({ type: "page-state-result", replayId, requestId, ok: false, pageState: pageState() });
        return;
      }
      const deadline = Date.now() + 8_000;
      const poll = () => {
        if (replayId !== message.replayId) return;
        const actual = pageState();
        const matched = actual.ready === expected.ready &&
          actual.dialogPresent === expected.dialogPresent &&
          actual.historyAvailable === expected.historyAvailable &&
          actual.singleImageView === expected.singleImageView &&
          actual.menuPresent === expected.menuPresent;
        if (matched || Date.now() >= deadline) {
          port.postMessage({ type: "page-state-result", replayId, requestId, ok: matched, pageState: actual });
        } else {
          setTimeout(poll, 200);
        }
      };
      poll();
      return;
    }
    if (message.command === "replay-stop" && message.replayId === replayId) {
      const stoppedId = replayId;
      replayId = null;
      port.postMessage({ type: "command-result", replayId: stoppedId, command: "replay-stop", ok: true });
      return;
    }
    const command = message.command;
    const requestId = typeof message.requestId === "string" && message.requestId.length <= 80 ? message.requestId : "";
    if (!requestId || !replayId || message.replayId !== replayId ||
        !["activate-navigation", "activate-menu", "activate-image", "activate-download", "activate-return"].includes(command)) return;
    const node = resolveTarget(message.target);
    const target = node ? descriptor(node) : null;
    const permitted =
      command === "activate-navigation" ? isNavigationControl(target) :
      command === "activate-menu" ? isMenuControl(target) :
      command === "activate-image" ? isImageChoice(target) :
      command === "activate-download" ? isInteractiveControl(target) :
      isReturnControl(target);
    if (!node || !permitted) {
      port.postMessage({ type: "command-result", replayId, requestId, command, ok: false, reason: "Target was missing, ambiguous, or not valid for this operation." });
      return;
    }
    const rect = node.getBoundingClientRect();
    const style = getComputedStyle(node);
    if (!node.isConnected || rect.width <= 0 || rect.height <= 0 ||
        style.display === "none" || style.visibility === "hidden" || style.pointerEvents === "none" ||
        node.disabled === true || node.getAttribute("aria-disabled") === "true") {
      port.postMessage({ type: "command-result", replayId, requestId, command, ok: false, reason: "Target is not actionable." });
      return;
    }
    // Scroll only the uniquely resolved target into view. This is not stored as a macro coordinate.
    // This acknowledgement only confirms a unique semantic target was activated.
    // Native code must await a non-empty native download before marking an item complete.
    try {
      node.scrollIntoView({ block: "center", inline: "nearest" });
      if (!node.isConnected) {
        port.postMessage({ type: "command-result", replayId, requestId, command, ok: false, reason: "Target changed while scrolling." });
        return;
      }
      node.click();
    } catch (_) {
      port.postMessage({ type: "command-result", replayId, requestId, command, ok: false, reason: "Target activation failed." });
      return;
    }
    port.postMessage({ type: "command-result", replayId, requestId, command, ok: true });
  });
})();
