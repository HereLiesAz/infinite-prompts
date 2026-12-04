# Artistic design and grammar

## Objective

Generate premises for painting references, not descriptions of paintings. Conceptual meaning should be specific enough to establish a recognizable emotional relationship while visual interpretation remains open enough to yield substantially different imagery.

Original precedents:

- An ancient surrealist sculpture from the future.
- The completely avoidable, self-absorbed way that humanity went extinct.
- The surreal form of a degenerative mental disease, personified as the grotesque nightmare of the person it crippled.

Contradiction is one possible mechanism, not a requirement. The preferred emotional register includes quiet devastation at relinquished aspirations or unrealized potential, not necessarily physical destruction. Absurdism, deconstruction and symbolic imbalance are tendencies rather than compulsory ingredients.

The third precedent uses embodiment language, but new premises should not habitually prescribe a shape, appearance or visual metaphor. Avoid words whose dominant visual associations collapse the diversity of possible results. Avoid empty abstractions and familiar aphorisms. A specific unresolved premise should compel the image model to invent a visual solution rather than describe one explicitly.

The invariant style suffix is:

> Monochromatic, minimalistic dark dramatic lighting, nearly silhouetted with an emotionally charged composition.

The premise establishes meaning; the suffix establishes the visual register. Neither a single sentence template nor an obligatory contradiction adequately captures all three original examples.

## Procedural engine

[app/grammar.mjs](../app/grammar.mjs) defines lexical alternatives grouped by conceptual role and a bounded recursive expansion function. Lexical roles include intentions, actions, losses, qualifications, transformations, outcomes, qualities, practices, temporal relationships, unnamed entities, beliefs and relative clauses.

| Family | Intended mechanism |
| --- | --- |
| consequence | An action or intention creates an unexpected cost. |
| reversal | A quality or expectation acquires an unexpected function. |
| complicity | Collective behavior normalizes an undesirable result. |
| epistemic | Understanding or recognition arrives under adverse conditions. |
| absurdity | Disproportionate necessity follows from a reasonable premise. |
| renunciation | Something worthwhile becomes impractical or unaffordable. |
| displacement | Meaning changes under different circumstances. |
| estrangement | Ordinary assumptions become unfamiliar. |
| nested | Another production is expanded with an additional clause. |

The generator selects a family, production and lexical alternatives through an injectable random function, expands placeholders, normalizes whitespace, capitalizes the first character, adds a period and returns core, family and full prompt. Expansion rejects depth greater than eight. It tries at most 100 candidates against exact-string exclusions. The UI retries with only the first 20 exclusions when the full list cannot be satisfied.

The expansion function is recursive; the current production graph is bounded and contains no self-referential cycle. The engine has no general semantic compatibility checker, learned weighting, grammar checker or image-based ranking. Lexical roles are handcrafted constraints, not evidence of semantic understanding. Exact deduplication does not guarantee semantic novelty or infinite unique outputs.

## Artistic evaluation

Hold image-generator model, settings and suffix constant; vary seeds. Compare subject category, scale, environment, composition and metaphor. Favor premises whose outputs differ substantially while retaining a shared conceptual or emotional identity. Reject predictable visual stereotypes, unintelligible sentences and imagery that merely illustrates the premise. A five-distinct-interpretation thought experiment is a proposed manual heuristic, not implemented automated scoring.

Keep accepted and rejected cores; record image-generator settings separately. The app does not store those evaluation details or automatically assess image results. Expand conceptual mechanisms and clause structures before adding synonyms. Check placeholder agreement in all containing productions and run regression tests after editing the grammar.
