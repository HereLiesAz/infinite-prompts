import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync,writeFileSync} from 'node:fs';
import {runStudy} from '../app/evaluation-study.mjs';
import {loadDownloadEvidence,recordDispatch,recordDownload,attributeDownload,effectiveRatings} from '../app/download-evidence.mjs';
import {SUFFIX} from '../app/grammar.mjs';

/** Golden outputs shared with the Kotlin port (shared/ StudyParityTest): the same scripted study and the same
 * messy persisted evidence must give identical packets and normalized records in both languages. Regenerate
 * deliberately with UPDATE_GOLDEN=1 node --test tests/study-golden.test.mjs and review the diff. */
const path=new URL('./fixtures/study-golden.json',import.meta.url);
const gaps=[
  {anchor:'a1',remote:'r1',bridges:['b1','b2'],semanticDistance:0.5,embeddingRevision:'rev'},
  {anchor:'a2',remote:'r2',bridges:['b3'],semanticDistance:1,embeddingRevision:'rev'},
  {anchor:'a3',remote:'r3',bridges:['b4']},
];
const input={count:3,seeds:[17,47,89],seed:81,provider:' Local ',version:'checkpoint A',settings:{steps:25,style:{k:[1,2]}}};
const ratings=[{core:'An earlier liked prompt.',vote:1},{core:'A disliked one.',vote:-1}];
const associations=[{core:'Old.',anchor:'a1',remote:'r1',bridges:['b1']}];
const prompt=core=>core+' '+SUFFIX;
const messy={dispatches:[
  {id:'d1',provider:'midjourney',prompt:prompt('First premise.')},
  {id:'d1',provider:'chatgpt',prompt:prompt('Duplicate id.')},
  {id:'d2',provider:'nowhere',prompt:prompt('Bad provider.')},
  {id:'d3',provider:'flux',prompt:'No suffix'},
  {id:'d4',provider:'gemini',prompt:' '+SUFFIX},
  {id:'d5',provider:'flux',prompt:prompt('Second premise.')},
  null,5],
 downloads:[
  {id:'x1',filename:'a.png',bytes:10,attribution:{id:'d1',provider:'midjourney',prompt:prompt('First premise.')}},
  {id:'x1',filename:'dup.png',bytes:10},
  {id:'x2',filename:'../b.png',bytes:10},
  {id:'x3',filename:'c.zip',bytes:10},
  {id:'x4',filename:'d.JPG',bytes:0},
  {id:'x5',filename:'e.webp',bytes:2.5},
  {id:'x6',filename:'f.avif',bytes:'7'},
  {id:'x7',filename:'g.tiff',bytes:7,attribution:{id:'d9',provider:'flux',prompt:'broken'}},
  {id:'bad id',filename:'h.png',bytes:1}]};

export async function build(){
  let n=0,calls=0;
  const result=await runStudy(input,{ratings,associations,id:()=>'id'+(++n),
    grammar:({rng})=>({core:'Grammar premise '+Math.floor(rng()*400)+'.'}),
    choose:async(history,active,rng)=>({...gaps[Math.floor(rng()*gaps.length)],note:history.length+':'+active.length}),
    local:async x=>{calls++;if(calls===5)throw Error('No GPU');return 'Model '+(x.gap?x.gap.anchor+x.gap.bridges.length:'plain')+' '+x.liked.length+x.rejected.length+' '+x.recent.length+' '+Math.floor(calls/3)+'.';}});
  let state=loadDownloadEvidence(messy);
  const loaded=JSON.parse(JSON.stringify(state));
  state=recordDispatch(state,{id:'d6',provider:'gemini',prompt:prompt('Third premise.')});
  state=recordDownload(state,{id:'y1',filename:'new.png',bytes:5});
  state=attributeDownload(state,'y1','d6');state=attributeDownload(state,'x1','nope');
  return {study:{input,ratings,associations,expected:{blind:result.blind,key:result.key}},
    evidence:{messy,loaded,after:state,effective:effectiveRatings([{core:'Third premise.',vote:-1},{core:'Explicit.',vote:1}],state)}};
}
test('scripted study and persisted evidence match the committed golden file',async()=>{
  const built=JSON.parse(JSON.stringify(await build()));
  if(process.env.UPDATE_GOLDEN)writeFileSync(path,JSON.stringify(built,null,1)+'\n');
  assert.deepEqual(JSON.parse(readFileSync(path,'utf8')),built);
});
