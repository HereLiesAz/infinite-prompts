import test from 'node:test';
import assert from 'node:assert/strict';
import {CONCEPT_ROWS,associationHistory,rememberAssociation,selectAssociation,nextAssociation,withMeanings,explainAssociation,CUE_WORDS,MECHANISM_DEFINITIONS} from '../app/creativity.mjs';

const gap=(anchor,remote,observed=0)=>({anchor,remote,bridges:['threshold'],novelty:1.6,observed});
test('pair usage outranks preference; history credits only one record per core',()=>{
  const used=gap('the necessity of giving up','phase transitions',1);
  const newGap=gap('the necessity of giving up','immune tolerance');
  const history=rememberAssociation([],'A rated premise.',used);
  assert.equal(selectAssociation([used,newGap],history,[{core:'A rated premise.',vote:1}],()=>0.9),newGap);
  assert.equal(rememberAssociation(history,'A rated premise.',newGap).length,1);
  assert.deepEqual(associationHistory(history),history);
  assert.deepEqual(associationHistory([{...history[0],remote:'unknown'}]),[]);
});
test('actual output votes influence related concepts without removing exploration',()=>{
  const a=gap('the necessity of giving up','phase transitions');
  const b=gap('the obligation to be grateful','immune tolerance');
  const history=rememberAssociation([],'A completely different sentence.',a);
  const draws=vote=>{
    let n=13;const rng=()=>{n=(Math.imul(n,1664525)+1013904223)>>>0;return n/4294967296;};
    return Array.from({length:4000},()=>selectAssociation([a,b],history,vote?[{core:history[0].core,vote}]:[],rng)).filter(x=>x===a).length;
  };
  assert.ok(draws(1)>draws(0));assert.ok(draws(-1)<draws(0));
  assert.equal(selectAssociation([a,b],history,[{core:history[0].core,vote:1}],()=>0.1),a);
  assert.equal(selectAssociation([a,b],history,[{core:history[0].core,vote:1}],(()=>{const seq=[0.1,0.9];return()=>seq.shift();})()),b);
});
test('adapter passes observed pairs into Kotlin and forwards the shared synthesis instruction',async()=>{
  const previous=rememberAssociation([],'Previous.',gap('the necessity of giving up','phase transitions'));
  const unit=Array.from({length:384},(_,i)=>i===0?1:0).join(',');
  const fixtureRows=CONCEPT_ROWS.map(x=>x.split('\t')).filter(x=>x[1]!=='MECHANISM_BRIDGE').map(x=>x[0]+'\t'+unit);
  const result=await nextAssociation(previous,[],()=>0.1,async()=>({
    embeddingMetadata:{model:'sentence-transformers/all-MiniLM-L6-v2',revision:'8b3219a92973c328a8e22fadcfa821b5dc75636a',dimension:384},embeddingRows:fixtureRows,
    rankAssociations(rows,observations,vectors){assert.equal(vectors,fixtureRows);assert.equal(rows,CONCEPT_ROWS);assert.deepEqual(observations,['the necessity of giving up\tphase transitions']);return ['the necessity of giving up\timmune tolerance\t1.6\t0\tthreshold\t1.2'];},
    imageSynthesisInstruction(){return 'Shared instruction.';}
  }));
  assert.equal(result.remote,'immune tolerance');assert.equal(result.instruction,'Shared instruction.');
});

test('missing encoder data fails visibly rather than pretending to have semantic vectors',async()=>{await assert.rejects(nextAssociation([],[],Math.random,async()=>({rankAssociations(){throw Error('Must not rank without vectors');}})),/Invalid semantic vector catalog/);});

test('mechanism meanings extend the instruction only when the Kotlin export supplies them',()=>{
  assert.equal(withMeanings('Base.',undefined,['threshold']),'Base.');
  assert.equal(withMeanings('Base.',()=>'','threshold'.split('|')),'Base.');
  let seen;
  const out=withMeanings('Base.',(mode,bridges,defs)=>{seen={mode,bridges,defs};return 'Mechanism meanings:\n- threshold: x';},['threshold','scarcity']);
  assert.equal(out,'Base.\nMechanism meanings:\n- threshold: x');
  assert.equal(seen.mode,'IMAGE_PREMISE');assert.equal(seen.bridges,'threshold|scarcity');
  assert.match(seen.defs,/^irreversible commitment\t/m);assert.match(seen.defs,/^threshold\tA state change/m);
});

test('explanations carry meanings and a chain from the compiled index, and degrade without words or a path',async()=>{
  const row={anchor:'the necessity of giving up',remote:'phase transitions',bridges:['threshold','no such mechanism']};
  const calls=[];
  const out=await explainAssociation(row,async()=>({path:(a,b)=>{calls.push([a,b]);return '2\t5.5\tsurrender > give > melting';}}));
  assert.deepEqual(calls,[['surrender','melting']]);
  assert.deepEqual(Object.keys(out.meanings),['threshold']);assert.equal(out.meanings.threshold,MECHANISM_DEFINITIONS.threshold);assert.ok(out.meanings.threshold);
  assert.equal(out.hops,2);assert.equal(out.cost,5.5);assert.deepEqual(out.chain,['surrender','give','melting']);
  assert.equal((await explainAssociation(row,async()=>({path:()=>''}))).chain,null);
  assert.equal((await explainAssociation({...row,remote:'unknown concept'},async()=>{throw Error('must not load');})).chain,null);
});
test('every catalog concept has a cue word',()=>{
  for(const r of CONCEPT_ROWS.map(x=>x.split('\t')).filter(x=>x[1]!=='MECHANISM_BRIDGE'))assert.ok(CUE_WORDS[r[0]],r[0]);
});
