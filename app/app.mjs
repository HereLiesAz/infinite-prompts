import {localGenerator} from './model.mjs';
import {ASSOCIATION_KEY,associationHistory,nextAssociation,rememberAssociation} from './creativity.mjs';
import {createGraphExplorer} from './graph-explorer.mjs';
import {RATING_KEY,loadRatings,rate,examples} from './feedback.mjs';
import {createBrowserWorkspace} from './browser-workspace.mjs';
import {DOWNLOAD_KEY,loadDownloadEvidence,recordDispatch,recordDownload,effectiveRatings,createDownloadEvidence} from './download-evidence.mjs';
import {generate,SUFFIX,families} from './grammar.mjs';
import {providers,providerPrompt} from './providers.mjs';
const $=id=>document.getElementById(id);
const load=(key,fallback)=>{try{return JSON.parse(localStorage.getItem(key))??fallback;}catch{return fallback;}};
const store=(key,value)=>{try{localStorage.setItem(key,JSON.stringify(value));}catch{status('Local storage unavailable.');}};
const status=message=>$('status').textContent=message;
let kept=load('otherwise.kept',[]),recent=load('otherwise.recent',[]);
let ratings=loadRatings(load(RATING_KEY,null),load('otherwise.rejected',[]));
let associations=associationHistory(load(ASSOCIATION_KEY,[]));
const graph=createGraphExplorer({details:$('graph-explorer'),anchor:$('graph-anchor'),remote:$('graph-remote'),current:$('graph-current'),view:$('graph-view'),metrics:$('graph-metrics'),history:$('graph-history'),notice:$('graph-notice'),readState:()=>({core:$('premise').value,associations,ratings})});
let downloadEvidence=loadDownloadEvidence(load(DOWNLOAD_KEY,null));
function writeDownloads(value){downloadEvidence=value;store(DOWNLOAD_KEY,value);}
const downloads=createDownloadEvidence({details:$('download-evidence'),list:$('download-list'),notice:$('download-notice'),read:()=>downloadEvidence,write:writeDownloads});
downloads.render();
function learningRatings(){return effectiveRatings(ratings,downloadEvidence);}
const local=localGenerator(status);
const workspace=createBrowserWorkspace({root:$('browser-workspace'),view:$('browser-view'),state:$('browser-state'),panel:$('browser-panel'),close:$('browser-close'),status,onDispatch:row=>{writeDownloads(recordDispatch(downloadEvidence,row));downloads.render();},onDownload:row=>{writeDownloads(recordDownload(downloadEvidence,row));downloads.render();}});
$('browser-relay').value=load('otherwise.wisp','');
$('browser-relay').onchange=()=>store('otherwise.wisp',$('browser-relay').value.trim());
let generating=false;
$('mode').value=load('otherwise.mode','grammar');
if(!$('mode').value)$('mode').value='grammar';
function modeUI(){ $('family').disabled=$('mode').value==='lfm'; $('new-send').textContent=$('mode').value==='grammar'||!$('browser-external').checked?'Generate & send':'Generate (then send)'; }
$('mode').onchange=()=>{store('otherwise.mode',$('mode').value);modeUI();};
modeUI();$('browser-external').onchange=modeUI;
$('suffix').textContent=SUFFIX;
for(const family of families){const o=document.createElement('option');o.value=family;o.textContent=family[0].toUpperCase()+family.slice(1);$('family').append(o);}
$('bridge').value=load('otherwise.bridge','');$('auto').checked=load('otherwise.auto',true);
$('bridge').addEventListener('change',()=>store('otherwise.bridge',$('bridge').value.trim()));$('auto').addEventListener('change',()=>store('otherwise.auto',$('auto').checked));
/** Keep a single generation in flight; fall back visibly without silently submitting a fallback. */
function procedural(){const learned=learningRatings();const {rejected}=examples(learned);const options={family:$('family').value,ratings:learned};try{return generate({...options,avoid:[...recent,...rejected]}).core;}catch{return generate({...options,avoid:[...recent.slice(0,20),...rejected]}).core;}}
function display(core){$('premise').value=core;recent=[core,...recent].slice(0,500);store('otherwise.recent',recent);updateFavorite();}
async function fresh(){
  if(generating)return false;
  const mode=$('mode').value;
  if(mode==='grammar'){try{display(procedural());status('');return true;}catch(e){status(e.message);return false;}}
  generating=true;
  const controls=['mode','family','premise','generate','new-send','save','like','dislike'].map($);
  const old=controls.map(c=>c.disabled);controls.forEach(c=>c.disabled=true);
  try{if(!navigator.serviceWorker?.controller)throw Error('Reload after PWA installation to enable local asset caching.');const seed=mode==='lfm'?'':procedural();status('Finding a remote conceptual association…');const learned=learningRatings();const gap=await nextAssociation(associations,learned);const core=await local({mode,seed,gap,...examples(learned),recent});display(core);associations=rememberAssociation(associations,core,gap);store(ASSOCIATION_KEY,associations);graph.sync();status('Generated on device from a structural gap.');return true;}
  catch(e){try{display(procedural());status(`Local model unavailable: ${e.message} Grammar fallback shown; not automatically sent.`);}catch(fallback){status(`Local model unavailable: ${e.message}. Grammar fallback unavailable: ${fallback.message}`);}return false;}
  finally{generating=false;controls.forEach((c,i)=>c.disabled=old[i]);}
}
function current(){const core=$('premise').value.trim();if(!core)throw new Error('Generate or enter a premise first.');return `${core} ${SUFFIX}`;}
async function copy(text){if(navigator.clipboard?.writeText){try{await navigator.clipboard.writeText(text);return;}catch{}}const el=document.createElement('textarea');el.value=text;document.body.append(el);el.select();const ok=document.execCommand('copy');el.remove();if(!ok)throw new Error('Clipboard unavailable. Copy the premise manually.');}
function bridge(message){return new Promise((resolve,reject)=>{const id=$('bridge').value.trim();if(!/^[a-p]{32}$/.test(id)||!globalThis.chrome?.runtime?.sendMessage){reject(new Error('Desktop bridge unavailable.'));return;}try{chrome.runtime.sendMessage(id,message,response=>{const err=chrome.runtime.lastError;if(err)reject(new Error(err.message));else if(!response?.ok)reject(new Error(response?.message||'Bridge did not respond.'));else resolve(response);});}catch(e){reject(e);}});}
/** Synchronize bookmarks and independent votes with the exact current edited premise. */
function updateFavorite(){const core=$('premise').value.trim(),button=$('save');const selected=kept.includes(core);button.setAttribute('aria-pressed',String(selected));button.textContent=selected?'★ Favorited':'☆ Favorite';const vote=ratings.find(row=>row.core===core)?.vote;$('like').setAttribute('aria-pressed',String(vote===1));$('dislike').setAttribute('aria-pressed',String(vote===-1));graph.sync();}
function render(){updateFavorite();const list=$('history');list.replaceChildren();if(!kept.length){list.textContent='No favorites yet.';return;}for(const core of kept){const row=document.createElement('div');row.className='history-item';const p=document.createElement('p');p.textContent=core;const use=document.createElement('button');use.textContent='Use';use.onclick=()=>{$('premise').value=core;updateFavorite();window.scrollTo({top:0,behavior:'smooth'});};const del=document.createElement('button');del.textContent='Remove';del.onclick=()=>{kept=kept.filter(x=>x!==core);store('otherwise.kept',kept);render();};row.append(p,use,del);list.append(row);}}
$('generate').onclick=fresh;$('copy').onclick=async()=>{try{await copy(current());status('Copied.');}catch(e){status(e.message);}};$('premise').addEventListener('input',updateFavorite);
$('save').onclick=()=>{const core=$('premise').value.trim();if(!core)return;const selected=kept.includes(core);if(selected){kept=kept.filter(x=>x!==core);}else{kept.unshift(core);}store('otherwise.kept',kept);render();status(selected?'Removed from favorites.':'Added to favorites.');};
/** Persist a reversible vote without changing bookmarks or advancing the prompt. */
function voteCurrent(vote){const core=$('premise').value.trim();if(!core)return;ratings=rate(ratings,core,vote);try{localStorage.setItem(RATING_KEY,JSON.stringify(ratings));}catch{updateFavorite();status('Vote applied for this session; local storage unavailable.');return;}updateFavorite();status(ratings.some(row=>row.core===core)?(vote===1?'Liked.':'Disliked.'):'Rating cleared.');}
$('like').onclick=()=>voteCurrent(1);$('dislike').onclick=()=>voteCurrent(-1);
$('export').onclick=()=>{const url=URL.createObjectURL(new Blob([kept.map(x=>`${x} ${SUFFIX}`).join('\n\n')],{type:'text/plain'}));const a=document.createElement('a');a.href=url;a.download='infinite-prompts.txt';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);};
$('connect').onclick=async()=>{try{const response=await bridge({type:'ping'});status(response.message);}catch(e){status(e.message);}};
/** Dispatch only on an explicit user click; never automatically repeat a failed submission. */
async function send(id,button){const p=providers[id];let prompt;try{prompt=current();}catch(e){status(e.message);return;}
  if(!$('browser-external').checked){button.disabled=true;try{await workspace.send(id,prompt,$('browser-relay').value,$('browser-submit').checked);}catch(e){status(e.message);}finally{button.disabled=false;}return;}
  if($('bridge').value.trim()&&globalThis.chrome?.runtime?.sendMessage){button.disabled=true;try{const response=await bridge({type:'dispatch',provider:id,prompt,submit:$('auto').checked});status(response.message);}catch(e){status(`${e.message} No automatic retry. Clear the bridge ID to use manual mode.`);}finally{button.disabled=false;}return;}
  // Open synchronously with the user's click; copy asynchronously without blocking navigation.
  window.open(p.url,'_blank','noopener,noreferrer');try{await copy(providerPrompt(id,prompt));status(`${p.name} opened. Prompt copied; paste and submit there.`);}catch(e){status(`${p.name} opened. ${e.message}`);}}
for(const [id,p] of Object.entries(providers)){const button=document.createElement('button');button.textContent=p.name;button.onclick=()=>send(id,button);$('providers').append(button);const option=document.createElement('option');option.value=id;option.textContent=p.name;$('target').append(option);}
$('target').value=load('otherwise.target','midjourney');if(!$('target').value)$('target').value='midjourney';$('target').onchange=()=>store('otherwise.target',$('target').value);
$('new-send').onclick=async()=>{if($('mode').value==='grammar'){try{display(procedural());}catch(e){status(e.message);return;}send($('target').value,$('new-send'));return;}const ok=await fresh();if(ok){if(!$('browser-external').checked)await send($('target').value,$('new-send'));else status('Generated on device. Choose a provider to send.');}};
try{display(procedural());}catch(e){status(e.message);}render();if('serviceWorker'in navigator)navigator.serviceWorker.register('./sw.js').catch(e=>status(`Offline installation unavailable: ${e.message}`));
