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

The generator selects a family, production and lexical alternatives through an injectable random function, expands placeholders, normalizes whitespace, capitalizes the first character, adds a period and returns core, family and full prompt. Expansion rejects depth greater than eight. It tries at most 100 candidates against exact-string exclusions. The UI retries with only the 20 newest recent cores while retaining all explicit dislikes; if no eligible premise remains it reports an error without sending.

The expansion function is recursive; the current production graph is bounded and contains no self-referential cycle. The engine has no general semantic compatibility checker, grammar checker or image-based ranking. Explicit ratings personalize candidate selection using the local lexical preference scorer described below. Lexical roles are handcrafted constraints, not evidence of semantic understanding. Exact deduplication does not guarantee semantic novelty or infinite unique outputs.

## Structural bisociation

All local model modes use the shared Kotlin graph engine to select remote, structurally linked concepts before synthesis. The procedural grammar remains an independent fallback and generation mode. See [structural bisociation](CREATIVITY.md) for scoring, provenance and evaluation.

## Preference learning

Plus and minus record independent, reversible votes on the exact trimmed premise. The star is a bookmark, not a vote. [feedback.mjs](../app/feedback.mjs) maintains one vote per rated core. It rebuilds signed word and adjacent content-word-pair associations from the current ratings, excludes common function words and smooths each association by adding two to the observation count. Unseen features score zero; each candidate's score averages its feature associations. This reduces the influence of sparse evidence and length.

With feedback, the grammar generates up to six distinct eligible candidates within its existing 100-attempt bound. It selects the first random candidate on 20% of calls (exploration); otherwise it chooses the highest-scoring candidate, breaking ties randomly. Without feedback it retains the original single-candidate behavior. An explicit family selection still restricts the pool. Likes favor related vocabulary, dislikes penalize it, and exact disliked premises remain excluded. Hybrid seeds use the same scorer. This is an online lexical preference heuristic, not semantic understanding or a guarantee of aesthetic improvement. LFM receives explicit examples separately; see [local model](LOCAL_MODEL.md).

## Artistic evaluation

Hold image-generator model, settings and suffix constant; vary seeds. Compare subject category, scale, environment, composition and metaphor. Favor premises whose outputs differ substantially while retaining a shared conceptual or emotional identity. Reject predictable visual stereotypes, unintelligible sentences and imagery that merely illustrates the premise. A five-distinct-interpretation thought experiment is a proposed manual heuristic, not implemented automated scoring.

Use the [blind artistic study and download evidence workflow](ART_EVALUATION.md) to record fixed image settings, collect matched outputs, assess them blindly, and optionally measure CLIP proxies. Attributed native guest downloads provide a separate positive learning signal, with explicit dislikes taking precedence. Expand conceptual mechanisms and clause structures before adding synonyms. Check placeholder agreement in all containing productions and run regression tests after editing the grammar.

Native image review uses the existing orb anchor and composer-coordinate hit test. After a deliberate drop on a visible generated image, the anchored text pill and +/− actions allow a local signed review. A user-confirmed dispatch is required before learning; the provider/resource fingerprint is not proof of image contents. Direct premise votes retain precedence over photo-majority labels and reasons condition inference rather than weights. Clear, revise or undo the last feedback change across restarts. The help strip reserves a stable viewport outside website controls.
