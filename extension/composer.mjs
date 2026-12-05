/** Fixed provider adapters used by the visible WASM guest. */
export const adapters={
  midjourney:{hosts:['www.midjourney.com','midjourney.com'],inputs:['textarea[placeholder*="imagine" i]','input[placeholder*="imagine" i]','textarea[placeholder*="prompt" i]'],buttons:['button[aria-label="Submit"]','button[aria-label="Imagine"]','button[aria-label="Send"]'],labels:['imagine','submit prompt']},
  chatgpt:{hosts:['chatgpt.com'],inputs:['#prompt-textarea','[contenteditable="true"][data-placeholder]'],buttons:['button[data-testid="send-button"]','#composer-submit-button','button[aria-label="Send prompt"]'],labels:['send prompt']},
  gemini:{hosts:['gemini.google.com'],inputs:['rich-textarea [contenteditable="true"]','[contenteditable="true"][role="textbox"]','textarea[aria-label*="prompt" i]'],buttons:['button[aria-label="Send message"]','button[aria-label="Send"]'],labels:['send message']},
  flux:{hosts:['dashboard.bfl.ai'],inputs:['textarea[placeholder*="prompt" i]','textarea[aria-label*="prompt" i]'],buttons:['button[aria-label="Generate image"]','button[aria-label="Generate"]'],labels:['generate','generate image']},
};
/** Executed in the provider tab. Only writes a single, empty, visible recognized composer. */
export async function fillAndMaybeSubmit(adapter,prompt,submit,probe=false){
  if(location.protocol!=='https:'||!adapter.hosts.includes(location.hostname)||!['interactive','complete'].includes(document.readyState))return {state:'stop',reason:'Unexpected destination.'};
  const visible=e=>!!e&&e.getClientRects().length>0&&getComputedStyle(e).visibility==='visible'&&!e.closest('[aria-hidden="true"]');
  const writable=e=>visible(e)&&!e.disabled&&!e.readOnly&&(e.isContentEditable||e instanceof HTMLTextAreaElement||e instanceof HTMLInputElement);
  function unique(selectors,predicate){for(const selector of selectors){const matches=[...document.querySelectorAll(selector)].filter(predicate);if(matches.length===1)return matches[0];if(matches.length>1)return null;}return null;}
  const input=unique(adapter.inputs,writable);if(!input)return {state:'waiting'};
  const value=e=>e.isContentEditable?(e.innerText||e.textContent||''):e.value;
  if(value(input).trim())return {state:'stop',reason:'Composer is not empty.'};
  if(probe)return {state:'ready'};
  input.focus();
  if(input.isContentEditable){document.execCommand('insertText',false,prompt);}
  else{const prototype=input instanceof HTMLTextAreaElement?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;Object.getOwnPropertyDescriptor(prototype,'value').set.call(input,prompt);input.dispatchEvent(new Event('input',{bubbles:true}));}
  // Do not submit if the framework did not accept the complete text.
  await new Promise(r=>setTimeout(r,300));
  if(location.protocol!=='https:'||!adapter.hosts.includes(location.hostname)||!input.isConnected||!writable(input)||value(input).trim()!==prompt.trim())return {state:'stop',reason:'Composer did not retain the exact prompt.'};
  if(!submit)return {state:'filled'};
  const usable=e=>visible(e)&&!e.disabled&&e.getAttribute('aria-disabled')!=='true';
  const scope=input.closest('form')||input.closest('rich-textarea')?.parentElement||document;
  let button=unique(adapter.buttons,usable);
  if(!button){const candidates=[...scope.querySelectorAll('button')].filter(e=>usable(e)&&adapter.labels.includes((e.innerText||'').trim().toLowerCase()));if(candidates.length===1)button=candidates[0];}
  if(!button)return {state:'filled',reason:'Recognized submit control not found; submit manually.'};
  button.click();return {state:'clicked'};
}
