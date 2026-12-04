# Architecture

Static PWA plus optional desktop Chromium extension. No application backend, account database or hosted inference API. The embedded workspace uses a same-origin WASM guest frame and an explicitly configured network relay; it does not iframe the provider website directly.

```text
User -> app/app.mjs -> grammar.mjs -> editable premise
                   -> creativity.mjs -> compiled Kotlin graph -> model.mjs -> model-worker.mjs -> local WebGPU runtime
                   -> localStorage (feedback, recent cores, preferences)
                   -> browser-workspace.mjs -> WASM guest -> Wisp relay
                   -> optional clipboard and provider tab
                   -> optional Chromium bridge
Service worker -> shell and model/runtime caches
Git chunks -> scripts/model.py -> dist/ -> proposed Pages deployment
```

| Component | Responsibility |
| --- | --- |
| [app/index.html](../app/index.html), [app/style.css](../app/style.css) | UI |
| [app/app.mjs](../app/app.mjs) | State, modes, feedback, assembly, dispatch |
| [app/grammar.mjs](../app/grammar.mjs) | Procedural generation and canonical suffix |
| [app/download-evidence.mjs](../app/download-evidence.mjs) | Completed guest download ledger, explicit provenance and effective preference labels |
| [app/evaluation-study.mjs](../app/evaluation-study.mjs) | Isolated randomized four-arm study and blind exports |
| [app/feedback.mjs](../app/feedback.mjs) | Reversible ratings, explicit examples and learned lexical preference scoring |
| [app/graph-explorer.mjs](../app/graph-explorer.mjs) | Lazy interactive graph, exact provenance and current rating evidence |
| [app/creativity.mjs](../app/creativity.mjs) | Curated concepts, association provenance and rating-aware sampling |
| [creativity/](../creativity/) | Reusable Kotlin Multiplatform graph and synthesis contracts |
| [app/model.mjs](../app/model.mjs) | Local-model context, filter, worker client |
| [app/model-worker.mjs](../app/model-worker.mjs) | Lazy pipeline and sampling |
| [app/providers.mjs](../app/providers.mjs) | Provider IDs, URLs and formatting |
| [app/browser-workspace.mjs](../app/browser-workspace.mjs) | Embedded browser lifecycle and validated parent protocol |
| [scripts/browser.py](../scripts/browser.py) | Pinned guest frame build and narrow control patch |
| [app/sw.js](../app/sw.js) | Offline shell and asset caching |
| [extension/background.mjs](../extension/background.mjs) | Desktop bridge and adapters |
| [scripts/model.py](../scripts/model.py) | Model vendoring, integrity and static build |
| [serve.py](../serve.py) | Loopback static server |

A procedural premise is displayed on page load regardless of saved mode. Grammar mode uses the procedural generator; local modes require a controlling service worker. All local modes pass a ranked structural association; hybrid and adaptive additionally pass a procedural seed. LFM3 mode does not pass a grammar seed. The worker client permits a single pending local request. Relevant editing and generation controls are disabled during generation. Failure displays a labeled grammar fallback; it is not automatically sent.

The editable core is authoritative. Copy, dispatch and export append the canonical suffix. Do not manually paste the suffix into the core field: manually edited cores are not deduplicated against it. The provider registry may prepend an instruction without changing the suffix. The extension's registry is currently a separate copy of the app registry, not a generated build artifact.

## Storage

Origin-scoped localStorage keys managed by app/app.mjs:

| Historical key | Contents / default |
| --- | --- |
| otherwise.kept | Saved cores; empty array; no explicit limit |
| otherwise.recent | Most recent 500 generated cores |
| otherwise.associations | Up to 1,000 successful generated-core/structural-pair records |
| otherwise.downloadEvidence | Bounded local dispatches and completed guest download candidates; explicit attribution |
| otherwise.ratings | Up to 1,000 distinct rated cores, newest first; values +1 or -1 |
| otherwise.rejected | Legacy explicit rejections; read only when no ratings list exists |
| otherwise.mode | grammar |
| otherwise.bridge | Empty extension ID |
| otherwise.auto | true |
| otherwise.target | midjourney |

The historical namespace remains unchanged to avoid losing existing data after the branding correction. The PWA manifest ID and scope also remain unchanged. Favorite toggles the current core without affecting ratings. Plus and minus toggle independent positive and negative votes; clicking the same vote again clears it and clicking the opposite vote replaces it. Removing or restoring a bookmark does not alter votes. Existing legacy rejections initialize negative votes when no ratings list exists; a stored empty list is authoritative. Existing favorites remain bookmarks and are not inferred to be likes. Ratings update subsequent grammar candidate selection and local-model example context. Selected controls follow the edited core, including after generation or restoring a favorite. Votes stay local; storage failure is reported and the vote remains in memory for that session. Use restores a saved core to the editor without submitting it. Export writes full kept prompts to infinite-prompts.txt. Recent cores are internal avoidance state, not a visible full-history UI. No synchronization or account identity is implemented.

## Offline lifecycle

The service worker precaches listed shell resources, claims clients on activation and uses cache-first lookup. Successful complete same-origin model/runtime responses are eligible for caching on first use. Range requests, non-GET requests and out-of-scope/cross-origin requests are not intercepted. Cache writes can fail silently; quota or eviction may prevent offline inference. Cache identifiers must be updated when the corresponding shell or model/runtime changes.

The evaluation and download evidence update bumps the shell cache to otherwise-v9 but retains the historical namespace and unchanged model cache, avoiding unnecessary weight downloads. No explicit storage-persistence request or full offline readiness check is implemented. Offline generation concerns prompt creation only; image providers still require network access.

See [embedded WASM browser](BROWSER_VM.md) for the guest build, isolation and network contract. The relay URL is stored locally as otherwise.wisp; credentials in the relay URL are rejected.

The compiled graph ES module and generated curated-concept embedding table are lazy-loaded and cached in the versioned shell cache, not the long-lived model asset cache. If missing or invalid, local generation fails visibly into the existing grammar fallback; nothing is automatically sent.

The [artistic study](ART_EVALUATION.md) is isolated from normal generation and exports blind packets and private assignment keys. The guest protocol is version 2; download events do not expose file contents or URLs. Download attribution is user-confirmed and produces at most one positive label per core, subordinate to explicit dislikes.
