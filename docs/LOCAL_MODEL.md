# Local LFM3

## Rationale and pinned configuration

The user chose to commit model weights to ordinary Git and serve them from the site's origin. The smaller community WebGPU checkpoint was selected to target the GitHub Pages publication budget, not because the final bundle has been demonstrated to fit.

These values are source constants in [scripts/model.py](../scripts/model.py), [package.json](../package.json) and [app/model-worker.mjs](../app/model-worker.mjs), not measured build results.

| Setting | Value |
| --- | --- |
| Repository | daveycodez/LFM3-1.7B-Web-ONNX |
| Revision | 9cda8fa27706d239b9c58f53a867d398e313b961 |
| Runtime ID | lfm3-9cda8fa |
| Device / dtype | WebGPU / q4f16 |
| Weight file | onnx/model_q4f16.onnx_data |
| Expected bytes | 900,061,184 |
| Expected SHA-256 | 22f799fde85e925c979a44e3a7323801095c5cc378a20c66bfc81d15ac7bf79e |
| Chunk ceiling | 48 MiB (50,331,648 bytes) |
| Transformers.js | 4.3.2 |
| Site ceiling | 1,000,000,000 bytes |

The source constants leave 99,938,816 bytes for everything other than the external weight file. The actual artifact size is unverified. Review the [pinned upstream tree](https://huggingface.co/daveycodez/LFM3-1.7B-Web-ONNX/tree/9cda8fa27706d239b9c58f53a867d398e313b961) and its license before redistribution. The community conversion is not the official model release. No lockfile is committed, so transitive npm versions are not locked.

## Modes and sampling

Grammar uses no inference. Every local model mode selects a shared-mechanism structural gap using the compiled Kotlin core, then supplies it to LFM3 as conceptual evidence. LFM3 uses the original precedents without a grammar seed. Hybrid also provides a feedback-ranked procedural seed as optional inspiration. Both receive up to two recent explicit likes and two dislikes; adaptive hybrid uses up to five of each. Each example is truncated to 250 characters. Every local mode includes up to five recent cores in context. Favorites are independent bookmarks and do not supply preference examples. Explicitly attributed completed guest image downloads are prioritized positive examples unless the core is explicitly disliked; repeated downloads do not add labels. The system instruction asks LFM to infer underlying preferences without copying or paraphrasing the examples. Feedback conditions inference; it does not fine-tune model weights. The grammar independently learns lexical preferences. Android supplies optional signed premise explanations and separately attributed written image reviews (bounded to 500 characters and the mode's per-sentiment example budget) as contextual evidence for local inference. A photo-review example identifies its originating prompt and sentiment but supplies neither the image resource identifier nor pixels. The image vote participates in the same one-label-per-core preference scorer; explicit premise votes take precedence and conflicting photo votes cancel by majority. The graph-preferences study arm uses the frozen effective ratings and their premise explanations; written image reviews are used only in normal generation, not the study. Clear, reverse or undo feedback to retract its influence; there are no weight updates.

The worker checks WebGPU, imports the same-origin runtime, disables remote model resolution and Transformers.js browser caching, sets the local WASM path and one WASM thread, and retains the pipeline in the worker. Sampling requests 96 new tokens maximum, temperature 0.95, top-k 50, repetition penalty 1.1 and disabled thinking. Up to three candidates are tried. The filter rejects non-string, short/long, multiline, list-like, selected visual-instruction vocabulary and exact case-insensitive recent or rated matches. Length is checked before terminal punctuation is added. An exact trailing suffix is removed. It does not verify conceptual merit. No CPU model is included; errors fall back to the grammar. There is no explicit timeout/cancellation mechanism for a worker that hangs.

## Vendoring and assembly

```sh
python3 scripts/model.py vendor
git add vendor/lfm3
git commit -m "Vendor pinned LFM3 WebGPU checkpoint"
```

The script refuses to replace an existing vendor directory, downloads the fixed file list from the pinned revision into a temporary directory, records ordered chunk names, lengths and SHA-256 digests, validates the expected file set and external weight constants, then renames the temporary tree into place. Other upstream files are revision-pinned and verified against their recorded manifest digests; no independent expected checksums for those files are embedded in source. The fixed asset list includes the upstream license and model card.

Assembly verifies manifest identity, chunk order, chunk sizes and hashes, whole-file size and hash. Reconstruction uses temporary output files so a corrupt chunk cannot replace an existing completed file. Model assembly does not contact Hugging Face. The site build copies app and selected npm runtime files into a staging tree, reconstructs the model, creates .nojekyll and enforces the size ceiling before replacing dist.

The first local inference request is intended to download the runtime and model from the site, not an external inference service. Browser storage is best effort. Actual WebGPU inference, runtime compatibility, caching and the complete deployment size have not been demonstrated.
