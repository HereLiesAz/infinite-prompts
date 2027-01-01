/** Fixed provider adapters used by the visible WASM guest. */
export const adapters={
  midjourney:{hosts:['www.midjourney.com','midjourney.com'],inputs:['textarea[placeholder*="imagine" i]','input[placeholder*="imagine" i]','textarea[placeholder*="prompt" i]'],buttons:['button[aria-label="Submit"]','button[aria-label="Imagine"]','button[aria-label="Send"]'],labels:['imagine','submit prompt']},
  chatgpt:{hosts:['chatgpt.com'],inputs:['#prompt-textarea','[contenteditable="true"][data-placeholder]'],buttons:['button[data-testid="send-button"]','#composer-submit-button','button[aria-label="Send prompt"]'],labels:['send prompt']},
  gemini:{hosts:['gemini.google.com'],inputs:['rich-textarea [contenteditable="true"]','[contenteditable="true"][role="textbox"]','textarea[aria-label*="prompt" i]'],buttons:['button[aria-label="Send message"]','button[aria-label="Send"]'],labels:['send message']},
  flux:{hosts:['dashboard.bfl.ai'],inputs:['textarea[placeholder*="prompt" i]','textarea[aria-label*="prompt" i]'],buttons:['button[aria-label="Generate image"]','button[aria-label="Generate"]'],labels:['generate','generate image']},
};
/**
 * Executed in the provider tab. Only writes a single, empty, visible recognized composer.
 * Android supplies the orb's normalized viewport point. An explicit point may identify an
 * editable text composer even if the provider changed its selectors; no untargeted fallback.
 * The read-only probe returns an identity key, and sends must revalidate that same point and key.
 */
export async function fillAndMaybeSubmit(adapter,prompt,submit,probe=false,target=null){
  if(location.protocol!=='https:'||!adapter.hosts.includes(location.hostname)||!['interactive','complete'].includes(document.readyState))return {state:'stop',reason:'Unexpected destination.'};
  const visible=e=>!!e&&e.getClientRects().length>0&&getComputedStyle(e).visibility==='visible'&&!e.closest('[aria-hidden="true"]');
  const writable=e=>visible(e)&&!e.disabled&&!e.readOnly&&(e.isContentEditable||e instanceof HTMLTextAreaElement||e instanceof HTMLInputElement);
  function unique(selectors,predicate){for(const selector of selectors){const matches=[...document.querySelectorAll(selector)].filter(predicate);if(matches.length===1)return matches[0];if(matches.length>1)return null;}return null;}
  const recognized=e=>adapter.inputs.some(selector=>e.matches(selector));
  const editableSelector='textarea,input,[contenteditable=""],[contenteditable="true"],[contenteditable="plaintext-only"]';
  const selectable=e=>writable(e)&&(recognized(e)||e.matches(editableSelector))&&
    (!(e instanceof HTMLInputElement)||(['text','search'].includes(e.type)&&
      !/(?:^|\s)(?:username|current-password|new-password|one-time-code)(?:\s|$)/i.test(e.getAttribute('autocomplete')||'')));
  let input,key;
  if(target!==null){
    if(!target||!Number.isFinite(target.x)||!Number.isFinite(target.y)||target.x<0||target.x>=1||target.y<0||target.y>=1)
      return {state:'stop',reason:'Place the orb inside the empty prompt box, then confirm.'};
    const viewport=window.visualViewport;
    const x=(viewport?.offsetLeft||0)+target.x*(viewport?.width||window.innerWidth);
    const y=(viewport?.offsetTop||0)+target.y*(viewport?.height||window.innerHeight);
    for(let hit=document.elementFromPoint(x,y);hit;hit=hit.parentElement){
      if(selectable(hit)){input=hit;break;}
    }
    if(!input)return {state:'waiting',reason:'No writable prompt box under the orb. Move the orb inside the empty prompt box and confirm.'};
    // Prefer a unique id, otherwise a precise ancestry path. Never include the input's contents.
    const path=[];
    for(let node=input;node&&node!==document.documentElement;node=node.parentElement){
      if(node.id&&[...document.querySelectorAll('[id]')].filter(e=>e.id===node.id).length===1){path.unshift(['id',node.id]);break;}
      if(!node.parentElement)break;
      path.unshift([node.tagName,Array.prototype.indexOf.call(node.parentElement.children,node)]);
    }
    key=JSON.stringify([location.href,path,input.tagName,input.getAttribute('type'),input.getAttribute('role'),input.getAttribute('contenteditable'),input.getAttribute('placeholder'),input.getAttribute('aria-label'),input.getAttribute('data-placeholder')]);
    if(key.length>4096||(!probe&&target.key!==key))
      return {state:'stop',reason:'The selected prompt box changed. Drop the orb on it again.'};
  }else input=unique(adapter.inputs,writable);
  if(!input)return {state:'waiting'};
  const value=e=>e.isContentEditable?(e.innerText||e.textContent||''):e.value;
  if(value(input).trim())return {state:'stop',reason:'Composer is not empty.'};
  if(probe)return target===null?{state:'ready'}:{state:'ready',targetKey:key};
  input.focus();
  if(input.isContentEditable){document.execCommand('insertText',false,prompt);}
  else{const prototype=input instanceof HTMLTextAreaElement?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;Object.getOwnPropertyDescriptor(prototype,'value').set.call(input,prompt);input.dispatchEvent(new Event('input',{bubbles:true}));}
  // Do not submit if the framework did not accept the complete text.
  await new Promise(r=>setTimeout(r,300));
  if(location.protocol!=='https:'||!adapter.hosts.includes(location.hostname)||!input.isConnected||!writable(input)||value(input).trim()!==prompt.trim())return {state:'stop',reason:'Composer did not retain the exact prompt.'};
  if(!submit)return {state:'filled'};
  const usable=e=>visible(e)&&!e.disabled&&e.getAttribute('aria-disabled')!=='true';
  // Never click an unrelated page-wide button: require a unique recognized submit control in the
  // composer's own container, stopping before a container that also holds another writable field.
  let button;
  for(let container=input.parentElement;container&&container!==document.body&&container!==document.documentElement;container=container.parentElement){
    const fields=[...container.querySelectorAll([...adapter.inputs,editableSelector].join(','))].filter(selectable);
    if(fields.some(e=>e!==input&&!input.contains(e)&&!e.contains(input)))break;
    const candidates=[...container.querySelectorAll('button')].filter(e=>usable(e)&&
      (adapter.buttons.some(selector=>e.matches(selector))||adapter.labels.includes((e.innerText||'').trim().toLowerCase())));
    if(candidates.length>1)break;
    if(candidates.length===1){button=candidates[0];break;}
  }
  if(!button)return {state:'filled',reason:'Recognized submit control not found; submit manually.'};
  button.click();return {state:'clicked'};
}

/**
 * Read-only hit test at the same normalized point as the composer. Only a visible, loaded,
 * substantial IMG counts (not a nearby image, icon, or hidden element). Hash the provider
 * origin and selected resource URL inside the page; never export the URL, cookies or pixels.
 * Resource identity is not a content hash: changed CDN URLs may identify a new review.
 */
export async function inspectImage(adapter,target){
  if(!adapter||location.protocol!=='https:'||!adapter.hosts.includes(location.hostname)||!['interactive','complete'].includes(document.readyState))return {state:'image-miss'};
  if(!target||!Number.isFinite(target.x)||!Number.isFinite(target.y)||target.x<0||target.x>=1||target.y<0||target.y>=1)return {state:'image-miss'};
  const viewport=window.visualViewport;
  const x=(viewport?.offsetLeft||0)+target.x*(viewport?.width||window.innerWidth);
  const y=(viewport?.offsetTop||0)+target.y*(viewport?.height||window.innerHeight);
  const image=document.elementFromPoint(x,y)?.closest('img');
  if(!image||!image.complete||image.naturalWidth<128||image.naturalHeight<128||image.closest('[aria-hidden="true"]')||getComputedStyle(image).visibility!=='visible')return {state:'image-miss'};
  const rect=image.getBoundingClientRect();
  if(rect.width<64||rect.height<64||x<rect.left||x>=rect.right||y<rect.top||y>=rect.bottom)return {state:'image-miss'};
  const raw=image.currentSrc||image.src;
  if(!raw)return {state:'image-miss'};
  const src=new URL(raw,location.href);
  if(!['https:','blob:','data:'].includes(src.protocol)||src.username||src.password)return {state:'image-miss'};
  src.hash='';
  const bytes=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(location.origin+'\n'+src.href));
  if(!image.isConnected||document.elementFromPoint(x,y)?.closest('img')!==image||new URL(image.currentSrc||image.src,location.href).href.split('#')[0]!==src.href)return {state:'image-miss'};
  return {state:'image-hit',digest:Array.from(new Uint8Array(bytes),b=>b.toString(16).padStart(2,'0')).join('')};
}

/**
 * Read-only: what sits under the orb right now, so it can wear a matching icon and accept a drop. The reply is one of
 * three words; no page text, address or element detail leaves the page. Thresholds for an image match [inspectImage].
 */
export async function underOrb(adapter,target){
  const miss={state:'hover',kind:'none'};
  if(!adapter||location.protocol!=='https:'||!adapter.hosts.includes(location.hostname))return miss;
  if(!target||!Number.isFinite(target.x)||!Number.isFinite(target.y)||target.x<0||target.x>=1||target.y<0||target.y>=1)return miss;
  const viewport=window.visualViewport;
  const x=(viewport?.offsetLeft||0)+target.x*(viewport?.width||window.innerWidth);
  const y=(viewport?.offsetTop||0)+target.y*(viewport?.height||window.innerHeight);
  const top=document.elementFromPoint(x,y);
  for(let e=top;e;e=e.parentElement){
    const field=e.isContentEditable||e instanceof HTMLTextAreaElement||(e instanceof HTMLInputElement&&['text','search'].includes(e.type));
    if(field&&!e.disabled&&!e.readOnly&&getComputedStyle(e).visibility==='visible'&&!e.closest('[aria-hidden="true"]'))return {state:'hover',kind:'text'};
  }
  const image=top?.closest('img');
  if(!image||!image.complete||image.naturalWidth<128||image.naturalHeight<128||image.closest('[aria-hidden="true"]'))return miss;
  const rect=image.getBoundingClientRect();
  return rect.width<64||rect.height<64?miss:{state:'hover',kind:'image'};
}
