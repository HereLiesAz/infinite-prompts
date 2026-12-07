// Generates tests/fixtures/graph-select-golden.json: the JavaScript selection (app/creativity.mjs) replayed on fixed
// ranked lists, histories, ratings and draw sequences. shared/GraphModesTest replays it in Kotlin.
import {writeFileSync} from 'node:fs';
import {selectAssociation} from '../app/creativity.mjs';

const gap = (anchor, remote, novelty, observed, bridges) => ({anchor, remote, novelty, observed, bridges});
export const ranked = [
  gap('t1', 'v1', 1.9, 0, ['threshold']),
  gap('t1', 'v2', 1.4, 0, ['threshold', 'feedback_loop']),
  gap('t2', 'v1', 1.1, 0, ['feedback_loop']),
  gap('t2', 'v3', 0.04, 0, ['scarcity']),
  gap('t3', 'v2', 2.2, 1, ['threshold']),
  gap('t3', 'v3', 1.7, 2, ['scarcity']),
];
const row = (core, anchor, remote, bridges) => ({core, anchor, remote, bridges});
const history = [row('c1', 't1', 'v1', ['threshold']), row('c2', 't3', 'v2', ['threshold']), row('c3', 't2', 'v1', ['feedback_loop'])];
const cases = [
  {name: 'exploration branch picks by the second draw', history: [], ratings: [], draws: [0.1, 0.0]},
  {name: 'exploration branch, last index', history: [], ratings: [], draws: [0.19, 0.999]},
  {name: 'weighted branch, no evidence, low ticket', history: [], ratings: [], draws: [0.5, 0.0]},
  {name: 'weighted branch, no evidence, high ticket', history: [], ratings: [], draws: [0.5, 0.97]},
  {name: 'liked history raises its concepts', history, ratings: [{core: 'c1', vote: 1}, {core: 'c3', vote: 1}], draws: [0.9, 0.5]},
  {name: 'disliked history lowers its concepts', history, ratings: [{core: 'c1', vote: -1}, {core: 'c3', vote: -1}], draws: [0.9, 0.5]},
  {name: 'lexical preference on rated text only', history: [], ratings: [{core: 't1 v2 threshold', vote: 1}], draws: [0.4, 0.3]},
  {name: 'mixed votes', history, ratings: [{core: 'c1', vote: 1}, {core: 'c2', vote: -1}], draws: [0.25, 0.8]},
].map(c => {
  const draws = [...c.draws];
  const picked = selectAssociation(ranked, c.history, c.ratings, () => draws.shift());
  return {...c, picked: {anchor: picked.anchor, remote: picked.remote}};
});
writeFileSync(new URL('../tests/fixtures/graph-select-golden.json', import.meta.url), JSON.stringify({ranked, cases}, null, 1) + '\n');
