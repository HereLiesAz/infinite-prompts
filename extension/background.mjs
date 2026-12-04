import {providers,providerPrompt} from './providers.mjs';
import {adapters,fillAndMaybeSubmit} from './composer.mjs';
// The local PWA is the sole accepted caller. No arbitrary URLs, script text or selectors.
const SOURCE='http://127.0.0.1:8765';
function localSender(sender){try{return new URL(sender.url).origin===SOURCE;}catch{return false;}}
const busy=new Set();
chrome.runtime.onMessageExternal.addListener((msg,sender,respond)=>{
  if(!localSender(sender)){respond({ok:false,message:'Untrusted origin.'});return false;}
  if(msg?.type==='ping'){respond({ok:true,message:'Desktop bridge connected.'});return false;}
  if(msg?.type!=='dispatch'||!Object.hasOwn(providers,msg.provider)||typeof msg.prompt!=='string'||!msg.prompt.trim()||msg.prompt.length>8000||typeof msg.submit!=='boolean'){
    respond({ok:false,message:'Invalid request.'});return false;
  }
  if(busy.has(msg.provider)){respond({ok:false,message:'A request is already running for this provider.'});return false;}
  busy.add(msg.provider);
  dispatch(msg).then(message=>respond({ok:true,message}),e=>respond({ok:false,message:e.message})).finally(()=>busy.delete(msg.provider));return true;
});
/** Open a fresh tab; never reuse a conversation or retry a dispatched click. */
async function dispatch(msg){
  const adapter=adapters[msg.provider], provider=providers[msg.provider];
  const tab=await chrome.tabs.create({url:provider.url,active:true});
  // Bound the wait; login pages and unexpected redirects require manual intervention.
  const end=Date.now()+18000;
  while(Date.now()<end){
    await new Promise(r=>setTimeout(r,500));
    try{
      const current=await chrome.tabs.get(tab.id);
      if(!current.url||!adapter.hosts.includes(new URL(current.url).hostname)||current.status!=='complete')continue;
      const results=await chrome.scripting.executeScript({target:{tabId:tab.id},func:fillAndMaybeSubmit,args:[adapter,providerPrompt(msg.provider,msg.prompt),msg.submit]});
      const outcome=results[0]?.result;
      if(outcome?.state==='waiting')continue;
      if(outcome?.state==='clicked')return `${provider.name}: submit clicked; acceptance not verified.`;
      if(outcome?.state==='filled')return `${provider.name}: prompt filled. ${outcome.reason||'Review and submit manually.'}`;
      if(outcome?.state==='stop')return `${provider.name}: ${outcome.reason} No submission attempted.`;
      return `${provider.name}: unexpected response; inspect the tab. No automatic retry.`;
    }catch(e){throw new Error(`${provider.name}: ${e.message}. Inspect the tab; no automatic retry.`);}
  }
  return `${provider.name}: composer not found. Sign in if necessary and paste manually.`;
}
