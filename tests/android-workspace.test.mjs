import test from 'node:test';
import assert from 'node:assert/strict';
import {createAndroidWorkspace} from '../app/android-workspace.mjs';

/** Drive the workspace through a fake native bridge; the shell's real half is covered by the Kotlin tests. */
function harness(){
  const calls=[],classes=new Set(),dispatches=[],downloads=[];
  const saved=new Map(['InfiniteAndroid','document'].map(k=>[k,Object.getOwnPropertyDescriptor(globalThis,k)]));
  globalThis.InfiniteAndroid={lock:()=>calls.push(['lock']),open:(...a)=>calls.push(['open',...a]),close:()=>calls.push(['close']),check:(...a)=>calls.push(['check',...a]),send:(...a)=>calls.push(['send',...a]),setExpanded:b=>calls.push(['expanded',b]),modelState:()=>'ready',installModel(){},saveText(){}};
  globalThis.document={body:{classList:{toggle:(x,on)=>on?classes.add(x):classes.delete(x),contains:x=>classes.has(x)}}};
  const el=()=>({hidden:true,disabled:false,textContent:'',setAttribute(){}});
  const els={root:el(),view:el(),state:el(),panel:el(),close:el(),confirm:el(),overlay:el()};
  const workspace=createAndroidWorkspace({...els,status(){},onDispatch:r=>dispatches.push(r),onDownload:r=>downloads.push(r)});
  const emit=o=>globalThis.InfiniteAndroidEvents.emit(JSON.stringify(o));
  const last=name=>calls.filter(c=>c[0]===name).at(-1);
  const restore=()=>{for(const [k,v] of saved)v?Object.defineProperty(globalThis,k,v):delete globalThis[k];};
  return {els,workspace,emit,calls,last,dispatches,downloads,classes,restore};
}

test('overlay is locked until the provider page is ready and a composer probe passes',async()=>{
  const h=harness();
  try{
    await h.workspace.open('chatgpt');
    assert.deepEqual(h.last('open'),['open','chatgpt','https://chatgpt.com/']);
    assert.equal(h.els.overlay.hidden,true);
    assert.equal(h.els.confirm.disabled,true,'cannot confirm before the page is ready');
    assert.equal(h.workspace.session(),null);
    h.emit({type:'ready',ok:true,provider:'chatgpt'});
    assert.equal(h.els.confirm.disabled,false);
    assert.equal(h.workspace.session(),null,'ready is not authorization');
    const confirmed=h.els.confirm.onclick();
    const [,id,provider]=h.last('check');
    assert.equal(provider,'chatgpt');
    h.emit({type:'result',id,ok:true,state:'ready',message:'ok'});
    await confirmed;
    assert.equal(h.els.overlay.hidden,false);
    assert.notEqual(h.workspace.session(),null);
  }finally{h.restore();}
});

test('a failed probe keeps the overlay locked; a stale ready for another provider is ignored',async()=>{
  const h=harness();
  try{
    await h.workspace.open('gemini');
    h.emit({type:'ready',ok:true,provider:'midjourney'});
    assert.equal(h.els.confirm.disabled,true);
    h.emit({type:'ready',ok:true,provider:'gemini'});
    const confirmed=h.els.confirm.onclick();
    h.emit({type:'result',id:h.last('check')[1],ok:false,state:'waiting',message:'No unique, empty, visible composer found on the page.'});
    await confirmed;
    assert.equal(h.els.overlay.hidden,true);
    assert.equal(h.workspace.session(),null);
    await assert.rejects(h.workspace.send('prompt',h.workspace.session()),/Open the provider/);
  }finally{h.restore();}
});

async function authorize(h,provider='chatgpt'){
  await h.workspace.open(provider);h.emit({type:'ready',ok:true,provider});
  const confirmed=h.els.confirm.onclick();h.emit({type:'result',id:h.last('check')[1],ok:true,state:'ready',message:'ok'});await confirmed;
  return h.workspace.session();
}

test('send formats for the provider, dispatches once, and never retries',async()=>{
  const h=harness();
  try{
    const session=await authorize(h);
    const sending=h.workspace.send('Premise. Suffix.',session);
    const [,id,provider,prompt]=h.last('send');
    assert.equal(provider,'chatgpt');
    assert.equal(prompt,'Generate an image: Premise. Suffix.');
    await assert.rejects(h.workspace.send('second',session),/already running/);
    h.emit({type:'result',id,ok:true,state:'clicked',message:'clicked'});
    await sending;
    assert.equal(h.calls.filter(c=>c[0]==='send').length,1);
    assert.deepEqual(h.dispatches.map(d=>[d.provider,d.prompt]),[['chatgpt','Premise. Suffix.']]);
  }finally{h.restore();}
});

test('a rejected send locks the overlay and is not retried',async()=>{
  const h=harness();
  try{
    const session=await authorize(h,'midjourney');
    const sending=h.workspace.send('P.',session);
    h.emit({type:'result',id:h.last('send')[1],ok:false,state:'stop',message:'Composer is not empty.'});
    await assert.rejects(sending,/not empty/);
    assert.equal(h.els.overlay.hidden,true);
    assert.equal(h.calls.filter(c=>c[0]==='send').length,1);
    assert.equal(h.dispatches.length,0);
  }finally{h.restore();}
});

test('leaving the provider site, or closing, invalidates the session and pending work',async()=>{
  const h=harness();
  try{
    let session=await authorize(h);
    h.emit({type:'left'});
    assert.equal(h.workspace.session(),null);
    await assert.rejects(h.workspace.send('P.',session),/Open the provider/);
    session=await authorize(h,'flux');
    const sending=h.workspace.send('P.',session);
    h.els.close.onclick();
    await assert.rejects(sending,/outcome unknown/);
    assert.equal(h.workspace.session(),null);
    assert.deepEqual(h.last('close'),['close']);
  }finally{h.restore();}
});

test('rejects unknown providers, oversize prompts, and forwards only valid downloads',async()=>{
  const h=harness();
  try{
    await assert.rejects(h.workspace.open('evil'),/Unknown provider/);
    const session=await authorize(h);
    await assert.rejects(h.workspace.send('x'.repeat(8001),session),/Invalid prompt/);
    h.emit({type:'download',record:{id:'dm-1',filename:'a.png',bytes:10}});
    h.emit({type:'download',record:{id:'dm-2',filename:'../a.png',bytes:10}});
    h.emit({type:'download',record:{id:'dm-3',filename:'a.txt',bytes:10}});
    assert.deepEqual(h.downloads.map(d=>d.id),['dm-1']);
  }finally{h.restore();}
});

test('locking tells native to drop its authorization and request in flight',async()=>{
  const h=harness();
  try{
    const session=await authorize(h);
    h.emit({type:'left'});
    assert.ok(h.calls.some(c=>c[0]==='lock'));
    await assert.rejects(h.workspace.send('P.',session),/Open the provider/);
  }finally{h.restore();}
});

test('a prompt that only exceeds the limit once formatted is refused before native is called',async()=>{
  const h=harness();
  try{
    const session=await authorize(h,'gemini');
    await assert.rejects(h.workspace.send('x'.repeat(7990),session),/too long/);
    assert.equal(h.calls.filter(c=>c[0]==='send').length,0);
  }finally{h.restore();}
});
