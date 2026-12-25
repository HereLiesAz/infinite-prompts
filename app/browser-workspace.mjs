import {providers} from './providers.mjs';
import {validDownload} from './download-evidence.mjs';

/** Explicit trusted relay; never default to a shared public proxy. */
export function relayURL(value){
  let url;
  try{url=new URL(value.trim());}catch{throw Error('Enter a trusted Wisp relay URL.');}
  if(url.username||url.password||url.search||url.hash)throw Error('Use a relay URL without credentials, query or fragment.');
  if(url.protocol!=='wss:'&&!(url.protocol==='ws:'&&['127.0.0.1','localhost','[::1]'].includes(url.hostname)))throw Error('Use WSS or a loopback WS relay.');
  return url.href;
}
export function frameURL(base,provider,relay){
  if(!Object.hasOwn(providers,provider))throw Error('Unknown provider.');
  const url=new URL('./browser-runtime/vm.html',base);
  url.search=new URLSearchParams({browser:'chromium',url:providers[provider].url,wisp:relayURL(relay),mem:'2048',cpus:'2'}).toString();
  return url;
}
export function trustedMessage(event,source,origin){
  return Boolean(source&&event.source===source&&event.origin===origin&&event.data&&typeof event.data==='object');
}

/** Mandatory live browser surface. A visible guest window, explicit user login
 * confirmation and successful read-only composer probe are required before unlocking.
 * Session changes invalidate pending requests and asynchronously generated prompts. */
export function createBrowserWorkspace({root,view,state,panel,close,confirm,overlay,status,onDownload=()=>{},onDispatch=()=>{}}){
  let frame,provider,ready=false,authorized=false,pending,opening=false,epoch=0;
  const origin=location.origin;
  function report(message){state.textContent=message;status(message);}
  function sync(){
    // Never a hollow screen: the panel stays visible and is locked until the probe passes.
    for(const child of overlay.children??[])if(child.tagName!=='HEADER')child.inert=!authorized;
    panel.disabled=!authorized;
    confirm.disabled=!ready||authorized||!!pending||opening;
    close.disabled=!frame&&!opening;
  }
  function reset(){
    epoch++;authorized=false;ready=false;opening=false;
    if(pending){clearTimeout(pending.timer);pending.reject(Error('Browser changed; request outcome unknown. Do not retry automatically.'));pending=null;}
    frame?.remove();frame=null;provider=null;
    document.body.classList.remove('panel-hidden');
    panel.textContent='Hide prompts';panel.setAttribute('aria-expanded','true');
    sync();
  }
  function lock(){epoch++;authorized=false;document.body.classList.remove('panel-hidden');panel.textContent='Hide prompts';panel.setAttribute('aria-expanded','true');sync();}
  panel.onclick=()=>{
    if(!authorized)return;
    const hidden=document.body.classList.toggle('panel-hidden');
    panel.textContent=hidden?'Show prompts':'Hide prompts';panel.setAttribute('aria-expanded',String(!hidden));
  };
  close.onclick=()=>{reset();report('Browser closed. Reopen the provider and sign in to unlock prompts.');};
  window.addEventListener('message',event=>{
    if(!trustedMessage(event,frame?.contentWindow,origin))return;
    const data=event.data;
    if(data.type==='infinite-download'){if(validDownload(data.record))onDownload(data.record);return;}
    if(data.type==='infinite-download-ready'){if(data.ok!==true)report('Download observation unavailable.');return;}
    if(data.type==='infinite-ready'){
      ready=data.ok===true;opening=false;lock();
      report(ready?'Sign in on the visible website, then select I have signed in.':'Browser control unavailable. Prompt overlay locked.');
      return;
    }
    if(data.type==='infinite-result'&&pending&&data.id===pending.id){
      const request=pending;pending=null;clearTimeout(request.timer);sync();
      if(data.ok===true&&typeof data.message==='string')request.resolve(data);
      else request.reject(Error(typeof data.message==='string'?data.message:'Guest request failed.'));
    }
  });
  async function open(id,endpoint){
    endpoint=relayURL(endpoint);
    if(!Object.hasOwn(providers,id))throw Error('Unknown provider.');
    if(opening||pending)throw Error('Browser request already running.');
    if(!globalThis.crossOriginIsolated)throw Error('Reload after service worker activation to enable the browser.');
    reset();opening=true;const session=epoch;sync();
    report('Loading '+providers[id].name+' inside the browser…');
    try{
      const target=frameURL(location.href,id,endpoint);
      const marker=await fetch(new URL('./browser-runtime/runtime.json',location.href),{cache:'no-store'});
      if(!marker.ok)throw Error('WASM browser runtime is not built.');
      const meta=await marker.json().catch(()=>null);
      if(session!==epoch)return;
      if(meta?.protocol!==3)throw Error('WASM browser runtime is missing or incompatible.');
      provider=id;
      frame=document.createElement('iframe');frame.title=providers[id].name+' live browser';frame.allow='cross-origin-isolated';frame.src=target.href;
      view.append(frame);
    }finally{if(session===epoch){opening=false;sync();}}
  }
  function request(type,payload){
    if(!frame||!ready||pending||opening)throw Error('Browser is not ready.');
    const id=crypto.randomUUID();
    const promise=new Promise((resolve,reject)=>{
      const timer=setTimeout(()=>{pending=null;lock();const message='Guest response timed out. Inspect the browser; do not automatically retry.';report(message);reject(Error(message));},75000);
      pending={id,resolve,reject,timer};
    });
    sync();
    frame.contentWindow.postMessage({type,id,provider,...payload},origin);
    return promise;
  }
  confirm.onclick=async()=>{
    if(!ready||authorized||pending||opening)return;
    const session=epoch;
    try{
      const result=await request('infinite-check',{});
      if(session!==epoch)return;
      if(result.state!=='ready')throw Error('Provider composer is unavailable.');
      authorized=true;epoch++;sync();report('Login acknowledged; visible composer verified. Generate and send from the overlay.');
    }catch(error){if(session===epoch){lock();report(error.message);}}
  };
  root.hidden=false;sync();
  return {
    open,
    session(){return authorized&&ready&&frame?epoch:null;},
    /** Every dispatch sends, never merely fills. No launch, navigation or queue here. */
    async send(prompt,session){
      if(session===null||session!==epoch||!authorized||!ready||!frame)throw Error('Open the provider, sign in and confirm before sending.');
      if(typeof prompt!=='string'||!prompt.trim()||prompt.length>8000)throw Error('Invalid prompt.');
      if(pending)throw Error('A prompt request is already running.');
      const destination=provider;
      try{
        const result=await request('infinite-send',{prompt});
        if(session!==epoch)throw Error('Browser session changed; submission outcome unknown.');
        if(result.state!=='clicked')throw Error('Prompt was not sent. Inspect the live provider.');
        onDispatch({id:result.id,provider:destination,prompt});
        report(result.message);
      }catch(error){if(session===epoch){lock();report(error.message);}throw error;}
    }
  };
}
