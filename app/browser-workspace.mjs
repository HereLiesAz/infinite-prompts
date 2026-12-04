import {providers} from './providers.mjs';
import {validDownload} from './download-evidence.mjs';

/** The relay is selected by the user. Never default to a shared public proxy. */
export function relayURL(value){
  let url;
  try{url=new URL(value.trim());}catch{throw Error('Enter a trusted Wisp relay URL.');}
  if(url.username||url.password||url.search||url.hash)throw Error('Use a relay URL without credentials, query or fragment.');
  if(url.protocol!=='wss:'&&!(url.protocol==='ws:'&&['127.0.0.1','localhost','[::1]'].includes(url.hostname)))throw Error('Use WSS or a loopback WS relay.');
  return url.href;
}

/** Build only a same-origin VM frame URL; provider pages run inside the guest, not in a host iframe. */
export function frameURL(base,provider,relay){
  if(!Object.hasOwn(providers,provider))throw Error('Unknown provider.');
  const url=new URL('./browser-runtime/vm.html',base);
  url.search=new URLSearchParams({browser:'chromium',url:providers[provider].url,wisp:relayURL(relay),mem:'2048',cpus:'2'}).toString();
  return url;
}

/** Accept only responses from the exact VM frame and matching request. */
export function trustedMessage(event,source,origin){
  return Boolean(source&&event.source===source&&event.origin===origin&&event.data&&typeof event.data==='object');
}

/** Own the embedded VM lifetime. Opening or switching never queues a submission. */
export function createBrowserWorkspace({root,view,state,panel,close,status,onDownload=()=>{},onDispatch=()=>{}}){
  let frame,provider,relay,ready=false,pending,opening=false;
  const origin=location.origin;
  function report(message){state.textContent=message;status(message);}
  function reset(){
    if(pending){clearTimeout(pending.timer);pending.reject(Error('Browser closed; submission status unknown.'));pending=null;}
    frame?.remove();frame=null;provider=null;relay=null;ready=false;
    root.hidden=true;document.body.classList.remove('browser-active','panel-hidden');
    panel.textContent='Hide prompts';panel.setAttribute('aria-expanded','true');
  }
  panel.onclick=()=>{
    const hidden=document.body.classList.toggle('panel-hidden');
    panel.textContent=hidden?'Show prompts':'Hide prompts';panel.setAttribute('aria-expanded',String(!hidden));
  };
  close.onclick=()=>{reset();status('Embedded browser closed. Guest login session ended.');};
  window.addEventListener('message',event=>{
    if(!trustedMessage(event,frame?.contentWindow,origin))return;
    const data=event.data;
    if(data.type==='infinite-download'){if(validDownload(data.record))onDownload(data.record);return;}
    if(data.type==='infinite-download-ready'){if(data.ok!==true)report('Browser download observation unavailable; no download feedback will be recorded.');return;}
    if(data.type==='infinite-ready'){ready=data.ok===true;report(ready?'Browser control ready. Sign in if needed, then send a prompt.':'Browser control unavailable. Use the guest manually.');return;}
    if(data.type==='infinite-result'&&pending&&data.id===pending.id){
      const request=pending;pending=null;clearTimeout(request.timer);
      if(data.ok===true&&typeof data.message==='string')request.resolve(data.message);
      else request.reject(Error(typeof data.message==='string'?data.message:'Guest request failed.'));
    }
  });
  async function open(id,endpoint){
    if(opening)throw Error('Browser is already opening.');
    if(!crossOriginIsolated)throw Error('Reload after the app service worker activates to enable WASM isolation.');
    opening=true;
    try{
      const target=frameURL(location.href,id,endpoint);
      const marker=await fetch(new URL('./browser-runtime/runtime.json',location.href),{cache:'no-store'});
      if(!marker.ok)throw Error('WASM browser runtime is not built.');
      const meta=await marker.json().catch(()=>null);
      if(meta?.protocol!==2)throw Error('WASM browser runtime is missing or incompatible.');
      reset();provider=id;relay=endpoint;
      frame=document.createElement('iframe');frame.title='Embedded Chromium browser';frame.allow='cross-origin-isolated';frame.src=target.href;
      view.append(frame);root.hidden=false;document.body.classList.add('browser-active');
      report('Starting '+providers[id].name+' inside the WASM browser. Nothing has been submitted.');
    }finally{opening=false;}
  }
  return {
    async send(id,prompt,endpoint,submit){
      endpoint=relayURL(endpoint);
      if(!Object.hasOwn(providers,id)||typeof prompt!=='string'||!prompt.trim()||prompt.length>8000||typeof submit!=='boolean')throw Error('Invalid browser request.');
      if(pending)throw Error('A prompt request is already running.');
      if(!frame||relay!==endpoint){await open(id,endpoint);return;}
      if(provider!==id){
        provider=id;
        frame.contentWindow.postMessage({type:'navigate',url:providers[id].url},origin);
        report('Navigating to '+providers[id].name+'. Send again when its composer is ready.');
        return;
      }
      if(!ready)throw Error('Browser is still starting or its controls are unavailable. Nothing submitted.');
      const requestId=crypto.randomUUID();
      const response=new Promise((resolve,reject)=>{
        const timer=setTimeout(()=>{pending=null;reject(Error('Guest response timed out. Inspect the browser; do not automatically retry.'));},75000);
        pending={id:requestId,resolve,reject,timer};
      });
      frame.contentWindow.postMessage({type:'infinite-send',id:requestId,provider:id,prompt,submit},origin);
      const message=await response;
      onDispatch({id:requestId,provider:id,prompt});
      report(message);
    }
  };
}
