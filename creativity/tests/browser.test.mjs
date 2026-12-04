import test from 'node:test';
import assert from 'node:assert/strict';
import {rankAssociations,imageSynthesisInstruction} from '../../app/creativity-runtime/index.mjs';
import {CONCEPT_ROWS,nextAssociation,rememberAssociation,selectAssociation} from '../../app/creativity.mjs';

test('compiled Kotlin export ranks only eligible typed pairs and penalizes actual reuse',()=>{
  const rows=['loss\tPROBLEM_TENSION\thuman\tthreshold','thermal change\tDOMAIN_VEHICLE\tphysics\tthreshold','exclusion\tDOMAIN_VEHICLE\teconomics\tthreshold','same domain\tDOMAIN_VEHICLE\thuman\tthreshold','unbridged\tDOMAIN_VEHICLE\tlaw\t','threshold\tMECHANISM_BRIDGE\t\t'];
  const ranked=rankAssociations(rows,['loss\texclusion']).map(x=>x.split('\t'));
  assert.deepEqual(ranked.map(x=>x[1]),['thermal change','exclusion']);
  assert.equal(Number(ranked[0][3]),0);
  assert.equal(Number(ranked[1][3]),1);
  assert.equal(ranked[0][4],'threshold');
  assert.match(imageSynthesisInstruction(),/visually underdetermined/);
});
test('production adapter uses compiled graph, never immediately repeats a successful association',async()=>{
  assert.ok(CONCEPT_ROWS.length>20);
  const first=await nextAssociation([],[],()=>0.1);
  const history=rememberAssociation([],'The impossible privilege of certainty.',first);
  const second=await nextAssociation(history,[{core:history[0].core,vote:1}],()=>0.1);
  assert.notDeepEqual([first.anchor,first.remote],[second.anchor,second.remote]);
  assert.equal(second.observed,0);
  assert.ok(first.bridges.length>0);
});
