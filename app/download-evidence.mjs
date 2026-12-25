import {SUFFIX} from './grammar.mjs';
import {providers} from './providers.mjs';
export const DOWNLOAD_KEY='otherwise.downloadEvidence';
const LIMIT=1000;

/** CDP completion metadata is not proof of image contents or of a particular prompt. */
export function validDownload(row){
  return typeof row?.id==='string'&&/^[A-Za-z0-9-]{1,100}$/.test(row.id)&&
    typeof row.filename==='string'&&row.filename.length<=255&&!/[/\\\x00-\x1f]/.test(row.filename)&&
    /\.(png|jpe?g|webp|avif|gif|bmp|tiff?)$/i.test(row.filename)&&
    Number.isSafeInteger(row.bytes)&&row.bytes>0;
}
function validDispatch(row){
  return typeof row?.id==='string'&&row.id.length<=100&&Object.hasOwn(providers,row.provider)&&
    typeof row.prompt==='string'&&row.prompt.endsWith(' '+SUFFIX)&&row.prompt.length<=8000&&
    row.prompt.slice(0,-SUFFIX.length).trim().length>0;
}

/** Normalize local records without inventing attribution. Preserve the prompt in the linked
 * download itself, so pruning the dispatch list cannot lose training evidence. */
export function loadDownloadEvidence(saved){
  const dispatches=[],downloads=[],ids=new Set(),seen=new Set();
  for(const row of Array.isArray(saved?.dispatches)?saved.dispatches:[]){
    if(!validDispatch(row)||ids.has(row.id))continue;
    ids.add(row.id);dispatches.push({id:row.id,provider:row.provider,prompt:row.prompt});
    if(dispatches.length===LIMIT)break;
  }
  for(const row of Array.isArray(saved?.downloads)?saved.downloads:[]){
    if(!validDownload(row)||seen.has(row.id))continue;
    seen.add(row.id);
    const attribution=validDispatch(row.attribution)?{id:row.attribution.id,provider:row.attribution.provider,prompt:row.attribution.prompt}:null;
    downloads.push({id:row.id,filename:row.filename,bytes:row.bytes,attribution});
    if(downloads.length===LIMIT)break;
  }
  return {dispatches,downloads};
}

/** Retain only a confirmed composer fill/click, not a queued or failed request. */
export function recordDispatch(state,row){
  if(!validDispatch(row)||state.dispatches.some(x=>x.id===row.id))return state;
  return {...state,dispatches:[{id:row.id,provider:row.provider,prompt:row.prompt},...state.dispatches].slice(0,LIMIT)};
}

/** Deduplicate completion events, and never bind them to the latest editor text. */
export function recordDownload(state,row){
  if(!validDownload(row)||state.downloads.some(x=>x.id===row.id))return state;
  return {...state,downloads:[{id:row.id,filename:row.filename,bytes:row.bytes,attribution:null},...state.downloads].slice(0,LIMIT)};
}

/** Explicitly connect a completed image candidate to its actual dispatched prompt. */
export function attributeDownload(state,id,dispatchId){
  const attribution=dispatchId===null?null:state.dispatches.find(x=>x.id===dispatchId);
  if(attribution===undefined||!state.downloads.some(x=>x.id===id))return state;
  return {...state,downloads:state.downloads.map(row=>row.id===id?{...row,attribution}:row)};
}
export function removeDownload(state,id){
  return {...state,downloads:state.downloads.filter(row=>row.id!==id)};
}

/** One implicit positive example per exact attributed core, regardless of repeated saves.
 * Explicit votes always win and come first, so inferred positives never crowd them out of the
 * bounded model context. Not downloading is not a negative label. */
export function effectiveRatings(explicit,state){
  const result=[],known=new Set();
  for(const row of explicit)if(!known.has(row.core)){known.add(row.core);result.push(row);}
  for(const row of state.downloads){
    if(!row.attribution)continue;
    const core=row.attribution.prompt.slice(0,-SUFFIX.length).trim();
    if(!known.has(core)){known.add(core);result.push({core,vote:1});}
  }
  return result;
}

/** The UI exposes the exact known dispatches and requires an explicit association.
 * File names are shown as text; nothing is uploaded and no URL/path is retained. */
export function createDownloadEvidence({list,notice,details,read,write}){
  function render(){
    const state=read();
    const pending=state.downloads.filter(row=>!row.attribution).length;
    notice.textContent=state.downloads.length+' completed image-download candidates · '+pending+' unlinked';
    if(!details.open)return;
    list.replaceChildren();
    for(const item of state.downloads){
      const row=document.createElement('div');row.className='download-record';
      const label=document.createElement('p');label.textContent=item.filename+' ('+item.bytes.toLocaleString()+' bytes)';
      const select=document.createElement('select');select.setAttribute('aria-label','Originating prompt for '+item.filename);
      const blank=document.createElement('option');blank.value='';blank.textContent='Unlinked / not a generated image';select.append(blank);
      const candidates=[...state.dispatches];
      if(item.attribution&&!candidates.some(x=>x.id===item.attribution.id))candidates.push(item.attribution);
      for(const candidate of candidates){
        const option=document.createElement('option');option.value=candidate.id;
        option.textContent=providers[candidate.provider].name+': '+candidate.prompt.slice(0,-SUFFIX.length).trim();
        select.append(option);
      }
      select.value=item.attribution?.id??'';
      select.onchange=()=>{write(attributeDownload(read(),item.id,select.value||null));render();};
      const remove=document.createElement('button');remove.textContent='Remove record';
      remove.onclick=()=>{write(removeDownload(read(),item.id));render();};
      row.append(label,select,remove);list.append(row);
    }
  }
  details.addEventListener('toggle',render);
  return {render};
}
