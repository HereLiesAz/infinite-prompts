---
name: "otherwise"
description: Find unexpected but structurally grounded connections between a problem and a distant domain. Ranks cross-domain "structural gap" pairs from a typed concept graph, using a bundled library of problem archetypes, domain vehicles and shared mechanisms (threshold, feedback loop, buffering, bottleneck and more), optional bundled semantic vectors and word-association remoteness, picks the next pair the way the Infinite Prompts app does (least-used first, steered by votes), and builds synthesis prompts for problem solving, rhetorical reframing, creative writing or image premises. Use whenever the user wants novel analogies, bisociation, lateral thinking, an unexpected angle, a metaphor from another field, a cross-domain comparison ("what is this like elsewhere?", "what could ecology or finance teach us?"), a reframe of a stuck problem, a non-obvious pitch opener, or a fresh story or image premise, even if they never say "bisociation".
---

# Otherwise (creativity bisociation)

Built from the `creativity/` Kotlin module of HereLiesAz/infinite-prompts, compiled to a JS ES module: the same engine the Infinite Prompts app calls. Ranking, validation, remoteness and prompt text come from that runtime and are deterministic and local. The skill returns evidence and instructions; you, Claude, do the synthesis. Nothing here calls a network service or a model.

## Bundle layout

~~~
otherwise/
  SKILL.md
  runtime/index.mjs          re-exports the compiled Kotlin entry (plus its sibling .mjs files)
  runtime/app/               the app's selection rule, copied from the repo at build (creativity.mjs, creativity-data.mjs, feedback.mjs)
  scripts/rank.mjs           JSON in, ranked pairs out; also --prompt
  scripts/select.mjs         pick the next pair the app's way; keep history and votes in files
  scripts/swowgraph.mjs      association chain / nearest words (path, near); also builds a graph from SWOW files you supply
  scripts/assoc.mjs          remoteness check from a full word-association file you supply (not bundled)
  scripts/rank.test.mjs      regression test for all of the above
  scripts/build_*.py         rebuild lexicon.tsv, idioms.tsv, norms.tsv (build-time only)
  references/library.tsv     387 general rows: 160 mechanism bridges, 60 tension archetypes, 167 domain vehicles
  references/concepts.md     readable taxonomy of the library; read it to pick bridges and vehicles
  references/definitions.tsv one-line meaning of every mechanism (shown in prompts)
  references/lexicon.tsv     WordNet terms and VerbNet verbs per mechanism
  references/idioms.tsv      4,002 idioms with their three nearest mechanisms (embedding cosine)
  references/norms.tsv       Zipf word frequencies, 38,382 words
  references/vectors.tsv     MiniLM vectors for every library and app concept; vectors.json says how they were made
  references/swow/edges.tsv  association graph derived from SWOW-EN18; swow-words.tsv gives each concept's cue word
  references/NOTICE.md       sources, licenses, what is deliberately not bundled
~~~

## Start from the library

Most requests need no hand-built graph. Read `references/concepts.md`, then write only the user's own tension row(s), choosing bridges from the taxonomy there. Run with the library merged in and scoped to your tension:

~~~sh
echo '{"rows":["signups\tPROBLEM_TENSION\tvolunteering\tsynchronization|buffering"]}' | node scripts/rank.mjs --library --anchors signups
~~~

Or skip the custom row and use an archetype id (e.g. `--anchors surge_then_lull`) when the problem has a recognizable shape. Library vehicles are broad on purpose; add the user's own vehicles as rows when they name a domain. A row you supply replaces a library row with the same id. Without `--anchors`, every library tension is ranked and the output is long.

## Procedure

1. Build the graph rows from the user's material.
   - Row format: exactly four tab-separated fields: `id<TAB>ROLE<TAB>domain<TAB>bridge1|bridge2`. Roles: `PROBLEM_TENSION`, `DOMAIN_VEHICLE`, `MECHANISM_BRIDGE`. Ids are unique.
   - A bridge is an explicit abstract mechanism (e.g. "threshold") that you judge both concepts genuinely share. A shared word is not a bridge. Every bridge named must also exist as its own `MECHANISM_BRIDGE` row (domain and bridges empty); `rank.mjs` adds missing ones itself and lists them on stderr, so check that list for typos.
   - Write tabs as `\t` escapes in JSON; literal tabs make it invalid. Minimal graph:

~~~json
{"rows":["t1\tPROBLEM_TENSION\tsignups\tthreshold",
         "v1\tDOMAIN_VEHICLE\tbiology\tthreshold",
         "threshold\tMECHANISM_BRIDGE\t\t"]}
~~~

2. Optional evidence, each a flag on `rank.mjs`:
   - `--vectors`: use the bundled MiniLM vectors for every concept that has one, adding a cosine distance to novelty. Concepts you add yourself have no vector, so their pairs get no cosine (unknown, not zero). To use your own vectors instead pass `"embeddings":["id<TAB>v1,v2,..."]` from one real encoder; never invent vectors.
   - `--swow`: append `swow_hops` and `swow_cost`, the cheapest chain through the bundled association graph between the two concepts' cue words (cost is the sum of -ln strength, so higher is more remote). Words come from `"words":{"id":"word"}` in the JSON, else `references/swow-words.tsv`, else the id itself; give your own tension a plain single word the same way.
   - `--remote-weight W` (try 0.25): add W x remoteness to novelty, where remoteness is that cost scaled 0 to 1 between the 10th and 90th percentile of the tension's candidates. Default 0, which leaves scores unchanged. Pairs with no cost add nothing.
   - `--history FILE`: pairs already used (see step 5) count as observed and are penalized. Or pass `"observations":["anchor<TAB>remote"]` directly.
3. Run from the skill directory:

~~~sh
echo '{"rows":[...]}' | node scripts/rank.mjs --library --anchors signups --vectors --swow
~~~

   Malformed input exits non-zero with a one-line reason that names the offending line; fix the rows and rerun.
4. Output lines: `anchor<TAB>remote<TAB>novelty<TAB>observed<TAB>bridges<TAB>cosine`, plus `swow_hops<TAB>swow_cost` with `--swow`. Novelty can rank a used pair above an unused one, so with `--history` take the top line only among those with the smallest `observed` (field 4), or let step 5 choose; the least-used pairs come first. Among near-ties in novelty, prefer the higher swow_cost, since a real mechanism between associatively distant concepts is the point.
5. Optionally pick the pair the way the app does instead of taking the top line. Only the least-used pairs are candidates; inside that tier the weight is novelty, nudged by votes on earlier premises that used the same concepts; one pick in five is uniform over the tier. Every candidate keeps a chance, so the same top pair is not served every time.

~~~sh
node scripts/rank.mjs --library --anchors signups --history h.json < in.json | node scripts/select.mjs pick --history h.json --ratings r.json
node scripts/select.mjs record --history h.json --core "the premise you wrote" --anchor signups --remote coral_bleaching --bridges "threshold|hysteresis"
node scripts/select.mjs vote --ratings r.json --core "the premise you wrote" --vote 1     # -1 dislike, 0 clears
~~~

   History and ratings are plain JSON files in a place the user chooses; the skill keeps nothing between runs on its own. Record a pair only after a premise was actually written from it. Votes are reversible: changing or clearing one removes its influence.
6. Build the synthesis prompt:

~~~sh
node scripts/rank.mjs --prompt MODE ANCHOR REMOTE "bridge1|bridge2" [DEVICE] [--norms references/norms.tsv] [--idiom-min 0.4]
~~~

   MODE is `PROBLEM_SOLVING`, `RHETORICAL_REFRAME`, `CREATIVE_WRITING` or `IMAGE_PREMISE`; DEVICE (default chiasmus) applies to reframing. The output is the instruction plus anchor, remote domain and shared mechanisms, then reference blocks (at most four mechanisms): "Mechanism meanings" for every mode; for the three text modes "Lexical material" (WordNet terms and VerbNet verbs; `--norms` puts the most familiar words first, any `word<TAB>number` file works); for creative writing and reframing "Idioms" (IdiomKB, up to four per mechanism at cosine 0.4 or more; matching is by embedding and noisy, so use an idiom only when it truly fits). **Image premises get the meanings only**: their instruction forbids requiring either domain's vocabulary or imagery, so no word lists or idioms are added. Follow the output as written.
7. Optional remoteness check for one pair, by concept id or word:

~~~sh
node scripts/swowgraph.mjs path bundled surge_then_lull mast_seeding   # hops, cost, chain of words
node scripts/swowgraph.mjs near bundled forest 10
~~~

   Words must be among SWOW's roughly 12,000 cues and their common responses. Only the 20 strongest responses per cue are stored, so "no path" means no path through those edges, not none in the full data. To check against a full SWOW file or rebuild the graph: `node scripts/swowgraph.mjs build strength.SWOW-EN.R123.*.csv OUT_DIR --r1 strength.SWOW-EN.R1.*.csv --cues cueStats.SWOW-EN.R123.*.csv --responses responseStats.SWOW-EN.*.csv`, then pass `OUT_DIR` in place of `bundled`. `scripts/assoc.mjs FILE WORD1 WORD2 ...` gives direct strength and association-vector cosine from a full strength file.

## Rules

- Novelty is a heuristic, not a probability. A zero co-occurrence count means "not observed in the supplied data", not "unprecedented". Word association measures lay semantic distance, not whether a mechanism is real.
- Validate any proposed mechanism before presenting it as fact.
- Do not call network services or embedding APIs from this skill.
- Licenses differ by dataset (SWOW is CC BY-NC-ND, non-commercial; IdiomKB states no license; norms are CC BY-SA). Read `references/NOTICE.md` before passing the bundle on.

## Rebuilding

Repo-only. From the infinite-prompts repo root (JDK 17 or 21, network): `python3 scripts/creativity_skill.py build --output build/otherwise --archive otherwise.skill` compiles the runtime from `creativity/`, copies the data and the app's selection rule, encodes the vectors and writes the archive. If the pinned encoder host is unreachable, pass `--encoder-dir DIR` with `model.onnx` and `tokenizer.json` of all-MiniLM-L6-v2; `vectors.json` then records whether the weights are the repository's pinned file. `node scripts/rank.test.mjs` is the regression test.
