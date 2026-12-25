# Development and deployment

## Local development

From the repository root, run python3 serve.py and open http://127.0.0.1:8765/. With no built dist/index.html, it serves app/. Otherwise it serves dist/. Source edits do not appear while an old dist is being served. The server binds only to loopback.

For full local inference, vendor the assets using the [model guide](LOCAL_MODEL.md), then:

```sh
npm install --ignore-scripts --no-audit --no-fund
npm test
npm run build
python3 serve.py
```

Use the browser's install option on a supported device. Reload after service worker activation if required. Do not commit dist or node_modules. Commit vendor/lfm3 and its manifest as normal Git data. The app cannot show the live provider without a reachable trusted Wisp relay and working guest browser; there is no standalone fallback. For troubleshooting, distinguish a missing vendor manifest, incompatible runtime, size-budget failure, service worker control, WebGPU adapter failure and provider access failure.

## Central automation policy

[Target workflow policy](../.github/WORKFLOW_POLICY.md) and [central policy](https://github.com/HereLiesAz/workflows/blob/main/docs/WORKFLOW_POLICY.md) govern automation. New shared implementations belong in HereLiesAz/workflows first. Existing target CI uses the documented exception and ci-report action. The controller can admit a target-local workflow for a particular repository, path and exact blob when its semantics require the target context. GitHub Pages is repository-bound. Do not add an unapproved local deployment implementation or copy the central implementation into the target.

[Central request #242](https://github.com/HereLiesAz/workflows/issues/242) covers pinned assets and Pages. [Workflows PR #247](https://github.com/HereLiesAz/workflows/pull/247) adds two caller-local reusable workflows, `pinned-asset-vendor.yml` and `pages-actions-deploy.yml` ([how they work](https://github.com/HereLiesAz/workflows/blob/main/docs/PINNED_ASSETS_PAGES.md)), and admits this repository's caller by its exact blob. The caller is [.github/workflows/pages.yml](../.github/workflows/pages.yml), identical to the reviewed `docs/callers/infinite-prompts-pages.yml` there. Any edit to it, including `npm ci` once a lockfile exists, needs a new review and admission in the central repository first; an unadmitted edit makes the central sync of this repository fail.

On a push to main or a manual run it vendors the pinned checkpoint when `vendor/lfm3/manifest.json` is not committed (the command runs read-only; a separate job that runs no repository code commits only `vendor/lfm3` and pushes without force), then installs, tests and builds the resulting commit, refuses a site over 1,000,000,000 bytes, and deploys only `dist` with `actions/deploy-pages`. Once the manifest is committed the vendoring step reports it and fetches nothing.

## Intended deployment sequence

1. Merge the central workflows and the caller's admission (workflows PR #247).
2. Merge the caller into main. That push starts the first run.
3. Confirm the model redistribution license and the intended public visibility before step 2. Pages source must be GitHub Actions.
4. The run vendors the pinned model only if its manifest is absent and commits verified chunks without a force push.
5. It builds from the resulting asset commit: install, test, reconstruct and verify the assets, check the complete static publication size, upload only the generated site.
6. Confirm the Pages deployment and test the actual URL, WebGPU inference and offline operation.

The build follows the vendor commit in the same run because a push made with the Actions token starts no other workflow. The model is committed at 375798a; the initial Pages deployment succeeded; the first graph-enabled deployment failed under default Java 25 (Actions run 47321739490). The build selects Java 17 or 21 to avoid that incompatibility; later graph-enabled deployments succeeded (latest checked: Actions run 49555133133, December 15, 2026). See [status](STATUS.md).

## Embedded browser build

The full static build invokes scripts/browser.py to build the pinned guest frame before enforcing the publication budget. For a model-free development build, use npm run build:browser. See [embedded WASM browser](BROWSER_VM.md) for network and redistribution prerequisites. The relay is separate infrastructure and is not provided by GitHub Pages. Pages Actions is enabled per the user; central admission (workflows PR #247) is merged; Pages deployment has succeeded repeatedly; live browser and offline acceptance remain unverified.

The full build also invokes scripts/creativity.py to compile the shared graph engine. It requires Java 17 or 21 (the build selects a supported preinstalled versioned runner JDK before the default JAVA_HOME), network access for pinned Gradle/Kotlin dependencies, and includes the emitted module in the same publication size check. See [structural bisociation](CREATIVITY.md).

The graph build now runs a build-only pinned MiniLM encoder in a temporary Python 3.12 virtual environment. It downloads the official encoder, verifies its weight checksum, and publishes only the resulting normalized concept vectors and provenance. It does not increase the vendored LFM3 model assets or require a second runtime model download in the browser.

Gradle dependency resolution is retried at most twice after explicit transient HTTP 429/502/503/504 failures (15 and 45 seconds). Compiler/test errors fail immediately. Dependency pins and artifact verification remain unchanged.
