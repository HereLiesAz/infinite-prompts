import {localGenerator} from './model.mjs';
import {ASSOCIATION_KEY,associationHistory,explainAssociation,nextAssociation,rememberAssociation} from './creativity.mjs';
import {createGraphExplorer} from './graph-explorer.mjs';
import {RATING_KEY,loadRatings,rate,examples} from './feedback.mjs';
import {createBrowserWorkspace} from './browser-workspace.mjs';
import {createAndroidWorkspace,isAndroid,installBlobSharing} from './android-workspace.mjs';
import {DOWNLOAD_KEY,loadDownloadEvidence,recordDispatch,recordDownload,effectiveRatings,createDownloadEvidence} from './download-evidence.mjs';
import {generate,SUFFIX,families} from './grammar.mjs';
import {providers} from './providers.mjs';
import {initEvaluation} from './evaluation.mjs';
const $=id=>document.getElementById(id);
const load=(key,fallback)=>{try{return JSON.parse(localStorage.getItem(key))??fallback;}catch{return fallback;}};
const store=(key,value)=>{try{localStorage.setItem(key,JSON.stringify(value));}catch{status('Local storage unavailable.');}};
const status=message=>$('status').textContent=message;
let kept=load('otherwise.kept',[]),recent=load('otherwise.recent',[]);
let ratings=loadRatings(load(RATING_KEY,null),load('otherwise.rejected',[]));
let associations=associationHistory(load(ASSOCIATION_KEY,[]));
const graph=createGraphExplorer({details:$('graph-explorer'),anchor:$('graph-anchor'),remote:$('graph-remote'),current:$('graph-current'),view:$('graph-view'),metrics:$('graph-metrics'),history:$('graph-history'),notice:$('graph-notice'),explain:explainAssociation,readState:()=>({core:$('premise').value,associations,ratings})});
let downloadEvidence=loadDownloadEvidence(load(DOWNLOAD_KEY,null));
function writeDownloads(value){downloadEvidence=value;store(DOWNLOAD_KEY,value);}
const downloads=createDownloadEvidence({details:$('download-evidence'),list:$('download-list'),notice:$('download-notice'),read:()=>downloadEvidence,write:writeDownloads});
downloads.render();
function learningRatings(){return effectiveRatings(ratings,downloadEvidence);}
const local=localGenerator(status);
const android=isAndroid();
if(android){document.body.classList.add('android');installBlobSharing();}
const workspace=(android?createAndroidWorkspace:createBrowserWorkspace)({root:$('browser-workspace'),view:$('browser-view'),state:$('browser-state'),panel:$('browser-panel'),close:$('browser-close'),confirm:$('browser-confirm'),overlay:$('prompt-overlay'),status,onDispatch:row=>{writeDownloads(recordDispatch(downloadEvidence,row));downloads.render();},onDownload:row=>{writeDownloads(recordDownload(downloadEvidence,row));downloads.render();}});
$('browser-relay').value=load('otherwise.wisp','');
let generating=false;
$('mode').value=load('otherwise.mode','grammar');
if(!$('mode').value)$('mode').value='grammar';
function modeUI(){ $('family').disabled=$('mode').value==='lfm'; }
$('mode').onchange=()=>{store('otherwise.mode',$('mode').value);modeUI();};
modeUI();
$('suffix').textContent=SUFFIX;
for(const family of families){const o=document.createElement('option');o.value=family;o.textContent=family[0].toUpperCase()+family.slice(1);$('family').append(o);}
/** Keep a single generation in flight; fall back visibly without silently submitting a fallback. */
function procedural(){const learned=learningRatings();const {rejected}=examples(learned);const options={family:$('family').value,ratings:learned};try{return generate({...options,avoid:[...recent,...rejected]}).core;}catch{return generate({...options,avoid:[...recent.slice(0,20),...rejected]}).core;}}
function display(core){$('premise').value=core;recent=[core,...recent].slice(0,500);store('otherwise.recent',recent);updateFavorite();}
async function fresh(session){
  if(generating||session===null||workspace.session()!==session)return false;
  const mode=$('mode').value;
  if(mode==='grammar'){try{display(procedural());status('');return true;}catch(e){status(e.message);return false;}}
  generating=true;
  const controls=['mode','family','premise','new-send','send-current','save','like','dislike'].map($);
  const old=controls.map(c=>c.disabled);controls.forEach(c=>c.disabled=true);
  try{if(android){if(globalThis.InfiniteAndroid.modelState()!=='ready')throw Error('Install the local model first (Local model, below the mode selector).');}else if(!navigator.serviceWorker?.controller)throw Error('Reload after PWA installation to enable local asset caching.');const seed=mode==='lfm'?'':procedural();status('Finding a remote conceptual association…');const learned=learningRatings();const gap=await nextAssociation(associations,learned);if(workspace.session()!==session)return false;const core=await local({mode,seed,gap,...examples(learned),recent});if(workspace.session()!==session)return false;display(core);associations=rememberAssociation(associations,core,gap);store(ASSOCIATION_KEY,associations);graph.sync();status('Generated on device from a structural gap.');return true;}
  catch(e){if(workspace.session()!==session)return false;try{display(procedural());status(`Local model unavailable: ${e.message} Grammar fallback shown; not automatically sent.`);}catch(fallback){status(`Local model unavailable: ${e.message}. Grammar fallback unavailable: ${fallback.message}`);}return false;}
  finally{generating=false;controls.forEach((c,i)=>c.disabled=old[i]);}
}
function current(){const core=$('premise').value.trim();if(!core)throw new Error('Generate or enter a premise first.');return `${core} ${SUFFIX}`;}
/** Synchronize bookmarks and independent votes with the exact current edited premise. */
function updateFavorite(){const core=$('premise').value.trim(),button=$('save');const selected=kept.includes(core);button.setAttribute('aria-pressed',String(selected));button.textContent=selected?'★ Favorited':'☆ Favorite';const vote=ratings.find(row=>row.core===core)?.vote;$('like').setAttribute('aria-pressed',String(vote===1));$('dislike').setAttribute('aria-pressed',String(vote===-1));graph.sync();}
function render(){updateFavorite();const list=$('history');list.replaceChildren();if(!kept.length){list.textContent='No favorites yet.';return;}for(const core of kept){const row=document.createElement('div');row.className='history-item';const p=document.createElement('p');p.textContent=core;const use=document.createElement('button');use.textContent='Use';use.onclick=()=>{$('premise').value=core;updateFavorite();$('prompt-overlay').scrollTo?.({top:0,behavior:'smooth'});};const del=document.createElement('button');del.textContent='Remove';del.onclick=()=>{kept=kept.filter(x=>x!==core);store('otherwise.kept',kept);render();};row.append(p,use,del);list.append(row);}}
$('premise').addEventListener('input',updateFavorite);
$('save').onclick=()=>{const core=$('premise').value.trim();if(!core)return;const selected=kept.includes(core);if(selected){kept=kept.filter(x=>x!==core);}else{kept.unshift(core);}store('otherwise.kept',kept);render();status(selected?'Removed from favorites.':'Added to favorites.');};
/** Persist a reversible vote without changing bookmarks or advancing the prompt. */
function voteCurrent(vote){const core=$('premise').value.trim();if(!core)return;ratings=rate(ratings,core,vote);try{localStorage.setItem(RATING_KEY,JSON.stringify(ratings));}catch{updateFavorite();status('Vote applied for this session; local storage unavailable.');return;}updateFavorite();status(ratings.some(row=>row.core===core)?(vote===1?'Liked.':'Disliked.'):'Rating cleared.');}
$('like').onclick=()=>voteCurrent(1);$('dislike').onclick=()=>voteCurrent(-1);
$('export').onclick=()=>{const url=URL.createObjectURL(new Blob([kept.map(x=>`${x} ${SUFFIX}`).join('\n\n')],{type:'text/plain'}));const a=document.createElement('a');a.href=url;a.download='infinite-prompts.txt';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);};
/** The sole production dispatch path: a confirmed live guest, explicit user action,
 * and no automatic retry or queued submission after a session change. */
let sending=false;
async function send(generateNew){
  const session=workspace.session();
  if(session===null||sending||generating){status('Sign in to the live provider before sending.');return;}
  sending=true;$('new-send').disabled=$('send-current').disabled=true;
  try{
    if(generateNew&&!await fresh(session))return;
    if(workspace.session()!==session)return;
    await workspace.send(current(),session);
  }catch(error){status(error.message);}
  finally{sending=false;$('new-send').disabled=$('send-current').disabled=false;}
}
for(const [id,p] of Object.entries(providers)){const option=document.createElement('option');option.value=id;option.textContent=p.name;$('target').append(option);}
$('target').value=load('otherwise.target','midjourney');if(!Object.hasOwn(providers,$('target').value))$('target').value='midjourney';
async function openProvider(){
  store('otherwise.target',$('target').value);store('otherwise.wisp',$('browser-relay').value.trim());
  try{await workspace.open($('target').value,$('browser-relay').value);}
  catch(error){$('browser-state').textContent=error.message;status(error.message);}
}
$('browser-open').onclick=openProvider;
$('target').onchange=()=>{ $('browser-close').onclick();store('otherwise.target',$('target').value);if(android||$('browser-relay').value.trim())void openProvider();};
$('browser-relay').onchange=()=>{$('browser-close').onclick();store('otherwise.wisp',$('browser-relay').value.trim());};
$('new-send').onclick=()=>send(true);
$('send-current').onclick=()=>send(false);
initEvaluation({session:()=>workspace.session(),local});
render();
if(android){
  /** No service worker in the shell: bundled assets and the verified model are served natively. */
  const model=$('model-install');
  const modelUI=()=>{const state=globalThis.InfiniteAndroid.modelState();model.hidden=state==='ready';model.disabled=state==='installing';};
  model.onclick=()=>{globalThis.InfiniteAndroid.installModel();modelUI();status('Downloading and verifying the local model (about 900 MB)…');};
  globalThis.InfiniteAndroidEvents.emit=(emit=>json=>{emit(json);try{const d=JSON.parse(json);if(d.type==='model'){modelUI();if(d.message)status(d.message);}}catch{}})(globalThis.InfiniteAndroidEvents.emit);
  modelUI();
} else if('serviceWorker' in navigator){
  navigator.serviceWorker.register('./sw.js').then(()=>{
    if(!globalThis.crossOriginIsolated){$('browser-state').textContent='Reload once after service worker activation to open the browser.';return;}
    if($('browser-relay').value.trim())void openProvider();
  }).catch(error=>{$('browser-state').textContent='Browser initialization failed: '+error.message;});
}
