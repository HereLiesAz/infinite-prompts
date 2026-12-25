import test from 'node:test';import assert from 'node:assert/strict';
import {messagesFor,cleanPremise} from '../app/model.mjs';
test('explicit ratings reach every local mode; adaptive has a larger example budget',()=>{const input={seed:'Seed',kept:['Bookmark only'],liked:['A','B','C','D','E','F'],rejected:['Bad','Worse','Worst'],recent:['Recent']};const adaptive=JSON.parse(messagesFor({...input,mode:'adaptive'})[1].content);assert.equal(adaptive.seed,'Seed');assert.deepEqual(adaptive.liked,['A','B','C','D','E']);assert.deepEqual(adaptive.disliked,['Bad','Worse','Worst']);const plain=JSON.parse(messagesFor({...input,mode:'lfm'})[1].content);assert.equal(plain.seed,undefined);assert.deepEqual(plain.liked,['A','B']);assert.deepEqual(plain.disliked,['Bad','Worse']);const hybrid=JSON.parse(messagesFor({...input,mode:'hybrid'})[1].content);assert.equal(hybrid.seed,'Seed');assert.deepEqual(hybrid.liked,['A','B']);assert.ok(!JSON.stringify(adaptive).includes('Bookmark only'));});
test('candidate rejection and exact suffix separation',()=>{assert.equal(cleanPremise('The day it became reasonable to stop trying'),'The day it became reasonable to stop trying.');assert.equal(cleanPremise('The shape of an ideal after adapting.'),null);assert.equal(cleanPremise('The day it became reasonable to stop trying.',['THE DAY IT BECAME REASONABLE TO STOP TRYING.']),null);assert.equal(cleanPremise('1. The circumstances were impossible.'),null);assert.equal(cleanPremise('The day it became reasonable to stop trying. Monochromatic, minimalistic dark dramatic lighting, nearly silhouetted with an emotionally charged composition.'),'The day it became reasonable to stop trying.');});
test('structural gap reaches local synthesis without replacing the original suffix or examples',()=>{const gap={anchor:'unrealized potential',remote:'hysteresis',bridges:['path dependence'],instruction:'Use the underlying mechanism.'};const context=JSON.parse(messagesFor({mode:'lfm',gap,liked:['Liked.']})[1].content);assert.deepEqual(context.association,{anchor:'unrealized potential',remote:'hysteresis',mechanisms:['path dependence'],instruction:'Use the underlying mechanism.'});assert.deepEqual(context.liked,['Liked.']);assert.equal(context.seed,undefined);assert.match(context.task,/Synthesize/);});

test('concurrent local calls queue on the one worker instead of colliding',async()=>{
  const {localGenerator}=await import('../app/model.mjs');
  const saved=globalThis.Worker,posted=[];let worker;
  globalThis.Worker=class{constructor(){worker=this;}postMessage(input){posted.push(input);}terminate(){}};
  try{
    const local=localGenerator(()=>{});
    const first=local({n:1}),second=local({n:2});
    await new Promise(r=>setImmediate(r));
    assert.equal(posted.length,1);
    worker.onmessage({data:{type:'error',message:'boom'}});
    await assert.rejects(first,/boom/);
    await new Promise(r=>setImmediate(r));
    worker.onmessage({data:{type:'result',text:'two'}});
    assert.equal(await second,'two');
  }finally{globalThis.Worker=saved;}
});

test('the filter rejects inflected manifestation words and echoed precedents',async()=>{
  const {cleanPremise}=await import('../app/model.mjs');
  assert.equal(cleanPremise('A portrait depicting the shapes of regret.'),null);
  assert.equal(cleanPremise('An ancient surrealist sculpture from the future.'),null);
});
