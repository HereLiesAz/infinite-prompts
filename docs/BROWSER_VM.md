# Embedded Chromium in WebAssembly

Infinite Prompts uses a real guest browser, not a third-party website iframe. The PWA owns the surrounding UI and places its existing prompt editor, generation modes and favorites in a collapsible panel above a same-origin frame. Chromium runs inside the frame's WASM Linux VM, with Wayland pixels and input composited in the host browser.

## Build

```sh
npm run build:browser
python3 serve.py
```

Open http://127.0.0.1:8765/ and reload after the service worker claims the page. The browser-only build requires Git, Node/npm and network access. It fetches Side by Side at commit 7a10909e824ea3a53c4525fe989615fd407cc80e, applies checked integration patches, installs the upstream frozen Bun dependency graph and builds the Chromium frame. The output is generated under app/browser-runtime/. The full model build also builds the browser frame into dist/browser-runtime/ before checking the existing Pages size budget.

Upstream: https://github.com/michidk/sidebyside/tree/7a10909e824ea3a53c4525fe989615fd407cc80e. The VM uses unkernel and wland, pinned by upstream's lockfile. Browser packages are fetched lazily from the Nix binary cache and hash-checked by the upstream loader. They are not model weights and are not committed as part of the LFM3 asset vendoring. The runtime includes upstream license files; review all applicable binary/source redistribution obligations before public deployment.

## Network

Provide a Wisp relay under your control. For a local proof of concept, upstream documents running the loopback-only relay with:

```sh
npx -p @mercuryworkshop/wisp-js wisp-js-server
```

Enter ws://127.0.0.1:5001/ in the app on the same machine. Use a secured WSS endpoint for remote clients or if the host browser refuses loopback WebSockets. Do not expose an unrestricted relay publicly; enforce network access restrictions, authorization at the network/reverse-proxy boundary, and denial of private-address destinations. The app does not provision a relay or supply a public default. The relay sees destination hosts and can see unencrypted traffic; provider TLS is handled by the guest. The local relay command is upstream's example, not a separately audited deployment recipe.

The browser requires SharedArrayBuffer and cross-origin isolation. The existing app service worker sets COOP/COEP on same-origin successful responses; the upstream isolation worker is removed to prevent competing service workers. The guest uses a separate ephemeral browser profile. It does not inherit cookies, passwords or sessions from the host browser, and automatic guest snapshots are disabled. Provider login, performance, downloads and compatibility are not verified.

## Use

The browser stage is always the app surface. Enter a trusted relay and open the selected provider; a saved relay starts the saved provider on subsequent isolated launches. Watch the real website load and sign in within the guest. Select **I have signed in** after reaching an empty composer. The guest must have rendered a window and the read-only probe must find the selected HTTPS provider and a unique visible writable empty composer. Only then is the overlay revealed. Generate & send inserts a fresh premise and attempts one recognized submit click; Send current prompt does the same for an edited or restored premise. Hide prompts exposes the entire site; Show prompts restores the overlay. Closing or switching replaces the guest session, locks the overlay and discards unsent asynchronous generation. No external-tab, extension or standalone generator route exists.

The parent checks message origin, exact frame identity and request IDs. Protocol 3 accepts a fixed provider identifier for a read-only probe, followed by bounded prompt text for submission. It requires a successful probe before sending and always requests one submission. It uses guest-local Chromium DevTools control and the fixed composer adapters retained in extension/composer.mjs; there is no arbitrary JS or CDP message from the parent. The adapter checks the guest's current HTTPS host and refuses a nonempty or unrecognized composer. A click is not evidence of accepted generation. Do not retry automatically. Midjourney prohibits automated interaction; this integration does not bypass login, CAPTCHAs or provider limits.

## Verification

Protocol tests cover relay validation, fixed frame URLs, source checks, and explicit dispatch. GitHub CI builds the pinned frame separately from the model. A successful build does not establish that a live site works or a provider accepts guest login. Test with an actual trusted relay, signed-in guest session, enough memory for both the VM and optional LFM3, and a real browser before claiming end-to-end support. The model plus VM runtime may exceed the existing publication budget; the size guard must not be bypassed.

Guest protocol 3 retains an independent Chromium download observer using the browser-level DevTools socket. It reports completed positive-byte raster-filename candidates, not provider acceptance or host filesystem saves. The user links candidates to actual generated prompts in the PWA; unsupported observation is reported and does not create labels. See [download evidence](ART_EVALUATION.md#download-based-learning).
