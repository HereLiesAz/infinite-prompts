import {preferenceScorer} from './feedback.mjs';
import {CONCEPT_ROWS,MECHANISM_DEFINITIONS,CUE_WORDS} from './creativity-data.mjs';

/** The concept catalog is data, generated from creativity/data/*.tsv by scripts/creativity_data.py:
 * the app's curated tensions and vehicles (ids frozen, stored history refers to them) plus the library's
 * mechanisms and domain vehicles. Ranking stays in the compiled Kotlin engine.
 */
export {CONCEPT_ROWS,MECHANISM_DEFINITIONS,CUE_WORDS};
const mechanisms=CONCEPT_ROWS.map(x=>x.split('\t')).filter(x=>x[1]==='MECHANISM_BRIDGE').map(x=>x[0]);
export const ASSOCIATION_KEY='otherwise.associations';
const LIMIT=1000;

/** Retain actual generated-core provenance, separate from reversible votes. */
export function associationHistory(saved){
  if(!Array.isArray(saved))return [];
  const known=new Set(CONCEPT_ROWS.map(x=>x.split('\t')[0]));
  return saved.filter(x=>typeof x?.core==='string'&&known.has(x.anchor)&&known.has(x.remote)&&Array.isArray(x.bridges)&&x.bridges.every(b=>mechanisms.includes(b))).slice(0,LIMIT);
}

/** Record only successfully generated premises; the same exact core cannot earn duplicate credit. */
export function rememberAssociation(history,core,gap){
  const provenance={core,anchor:gap.anchor,remote:gap.remote,bridges:[...gap.bridges]};
  if(Number.isFinite(gap.semanticDistance)&&typeof gap.embeddingRevision==='string'){provenance.semanticDistance=gap.semanticDistance;provenance.embeddingRevision=gap.embeddingRevision;}
  return [provenance,...history.filter(x=>x.core!==core)].slice(0,LIMIT);
}

/** Select only least-used eligible pairs, using bounded preference evidence within that
 * novelty tier. Every candidate retains positive probability. Ratings are rebuilt from
 * current votes; reversing or clearing a vote retracts the corresponding evidence.
 */
export function selectAssociation(ranked,history,ratings,rng=Math.random){
  if(!ranked.length)throw Error('No coherent graph association found.');
  const min=Math.min(...ranked.map(x=>x.observed));
  const fresh=ranked.filter(x=>x.observed===min);
  const votes=new Map(ratings.map(x=>[x.core,x.vote]));
  const learned=new Map();
  for(const item of history){
    const vote=votes.get(item.core);
    if(vote===undefined)continue;
    for(const key of [item.anchor,item.remote,...item.bridges]){
      const stat=learned.get(key)||{sum:0,count:0};stat.sum+=vote;stat.count++;learned.set(key,stat);
    }
  }
  const lexical=preferenceScorer(ratings);
  if(rng()<0.2)return fresh[Math.floor(rng()*fresh.length)];
  const weights=fresh.map(gap=>{
    const keys=[gap.anchor,gap.remote,...gap.bridges];
    const affinity=keys.reduce((sum,k)=>{const e=learned.get(k);return sum+(e?e.sum/(e.count+2):0);},0)/keys.length;
    return Math.max(0.05,gap.novelty)*(1+0.5*affinity+0.2*lexical(keys.join(' ')));
  });
  let ticket=rng()*weights.reduce((a,b)=>a+b,0);
  for(let i=0;i<fresh.length;i++){ticket-=weights[i];if(ticket<0)return fresh[i];}
  return fresh.at(-1);
}

/** Call the compiled Kotlin engine. There is deliberately no duplicate JS graph algorithm. */
async function loadRuntime(){
  const [engine,encoder]=await Promise.all([import('./creativity-runtime/index.mjs'),import('./creativity-runtime/embeddings.mjs')]);
  return {...engine,...encoder};
}

/** Load and validate the built vector catalog before ranking. No private text is encoded. */
export async function rankCurrentAssociations(history,load=loadRuntime){
  const {rankAssociations,imageSynthesisInstruction,synthesisContextFor,embeddingRows,embeddingMetadata}=await load();
  const known=CONCEPT_ROWS.map(x=>x.split('\t')).filter(x=>x[1]!=='MECHANISM_BRIDGE').map(x=>x[0]);
  if(embeddingMetadata?.dimension!==384||embeddingMetadata?.model!=='sentence-transformers/all-MiniLM-L6-v2'||embeddingMetadata?.revision!=='8b3219a92973c328a8e22fadcfa821b5dc75636a'||!Array.isArray(embeddingRows)||embeddingRows.length!==known.length)throw Error('Invalid semantic vector catalog.');
  const ids=new Set();for(const row of embeddingRows){const [id,raw]=row.split('\t');const values=raw?.split(',').map(Number);if(!known.includes(id)||ids.has(id)||values?.length!==embeddingMetadata.dimension||values.some(x=>!Number.isFinite(x))||Math.abs(values.reduce((sum,x)=>sum+x*x,0)-1)>0.001)throw Error('Invalid semantic vector.');ids.add(id);}
  const observations=history.map(x=>[x.anchor,x.remote].join('\t'));
  const ranked=rankAssociations(CONCEPT_ROWS,observations,embeddingRows).map(line=>{
    const [anchor,remote,novelty,observed,bridgeList,distance]=line.split('\t');
    return {anchor,remote,novelty:Number(novelty),observed:Number(observed),bridges:bridgeList.split('|'),semanticDistance:distance?Number(distance):null};
  });
  if(ranked.some(x=>!Number.isFinite(x.novelty)||!Number.isFinite(x.observed)||!x.bridges[0]||!Number.isFinite(x.semanticDistance)||x.semanticDistance<0||x.semanticDistance>2))throw Error('Invalid graph runtime response.');
  return {ranked,instruction:imageSynthesisInstruction(),context:synthesisContextFor,embeddingMetadata};
}

const DEFINITION_ROWS=Object.entries(MECHANISM_DEFINITIONS).map(([id,text])=>id+'\t'+text).join('\n');

/** Append what the shared mechanisms mean. Image premises get meanings only, never word lists (Kotlin enforces it). */
export function withMeanings(instruction,context,bridges){
  const extra=typeof context==='function'?context('IMAGE_PREMISE',bridges.join('|'),DEFINITION_ROWS):'';
  return extra?instruction+'\n'+extra:instruction;
}

/** Select a least-used pair from the genuine semantic ranking. */
export async function nextAssociation(history,ratings,rng=Math.random,load=loadRuntime){
  const {ranked,instruction,context,embeddingMetadata}=await rankCurrentAssociations(history,load);
  const gap=selectAssociation(ranked,history,ratings,rng);
  return {...gap,instruction:withMeanings(instruction,context,gap.bridges),embeddingRevision:embeddingMetadata.revision};
}

/** Fetch the bundled association graph once; the compiled Kotlin index owns every search. */
let associationIndex=null;
async function loadAssociationIndex(){
  if(!associationIndex)associationIndex=(async()=>{
    const [engine,response]=await Promise.all([import('./creativity-runtime/index.mjs'),fetch('./creativity-runtime/data/swow-edges.tsv')]);
    if(!response.ok)throw Error('Association graph unavailable.');
    return new engine.AssociationIndex(await response.text());
  })().catch(error=>{associationIndex=null;throw error;});
  return associationIndex;
}

/** Evidence for a ranked pair: mechanism meanings and the word-association chain between the two cue words.
 * Read-only and never part of selection. Returns chain null when either word or a path is missing.
 */
export async function explainAssociation(row,load=loadAssociationIndex){
  const meanings=Object.fromEntries(row.bridges.filter(b=>MECHANISM_DEFINITIONS[b]).map(b=>[b,MECHANISM_DEFINITIONS[b]]));
  const from=CUE_WORDS[row.anchor],to=CUE_WORDS[row.remote];
  if(!from||!to)return {meanings,from,to,chain:null};
  const found=(await load()).path(from,to);
  if(!found)return {meanings,from,to,chain:null};
  const [hops,cost,chain]=found.split('\t');
  return {meanings,from,to,hops:Number(hops),cost:Number(cost),chain:chain.split(' > ')};
}
