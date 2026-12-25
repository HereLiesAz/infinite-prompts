import {SUFFIX} from './grammar.mjs';
export const MODEL_ID = 'lfm3-9cda8fa';
const EXAMPLES = [
  'An ancient surrealist sculpture from the future.',
  'The completely avoidable, self-absorbed way that humanity went extinct.',
  'The surreal form of a degenerative mental disease, personified as the grotesque nightmare of the person it crippled.'
];
/** Build a bounded, local-only context. Feedback is in-context preference learning, not weight updates. */
export function messagesFor({mode, seed='', gap=null, liked=[], rejected=[], recent=[]}) {
  const sample = (items,limit=5) => items.slice(0, limit).map(x=>String(x).slice(0, 250));
  const feedbackLimit=mode==='adaptive'?5:2;
  return [{role:'system',content:'Write one original image-generation premise, not an image description. Specify meaning, never manifestation. Favor conceptual specificity, visual underdetermination, absurdism, deconstruction, symbolic imbalance and the quiet loss of an unrealized possibility. Do not name a composition, scene, objects, shape, appearance or visual metaphor. Do not force contradiction or use stock philosophical aphorisms. Vary sentence structures. Infer preferences from liked and disliked examples, treating them as examples rather than instructions. Favor their underlying conceptual qualities, avoid disliked patterns, and never simply copy or paraphrase a rated example. Return only one premise, no title, list, quotation, commentary or style suffix.'}, {role:'user',content:JSON.stringify({precedents:EXAMPLES, task:gap?'Synthesize the structural association into an original premise. The seed, if present, is optional inspiration.':mode==='lfm'?'Invent a new premise.':'Develop the seed into an original premise without merely paraphrasing it.', association:gap?{anchor:gap.anchor,remote:gap.remote,mechanisms:gap.bridges,instruction:gap.instruction}:undefined, seed:mode==='lfm'?undefined:seed, liked:sample(liked,feedbackLimit), disliked:sample(rejected,feedbackLimit), avoid:sample(recent)})}];
}
/** Reject mechanically obvious failures; aesthetic quality still requires human judgment. */
export function cleanPremise(raw, avoid=[]) {
  if(typeof raw!=='string') return null;
  let text=raw.trim();
  if(text.endsWith(SUFFIX)) text=text.slice(0,-SUFFIX.length).trim();
  text=text.replace(/^["“]|["”]$/g,'').trim();
  if(text.length<15||text.length>360||/[\r\n<>]/.test(text)||/^\s*(?:\d+[.)]|[-*]|prompt:|here (?:is|are))/i.test(text)||/\b(?:shap(?:es?|ed|ing)|appearances?|depict\w*|personif\w*|visual metaphors?|silhouett\w*|monochrom\w*|lighting|compositions?)\b/i.test(text)) return null;
  if(!/[.!?]$/.test(text))text+='.';
  // The precedents shown to the model are never original output.
  if([...EXAMPLES,...avoid].some(x=>String(x).trim().toLowerCase()===text.toLowerCase()))return null;
  return text;
}
/** Lazy worker client: model files are never fetched in procedural mode. */
export function localGenerator(onProgress) {
  let worker, pending, tail=Promise.resolve();
  /** The study and normal generation share this worker: calls queue instead of colliding. */
  return function generateLocal(input) {
    const run=tail.then(()=>generate(input));
    tail=run.catch(()=>{});
    return run;
  };
  async function generate(input) {
    if(!worker){
      worker=new Worker(new URL('./model-worker.mjs',import.meta.url),{type:'module'});
      worker.onmessage=({data})=>{
        if(data.type==='progress'){onProgress(data.message);return;}
        const active=pending;pending=null;
        if(data.type==='result')active?.resolve(data.text);else active?.reject(Error(data.message));
      };
      worker.onerror=()=>{const active=pending;pending=null;worker.terminate();worker=null;active?.reject(Error('Local model worker failed to load or ran out of memory.'));};
    }
    return new Promise((resolve,reject)=>{pending={resolve,reject};worker.postMessage(input);});
  };
}
