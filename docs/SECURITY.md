# Privacy and security

## Data flows and trust boundaries

Prompt generation, favorites, feedback and settings are intended to remain in the browser. Local model resolution is configured to use same-origin assets. No provider API credentials, hosted inference API or application account system is implemented. LocalStorage is origin-scoped, not encrypted; another script running with that origin's privileges could access it. Browser profiles and local backups may retain the data. Clear site data to erase local storage and caches; this also removes the downloaded model and may require a new download.

Provider dispatch intentionally transfers the current prompt to the live third-party website in the guest browser. The receiving provider's terms, retention, processing and billing apply. Clipboard contents are accessible according to operating-system/browser permissions. Export writes favorites to a plaintext local file.

The legacy extension is retired and has no website permissions. Guest protocol 3 requires a visible guest window, user sign-in acknowledgment and successful read-only composer probe before sending. No credentials are captured. The user acknowledges login; the probe is not account authentication. The guest validates the destination and exact composer text again before a single submit click. Failed and ambiguous requests are never retried automatically.

The web and desktop/Android send paths click only a recognized submit control in the composer's own container. The Android app asks GitHub for newer releases of this repository on startup; no prompt or account data is sent. Android saves images itself and sends each redirect hop only that address's cookies.

## Supply chain and publication

The model revision and every file's size and digest are pinned in `scripts/model.py`, and truncated downloads are rejected. This detects corruption and manifest tampering, not a malicious but correctly pinned upstream model or compromised source. Review the license and origin before committing model assets. The npm direct dependency is pinned; transitive dependencies remain unlocked. The application has no formal independent security audit.

The repository is public at the documentation baseline. Public Git history can retain large assets even if removed later. GitHub Pages does not provide private access merely because the user intends personal use. Confirm visibility and license terms before deployment. Do not place secrets or prompt histories in the repository or site. The proposed deployment workflow must remain target-local and avoid inheriting central credentials. The site size guard is a publication constraint, not a security sandbox.

## Embedded guest boundary

The VM runs a separate browser profile within WebAssembly. Guest site content is not host DOM. The parent and runtime accept only exact-origin messages from their expected window; the guest uses a fixed composer function and provider allowlist, not arbitrary host-supplied evaluation. A user-supplied Wisp relay carries guest network traffic; use only trusted infrastructure, restrict network access, and do not expose a general proxy. Guest sessions are ephemeral, but the Nix cache and local app data can persist. The upstream VM uses guest-specific browser flags, including disabling the guest Chromium sandbox because guest namespaces are unavailable; do not confuse the outer WASM isolation with a verified browser security audit. See [browser VM](BROWSER_VM.md).

Association provenance and ratings are stored locally. The reusable graph library does not send text or embeddings to any service; callers must explicitly choose any external synthesis or embedding provider. The browser adapter uses the existing local LFM worker.

The build-only MiniLM encoder processes only checked-in public concept labels. It never receives browser data. Its immutable upstream weight digest is verified; tokenizer bytes are revision-pinned and their digest is recorded. Generated vectors are shipped instead of the encoder weights or Python dependencies.

The guest download observer retains only candidate ID, suggested raster filename and positive received-byte count, never download URLs, host/guest paths or contents. Explicit attribution links to an already dispatched prompt; no cross-origin browser access is added. Study exports contain private preferences and prompt history in the assignment key; share only the blind packet with reviewers. Local review/optional CLIP measurement sends no image or prompt to a server.
