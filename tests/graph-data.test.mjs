import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {OUT, conceptRowsText, definitionsText} from '../scripts/graph_data.mjs';
import {CONCEPT_ROWS} from '../app/creativity-data.mjs';
import {selectAssociation} from '../app/creativity.mjs';

const read = name => readFileSync(new URL(name, OUT), 'utf8');

test('the JVM catalog files match the generated concept data (run scripts/graph_data.mjs)', () => {
  assert.equal(read('concept-rows.tsv'), conceptRowsText());
  assert.equal(read('definitions.tsv'), definitionsText());
});

test('the committed vector catalog covers exactly the non-mechanism concepts, pinned and unit length', () => {
  const meta = JSON.parse(read('embeddings.json'));
  assert.equal(meta.model, 'sentence-transformers/all-MiniLM-L6-v2');
  assert.equal(meta.revision, '8b3219a92973c328a8e22fadcfa821b5dc75636a');
  assert.equal(meta.dimension, 384);
  assert.equal(meta.pinnedWeights, true);
  const want = CONCEPT_ROWS.map(x => x.split('\t')).filter(x => x[1] !== 'MECHANISM_BRIDGE').map(x => x[0]);
  const rows = read('embeddings.tsv').split('\n').filter(Boolean).map(x => x.split('\t'));
  assert.deepEqual(rows.map(x => x[0]).sort(), [...want].sort(), 'concept catalog changed: rebuild the vectors with scripts/embeddings.py and rerun scripts/graph_data.mjs --embeddings');
  for (const [, raw] of rows) {
    const values = raw.split(',').map(Number);
    assert.equal(values.length, 384);
    assert.ok(Math.abs(values.reduce((s, x) => s + x * x, 0) - 1) < 0.001);
  }
});

test('the selection golden still equals the JavaScript selection', () => {
  const golden = JSON.parse(readFileSync(new URL('./fixtures/graph-select-golden.json', import.meta.url), 'utf8'));
  for (const c of golden.cases) {
    const draws = [...c.draws];
    const picked = selectAssociation(golden.ranked, c.history, c.ratings, () => draws.shift());
    assert.deepEqual({anchor: picked.anchor, remote: picked.remote}, c.picked, c.name);
  }
});
