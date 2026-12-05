import {runStudy} from './evaluation-study.mjs';
import {loadRatings,RATING_KEY} from './feedback.mjs';
import {associationHistory,ASSOCIATION_KEY} from './creativity.mjs';
import {DOWNLOAD_KEY,loadDownloadEvidence,effectiveRatings} from './download-evidence.mjs';

const $=id=>document.getElementById(id);
const status=message=>{$('study-status').textContent=message;};
function load(key,fallback){try{return JSON.parse(localStorage.getItem(key))??fallback;}catch{return fallback;}}
let result=null;
function download(name,value){
  const url=URL.createObjectURL(new Blob([JSON.stringify(value,null,2)+'\n'],{type:'application/json'}));
  const link=document.createElement('a');link.href=url;link.download=name;link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
}
/** Mount the study inside the authenticated live-provider overlay only. */
export function initEvaluation({session,local}){
$('blind').onclick=()=>{if(session()!==null&&result)download('blind.json',result.blind);};
$('key').onclick=()=>{if(session()!==null&&result)download('key.json',result.key);};
$('start').onclick=async()=>{
  const controls=['start','count','study-seed','image-seeds','provider','version','settings','blind','key'].map($);
  const active=session();if(active===null||$('start').disabled)return;
  const previous=result;
  controls.forEach(node=>node.disabled=true);
  try{
    if(!globalThis.InfiniteAndroid&&!navigator.serviceWorker?.controller)throw Error('Reload once after the app service worker activates.');
    const raw=$('image-seeds').value.split(',').map(x=>x.trim());
    if(raw.some(x=>!/^\d+$/.test(x)))throw Error('Use comma-separated integer seeds.');
    result=await runStudy({count:Number($('count').value),seed:Number($('study-seed').value),seeds:raw.map(Number),provider:$('provider').value,version:$('version').value,settings:JSON.parse($('settings').value)},{
      local:async input=>{if(session()!==active)throw Error('Provider session changed.');return local(input);},ratings:effectiveRatings(loadRatings(load(RATING_KEY,null),load('otherwise.rejected',[])),loadDownloadEvidence(load(DOWNLOAD_KEY,null))),associations:associationHistory(load(ASSOCIATION_KEY,[])),
      onProgress:(i,n)=>{if(session()!==active)throw Error('Provider session changed; study discarded.');status('Generating blinded prompt '+i+' of '+n+'…');}
    });
    if(session()!==active){result=previous;throw Error('Provider session changed; study discarded.');}
    $('blind-items').replaceChildren();
    for(const item of result.blind.prompts){
      const row=document.createElement('details'),label=document.createElement('summary'),text=document.createElement('p');
      label.textContent=item.id;text.textContent=item.prompt;row.append(label,text);$('blind-items').append(row);
    }
    status(result.blind.prompts.length+' successful prompts; '+result.key.failures.length+' failed slots. Planned images: '+(result.blind.prompts.length*result.blind.seeds.length)+'. Download both files.');
  }catch(error){result=previous;status(error.message);}
  finally{controls.forEach(node=>node.disabled=false);$('blind').disabled=$('key').disabled=!result;}
};
}
