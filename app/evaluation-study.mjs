import {generate,SUFFIX} from './grammar.mjs';
import {nextAssociation,rememberAssociation} from './creativity.mjs';
import {examples} from './feedback.mjs';

/** Fixed ablation: only the graph and then the existing explicit preferences are added. */
export const ARMS=Object.freeze(['grammar','lfm','graph','graph-preferences']);

/** Deterministic random stream for scheduling, grammar and graph choice, not LFM sampling. */
export function studyRng(seed){
  let x=seed>>>0;
  return ()=>{x=(Math.imul(x,1664525)+1013904223)>>>0;return x/4294967296;};
}
function shuffle(values,rng){
  const result=[...values];
  for(let i=result.length-1;i>0;i--){const j=Math.floor(rng()*(i+1));[result[i],result[j]]=[result[j],result[i]];}
  return result;
}

/** Require a single image generator/version, explicit settings, and matched distinct image seeds. */
export function validateStudy(input){
  const {count,seeds,seed,provider,version,settings}=input;
  if(!Number.isInteger(count)||count<1||count>20)throw Error('Use 1–20 prompts per arm.');
  if(!Number.isInteger(seed)||seed<0||seed>0xffffffff)throw Error('Study seed must be an unsigned 32-bit integer.');
  if(!Array.isArray(seeds)||seeds.length<2||seeds.length>8||new Set(seeds).size!==seeds.length||seeds.some(x=>!Number.isInteger(x)||x<0||x>0xffffffff))throw Error('Supply 2–8 distinct unsigned image seeds.');
  if(typeof provider!=='string'||!provider.trim()||typeof version!=='string'||!version.trim())throw Error('Record the image provider and exact model version.');
  if(!settings||typeof settings!=='object'||Array.isArray(settings)||!Object.keys(settings).length||Object.keys(settings).some(k=>/seed|prompt/i.test(k)))throw Error('Record fixed settings as a nonempty JSON object, without seeds or prompts.');
  return {count,seeds:[...seeds],seed,provider:provider.trim(),version:version.trim(),settings:JSON.parse(JSON.stringify(settings))};
}

/** Generate every preallocated slot once. Isolate arm state, retain failures and never substitute
 * grammar for failed LFM inference. A frozen feedback snapshot is used only by the final arm.
 * No provider calls, normal history writes or training updates are performed here.
 */
export async function runStudy(input,{local,ratings=[],associations=[],onProgress=()=>{},choose=nextAssociation,grammar=generate,id=()=>crypto.randomUUID()}){
  const plan=validateStudy(input);
  const feedback=structuredClone(ratings),initial=structuredClone(associations);
  if(!feedback.length)throw Error('Rate some existing prompts first; the learned-preference arm needs actual feedback.');
  const scheduleRng=studyRng(plan.seed);
  const runId=id();
  const slots=shuffle(ARMS.flatMap(arm=>Array.from({length:plan.count},(_,i)=>({arm,slot:i+1,id:id()}))),scheduleRng);
  const states=Object.fromEntries(ARMS.map((arm,i)=>[arm,{recent:[],history:structuredClone(initial),rng:studyRng(plan.seed^Math.imul(i+1,0x9e3779b9))}]));
  const items=[],assignments=[],failures=[];
  for(const [index,slot] of slots.entries()){
    onProgress(index+1,slots.length);
    const {arm}=slot,state=states[arm];
    try{
      let core,gap;
      if(arm==='grammar')core=grammar({rng:state.rng,avoid:state.recent,ratings:[]}).core;
      else{
        const active=arm==='graph-preferences'?feedback:[];
        if(arm!=='lfm')gap=await choose(state.history,active,state.rng);
        // All local arms use the identical LFM sampling and mode; only graph/feedback differ.
        core=await local({mode:'lfm',gap:gap??null,...examples(active),recent:[...state.recent]});
      }
      if(typeof core!=='string'||!core.trim()||core.includes(SUFFIX)||state.recent.includes(core))throw Error('Invalid or repeated premise.');
      core=core.trim();
      state.recent.unshift(core);
      if(gap)state.history=rememberAssociation(state.history,core,gap);
      items.push({id:slot.id,core,prompt:core+' '+SUFFIX});
      assignments.push({...slot,gap:gap?{anchor:gap.anchor,remote:gap.remote,bridges:gap.bridges,semanticDistance:gap.semanticDistance,embeddingRevision:gap.embeddingRevision}:null});
    }catch(error){failures.push({...slot,error:String(error?.message??error)});}
  }
  return {
    blind:{schema:1,study:runId,provider:plan.provider,version:plan.version,settings:plan.settings,seeds:plan.seeds,suffix:SUFFIX,prompts:items},
    key:{schema:1,study:runId,plannedPerArm:plan.count,studySeed:plan.seed,feedbackCount:feedback.length,initialAssociationCount:initial.length,feedbackSnapshot:feedback,initialAssociationSnapshot:initial,assignments,failures}
  };
}
