import test from 'node:test';
import assert from 'node:assert/strict';
import {runStudy,validateStudy} from '../app/evaluation-study.mjs';
import {SUFFIX} from '../app/grammar.mjs';
const plan={count:2,seeds:[17,47,89],seed:81,provider:'Local',version:'checkpoint A',settings:{steps:25}};
test('matched seeds, image version and fixed settings are required',()=>{
  assert.throws(()=>validateStudy({...plan,seeds:[17,17]}),/distinct/);
  assert.throws(()=>validateStudy({...plan,settings:{seed:2}}),/settings/);
  assert.throws(()=>validateStudy({...plan,version:''}),/version/);
  assert.deepEqual(validateStudy(plan).seeds,[17,47,89]);
});
test('four balanced ablation arms use real caller contracts and are blind in the public packet',async()=>{
  const inputs=[],chosen=[],ratings=[{core:'An earlier liked prompt.',vote:1}],associations=[];
  let counter=0;
  const result=await runStudy(plan,{ratings,associations,id:()=>String(++counter).padStart(4,'0'),
    grammar:()=>({core:'Grammar premise '+(++counter)+'.'}),
    choose:async(history,active)=>{chosen.push({history:[...history],active:[...active]});return {anchor:'unrealized potential',remote:'hysteresis',bridges:['irreversible commitment']};},
    local:async input=>{inputs.push(input);return 'Model premise '+(++counter)+'.';}});
  assert.equal(result.blind.prompts.length,8);
  assert.equal(result.key.failures.length,0);
  for(const arm of ['grammar','lfm','graph','graph-preferences'])assert.equal(result.key.assignments.filter(x=>x.arm===arm).length,2);
  assert.equal(inputs.filter(x=>x.gap===null).length,2);
  assert.equal(inputs.filter(x=>x.gap&&x.liked.length===0).length,2);
  assert.equal(inputs.filter(x=>x.gap&&x.liked[0]===ratings[0].core).length,2);
  assert.ok(inputs.every(x=>x.mode==='lfm'));
  assert.equal(chosen.filter(x=>x.active.length===1).length,2);
  assert.deepEqual(chosen.filter(x=>x.active.length===1).map(x=>x.history.length),[0,1]);
  assert.ok(result.blind.prompts.every(x=>Object.keys(x).sort().join(',')==='core,id,prompt'&&x.prompt===x.core+' '+SUFFIX));
  assert.deepEqual(ratings,[{core:'An earlier liked prompt.',vote:1}]);assert.deepEqual(associations,[]);
});
test('failed model slots are recorded without fallback or hidden resampling',async()=>{
  let n=0;
  const result=await runStudy({...plan,count:1},{ratings:[{core:'A liked premise.',vote:1}],id:()=>String(++n),
    choose:async()=>({anchor:'a',remote:'b',bridges:['c']}),local:async()=>{throw Error('No GPU');},grammar:()=>({core:'Only genuine grammar.'})});
  assert.equal(result.blind.prompts.length,1);
  assert.equal(result.key.failures.length,3);
  assert.ok(result.key.failures.every(x=>x.error==='No GPU'));
  await assert.rejects(runStudy(plan,{ratings:[],local:async()=>''}),/Rate some/);
});
