# Notice

Status in this repository: `library.tsv`, `definitions.tsv`, `app-concepts.tsv` and `swow-words.tsv` are the project's own authored data; `lexicon.tsv` is derived as described below. `norms.tsv` and `swow/edges.tsv` (the SWOW graph; `nodes.tsv` is not carried) are present; `idioms.tsv` is present. IdiomKB states no license; it ships on the project owner's decision (docs/DATASETS.md). See docs/DATASETS.md for the licensing choices the project owner made on record.

`lexicon.tsv` is derived from:

- **Open English WordNet 2024 edition** (en-word.net; McCrae, J. P., Rademaker, A., Bond, F., Rudnicka, E., & Fellbaum, C. (2019). English WordNet 2019: an open-source WordNet for English. GWC 2019). A fork of Princeton WordNet licensed CC BY 4.0, which carries forward Princeton's WordNet 3.0 copyright notice: "WordNet Copyright 2006 by Princeton University. All rights reserved." Synonyms and direct hyponyms of hand-chosen synsets.
- **VerbNet 3.4**, University of Colorado Boulder (github.com/cu-clear/verbnet). Hand-picked verb classes and their members. Cite Kipper-Schuler (2006) when describing work built on it.

Check each license before redistributing this bundle outside your own use.

**Small World of Words, SWOW-EN18** (De Deyne, S., Navarro, D. J., Perfors, A., Brysbaert, M., & Storms, G. (2019). The "Small World of Words" English word association norms for over 12,000 cue words. Behavior Research Methods, 51, 987-1006. https://doi.org/10.3758/s13428-018-1115-7). Licensed CC BY-NC-ND 3.0: non-commercial use only, no adaptations without permission. `references/swow/` is an adaptation: the 20 strongest R123 responses per cue (244,242 edges, 24,907 words) with R1 strengths and cue and response statistics. It is bundled on the skill owner's stated permission to reuse the data for research. Anyone receiving this bundle is bound by the same terms; do not use it commercially or pass it on without the authors' permission. The full SWOW files are not bundled.

**`norms.tsv`** holds Zipf word frequencies (log10 occurrences per billion words) for 38,382 words: the lexicon words, the lowercase SWOW vocabulary and wordfreq's 30,000 most common English words, computed with the `wordfreq` package (Speer, R. 2022, Zenodo 10.5281/zenodo.7199437; code Apache-2.0, data CC BY-SA 4.0, drawn from Wikipedia, subtitles, news, books, web text and social media). Regenerate with `scripts/build_norms.py`. It is a frequency proxy for familiarity, not concreteness, and not COCA or ELP.

**`idioms.tsv`** holds the English idioms and meanings from IdiomKB (Wang, S. et al., 2024, "Translate Meanings, Not Just Words: IdiomKB's Role in Optimizing Idiomatic Translation with Language Models", AAAI 2024; github.com/lishuang-w/IdiomKB), found through the Idioms Research inventory (Flor, Liu & Feldman 2025, github.com/maafiah/IdiomsResearch). The IdiomKB repository states no license, so treat the file as for research use only and check with the authors before redistributing it. The bridge columns are cosines from `sentence-transformers/all-MiniLM-L6-v2` between each idiom's text and each mechanism definition; they are noisy. Meanings in IdiomKB are model-written, not from a dictionary. A few idioms (12) come from **MAGPIE** (Haagsma, H., Bos, J. & Nissim, M. 2020, LREC; github.com/hslh/magpie-corpus, CC BY 4.0) and have no meaning text; MAGPIE's other idioms already appear in IdiomKB. Regenerate with `scripts/build_idioms.py`.

Not bundled and not used: COCA and other english-corpora.org data (licensed) and the English Lexicon Project (elexicon.wustl.edu). Both were unreachable from the build environment. See `--norms` in SKILL.md for importing your own export of them.

The choice of synsets and classes is author judgment; the words are mechanical lookups of those choices.
