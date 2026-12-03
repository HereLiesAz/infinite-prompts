# Otherwise

An installable web app for producing image prompts with a recursive, role-based grammar and optional on-device LFM3 inference. It aims for a specific unresolved premise, not a prescribed visual metaphor. All generated prompts end with the exact supplied style clause.

## Run locally

Grammar-only mode requires Python 3 and a modern browser. No package installation, build, or API keys. For the full local model build, follow the instructions below first.

```sh
python serve.py
```

Open **http://127.0.0.1:8765/**. In Chrome or Edge, use the browser's Install app option. Offline generation, history, editing, copying and export work after the initial load. The server binds to loopback only. Keep it running when first installing or connecting the bridge. To run on a different device, run the server there; `127.0.0.1` always means the current device. A static HTTPS deployment is possible for the PWA alone, but the provided extension intentionally accepts messages only from the local server.

## Browser integration

Without the optional bridge, clicking a provider opens its real website and copies the prompt. Paste and submit there. ChatGPT and Gemini receive a leading `Generate an image:` instruction; Midjourney and FLUX receive the exact complete prompt. In grammar mode, the Generate & send action creates a fresh premise first. Local model modes use Generate (then send) because asynchronous inference can outlast the browser's click activation; choose a provider after generation.

For experimental one-click submission in desktop Chromium (Chrome or Edge):

1. Open `chrome://extensions` (Edge: `edge://extensions`) and enable Developer mode.
2. Select Load unpacked and choose this package's `extension/` directory.
3. Copy the extension ID into the PWA's Desktop bridge settings and click Check connection.
4. Sign in to each provider in the same browser profile. Select a provider and use Generate & send. The auto-submit checkbox controls whether the bridge clicks a recognized submit button or only fills the composer.

The bridge opens a fresh provider tab rather than embedding a third-party site in the PWA. Cross-origin frames cannot be controlled by ordinary PWA JavaScript; a provider can also prohibit framing. Standard Chrome for Android does not load this desktop extension. Use the manual workflow there. The bridge does not bypass authentication, CAPTCHAs, browser security boundaries, provider limits, or paywalls. Midjourney expressly prohibits automated interactions, even for personal use; using the bridge can result in account suspension. Review other services' terms before enabling automation. The extension will not enter credentials, overwrite nonempty drafts, click a non-recognized button, or retry a submission after a click has been dispatched. A dispatched click is not proof that the provider accepted the request. If the provider UI changes, manual submission may be necessary. FLUX refers to the official Black Forest Labs Dev Playground (`dashboard.bfl.ai`); it may require credits or other account setup.

Sources for provider destinations and integration constraints:
- https://docs.midjourney.com/hc/en-us/articles/32083055291277-Terms-of-Service
- https://docs.midjourney.com/hc/en-us/articles/33390732264589-Creating-on-Web
- https://bfl.ai/playground-transition-faq
- https://support.google.com/gemini/answer/14286560
- https://developer.mozilla.org/en-US/docs/Web/Security/Defenses/Same-origin_policy
- https://developer.chrome.com/docs/extensions/develop/concepts/messaging

## Grammar

`app/grammar.mjs` contains the lexical roles, recursive productions and family selection. Expand the vocabulary by conceptual role, not simply by part of speech. Each mechanism contains distinct clause structures. The `nested` mechanism composes one premise with an additional clause. Recent generated premises are kept locally to avoid immediate exact repetitions. Kept prompts are stored in localStorage and can be exported as plain text. The procedural grammar is independent of LFM3. Neither mode has actual image-output ranking or a guarantee that every generated premise is fertile. The grammar is a starting point for empirical curation.

## Local LFM3 and GitHub Pages

Modes: **Grammar** (instant, default); **LFM3** (new premise from the user's examples); **Hybrid** (procedural seed plus local inference); **Adaptive hybrid** (also uses up to five kept and five explicitly rejected prompts as in-context examples). Reject removes a prompt from favorites and records it locally. Feedback does not train or modify model weights. The fixed style suffix is appended by the app, not the model. If WebGPU, the model, or inference fails, the app displays a labeled grammar fallback and does not automatically submit it.

The approved community checkpoint is [daveycodez/LFM3-1.7B-Web-ONNX](https://huggingface.co/daveycodez/LFM3-1.7B-Web-ONNX/tree/9cda8fa27706d239b9c58f53a867d398e313b961), revision `9cda8fa27706d239b9c58f53a867d398e313b961`, q4f16 only. The upstream weights are 900,061,184 bytes (SHA-256 `22f799fde85e925c979a44e3a7323801095c5cc378a20c66bfc81d15ac7bf79e`); the script checks both. The community build is not endorsed by Liquid AI and uses its LFM Open License v1.0. The full upstream license and model card are vendored and deployed unchanged. Review the license before redistribution. CPU q4 weights are deliberately excluded to fit GitHub Pages. Transformers.js is pinned to 4.3.2. The build installs its browser runtime from npm; a dependency lockfile could not be generated in the offline development environment. No inference-time external model host or CDN is configured.

### Vendor once and commit to ordinary Git

```sh
python scripts/model.py vendor
git add vendor/lfm3
git commit -m "Vendor pinned LFM3 WebGPU checkpoint"
```

The script downloads only the pinned files, splits each into at most 48 MiB ordinary Git blobs, and records per-chunk and whole-file digests. `vendor/lfm3/` is intentionally not ignored or tracked through LFS. No weights are included in the initial source import. Do not run the vendor command again after the chunks are committed. The original source package proposed a manual vendoring workflow; repository automation policy requires central admission before it may be installed here.

### Build and deploy

```sh
npm install --ignore-scripts --no-audit --no-fund
npm test
npm run build
python serve.py
```

The build reconstructs and verifies the model from checked-in chunks, copies the browser runtime, and fails if the published tree exceeds 1,000,000,000 bytes. `dist/` is generated, not committed. `serve.py` serves it when available. The intended Pages workflow performs those same checks, uploads only `dist/`, and deploys in the target repository's Pages environment. Set repository Settings > Pages > Source to GitHub Actions once a reviewed deployment workflow has been admitted. After any vendor commit made using the Actions token, dispatch Pages explicitly (that token does not trigger a separate push workflow).

**Automation status:** [central workflow submission #242](https://github.com/HereLiesAz/workflows/issues/242) requests the generalized vendor and repository-bound Pages workflows. See [.github/WORKFLOW_POLICY.md](.github/WORKFLOW_POLICY.md) and [.github/workflow-request.yml](.github/workflow-request.yml). Only local CI is installed under the central policy's CI exception. Vendoring, Pages configuration and deployment are not yet complete. This repository is public; review the upstream model license and visibility before publishing. A private repository does not necessarily mean a private Pages website: verify the site's visibility and access settings before enabling Pages. Do not deploy to a public site if the project must remain private.

On first use of a local mode, the PWA downloads the model and runtime from its own origin. Wait until the PWA service worker controls the page (reload after installation if necessary). The service worker caches successful asset responses for subsequent offline use, subject to browser storage quota/eviction. WebGPU capability, memory, and offline caching on the target device are not guaranteed. The bridge remains loopback-only; use manual provider dispatch from the hosted PWA. No user data or prompt history is transmitted to a model endpoint.

## Checks

```sh
npm test
node --check app/app.mjs
node --check app/model-worker.mjs
node --check app/sw.js
node --check extension/background.mjs
```

The tests check generation, exact suffix preservation, recent-prompt exclusion, provider routing, local-model context construction and filtering, and chunk reconstruction/tamper detection. The source package passed eight Node and two Python tests locally. The development environment could not resolve Hugging Face or npm, so the actual weights, npm runtime installation, complete Pages artifact size and WebGPU inference have not been verified. No independent GLEE audit was available. The browser smoke test could not navigate to the local server because the test environment returned ERR_BLOCKED_BY_ADMINISTRATOR. PWA installation, clipboard and offline behavior remain unverified in a real browser. Live authenticated provider interactions have not been verified. The bridge selectors are experimental and may require updating. No provider accounts, payment or generation requests are made during local tests.

## Source layout

- `app/`: PWA UI, grammar, local model worker/client, provider list, manifest, offline worker and icons.
- `scripts/model.py`: pinned model vendoring, integrity checks and static build.
- `.github/workflows/`: local CI under the central policy exception.
- `.github/workflow-request.yml`: requested central model vendoring and Pages build/deploy.
- `vendor/lfm3/`: generated, committed model chunks and manifest; absent until vendoring succeeds.
- `extension/`: optional desktop Chromium bridge; `providers.mjs` mirrors the app provider registry.
- `tests/`: local regression tests.
- `serve.py`: loopback-only static server.
