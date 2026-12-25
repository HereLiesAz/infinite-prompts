# Datasets

Concept and word data used by the creativity module lives in [creativity/data/](../creativity/data/). [creativity/data/NOTICE.md](../creativity/data/NOTICE.md) is the authoritative source and license notice for every dataset; this page summarizes status and how each file is used. The same data ships in the otherwise skill.

| File | Origin | Terms | Status in the app |
| --- | --- | --- | --- |
| `library.tsv` | Authored (160 mechanisms, 60 tensions, 167 domain vehicles) | Project's own | Mechanisms and vehicles join the image-premise pool. The 60 generic tensions are held out of it (they suit the text modes). |
| `app-concepts.tsv` | Authored: the app's 16 tensions and 24 vehicles, ids frozen | Project's own | Anchors of the image-premise pool. Added links to library mechanisms are author judgment. |
| `definitions.tsv` | Authored one-line mechanism definitions | Project's own | Mechanism meanings in every prompt (PWA image instruction included); explorer tooltips later. |
| `lexicon.tsv` | Open English WordNet 2024 (CC BY 4.0, Princeton notice) and VerbNet 3.4 | See NOTICE.md; attribution required | Not loaded by any app client; the skill and tests use it for lexical material in text-mode prompts. |
| `norms.tsv` | wordfreq Zipf frequencies, 38,382 words | CC BY-SA 4.0 (attribution in NOTICE.md); keep the file under that license | Not loaded by any app client; the skill orders lexical words by familiarity with it. |
| `idioms.tsv` | IdiomKB (4,002 idioms, model-written meanings) plus 12 MAGPIE idioms, with MiniLM cosines to each mechanism | IdiomKB states no license; MAGPIE CC BY 4.0; see "Licensing choices on record" | Not loaded by any app client; the skill and tests use it for the "Idioms" block of the two writing modes. |
| skill `vectors.tsv` | all-MiniLM-L6-v2 (Apache-2.0) embeddings of every library and app concept id; built into the skill, not stored in the repo | Apache-2.0 model; vectors.json records the weights' digest and whether they are the pinned file | Cosine term for the skill's ranking. |
| `swow/edges.tsv` | SWOW-EN18, top 20 responses per cue (De Deyne et al. 2019) | CC BY-NC-ND 3.0; see "Licensing choices on record" | Association chains in the concept explorer (copied to the site as `creativity-runtime/data/swow-edges.tsv`, fetched only when the explorer shows a pair) and remoteness. |
| `swow-words.tsv` | Authored cue-word choices; the 40 app concepts added by hand | Project's own | Maps concepts to SWOW words. |

All datasets of the creativity redesign are now present; only the SWOW edges are in the site bundle (8.0 MB, for the explorer); idioms and norms stay in the repository.

## Licensing choices on record

- **SWOW-EN18** (De Deyne et al. 2019) is CC BY-NC-ND 3.0: non-commercial, no adaptations without permission, not to be passed on without the authors' permission. The bundled graph is a pruned adaptation. It is used on the project owner's stated permission to reuse the data for research. This repository and its Pages site are public, so shipping it is a redistribution decision the project owner made knowingly. The app is non-commercial. If the permission does not cover public redistribution, remove `creativity/data/swow/` and the explorer degrades to unknown remoteness.
- **IdiomKB** states no license; treat as research use only. The project owner chose to ship it. Remove `idioms.tsv` if the authors object.
- **wordfreq** frequencies are CC BY-SA 4.0: the derived norms file stays CC BY-SA 4.0 with attribution.

## Regenerating

`python3 scripts/creativity_data.py` rebuilds `app/creativity-data.mjs` (the catalog the PWA and the encoder read). `tests/test_creativity_data.py` fails when it is stale. After any change to concept ids the embedding catalog is rebuilt by `npm run build:creativity`.

## Catalog rules

- Existing concept ids are frozen; stored history refers to them (`tests/fixtures/creativity-legacy-ids.json`).
- The library's `hysteresis` mechanism is named `hysteresis (mechanism)` because the app already has a vehicle called `hysteresis`.
- Library ids use underscores; the encoder reads them as words.
