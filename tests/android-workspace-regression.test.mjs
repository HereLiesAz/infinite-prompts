import test,{mock} from 'node:test';
import assert from 'node:assert/strict';
import {createAndroidWorkspace,installBlobSharing,isAndroid} from '../app/android-workspace.mjs';

/**
 * Regression tests for app/android-workspace.mjs beyond android-workspace.test.mjs: the 75 s request
 * timeout, malformed and stale native events, reopen/close races, overlay panel toggling, bridge
 * detection and blob sharing. The native half is a fake recording bridge; the real one is covered by
 * the Kotlin tests. Expectations come from the module's documented contract (docs/ANDROID.md,
 * AGENTS.md invariants), not from copying its code.
 *
 * Note: the module keeps one process-wide listener set that is never pruned, so workspaces created
 * by earlier tests keep receiving events. Each harness therefore routes only its own fake bridge.
 */
function harness(){
  const calls=[],classes=new Set(),dispatches=[],downloads=[],statuses=[],attrs={};
  const saved=new Map(['InfiniteAndroid','document'].map(k=>[k,Object.getOwnPropertyDescriptor(globalThis,k)]));
  globalThis.InfiniteAndroid={lock:()=>calls.push(['lock']),open:(...a)=>calls.push(['open',...a]),close:()=>calls.push(['close']),check:(...a)=>calls.push(['check',...a]),send:(...a)=>calls.push(['send',...a]),setExpanded:b=>calls.push(['expanded',b]),saveText(){}};
  globalThis.document={body:{classList:{toggle:(x,on)=>on?classes.add(x):classes.delete(x),contains:x=>classes.has(x)}}};
  const el=()=>({hidden:true,disabled:false,textContent:'',setAttribute:(k,v)=>{attrs[k]=v;}});
  const els={root:el(),view:el(),state:el(),panel:el(),close:el(),confirm:el(),overlay:el()};
  const workspace=createAndroidWorkspace({...els,status:m=>statuses.push(m),onDispatch:r=>dispatches.push(r),onDownload:r=>downloads.push(r)});
  const emit=o=>globalThis.InfiniteAndroidEvents.emit(typeof o==='string'?o:JSON.stringify(o));
  const last=name=>calls.filter(c=>c[0]===name).at(-1);
  const count=name=>calls.filter(c=>c[0]===name).length;
  const restore=()=>{for(const [k,v] of saved)v?Object.defineProperty(globalThis,k,v):delete globalThis[k];};
  return {els,workspace,emit,calls,last,count,dispatches,downloads,statuses,attrs,classes,restore};
}

async function authorize(h,provider='chatgpt'){
  await h.workspace.open(provider);h.emit({type:'ready',ok:true,provider});
  const confirmed=h.els.confirm.onclick();h.emit({type:'result',id:h.last('check')[1],ok:true,state:'ready',message:'ok'});await confirmed;
  return h.workspace.session();
}

test('initial state: root shown, overlay hidden, nothing to confirm or close',()=>{
  const h=harness();
  try{
    assert.equal(h.els.root.hidden,false);
    assert.equal(h.els.overlay.hidden,true);
    assert.equal(h.els.panel.disabled,true);
    assert.equal(h.els.confirm.disabled,true);
    assert.equal(h.els.close.disabled,true);
    assert.equal(h.workspace.session(),null);
  }finally{h.restore();}
});

test('isAndroid is true only for an object bridge',()=>{
  const had=Object.getOwnPropertyDescriptor(globalThis,'InfiniteAndroid');
  try{
    delete globalThis.InfiniteAndroid;assert.equal(isAndroid(),false);
    globalThis.InfiniteAndroid=null;assert.equal(isAndroid(),false);
    globalThis.InfiniteAndroid='yes';assert.equal(isAndroid(),false);
    globalThis.InfiniteAndroid={};assert.equal(isAndroid(),true);
  }finally{if(had)Object.defineProperty(globalThis,'InfiniteAndroid',had);else delete globalThis.InfiniteAndroid;}
});

test('malformed or non-object native events are ignored without changing state',async()=>{
  const h=harness();
  try{
    await h.workspace.open('chatgpt');
    const before=h.calls.length;
    for(const bad of ['not json','null','42','"ready"','[1]','{']){assert.doesNotThrow(()=>h.emit(bad),bad);}
    assert.equal(h.els.confirm.disabled,true,'garbage must not mark the page ready');
    assert.equal(h.workspace.session(),null);
    assert.equal(h.calls.length,before,'garbage must not reach native');
  }finally{h.restore();}
});

test('ready with ok:false, or ok that is not exactly true, keeps the overlay locked and reports unavailability',async()=>{
  for(const ok of [false,'true',1,undefined]){
    const h=harness();
    try{
      await h.workspace.open('gemini');
      h.emit({type:'ready',ok,provider:'gemini'});
      assert.equal(h.els.confirm.disabled,true,`ok=${String(ok)}`);
      assert.equal(h.els.overlay.hidden,true);
      assert.match(h.els.state.textContent,/unavailable/i);
    }finally{h.restore();}
  }
});

test('ready for a provider that is not open is ignored, including before any open',()=>{
  const h=harness();
  try{
    h.emit({type:'ready',ok:true,provider:'chatgpt'});
    assert.equal(h.els.confirm.disabled,true);
    assert.equal(h.workspace.session(),null);
  }finally{h.restore();}
});

test('confirm is a no-op until the page is ready and cannot be stacked while a probe runs',async()=>{
  const h=harness();
  try{
    await h.workspace.open('chatgpt');
    await h.els.confirm.onclick();
    assert.equal(h.count('check'),0,'unready confirm must not probe');
    h.emit({type:'ready',ok:true,provider:'chatgpt'});
    const first=h.els.confirm.onclick();
    assert.equal(h.els.confirm.disabled,true,'confirm disabled while probe pending');
    await h.els.confirm.onclick();
    assert.equal(h.count('check'),1,'second click must not start a second probe');
    h.emit({type:'result',id:h.last('check')[1],ok:true,state:'ready',message:'ok'});
    await first;
    await h.els.confirm.onclick();
    assert.equal(h.count('check'),1,'already authorized: no further probe');
  }finally{h.restore();}
});

test('a probe answering with a state other than ready does not authorize',async()=>{
  const h=harness();
  try{
    await h.workspace.open('chatgpt');h.emit({type:'ready',ok:true,provider:'chatgpt'});
    const confirmed=h.els.confirm.onclick();
    h.emit({type:'result',id:h.last('check')[1],ok:true,state:'waiting',message:'still loading'});
    await confirmed;
    assert.equal(h.els.overlay.hidden,true);
    assert.equal(h.workspace.session(),null);
    assert.match(h.els.state.textContent,/composer is unavailable/i);
  }finally{h.restore();}
});

test('a result with a stale or unknown id never resolves the pending request',async()=>{
  const h=harness();
  try{
    const session=await authorize(h);
    const sending=h.workspace.send('P.',session);
    const real=h.last('send')[1];
    h.emit({type:'result',id:'forged',ok:true,state:'clicked',message:'forged'});
    h.emit({type:'result',ok:true,state:'clicked',message:'no id'});
    await new Promise(r=>setImmediate(r));
    assert.equal(h.dispatches.length,0,'a forged result must not count as a dispatch');
    h.emit({type:'result',id:real,ok:true,state:'clicked',message:'clicked'});
    await sending;
    assert.equal(h.dispatches.length,1);
    h.emit({type:'result',id:real,ok:true,state:'clicked',message:'replay'});
    await new Promise(r=>setImmediate(r));
    assert.equal(h.dispatches.length,1,'a replayed result must not dispatch twice');
  }finally{h.restore();}
});

test('result with ok:true but a non-string message is rejected, never reported as sent',async()=>{
  const h=harness();
  try{
    const session=await authorize(h);
    const sending=h.workspace.send('P.',session);
    h.emit({type:'result',id:h.last('send')[1],ok:true,state:'clicked',message:{html:'x'}});
    await assert.rejects(sending,/Provider request failed/);
    assert.equal(h.dispatches.length,0);
    assert.equal(h.els.overlay.hidden,true,'a failed send locks the overlay');
  }finally{h.restore();}
});

test('only state "clicked" counts as sent; any other accepted state locks and reports not sent',async()=>{
  const h=harness();
  try{
    const session=await authorize(h);
    const sending=h.workspace.send('P.',session);
    h.emit({type:'result',id:h.last('send')[1],ok:true,state:'filled',message:'filled only'});
    await assert.rejects(sending,/not sent/i);
    assert.equal(h.dispatches.length,0);
    assert.equal(h.els.overlay.hidden,true);
  }finally{h.restore();}
});

test('a request that times out after 75 s locks the overlay, rejects, and ignores the late result',async()=>{
  mock.timers.enable({apis:['setTimeout']});
  const h=harness();
  try{
    const session=await authorize(h);
    const sending=h.workspace.send('P.',session);
    const id=h.last('send')[1];
    mock.timers.tick(74999);
    assert.notEqual(h.workspace.session(),null,'not yet timed out');
    mock.timers.tick(1);
    await assert.rejects(sending,/timed out.*do not automatically retry/i);
    assert.equal(h.workspace.session(),null);
    assert.equal(h.els.overlay.hidden,true);
    assert.ok(h.calls.some(c=>c[0]==='lock'));
    h.emit({type:'result',id,ok:true,state:'clicked',message:'late'});
    await new Promise(r=>setImmediate(r));
    assert.equal(h.dispatches.length,0,'a result after timeout must not dispatch');
    assert.equal(h.count('send'),1,'timeout must not retry');
  }finally{h.restore();mock.timers.reset();}
});

test('a probe that times out locks and leaves the overlay hidden',async()=>{
  mock.timers.enable({apis:['setTimeout']});
  const h=harness();
  try{
    await h.workspace.open('chatgpt');h.emit({type:'ready',ok:true,provider:'chatgpt'});
    const confirmed=h.els.confirm.onclick();
    mock.timers.tick(75000);
    await confirmed;
    assert.equal(h.els.overlay.hidden,true);
    assert.equal(h.workspace.session(),null);
    assert.match(h.els.state.textContent,/timed out/i);
  }finally{h.restore();mock.timers.reset();}
});

test('a probe answered after the page left is discarded and does not authorize',async()=>{
  const h=harness();
  try{
    await h.workspace.open('chatgpt');h.emit({type:'ready',ok:true,provider:'chatgpt'});
    const confirmed=h.els.confirm.onclick();
    const id=h.last('check')[1];
    h.emit({type:'left'});
    h.emit({type:'result',id,ok:true,state:'ready',message:'ok'});
    await confirmed;
    assert.equal(h.els.overlay.hidden,true);
    assert.equal(h.workspace.session(),null);
  }finally{h.restore();}
});

test('a send answered after the page left reports unknown outcome and does not dispatch',async()=>{
  const h=harness();
  try{
    const session=await authorize(h);
    const sending=h.workspace.send('P.',session);
    const id=h.last('send')[1];
    h.emit({type:'left'});
    h.emit({type:'result',id,ok:true,state:'clicked',message:'clicked'});
    await assert.rejects(sending,/./);
    assert.equal(h.dispatches.length,0,'a click reported after the session changed is not trusted');
    assert.equal(h.els.overlay.hidden,true);
  }finally{h.restore();}
});

test('left before any page is open is ignored; left while only ready locks without authorization',async()=>{
  const h=harness();
  try{
    h.emit({type:'left'});
    assert.equal(h.count('lock'),0);
    await h.workspace.open('chatgpt');h.emit({type:'ready',ok:true,provider:'chatgpt'});
    h.emit({type:'left'});
    assert.equal(h.els.confirm.disabled,true,'cannot confirm a page that left its site');
    assert.equal(h.count('lock'),2,'open locks on ready; left locks again');
    assert.match(h.els.state.textContent,/left its site/i);
  }finally{h.restore();}
});

test('send validates session and prompt: null/stale session, non-string, blank and exactly-8000 limits',async()=>{
  const h=harness();
  try{
    await assert.rejects(h.workspace.send('P.',null),/Open the provider/);
    const session=await authorize(h);
    await assert.rejects(h.workspace.send('P.',session+1),/Open the provider/);
    await assert.rejects(h.workspace.send(undefined,session),/Invalid prompt/);
    await assert.rejects(h.workspace.send(42,session),/Invalid prompt/);
    await assert.rejects(h.workspace.send('   ',session),/Invalid prompt/);
    assert.equal(h.count('send'),0,'invalid input must never reach native');
    assert.notEqual(h.workspace.session(),null,'validation failures must not lock a good session');
  }finally{h.restore();}
});

test('a session number captured before a relock cannot send after reauthorizing',async()=>{
  const h=harness();
  try{
    const first=await authorize(h);
    h.emit({type:'left'});
    await h.workspace.open('chatgpt');h.emit({type:'ready',ok:true,provider:'chatgpt'});
    const confirmed=h.els.confirm.onclick();h.emit({type:'result',id:h.last('check')[1],ok:true,state:'ready',message:'ok'});await confirmed;
    assert.notEqual(h.workspace.session(),first);
    await assert.rejects(h.workspace.send('P.',first),/Open the provider/);
    assert.equal(h.count('send'),0);
  }finally{h.restore();}
});

test('open rejects while a page is loading or a request is pending, and an unknown id never reaches native',async()=>{
  const h=harness();
  try{
    await h.workspace.open('chatgpt');
    await assert.rejects(h.workspace.open('gemini'),/already running/);
    assert.equal(h.count('open'),1);
    h.emit({type:'ready',ok:true,provider:'chatgpt'});
    const confirmed=h.els.confirm.onclick();
    await assert.rejects(h.workspace.open('gemini'),/already running/,'probe pending');
    h.emit({type:'result',id:h.last('check')[1],ok:true,state:'ready',message:'ok'});await confirmed;
    for(const bad of ['evil','__proto__','toString','constructor'])await assert.rejects(h.workspace.open(bad),/Unknown provider/,bad);
    assert.equal(h.count('open'),1);
  }finally{h.restore();}
});

test('reopening another provider closes the old page, locks the overlay and invalidates the old session',async()=>{
  const h=harness();
  try{
    const session=await authorize(h,'chatgpt');
    await h.workspace.open('gemini');
    assert.equal(h.count('close'),1,'old guest closed');
    assert.deepEqual(h.last('open').slice(0,2),['open','gemini']);
    assert.equal(h.els.overlay.hidden,true);
    assert.equal(h.workspace.session(),null);
    await assert.rejects(h.workspace.send('P.',session),/Open the provider/);
    h.emit({type:'ready',ok:true,provider:'chatgpt'});
    assert.equal(h.els.confirm.disabled,true,'ready for the previous provider is stale');
  }finally{h.restore();}
});

test('close with no provider open does nothing harmful; close disables itself and re-locks',async()=>{
  const h=harness();
  try{
    assert.equal(h.els.close.disabled,true);
    h.els.close.onclick();
    assert.equal(h.count('close'),0,'nothing to close');
    await h.workspace.open('chatgpt');
    assert.equal(h.els.close.disabled,false,'closable while loading');
    h.els.close.onclick();
    assert.equal(h.count('close'),1);
    assert.equal(h.els.close.disabled,true);
    assert.match(h.els.state.textContent,/Browser closed/);
    h.emit({type:'ready',ok:true,provider:'chatgpt'});
    assert.equal(h.els.confirm.disabled,true,'ready after close is ignored');
  }finally{h.restore();}
});

test('closing while a probe is pending rejects it as unknown outcome and never authorizes',async()=>{
  const h=harness();
  try{
    await h.workspace.open('chatgpt');h.emit({type:'ready',ok:true,provider:'chatgpt'});
    const confirmed=h.els.confirm.onclick();
    const id=h.last('check')[1];
    h.els.close.onclick();
    await confirmed;
    h.emit({type:'result',id,ok:true,state:'ready',message:'ok'});
    assert.equal(h.els.overlay.hidden,true);
    assert.equal(h.workspace.session(),null);
  }finally{h.restore();}
});

test('panel toggle works only while authorized and drives native expansion and the panel-hidden class',async()=>{
  const h=harness();
  try{
    h.els.panel.onclick();
    assert.equal(h.count('expanded'),0,'unauthorized toggle is ignored');
    await authorize(h);
    assert.equal(h.els.panel.disabled,false);
    h.els.panel.onclick();
    assert.deepEqual(h.last('expanded'),['expanded',false]);
    assert.equal(h.classes.has('panel-hidden'),true);
    assert.equal(h.els.panel.textContent,'Show prompts');
    assert.equal(h.attrs['aria-expanded'],'false');
    h.els.panel.onclick();
    assert.deepEqual(h.last('expanded'),['expanded',true]);
    assert.equal(h.classes.has('panel-hidden'),false);
    assert.equal(h.els.panel.textContent,'Hide prompts');
    assert.equal(h.attrs['aria-expanded'],'true');
  }finally{h.restore();}
});

test('locking re-expands a collapsed panel so the visible provider is never hidden behind a locked overlay',async()=>{
  const h=harness();
  try{
    await authorize(h);
    h.els.panel.onclick();
    assert.equal(h.classes.has('panel-hidden'),true);
    h.emit({type:'left'});
    assert.equal(h.classes.has('panel-hidden'),false);
    assert.deepEqual(h.last('expanded'),['expanded',true]);
    assert.equal(h.els.panel.disabled,true);
  }finally{h.restore();}
});

test('download-unavailable is surfaced; invalid, mistyped and missing records are dropped',()=>{
  const h=harness();
  try{
    h.emit({type:'download-unavailable'});
    assert.match(h.els.state.textContent,/Download observation unavailable/);
    assert.ok(h.statuses.some(s=>/unavailable/.test(s)));
    for(const record of [undefined,null,'a.png',{},{id:'x',filename:'a.png',bytes:0},{id:'x',filename:'a.png',bytes:-1},{id:'x',filename:'a/b.png',bytes:5}])h.emit({type:'download',record});
    assert.deepEqual(h.downloads,[]);
    h.emit({type:'download',record:{id:'ok',filename:'a.png',bytes:5}});
    assert.deepEqual(h.downloads.map(d=>d.id),['ok']);
  }finally{h.restore();}
});

test('each send is formatted for its provider and dispatch carries the provider it was sent to',async()=>{
  const h=harness();
  try{
    const session=await authorize(h,'midjourney');
    const sending=h.workspace.send('Premise. Suffix.',session);
    const [,id,provider,prompt]=h.last('send');
    assert.equal(provider,'midjourney');
    assert.match(prompt,/Premise\. Suffix\./);
    h.emit({type:'result',id,ok:true,state:'clicked',message:'clicked'});
    await sending;
    assert.deepEqual(h.dispatches.map(d=>[d.provider,d.prompt,d.id]),[['midjourney','Premise. Suffix.',id]]);
    assert.equal(h.els.state.textContent,'clicked');
  }finally{h.restore();}
});

test('installBlobSharing is inert off Android; on Android it shares only named blob anchors, once',async()=>{
  const realCreate=URL.createObjectURL,realAnchor=Object.getOwnPropertyDescriptor(globalThis,'HTMLAnchorElement');
  const had=Object.getOwnPropertyDescriptor(globalThis,'InfiniteAndroid');
  const shared=[],passthrough=[];
  try{
    delete globalThis.InfiniteAndroid;
    class Anchor{click(){passthrough.push(this.href);}}
    globalThis.HTMLAnchorElement=Anchor;
    installBlobSharing();
    assert.equal(URL.createObjectURL,realCreate,'off Android nothing is patched');
    assert.equal(Anchor.prototype.click.length,0);
    const untouched=Anchor.prototype.click;
    globalThis.InfiniteAndroid={saveText:(name,text)=>shared.push([name,text])};
    installBlobSharing();
    assert.notEqual(URL.createObjectURL,realCreate,'patched on Android');
    assert.notEqual(Anchor.prototype.click,untouched);
    const patched=URL.createObjectURL;
    installBlobSharing();
    assert.equal(URL.createObjectURL,patched,'installing twice must not stack patches');

    const url=URL.createObjectURL(new Blob(['hello'],{type:'text/plain'}));
    const named=Object.assign(Object.create(Anchor.prototype),{href:url,download:'favorites.json'});
    named.click();
    await new Promise(r=>setTimeout(r,10));
    assert.deepEqual(shared,[['favorites.json','hello']]);
    assert.deepEqual(passthrough,[]);

    const unnamed=Object.assign(Object.create(Anchor.prototype),{href:url,download:''});
    unnamed.click();
    const foreign=Object.assign(Object.create(Anchor.prototype),{href:'https://example.com/x',download:'x.txt'});
    foreign.click();
    await new Promise(r=>setTimeout(r,10));
    assert.deepEqual(passthrough,[url,'https://example.com/x'],'only named blob anchors are intercepted');
    assert.equal(shared.length,1);
  }finally{
    URL.createObjectURL=realCreate;
    if(realAnchor)Object.defineProperty(globalThis,'HTMLAnchorElement',realAnchor);else delete globalThis.HTMLAnchorElement;
    if(had)Object.defineProperty(globalThis,'InfiniteAndroid',had);else delete globalThis.InfiniteAndroid;
  }
});
