# Architecture

Browser-first PWA with mandatory prompt overlay. No application backend, account database or hosted inference API. The embedded workspace uses a same-origin WASM guest frame and an explicitly configured network relay; it does not iframe the provider website directly.

```text
User -> app/app.mjs -> grammar.mjs -> editable premise
                   -> creativity.mjs -> compiled Kotlin graph -> model.mjs -> model-worker.mjs -> local WebGPU runtime
                   -> localStorage (feedback, recent cores, preferences)
                   -> browser-workspace.mjs -> WASM guest -> Wisp relay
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
| [creativity/](../creativity/) | Kotlin Multiplatform graph and synthesis contracts, still the source of the PWA's compiled JS/Wasm graph. The JVM clients (shared, Android, desktop) no longer compile it in: `shared` depends on HereLiesAz/otherwise `v0.7.5` (`com.github.HereLiesAz.otherwise:otherwise`, from JitPack) and calls its `rankAssociationRows` and synthesis contracts |
| [app/model.mjs](../app/model.mjs) | Local-model context, filter, worker client |
| [app/model-worker.mjs](../app/model-worker.mjs) | Lazy pipeline and sampling |
| [shared/](../shared/) | Kotlin Multiplatform module (jvm, wasmJs): provider table and prompt rule, model manifest, grammar and feedback today; the single source for logic shared by the PWA and Android as the rewrite in [KMP.md](KMP.md) proceeds |
| [app/providers.mjs](../app/providers.mjs) | Provider IDs, URLs and formatting; a copy guarded against drift from `shared/` until the web client moves over |
| [app/browser-workspace.mjs](../app/browser-workspace.mjs) | Embedded browser lifecycle and validated parent protocol |
| [scripts/browser.py](../scripts/browser.py) | Pinned guest frame build and narrow control patch |
| [app/sw.js](../app/sw.js) | Offline shell and asset caching |
| [extension/composer.mjs](../extension/composer.mjs) | Fixed guest composer probe and submission adapter; legacy extension retired |
| [scripts/model.py](../scripts/model.py) | Model vendoring, integrity and static build |
| [serve.py](../serve.py) | Loopback static server |

No prompt is generated on page load. The browser stage occupies the viewport; the prompt panel is on screen from launch with its controls inert until a rendered guest window, explicit sign-in acknowledgment, and a successful composer probe. Closing or changing providers locks the panel and invalidates pending generation. Generate & send and Send current prompt use only the confirmed guest session. Grammar mode uses the procedural generator; local modes require a controlling service worker. All local modes pass a ranked structural association; hybrid and adaptive additionally pass a procedural seed. LFM3 mode does not pass a grammar seed. The worker client permits a single pending local request. Relevant editing and generation controls are disabled during generation. Failure displays a labeled grammar fallback; it is not automatically sent.

The editable core is authoritative. Dispatch and export append the canonical suffix. A suffix pasted back into the core field is stripped before saving, voting and sending. A submit click is made only on a recognized control inside the composer's own container; otherwise the text is left filled. The provider registry may prepend an instruction without changing the suffix. The retired extension's registry is not used for dispatch.

## Storage

Origin-scoped localStorage keys managed by app/app.mjs:

| Historical key | Contents / default |
| --- | --- |
| otherwise.kept | Saved cores; empty array; no explicit limit |
| otherwise.recent | Most recent 500 generated cores |
| otherwise.associations | Up to 1,000 successful generated-core/structural-pair records |
| otherwise.downloadEvidence | Bounded local dispatches and completed guest download candidates; explicit attribution; Android adds signed resource-fingerprint image reviews with immutable originating dispatch |
| otherwise.feedbackUndo | Native single inverse edit of a prompt or image rating; guarded by its expected current row |
| otherwise.ratings | Up to 1,000 distinct rated cores, newest first; values +1 or -1 |
| otherwise.rejected | Legacy explicit rejections; read only when no ratings list exists |
| otherwise.mode | grammar |
| otherwise.bridge / otherwise.auto | Legacy values; ignored, not erased |
| otherwise.target | midjourney |

The historical namespace remains unchanged to avoid losing existing data after the branding correction. The PWA manifest ID and scope also remain unchanged. Favorite toggles the current core without affecting ratings. Plus and minus toggle independent positive and negative votes; clicking the same vote again clears it and clicking the opposite vote replaces it. Removing or restoring a bookmark does not alter votes. Existing legacy rejections initialize negative votes when no ratings list exists; a stored empty list is authoritative. Existing favorites remain bookmarks and are not inferred to be likes. Ratings update subsequent grammar candidate selection and local-model example context. Selected controls follow the edited core, including after generation or restoring a favorite. Votes stay local; storage failure is reported and the vote remains in memory for that session. Use restores a saved core to the editor without submitting it. Export writes full kept prompts to infinite-prompts.txt. Recent cores are internal avoidance state, not a visible full-history UI. No synchronization or account identity is implemented.

## Offline lifecycle

The service worker precaches the shell and claims clients on activation. App code and the compiled graph data are fetched network-first with the cache as the offline copy, so a release does not depend on a hand-bumped cache name. Model and runtime assets are cache-first in their own long-lived cache and cached on first use. Range requests, non-GET requests and out-of-scope/cross-origin requests are not intercepted. Cache writes can fail silently; quota or eviction may prevent offline inference. The model cache identifier must change when the model or runtime changes.

The historical cache namespace is retained (shell `otherwise-v14`), avoiding unnecessary weight downloads. No explicit storage-persistence request or full offline readiness check is implemented. Cached local inference avoids model redownloads, but the interactive app requires a live provider; there is no offline standalone UI.

See [embedded WASM browser](BROWSER_VM.md) for the guest build, isolation and network contract. The relay URL is stored locally as otherwise.wisp; credentials in the relay URL are rejected.

The compiled graph ES module and generated curated-concept embedding table are lazy-loaded, fetched network-first and cached in the shell cache, not the long-lived model asset cache. If missing or invalid, local generation fails visibly into the existing grammar fallback; nothing is automatically sent.

The [artistic study](ART_EVALUATION.md) is isolated from normal generation and exports blind packets and private assignment keys. The guest protocol is version 3; download events do not expose file contents or URLs. Download attribution is user-confirmed and produces at most one positive label per core, subordinate to explicit dislikes.

Android's image drop is a read-only probe in the existing main-frame provider response channel. A new request ID is separate from the composer request, expires after three seconds, and is ignored on a changed page/session. No result can grant send authorization. The native help chip is measured outside the browser viewport with stable sizing across sign-in states.

## Prompt recipe (Android)

`shared/` `Recipe` holds what premise construction reads: model instruction, example premises, banned phrases, grammar rules and word lists. Defaults are the built-in data; the fixed engine and family names are not part of it. It is stored under `otherwise.recipe`.

The API point is `RecipeRewriter.rewrite(recipe, direction)`: free keyless OpenAI-compatible gateways (Kilo, LLM7, OVHcloud, BlockRun, as used by The Aive and IDEaz) are tried in that order; the reply is a JSON patch, validated so every family can still expand. Nothing applies until the user accepts. Only the recipe and the direction are sent, only on that explicit action; the gateways may log them. A recipe is data, never code, and never reaches the provider page. Pattern mode reads only rules, lex and banned, and the rewrite is held to those. Only differences from the default are stored. Generation itself stays grammar or on-device; desktop and web have no recipe screen.
