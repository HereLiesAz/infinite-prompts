import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync,writeFileSync} from 'node:fs';
import {messagesFor,cleanPremise} from '../app/model.mjs';
import {SUFFIX} from '../app/grammar.mjs';

/** Golden outputs shared with the Kotlin port (shared/ LocalPromptParityTest): the model context and the mechanical
 * premise filter must agree byte for byte. Regenerate deliberately with
 * UPDATE_GOLDEN=1 node --test tests/local-prompt-golden.test.mjs and review the diff. */
const path=new URL('./fixtures/local-prompt-golden.json',import.meta.url);
const gap={anchor:'unrealized potential',remote:'hysteresis',bridges:['path dependence','irreversible commitment'],instruction:'Use the underlying mechanism. "Quoted" \\ back'};
const odd='Line\nbreak   sep \u0007 bell \u007f del é 日本 😀 "q" \\';
const cases=[
  {mode:'lfm',seed:'',gap:null,liked:[],rejected:[],recent:[]},
  {mode:'lfm',seed:'ignored',gap,liked:['A','B','C'],rejected:['Bad','Worse','Worst'],recent:['r1','r2','r3','r4','r5','r6']},
  {mode:'hybrid',seed:'A seed.',gap:null,liked:['A','B','C'],rejected:['Bad'],recent:[]},
  {mode:'adaptive',seed:'Seed '+odd,gap,liked:['A','B','C','D','E','F'],rejected:['Bad','Worse','Worst','Worser','Worstest','x'],recent:[odd,'y'.repeat(300)]},
  {mode:'lfm',seed:'',gap:{anchor:'a',remote:'b',bridges:['c']},liked:[odd],rejected:[],recent:[]},
];
const raws=[
  'The day it became reasonable to stop trying','The shape of an ideal after adapting.','1. The circumstances were impossible.','- A bullet premise that is long enough.',
  'Prompt: a premise that is long enough here.','Here is a premise that is long enough here.','"A quoted premise that is long enough."','“A curly quoted premise, long enough.”',
  'Too short.','x'.repeat(361),'Has a\nnewline in the middle of it.','Has <angle> brackets in the middle of it.','A silhouetted thing is forbidden here today.',
  'Monochromatic things are forbidden here too.','The day it became reasonable to stop trying. '+SUFFIX,'   Padded premise that is long enough.   ',
  'Duplicate of the avoided premise right here.','﻿BOM leading premise that is long enough.',
  'A portrait depicting the shapes of regret, personified.','The compositions nobody could shape or depict.','An ancient surrealist sculpture from the future.',null,5,'A premise with unrelated lighting words.',
];
export function build(){
  return {
    system:messagesFor(cases[0])[0].content,
    contexts:cases.map(c=>({input:c,user:messagesFor(c)[1].content})),
    clean:{avoid:['duplicate of the avoided premise right here.'],cases:raws.map(raw=>({raw,out:cleanPremise(raw,['duplicate of the avoided premise right here.'])}))},
  };
}
test('model context and premise filter match the committed golden file',()=>{
  const built=JSON.parse(JSON.stringify(build()));
  if(process.env.UPDATE_GOLDEN)writeFileSync(path,JSON.stringify(built,null,1)+'\n');
  assert.deepEqual(JSON.parse(readFileSync(path,'utf8')),built);
});
