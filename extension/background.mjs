import {providers,providerPrompt} from './providers.mjs';
// The local PWA is the sole accepted caller. No arbitrary URLs, script text or selectors.
const SOURCE='http://127.0.0.1:8765';
const adapters={
  midjourney:{hosts:['www.midjourney.com','midjourney.com'],inputs:['textarea[placeholder*="imagine" i]','input[placeholder*="imagine" i]','textarea[placeholder*="prompt" i]'],buttons:['button[aria-label="Submit"]','button[aria-label="Imagine"]','button[aria-label="Send"]'],labels:['imagine','submit prompt']},
  chatgpt:{hosts:['chatgpt.com'],inputs:['#prompt-textarea','[contenteditable="true"][data-placeholder]'],buttons:['button[data-testid="send-button"]','#composer-submit-button','button[aria-label="Send prompt"]'],labels:['send prompt']},
  gemini:{hosts:['gemini.google.com'],inputs:['rich-textarea [contenteditable="true"]','[contenteditable="true"][role="textbox"]','textarea[aria-label*="prompt" i]'],buttons:['button[aria-label="Send message"]','button[aria-label="Send"]'],labels:['send message']},
  flux:{hosts:['dashboard.bfl.ai'],inputs:['textarea[placeholder*="prompt" i]','textarea[aria-label*="prompt" i]'],buttons:['button[aria-label="Generate image"]','button[aria-label="Generate"]'],labels:['generate','generate image']},
};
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
/** Executed in the provider tab. Only writes a single, empty, visible recognized composer. */
async function fillAndMaybeSubmit(adapter,prompt,submit){
  if(location.protocol!=='https:'||!adapter.hosts.includes(location.hostname))return {state:'stop',reason:'Unexpected destination.'};
  const visible=e=>!!e&&e.getClientRects().length>0&&getComputedStyle(e).visibility!=='hidden'&&!e.closest('[aria-hidden="true"]');
  const writable=e=>visible(e)&&!e.disabled&&!e.readOnly&&(e.isContentEditable||e instanceof HTMLTextAreaElement||e instanceof HTMLInputElement);
  function unique(selectors,predicate){for(const selector of selectors){const matches=[...document.querySelectorAll(selector)].filter(predicate);if(matches.length===1)return matches[0];if(matches.length>1)return null;}return null;}
  const input=unique(adapter.inputs,writable);if(!input)return {state:'waiting'};
  const value=e=>e.isContentEditable?(e.innerText||e.textContent||''):e.value;
  if(value(input).trim())return {state:'stop',reason:'Composer is not empty.'};
  input.focus();
  if(input.isContentEditable){document.execCommand('insertText',false,prompt);}
  else{const prototype=input instanceof HTMLTextAreaElement?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;Object.getOwnPropertyDescriptor(prototype,'value').set.call(input,prompt);input.dispatchEvent(new Event('input',{bubbles:true}));}
  // Do not submit if the framework did not accept the complete text.
  await new Promise(r=>setTimeout(r,300));
  if(value(input).trim()!==prompt.trim())return {state:'stop',reason:'Composer did not retain the exact prompt.'};
  if(!submit)return {state:'filled'};
  const usable=e=>visible(e)&&!e.disabled&&e.getAttribute('aria-disabled')!=='true';
  const scope=input.closest('form')||input.closest('rich-textarea')?.parentElement||document;
  let button=unique(adapter.buttons,usable);
  if(!button){const candidates=[...scope.querySelectorAll('button')].filter(e=>usable(e)&&adapter.labels.includes((e.innerText||'').trim().toLowerCase()));if(candidates.length===1)button=candidates[0];}
  if(!button)return {state:'filled',reason:'Recognized submit control not found; submit manually.'};
  button.click();return {state:'clicked'};
}
