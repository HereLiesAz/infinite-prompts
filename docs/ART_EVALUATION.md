# Artistic quality study and download evidence

## Blind comparison

After signing in to the visible provider and unlocking the overlay, open **Artistic quality study** in the overlay footer. The former standalone study URL redirects to the browser-first entry point. Use five prompts per arm and four matched image seeds for a pilot (80 planned images); increase the sample before interpreting differences. The experimental arms are unpersonalized grammar, plain LFM3, graph-guided LFM3, and graph-guided LFM3 with frozen effective preferences. The last three use the same LFM mode and sampling parameters, without a grammar seed. Existing ratings and confirmed download evidence are snapshotted; the test does not change normal history, favorites, or preferences. The study seed controls scheduling, grammar and graph randomization, not stochastic LFM tokens. Local model failures are retained as failures, never replaced by grammar. The blind packet contains randomized opaque IDs and exact full prompts. The assignment key contains source arms, failure details, graph provenance and frozen local evidence; keep it private and unopened until review completes.

Choose one image model/checkpoint, explicit seed support, and identical settings across all arms. Render each prompt once at every listed seed, with the suffix unchanged, without picking a favorite from a grid. If the provider cannot guarantee seeds or settings, use a seed-capable local generator instead. No automated provider submission occurs. Save each result to images/<prompt-id>/<seed>.png (jpg/jpeg/webp also supported). All images must be collected, not only the good ones.

```sh
python3 scripts/evaluate_art.py review --blind blind.json --images images --output review.html
```

Open the generated local HTML page. Rate each prompt's set on a 1–5 scale: visual diversity, conceptual coherence, emotional specificity, unpredictability, and painting potential. Mark individual images you would download for painting. Export ratings.json before looking at key.json. The page binds ratings to image hashes. Because experimental collection requires saving every image, the collection itself is not a quality signal; keep intent is reported separately from actual native download observations.

Optional machine measurement uses a compatible CLIPModel/CLIPProcessor checkpoint that the operator has installed locally. Install torch, transformers and Pillow in a local evaluation environment; keep that checkpoint outside Git and the published site. The script loads only local files, records checkpoint hashes and measures mean pairwise image cosine distance and mean premise-image cosine alignment. Those are proxies, not proof of semantic coherence, and do not replace human ratings. No multimodal language-model judge is automatically invoked.

```sh
python3 scripts/evaluate_art.py measure --blind blind.json --images images --checkpoint /path/to/local-clip --output metrics.json
python3 scripts/evaluate_art.py summarize --blind blind.json --images images --key key.json --ratings ratings.json --metrics metrics.json --output report.json
```

Omit --metrics if no checkpoint is available. Compare per-arm prompt-level means, keep-intent rates, and failed slots. Never silently drop an arm or promote an incomplete sample. Treat small samples as descriptive; use additional independent studies and blind reviewers before making artistic claims. Files and ratings remain local. Image hashes detect changed files, not authenticity of the operator-declared model and settings.

## Download-based learning

The embedded Chromium guest listens to native Browser.downloadWillBegin and Browser.downloadProgress events. A completed positive-byte event with a recognized raster image filename becomes a local candidate, not a proof of decoded content. Canceled, incomplete, unknown and repeated completion IDs do not count. The guest transmits only the ID, suggested filename and received bytes, never source URLs, cookies, paths or image contents. The host accepts only messages from its exact VM frame and origin. The download uses the guest's existing download behavior; it is not a confirmed host filesystem save. If observation cannot start, the app reports that limitation.

Browser events do not contain a generation ID. The app retains successful submit clicks with exact full prompts, but does not equate a click with accepted generation. Under **Downloaded images**, choose the actual originating dispatched prompt for each downloaded generated image; leave unrelated files unlinked. The app never guesses from the currently displayed premise or last sent prompt. Attribution can be cleared, corrected or removed. Older dispatches and downloads are bounded to 1,000 records each; the linked record retains its prompt after older dispatches are pruned.

Attributed downloads supply at most one implicit positive example per exact premise, prioritized among positive examples in bounded LFM context. Explicit dislikes override that evidence, and explicit likes remain valid. No download means unknown, not dislike; repeated saves do not add preference weight. The same merged evidence feeds grammar, graph selection and local LFM. The explicit plus/minus controls are still independent. Only embedded guest-browser downloads are observed; external-tab and extension dispatch routes are retired. Live provider completion events and attribution require actual guest-browser acceptance testing. No automatic per-provider job mapping, host file transfer, or empirical quality claim is made.
