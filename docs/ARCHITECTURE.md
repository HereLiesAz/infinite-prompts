# Architecture

Static PWA plus optional desktop Chromium extension. No application backend, account database or hosted inference API. The embedded workspace uses a same-origin WASM guest frame and an explicitly configured network relay; it does not iframe the provider website directly.

```text
User -> app/app.mjs -> grammar.mjs -> editable premise
                   -> model.mjs -> model-worker.mjs -> local WebGPU runtime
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
| [app/model.mjs](../app/model.mjs) | Local-model context, filter, worker client |
| [app/model-worker.mjs](../app/model-worker.mjs) | Lazy pipeline and sampling |
| [app/providers.mjs](../app/providers.mjs) | Provider IDs, URLs and formatting |
| [app/browser-workspace.mjs](../app/browser-workspace.mjs) | Embedded browser lifecycle and validated parent protocol |
| [scripts/browser.py](../scripts/browser.py) | Pinned guest frame build and narrow control patch |
| [app/sw.js](../app/sw.js) | Offline shell and asset caching |
| [extension/background.mjs](../extension/background.mjs) | Desktop bridge and adapters |
| [scripts/model.py](../scripts/model.py) | Model vendoring, integrity and static build |
| [serve.py](../serve.py) | Loopback static server |

A procedural premise is displayed on page load regardless of saved mode. Grammar mode uses the procedural generator; local modes require a controlling service worker. Hybrid and adaptive modes pass a procedural seed. LFM3 mode does not. The worker client permits a single pending local request. Relevant editing and generation controls are disabled during generation. Failure displays a labeled grammar fallback; it is not automatically sent.

The editable core is authoritative. Copy, dispatch and export append the canonical suffix. Do not manually paste the suffix into the core field: manually edited cores are not deduplicated against it. The provider registry may prepend an instruction without changing the suffix. The extension's registry is currently a separate copy of the app registry, not a generated build artifact.

## Storage

Origin-scoped localStorage keys managed by app/app.mjs:

| Historical key | Contents / default |
| --- | --- |
| otherwise.kept | Saved cores; empty array; no explicit limit |
| otherwise.recent | Most recent 500 generated cores |
| otherwise.rejected | Most recent 500 explicit rejections |
| otherwise.mode | grammar |
| otherwise.bridge | Empty extension ID |
| otherwise.auto | true |
| otherwise.target | midjourney |

The historical namespace remains unchanged to avoid losing existing data after the branding correction. The PWA manifest ID and scope also remain unchanged. Favorite toggles the current core and removes newly favorited cores from negative feedback. Unfavoriting and Remove do not reject; Reject removes the favorite and records negative feedback. Use restores a saved core to the editor without submitting it. Export writes full kept prompts to infinite-prompts.txt. Recent cores are internal avoidance state, not a visible full-history UI. No synchronization or account identity is implemented.

## Offline lifecycle

The service worker precaches listed shell resources, claims clients on activation and uses cache-first lookup. Successful complete same-origin model/runtime responses are eligible for caching on first use. Range requests, non-GET requests and out-of-scope/cross-origin requests are not intercepted. Cache writes can fail silently; quota or eviction may prevent offline inference. Cache identifiers must be updated when the corresponding shell or model/runtime changes.

The WASM/favorites update bumps the shell cache to otherwise-v4 but retains the historical namespace and unchanged model cache, avoiding unnecessary weight downloads. No explicit storage-persistence request or full offline readiness check is implemented. Offline generation concerns prompt creation only; image providers still require network access.

See [embedded WASM browser](BROWSER_VM.md) for the guest build, isolation and network contract. The relay URL is stored locally as otherwise.wisp; credentials in the relay URL are rejected.
