# Structural bisociation

## Source and scope

The supplied saved Google AI Mode conversation describes typed concept graphs, co-occurrence, structural holes, cross-domain analogies, optional semantic vectors, and model synthesis for problem solving, rhetorical reframing and writing. Its Kotlin prototype illustrates those interfaces but its placeholder hash tokenizer is not a semantic encoder. This implementation deliberately distinguishes observed frequency, curated mechanisms and actual optional embeddings. No claim is made that a missing edge proves an unprecedented connection in the world.

## Shared engine

[creativity/](../creativity/) is an independent Kotlin Multiplatform Gradle module. Common code stores typed nodes, records weighted undirected co-occurrences, ingests a sliding window of caller-tokenized text, computes deterministic weighted label-propagation communities, finds structural gaps, exports GEXF, and provides four model-neutral synthesis instructions. The app's JS boundary exports ranking and the image synthesis instruction. JVM, JS and Wasm targets are configured; Android can consume the JVM variant. No hosted artifact, native target, model client or embedding backend is supplied.

A bridge is an explicitly typed MECHANISM_BRIDGE node attached to two candidate concepts. It is not merely a shared token. Default gap ranking requires one or more shared bridges, excludes pairs with observed edges, and excludes known same-domain pairs. Corpus exploration can relax bridge requirements without claiming a valid analogy. When genuine compatible embeddings are provided, cosine distance contributes to novelty. Missing or invalid vectors contribute nothing.

Novelty = 1/(1+observed co-occurrence) + 0.5 for domain/community separation + 0.5 times optional cosine distance + 0.1 times the number of shared mechanisms (capped at three). This is a heuristic score, not calibrated probability. The default untyped tokenizer is intentionally simple English; pass a lemmatizer/tokenizer for other corpora. Label propagation is not Louvain and GEXF export is not an interactive canvas.

## Infinite Prompts

The PWA starts with curated tensions and cross-domain vehicles linked through abstract mechanisms in app/creativity.mjs. In all local model modes, the compiled Kotlin engine ranks associations and supplies the synthesis contract. The existing procedural grammar stays available without a build or model. The remote domain supplies hidden mechanics, not required objects or imagery. The exact visual style suffix remains unchanged.

Successful generated premises are linked to their selected pair and bridges in local storage (up to 1,000 distinct cores). The app ranks by the least-used observed-pair tier first; within that tier, current explicit votes on generated cores adjust conceptual and lexical sampling weights. Cleared or reversed votes retract their old influence. A 20% uniform exploration branch and strictly positive weights preserve variety. Favorites are independent. Failed model generation does not credit a pair; no claim is made that an LFM response actually expresses the requested relationship.

## Build and reuse

```sh
npm run build:creativity
python3 serve.py
```

This builds app/creativity-runtime/ (ignored generated output); the existing full build includes the same runtime before the site-size guard. The build bootstraps checksum-pinned Gradle 8.10.2 and uses Kotlin 2.1.21. Java 17 and network access for build dependencies are required. The model-free grammar needs neither. To verify JVM tests, Wasm compilation and the real JS adapter, run `python3 scripts/creativity.py build --test` followed by `node --test creativity/tests/browser.test.mjs`. See [library README](../creativity/README.md) for API and Maven local usage.

## Evaluation

Use repeated independent image samples to assess conceptual variety and emotional coherence. Measure pair reuse separately from aesthetic ratings. Test real embeddings only with a declared shared model and compare against the graph-only baseline. A graph scoring test does not establish improved creative output; actual LFM and external image-generator verification are still required.
