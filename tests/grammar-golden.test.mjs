import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync,writeFileSync} from 'node:fs';
import {generate,families} from '../app/grammar.mjs';
import {preferenceScorer} from '../app/feedback.mjs';

/** Golden outputs shared with the Kotlin port (shared/ GrammarParityTest). The same seeded generator must
 * yield identical premises, families and scores in both languages. Regenerate deliberately with
 * UPDATE_GOLDEN=1 node --test tests/grammar-golden.test.mjs and review the diff. */
const path=new URL('./fixtures/grammar-golden.json',import.meta.url);
const lcg=seed=>()=>{seed=(Math.imul(seed,1664525)+1013904223)>>>0;return seed/4294967296;};
const ratings=[{core:'Dignity became indispensable.',vote:1},{core:'Certainty became indispensable.',vote:-1}];
const samples=['The last occasion on which dignity mattered.','The last occasion on which certainty mattered.','Indispensable.','Unfamiliarity.','Sincerity and patience, remarkably efficient.','Éclat became indispensable.'];

export function build(){
  const runs=[];
  for(const family of [...families,'any']){
    const rng=lcg(71),out=[];
    for(let i=0;i<50;i++){const r=generate({family,rng});out.push({core:r.core,family:r.family});}
    runs.push({seed:71,family,ratings:[],avoid:[],out});
  }
  {const rng=lcg(99),history=[],out=[];for(let i=0;i<100;i++){const r=generate({rng,avoid:history});history.push(r.core);out.push({core:r.core,family:r.family});}runs.push({seed:99,family:'any',ratings:[],avoidGrowing:true,out});}
  {const rng=lcg(71),out=[];for(let i=0;i<100;i++){const r=generate({family:'reversal',rng,ratings});out.push({core:r.core,family:r.family});}runs.push({seed:71,family:'reversal',ratings,avoid:[],out});}
  {const rng=lcg(5),out=[];for(let i=0;i<100;i++){const r=generate({rng,ratings});out.push({core:r.core,family:r.family});}runs.push({seed:5,family:'any',ratings,avoid:[],out});}
  const score=preferenceScorer(ratings);
  return {runs,scores:{ratings,samples,values:samples.map(score)}};
}

test('seeded generation and scoring match the committed golden file',()=>{
  const built=build();
  if(process.env.UPDATE_GOLDEN)writeFileSync(path,JSON.stringify(built,null,1)+'\n');
  assert.deepEqual(JSON.parse(readFileSync(path,'utf8')),built);
});
