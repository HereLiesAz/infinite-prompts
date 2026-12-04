import {localGenerator} from './model.mjs';
import {createBrowserWorkspace} from './browser-workspace.mjs';
import {generate,SUFFIX,families} from './grammar.mjs';
import {providers,providerPrompt} from './providers.mjs';
const $=id=>document.getElementById(id);
const load=(key,fallback)=>{try{return JSON.parse(localStorage.getItem(key))??fallback;}catch{return fallback;}};
const store=(key,value)=>{try{localStorage.setItem(key,JSON.stringify(value));}catch{status('Local storage unavailable.');}};
const status=message=>$('status').textContent=message;
let kept=load('otherwise.kept',[]),recent=load('otherwise.recent',[]),rejected=load('otherwise.rejected',[]);
const local=localGenerator(status);
const workspace=createBrowserWorkspace({root:$('browser-workspace'),view:$('browser-view'),state:$('browser-state'),panel:$('browser-panel'),close:$('browser-close'),status});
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
function procedural(){const avoid=[...recent,...rejected];try{return generate({family:$('family').value,avoid}).core;}catch{return generate({family:$('family').value,avoid:avoid.slice(0,20)}).core;}}
function display(core){$('premise').value=core;recent=[core,...recent].slice(0,500);store('otherwise.recent',recent);updateFavorite();}
async function fresh(){
  if(generating)return false;
  const mode=$('mode').value;
  if(mode==='grammar'){display(procedural());status('');return true;}
  generating=true;
  const controls=['mode','family','premise','generate','new-send','save','reject'].map($);
  const old=controls.map(c=>c.disabled);controls.forEach(c=>c.disabled=true);
  try{if(!navigator.serviceWorker?.controller)throw Error('Reload after PWA installation to enable local asset caching.');const seed=mode==='lfm'?'':procedural();display(await local({mode,seed,kept,rejected,recent}));status('Generated on device.');return true;}
  catch(e){display(procedural());status(`Local model unavailable: ${e.message} Grammar fallback shown; not automatically sent.`);return false;}
  finally{generating=false;controls.forEach((c,i)=>c.disabled=old[i]);}
}
function current(){const core=$('premise').value.trim();if(!core)throw new Error('Generate or enter a premise first.');return `${core} ${SUFFIX}`;}
async function copy(text){if(navigator.clipboard?.writeText){try{await navigator.clipboard.writeText(text);return;}catch{}}const el=document.createElement('textarea');el.value=text;document.body.append(el);el.select();const ok=document.execCommand('copy');el.remove();if(!ok)throw new Error('Clipboard unavailable. Copy the premise manually.');}
function bridge(message){return new Promise((resolve,reject)=>{const id=$('bridge').value.trim();if(!/^[a-p]{32}$/.test(id)||!globalThis.chrome?.runtime?.sendMessage){reject(new Error('Desktop bridge unavailable.'));return;}try{chrome.runtime.sendMessage(id,message,response=>{const err=chrome.runtime.lastError;if(err)reject(new Error(err.message));else if(!response?.ok)reject(new Error(response?.message||'Bridge did not respond.'));else resolve(response);});}catch(e){reject(e);}});}
/** Reflect the currently edited premise in the favorite control. */
function updateFavorite(){const button=$('save');const selected=kept.includes($('premise').value.trim());button.setAttribute('aria-pressed',String(selected));button.textContent=selected?'★ Favorited':'☆ Favorite';}
function render(){updateFavorite();const list=$('history');list.replaceChildren();if(!kept.length){list.textContent='No favorites yet.';return;}for(const core of kept){const row=document.createElement('div');row.className='history-item';const p=document.createElement('p');p.textContent=core;const use=document.createElement('button');use.textContent='Use';use.onclick=()=>{$('premise').value=core;updateFavorite();window.scrollTo({top:0,behavior:'smooth'});};const del=document.createElement('button');del.textContent='Remove';del.onclick=()=>{kept=kept.filter(x=>x!==core);store('otherwise.kept',kept);render();};row.append(p,use,del);list.append(row);}}
$('generate').onclick=fresh;$('copy').onclick=async()=>{try{await copy(current());status('Copied.');}catch(e){status(e.message);}};$('premise').addEventListener('input',updateFavorite);
$('save').onclick=()=>{const core=$('premise').value.trim();if(!core)return;const selected=kept.includes(core);if(selected){kept=kept.filter(x=>x!==core);}else{kept.unshift(core);rejected=rejected.filter(x=>x!==core);store('otherwise.rejected',rejected);}store('otherwise.kept',kept);render();status(selected?'Removed from favorites.':'Added to favorites.');};
$('reject').onclick=()=>{const core=$('premise').value.trim();if(!core)return;rejected=[core,...rejected.filter(x=>x!==core)].slice(0,500);kept=kept.filter(x=>x!==core);store('otherwise.rejected',rejected);store('otherwise.kept',kept);render();status('Rejected; recorded as negative feedback.');};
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
$('new-send').onclick=async()=>{if($('mode').value==='grammar'){display(procedural());send($('target').value,$('new-send'));return;}const ok=await fresh();if(ok){if(!$('browser-external').checked)await send($('target').value,$('new-send'));else status('Generated on device. Choose a provider to send.');}};
display(procedural());render();if('serviceWorker'in navigator)navigator.serviceWorker.register('./sw.js').catch(e=>status(`Offline installation unavailable: ${e.message}`));
