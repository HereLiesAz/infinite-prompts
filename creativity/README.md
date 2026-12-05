# Creativity KMP

Dependency-free graph algorithms and model-neutral synthesis contracts in commonMain. Import this directory as a Gradle composite build or run `gradle -p creativity publishToMavenLocal` with Gradle 8.10.2 and JDK 17. The Maven coordinates are `com.hereliesaz:creativity:0.1.0`; nothing is published to a remote registry. JVM is usable from Android (the library uses no Android or JVM-specific APIs), desktop JVM, Kotlin/JS and Kotlin/Wasm. Native targets can be added by consumers; no iOS binary is currently built. Kotlin version is pinned in build.gradle.kts.

```kotlin
val graph = BisociativeGraph()
graph.addNode(ConceptNode("loss of trust", NodeRole.PROBLEM_TENSION, "social"))
graph.addNode(ConceptNode("immune tolerance", NodeRole.DOMAIN_VEHICLE, "immunology"))
graph.addNode(ConceptNode("threshold", NodeRole.MECHANISM_BRIDGE))
graph.linkMechanism("loss of trust", "threshold")
graph.linkMechanism("immune tolerance", "threshold")
val gap = graph.findStructuralGaps("loss of trust", NodeRole.DOMAIN_VEHICLE).first()
val request = synthesisPrompt(gap, SynthesisMode.PROBLEM_SOLVING)
```

Import `com.hereliesaz.creativity.*`. Add curated nodes, explicit structural links, and independently measured co-occurrences; optionally supply genuine vectors from one embedding model. Ingest local text with a caller-provided tokenizer or the simple English fallback. For untyped corpus exploration use `requireBridge=false`, then validate proposed mechanisms rather than treating co-occurrence as causation. Default gap queries require an explicit shared mechanism and zero observed co-occurrences. Export GEXF for Gephi/Cytoscape, or use concepts and deterministic weighted community labels in a caller-owned visualizer.

Synthesis modes cover problem solving, rhetorical reframing (caller-selected device), creative writing and abstract image premises. The library returns instructions; the caller owns model invocation, credentials, data access, and output evaluation. No fake embeddings, provider-specific client, automatic network calls or graph canvas are bundled in the generic library. Infinite Prompts supplies genuine vectors from a separate build-only MiniLM encoder.

Run `python3 scripts/creativity.py build --test` from the repository root to verify the shared JVM tests, compile the Wasm target and produce the browser ES module. The same Kotlin ranking code is called by Infinite Prompts; there is no duplicated JavaScript graph engine. See [architecture](../docs/CREATIVITY.md).

`ConceptRows.parse(text)` validates concept row files and names the offending line; it is exported to JS as `parseConceptRows`. Data files used by the app are in [data/](data/) (see [datasets](../docs/DATASETS.md)); `LibraryParityTest` checks the library ranks as the otherwise skill recorded.
