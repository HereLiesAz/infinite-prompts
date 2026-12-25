# Infinite Prompts

An installable live image-provider browser with a prompt-generator overlay for painting references. Generate conceptually specific, visually underdetermined premises using a procedural grammar or optional on-device LFM3 inference. Edit, favorite, like (+), dislike (−), export and dispatch prompts. Votes personalize future grammar candidates and local LFM examples; favorites are independent bookmarks. Open Concept graph to inspect ranked structural paths and local preference evidence. The embedded Chromium VM is mandatory: load the actual provider, sign in there, confirm the visible composer, then generate and send from the overlay. No standalone generator, separate-tab route or extension dispatch is available.

## Android

A native Android shell hosts the provider in GeckoView (WebView fallback) with a floating orb as the prompt interface. See [Android app](docs/ANDROID.md). It is published as APK prereleases, which a push to `main` currently creates automatically ([releasing](docs/RELEASE.md)).

## Quick start

From the repository root:

```sh
npm run build:browser
python3 serve.py
```

Open http://127.0.0.1:8765/. Configure your trusted Wisp relay and open the provider. Grammar mode does not need the LFM model, but interactive prompt generation requires the live browser. Use the browser's install option when available.

The full local model build requires vendored weights and the browser inference runtime. Follow [Local model](docs/LOCAL_MODEL.md) and [Deployment](docs/DEPLOYMENT.md). No API key is required for prompt generation.

## Documentation

- [Documentation index](docs/README.md)
- [Artistic quality study and download evidence](docs/ART_EVALUATION.md)
- [Artistic design and grammar](docs/DESIGN.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Structural bisociation and reusable KMP library](docs/CREATIVITY.md)
- [Local model](docs/LOCAL_MODEL.md)
- [Embedded WASM browser](docs/BROWSER_VM.md)
- [Provider integration](docs/PROVIDERS.md)
- [Build and deployment](docs/DEPLOYMENT.md)
- [Privacy and security](docs/SECURITY.md)
- [Testing and maintenance](docs/TESTING.md)
- [Status and roadmap](docs/STATUS.md)

## Current status

The procedural application and local-model integration source are committed. The [initial GitHub CI run](https://github.com/HereLiesAz/infinite-prompts/actions/runs/47061989875) passed. Actual LFM3 inference, WASM browser execution, complete deployment size, browser installation and authenticated provider submission remain unverified. The pinned model weights are committed at [375798a](https://github.com/HereLiesAz/infinite-prompts/commit/375798a943382a73ee468d32aa94c67699332544).

Deployment automation must follow the [central workflow policy](.github/WORKFLOW_POLICY.md). [Central request #242](https://github.com/HereLiesAz/workflows/issues/242) was implemented and merged as [workflows PR #247](https://github.com/HereLiesAz/workflows/pull/247); [.github/workflows/pages.yml](.github/workflows/pages.yml) is its admitted caller. The [graph-enabled Pages deployment](https://github.com/HereLiesAz/infinite-prompts/actions/runs/47325784476) succeeded; live browser acceptance remains outstanding.

The repository is public. Verify the model redistribution license and desired site visibility before publishing.

## Checks

```sh
npm test
node --check app/app.mjs
node --check app/model-worker.mjs
node --check app/sw.js
node --check extension/background.mjs
```

See [testing](docs/TESTING.md) for coverage and limitations.
