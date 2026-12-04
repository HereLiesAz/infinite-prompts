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

Use the browser's install option on a supported device. Reload after service worker activation if required. Do not commit dist or node_modules. Commit vendor/lfm3 and its manifest as normal Git data. For troubleshooting, distinguish a missing vendor manifest, incompatible runtime, size-budget failure, service worker control, WebGPU adapter failure and provider access failure.

## Central automation policy

[Target workflow policy](../.github/WORKFLOW_POLICY.md) and [central policy](https://github.com/HereLiesAz/workflows/blob/main/docs/WORKFLOW_POLICY.md) govern automation. New shared implementations belong in HereLiesAz/workflows first. Existing target CI uses the documented exception and ci-report action. The controller can admit a target-local workflow for a particular repository, path and exact blob when its semantics require the target context. GitHub Pages is repository-bound. Do not add an unapproved local deployment implementation or copy the central implementation into the target.

[Central request #242](https://github.com/HereLiesAz/workflows/issues/242) covers pinned assets and Pages. The [proposed commit 8bb670c](https://github.com/HereLiesAz/workflows/commit/8bb670cfa247b22c302241efe73d14395d3bb91d) contains a reusable caller-local implementation, an admission entry and its documentation. It has not been merged or validated as of the baseline check. The target caller is not installed. Its draft concurrency label predates the branding correction; any revised caller must be reviewed and its exact blob admission updated before installation.

## Intended deployment sequence

1. Validate the central implementation, independently audit it, and merge it under the central policy.
2. Install only the reviewed target caller after its exact blob is admitted.
3. Verify the model redistribution license and intended public visibility. Configure target Pages source to GitHub Actions.
4. Run the target workflow. Vendor the pinned model only if its manifest is absent; commit verified chunks without a force push.
5. Build from the resulting asset commit, install dependencies, test, verify reconstructed assets, check the complete static publication size, and upload only the generated site.
6. Confirm Pages deployment and test the actual URL, WebGPU inference and offline operation.

The proposed chain explicitly builds after the vendor commit because a push using the ordinary Actions token does not trigger another push workflow. Until the central workflow is admitted, these steps are not an executable deployment recipe. The model is not committed and the site is not known to be live. See [status](STATUS.md).

## Embedded browser build

The full static build invokes scripts/browser.py to build the pinned guest frame before enforcing the publication budget. For a model-free development build, use npm run build:browser. See [embedded WASM browser](BROWSER_VM.md) for network and redistribution prerequisites. The relay is separate infrastructure and is not provided by GitHub Pages. Pages Actions is enabled per the user; central admission and actual deployment remain outstanding.

The full build also invokes scripts/creativity.py to compile the shared graph engine. It requires Java 17 (or another Gradle-compatible JDK), network access for pinned Gradle/Kotlin dependencies, and includes the emitted module in the same publication size check. See [structural bisociation](CREATIVITY.md).
