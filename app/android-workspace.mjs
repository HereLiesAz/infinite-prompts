import {providers,providerPrompt} from './providers.mjs';
import {validDownload} from './download-evidence.mjs';

/** True only inside the Android shell, which injects the native bridge into the overlay view. */
export const isAndroid=()=>typeof globalThis.InfiniteAndroid==='object'&&globalThis.InfiniteAndroid!==null;

/** Native-to-overlay events arrive here as JSON; the shell calls InfiniteAndroidEvents.emit(json). */
const listeners=new Set();
globalThis.InfiniteAndroidEvents={emit(json){let data;try{data=JSON.parse(json);}catch{return;}if(data&&typeof data==='object')for(const f of [...listeners])f(data);}};

/** Blob downloads (favorites export, study packets) have no WebView download path: hand the text to the
 * native share sheet instead. Only anchors that carry a download name and a blob URL are intercepted. */
export function installBlobSharing(){
  if(!isAndroid()||installBlobSharing.done)return;
  installBlobSharing.done=true;
  const blobs=new Map(),create=URL.createObjectURL.bind(URL);
  URL.createObjectURL=blob=>{const url=create(blob);if(blob instanceof Blob){if(blobs.size>=20)blobs.delete(blobs.keys().next().value);blobs.set(url,blob);}return url;};
  const click=HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click=function(){
    const blob=blobs.get(this.href);
    if(!this.download||!blob)return click.call(this);
    blob.text().then(text=>globalThis.InfiniteAndroid.saveText(this.download,text));
  };
}

/** Same contract as createBrowserWorkspace (browser-workspace.mjs), backed by two native WebViews:
 * the provider's real website above, this overlay below. Native code owns the provider page, checks its
 * HTTPS host and runs the fixed composer adapters; this module never sees page content. A visible page,
 * explicit sign-in acknowledgment and a successful read-only probe are required before unlocking. */
export function createAndroidWorkspace({root,view,state,panel,close,confirm,overlay,status,onDownload=()=>{},onDispatch=()=>{}}){
  const native=globalThis.InfiniteAndroid;
  let provider=null,ready=false,authorized=false,pending=null,opening=false,epoch=0;
  function report(message){state.textContent=message;status(message);}
  function sync(){
    overlay.hidden=!authorized;
    panel.disabled=!authorized;
    confirm.disabled=!ready||authorized||!!pending||opening;
    close.disabled=!provider&&!opening;
  }
  function expand(open){panel.textContent=open?'Hide prompts':'Show prompts';panel.setAttribute('aria-expanded',String(open));document.body.classList.toggle('panel-hidden',!open);native.setExpanded(open);}
  function lock(){epoch++;authorized=false;native.lock();expand(true);sync();}
  function reset(){
    epoch++;authorized=false;ready=false;opening=false;
    if(pending){clearTimeout(pending.timer);pending.reject(Error('Browser changed; request outcome unknown. Do not retry automatically.'));pending=null;}
    if(provider)native.close();
    provider=null;expand(true);sync();
  }
  panel.onclick=()=>{if(authorized)expand(document.body.classList.contains('panel-hidden'));};
  close.onclick=()=>{reset();report('Browser closed. Reopen the provider and sign in to unlock prompts.');};
  listeners.add(data=>{
    if(data.type==='download'){if(validDownload(data.record))onDownload(data.record);return;}
    if(data.type==='download-unavailable'){report('Download observation unavailable for this file.');return;}
    if(data.type==='ready'&&provider&&data.provider===provider){
      ready=data.ok===true;opening=false;lock();
      report(ready?'Sign in on the visible website, then select I have signed in.':'Provider page unavailable. Prompt overlay locked.');
      return;
    }
    if(data.type==='left'&&provider){if(authorized||ready){ready=false;lock();report('The provider page left its site. Prompt overlay locked; reopen the provider.');}return;}
    if(data.type==='result'&&pending&&data.id===pending.id){
      const request=pending;pending=null;clearTimeout(request.timer);sync();
      if(data.ok===true&&typeof data.message==='string')request.resolve(data);
      else request.reject(Error(typeof data.message==='string'?data.message:'Provider request failed.'));
    }
  });
  async function open(id){
    if(!Object.hasOwn(providers,id))throw Error('Unknown provider.');
    if(opening||pending)throw Error('Browser request already running.');
    reset();opening=true;provider=id;sync();
    report('Loading '+providers[id].name+'…');
    native.open(id,providers[id].url);
  }
  function request(type,payload){
    if(!provider||!ready||pending||opening)throw Error('Browser is not ready.');
    const id=crypto.randomUUID();
    const promise=new Promise((resolve,reject)=>{
      const timer=setTimeout(()=>{pending=null;lock();const message='Provider response timed out. Inspect the browser; do not automatically retry.';report(message);reject(Error(message));},75000);
      pending={id,resolve,reject,timer};
    });
    sync();
    if(type==='check')native.check(id,provider);else native.send(id,provider,providerPrompt(provider,payload.prompt));
    return promise;
  }
  confirm.onclick=async()=>{
    if(!ready||authorized||pending||opening)return;
    const session=epoch;
    try{
      const result=await request('check',{});
      if(session!==epoch)return;
      if(result.state!=='ready')throw Error('Provider composer is unavailable.');
      authorized=true;epoch++;sync();report('Login acknowledged; visible composer verified. Generate and send from the overlay.');
    }catch(error){if(session===epoch){lock();report(error.message);}}
  };
  root.hidden=false;sync();
  return {
    open,
    session(){return authorized&&ready&&provider?epoch:null;},
    /** Every dispatch sends, never merely fills. No launch, navigation or queue here. */
    async send(prompt,session){
      if(session===null||session!==epoch||!authorized||!ready||!provider)throw Error('Open the provider, sign in and confirm before sending.');
      if(typeof prompt!=='string'||!prompt.trim()||prompt.length>8000)throw Error('Invalid prompt.');
      if(pending)throw Error('A prompt request is already running.');
      if(providerPrompt(provider,prompt).length>8000)throw Error('Prompt is too long for this provider.');
      const destination=provider;
      try{
        const result=await request('send',{prompt});
        if(session!==epoch)throw Error('Browser session changed; submission outcome unknown.');
        if(result.state!=='clicked')throw Error('Prompt was not sent. Inspect the live provider.');
        onDispatch({id:result.id,provider:destination,prompt});
        report(result.message);
      }catch(error){if(session===epoch){lock();report(error.message);}throw error;}
    }
  };
}
