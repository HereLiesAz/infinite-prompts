import {preferenceScorer} from './feedback.mjs';

/** Curated structural analogies, not corpus statistics. Domain labels are kept
 * deliberately separate from the imagery of the resulting prompt.
 */
const anchors=[
 ['unrealized potential','aspiration','irreversible commitment|opportunity cost'],
 ['the necessity of giving up','aspiration','threshold|irreversible commitment'],
 ['the right to be disappointed','aspiration','scarcity|asymmetric information'],
 ['the obligation to be grateful','social','feedback inversion|asymmetric information'],
 ['the disappearance of a meaningful distinction','epistemic','loss of resolution|threshold'],
 ['the cost of being understood','social','loss of resolution|feedback inversion'],
 ['the success of a failed intention','agency','feedback inversion|path dependence'],
 ['the consequences of being correct','epistemic','path dependence|asymmetric information'],
 ['the normalization of an exception','social','threshold|path dependence'],
 ['the incompatibility of innocence and responsibility','agency','irreversible commitment|asymmetric information'],
 ['the generosity that made an alternative impossible','agency','opportunity cost|path dependence'],
 ['the inadequacy of a perfect outcome','aspiration','opportunity cost|loss of resolution'],
 ['the privilege of not knowing','epistemic','scarcity|loss of resolution'],
 ['the need to preserve something no longer useful','agency','path dependence|scarcity'],
 ['the disappearance of an original purpose','agency','feedback inversion|irreversible commitment'],
 ['the quiet obligation to remain unchanged','social','path dependence|opportunity cost'],
];
const vehicles=[
 ['hysteresis','physics','path dependence|irreversible commitment'],
 ['phase transitions','physics','threshold|irreversible commitment'],
 ['lossy compression','information theory','loss of resolution|irreversible commitment'],
 ['error correction','information theory','feedback inversion|scarcity'],
 ['the principal-agent problem','economics','asymmetric information|feedback inversion'],
 ['sunk cost','economics','path dependence|opportunity cost'],
 ['adverse selection','economics','asymmetric information|threshold'],
 ['ecological succession','ecology','path dependence|opportunity cost'],
 ['competitive exclusion','ecology','scarcity|threshold'],
 ['immune tolerance','immunology','threshold|feedback inversion'],
 ['desensitization','immunology','loss of resolution|feedback inversion'],
 ['irreversible aggregation','chemistry','irreversible commitment|path dependence'],
 ['limiting reagents','chemistry','scarcity|opportunity cost'],
 ['map generalization','cartography','loss of resolution|opportunity cost'],
 ['sampling aliasing','signal processing','loss of resolution|asymmetric information'],
 ['positive feedback instability','control theory','feedback inversion|threshold'],
 ['resource starvation','distributed systems','scarcity|feedback inversion'],
 ['consensus under partial information','distributed systems','asymmetric information|threshold'],
 ['archival appraisal','archival science','opportunity cost|loss of resolution'],
 ['ratification','law','irreversible commitment|path dependence'],
 ['adverse possession','law','threshold|path dependence'],
 ['redundancy allocation','reliability engineering','scarcity|opportunity cost'],
 ['protocol ossification','network engineering','path dependence|irreversible commitment'],
 ['competitive inhibition','biochemistry','scarcity|threshold'],
];
const mechanisms=[...new Set([...anchors,...vehicles].flatMap(row=>row[2].split('|')))];
const row=(role,[id,domain,bridges])=>[id,role,domain,bridges].join('\t');
export const CONCEPT_ROWS=Object.freeze([
 ...mechanisms.map(id=>[id,'MECHANISM_BRIDGE','',''].join('\t')),
 ...anchors.map(x=>row('PROBLEM_TENSION',x)),...vehicles.map(x=>row('DOMAIN_VEHICLE',x))
]);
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
  const {rankAssociations,imageSynthesisInstruction,embeddingRows,embeddingMetadata}=await load();
  const known=CONCEPT_ROWS.map(x=>x.split('\t')).filter(x=>x[1]!=='MECHANISM_BRIDGE').map(x=>x[0]);
  if(embeddingMetadata?.dimension!==384||embeddingMetadata?.model!=='sentence-transformers/all-MiniLM-L6-v2'||embeddingMetadata?.revision!=='8b3219a92973c328a8e22fadcfa821b5dc75636a'||!Array.isArray(embeddingRows)||embeddingRows.length!==known.length)throw Error('Invalid semantic vector catalog.');
  const ids=new Set();for(const row of embeddingRows){const [id,raw]=row.split('\t');const values=raw?.split(',').map(Number);if(!known.includes(id)||ids.has(id)||values?.length!==embeddingMetadata.dimension||values.some(x=>!Number.isFinite(x))||Math.abs(values.reduce((sum,x)=>sum+x*x,0)-1)>0.001)throw Error('Invalid semantic vector.');ids.add(id);}
  const observations=history.map(x=>[x.anchor,x.remote].join('\t'));
  const ranked=rankAssociations(CONCEPT_ROWS,observations,embeddingRows).map(line=>{
    const [anchor,remote,novelty,observed,bridgeList,distance]=line.split('\t');
    return {anchor,remote,novelty:Number(novelty),observed:Number(observed),bridges:bridgeList.split('|'),semanticDistance:distance?Number(distance):null};
  });
  if(ranked.some(x=>!Number.isFinite(x.novelty)||!Number.isFinite(x.observed)||!x.bridges[0]||!Number.isFinite(x.semanticDistance)||x.semanticDistance<0||x.semanticDistance>2))throw Error('Invalid graph runtime response.');
  return {ranked,instruction:imageSynthesisInstruction(),embeddingMetadata};
}

/** Select a least-used pair from the genuine semantic ranking. */
export async function nextAssociation(history,ratings,rng=Math.random,load=loadRuntime){
  const {ranked,instruction,embeddingMetadata}=await rankCurrentAssociations(history,load);
  return {...selectAssociation(ranked,history,ratings,rng),instruction,embeddingRevision:embeddingMetadata.revision};
}
