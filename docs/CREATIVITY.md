# Structural bisociation

## Source and scope

The supplied saved Google AI Mode conversation describes typed concept graphs, co-occurrence, structural holes, cross-domain analogies, optional semantic vectors, and model synthesis for problem solving, rhetorical reframing and writing. Its Kotlin prototype illustrates those interfaces but its placeholder hash tokenizer is not a semantic encoder. This implementation deliberately distinguishes observed frequency, curated mechanisms and actual optional embeddings. No claim is made that a missing edge proves an unprecedented connection in the world.

## Shared engine

[creativity/](../creativity/) is an independent Kotlin Multiplatform Gradle module. Common code stores typed nodes, records weighted undirected co-occurrences, ingests a sliding window of caller-tokenized text, computes deterministic weighted label-propagation communities, finds structural gaps, exports GEXF, and provides four model-neutral synthesis instructions. The app's JS boundary exports ranking, the image synthesis instruction, and `synthesisInstructionFor`/`synthesisPromptFor` for all four modes (mode names are `SynthesisMode` constants). JVM, JS and Wasm targets are configured; Android can consume the JVM variant. No hosted artifact, native target or model client is supplied by the generic Kotlin module. The Infinite Prompts build supplies actual vectors through the JS boundary.

A bridge is an explicitly typed MECHANISM_BRIDGE node attached to two candidate concepts. It is not merely a shared token. Default gap ranking requires one or more shared bridges, excludes pairs with observed edges, and excludes known same-domain pairs. Corpus exploration can relax bridge requirements without claiming a valid analogy. When genuine compatible embeddings are provided, cosine distance contributes to novelty. Missing or invalid vectors contribute nothing.

Novelty = 1/(1+observed co-occurrence) + 0.5 for domain/community separation + 0.5 times optional cosine distance + 0.1 times the number of shared mechanisms (capped at three). This is a heuristic score, not calibrated probability. The default untyped tokenizer is intentionally simple English; pass a lemmatizer/tokenizer for other corpora. Label propagation is not Louvain and GEXF export is not an interactive canvas.

## Infinite Prompts

The PWA starts with 16 curated tensions and 191 cross-domain vehicles (24 curated, 167 from the otherwise library) linked through 166 abstract mechanisms. The catalog is data in [creativity/data/](../creativity/data/), compiled into app/creativity-data.mjs by scripts/creativity_data.py (see [datasets](DATASETS.md)); app/creativity.mjs adapts it. The library's 60 generic tensions are not in this pool. In all local model modes, the compiled Kotlin engine ranks associations and supplies the synthesis contract. The existing procedural grammar stays available without a build or model. The remote domain supplies hidden mechanics, not required objects or imagery. The exact visual style suffix remains unchanged.

Successful generated premises are linked to their selected pair and bridges in local storage (up to 1,000 distinct cores). The app ranks by the least-used observed-pair tier first; within that tier, current explicit votes on generated cores adjust conceptual and lexical sampling weights. Cleared or reversed votes retract their old influence. A 20% uniform exploration branch and strictly positive weights preserve variety. Favorites are independent. Failed model generation does not credit a pair; no claim is made that an LFM response actually expresses the requested relationship.

## Prompt context

`PromptContext` (creativity/commonMain) adds reference text after a prompt's evidence: a "Mechanism meanings" block from `creativity/data/definitions.tsv` for every mode, and for the text modes (problem solving, reframing, creative writing) a "Lexical material" block of WordNet terms and VerbNet verbs per shared mechanism, most familiar first when word norms (`norms.tsv`, Zipf frequency) are supplied. The two writing modes (creative writing, rhetorical reframe) also get an "Idioms" block: for each mechanism up to four IdiomKB idioms whose embedding cosine to the mechanism is at least 0.4, best first (`idioms.tsv`; the match is noisy and the prompt says so). Image premises get meanings only, never word lists or idioms: their instruction forbids requiring either domain's vocabulary, and Kotlin enforces it. At most four mechanisms are described. Without a context the prompt is byte-identical to before. The PWA appends the meanings to the image instruction (`withMeanings` in app/creativity.mjs); it does not load the lexicon or norms. JS exports: `synthesisContextFor`, `synthesisPromptWithContext`.

## Associative remoteness

`AssociationGraph` (creativity/commonMain) loads word-association edges (the bundled SWOW-EN18 top-20 responses per cue, `creativity/data/swow/edges.tsv`, 244,242 edges, 24,907 words) and finds the cheapest chain between two words, where a chain's cost is the sum of -ln(strength) over its edges and associations count both ways. A higher cost means a more remote pair. `associationCosts` turns the app's concept ids into cue words (`creativity/data/swow-words.tsv`; the 40 app concepts were added by hand) and returns one cost per tension x vehicle. It also provides nearest associates and the response-vector cosine of two words. Kotlin reproduces the skill's `swowlib.mjs` chains and costs on the golden pairs (`SwowParityTest`).

`BisociativeGraph.setAssociativeCost` records a cost; `findStructuralGaps(remotenessWeight = w)` adds `w x remoteness` to novelty, where remoteness is the cost scaled to [0,1] between the 10th and 90th percentile of that tension's candidates. Pairs without a cost add nothing (unknown, never invented). The default weight is 0, so scores are byte-identical to before; the JS export `rankAssociations(rows, observations, embeddings, remoteness, weight)` appends the raw cost as a seventh output column. Word association measures lay semantic distance, not whether a mechanism is real; novelty only weights choices inside the least-used tier.

Cost distribution for the app pool (16 tensions x 191 vehicles = 3,056 pairs, all reachable; chain costs recomputed with the skill's JS): min 2.88, 10th percentile 7.86, median 9.89, 90th percentile 12.03, max 16.51. The weight stays 0 until this distribution and some sample pairs have been reviewed; the proposed value is 0.25 (at most a quarter point of novelty against 0.5 for domain separation).

## Semantic encoder

The build-only encoder in [scripts/embeddings.py](../scripts/embeddings.py) uses the official [all-MiniLM-L6-v2 ONNX checkpoint](https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2/tree/8b3219a92973c328a8e22fadcfa821b5dc75636a), pinned to revision 8b3219a92973c328a8e22fadcfa821b5dc75636a and the published model SHA-256. It reads the curated anchor and vehicle labels directly from the app catalog, runs real CPU inference, uses the exported sentence embeddings when present (otherwise attention-masked mean pooling of token embeddings), checks semantic similarity on independent sentences, and L2-normalizes the resulting 384-dimensional vectors. The tokenizer is revision-pinned and its digest is recorded. The encoder and its isolated Python dependencies are discarded after the build; the PWA receives only the generated vector table and provenance. User text and ratings are not encoded or uploaded. The application validates the catalog, normalization, revision and dimensions before passing it to the Kotlin engine. If the table is unavailable, local synthesis fails into the existing visible procedural fallback; missing embeddings are never invented. The standalone library still supports graph-only ranking with no vectors.

The build uses Python 3.12, a temporary virtual environment, pinned direct NumPy/ONNX Runtime/tokenizers wheels and network access to fetch the immutable encoder and dependencies. Transitive Python dependencies are not fully locked. The additional encoder weights do not count against the published site's size because they are not shipped.

## Interactive explorer

Open **Concept graph** below the prompt controls. The explorer calls the same compiled ranking as generation and displays one tension's candidate neighborhood (the selected remote concept plus the 23 most novel others) as a three-column graph: tension, shared mechanism, remote concept. Edges come from actual ranked bridge evidence, not an independent JS ranking. Select a tension/remote concept or activate a remote node by mouse, touch or keyboard. The active path, current cosine distance, heuristic novelty score, observed uses, and local generated prompts with their current ratings are shown. Inspect current prompt's association is enabled only for an exact recorded generated core. Graph-generated records now retain the selected encoder revision and distance; older records may lack these fields. The explorer is read-only, loads lazily, and never submits or generates images. It reports missing runtime data rather than manufacturing metrics. For the selected pair it also appends the cheapest word-association chain between the two concepts' cue words (`explainAssociation`, computed by the compiled `AssociationIndex` from `creativity-runtime/data/swow-edges.tsv`, fetched lazily and cached by the service worker) and shows each mechanism's definition as its tooltip. This is evidence only; it does not affect selection while the remoteness weight is 0.

## Build and reuse

```sh
npm run build:creativity
python3 serve.py
```

This builds app/creativity-runtime/ (ignored generated output); the existing full build includes the same runtime before the site-size guard. The build bootstraps checksum-pinned Gradle 8.10.2 and uses Kotlin 2.1.21. Java 17 or 21 and network access for build dependencies are required. The model-free grammar needs neither. To verify JVM tests, Wasm compilation and the real JS adapter, run `python3 scripts/creativity.py build --test` followed by `node --test creativity/tests/browser.test.mjs`. See [library README](../creativity/README.md) for API and Maven local usage.

## Evaluation

Use repeated independent image samples to assess conceptual variety and emotional coherence. Measure pair reuse separately from aesthetic ratings. Compare the real MiniLM-vector ranking against the graph-only baseline; real cosine distances do not establish creative merit. A graph scoring test does not establish improved creative output; actual LFM and external image-generator verification are still required.
