import test from 'node:test';
import assert from 'node:assert/strict';
import {relayURL,frameURL,trustedMessage,createBrowserWorkspace} from '../app/browser-workspace.mjs';

test('requires an explicitly chosen safe relay URL',()=>{
  assert.equal(relayURL('wss://relay.example/wisp/'),'wss://relay.example/wisp/');
  assert.equal(relayURL('ws://127.0.0.1:5001/'),'ws://127.0.0.1:5001/');
  for(const value of ['', 'https://relay.example/', 'ws://relay.example/', 'wss://user:secret@relay.example/', 'wss://relay.example/?token=secret','wss://relay.example/#secret'])assert.throws(()=>relayURL(value));
});
test('frame is same-origin and provider URLs are fixed',()=>{
  const url=frameURL('https://example.org/infinite-prompts/index.html','midjourney','wss://relay.example/');
  assert.equal(url.origin,'https://example.org');
  assert.equal(url.pathname,'/infinite-prompts/browser-runtime/vm.html');
  assert.equal(url.searchParams.get('url'),'https://www.midjourney.com/imagine');
  assert.equal(url.searchParams.get('browser'),'chromium');
  assert.equal(url.searchParams.get('wisp'),'wss://relay.example/');
  assert.throws(()=>frameURL('https://example.org/','unknown','wss://relay.example/'));
});
test('message identity requires exact origin and frame',()=>{
  const source={},other={},origin='https://app.example';
  assert.equal(trustedMessage({source,origin,data:{type:'infinite-ready'}},source,origin),true);
  assert.equal(trustedMessage({source:other,origin,data:{}},source,origin),false);
  assert.equal(trustedMessage({source,origin:'https://elsewhere.example',data:{}},source,origin),false);
  assert.equal(trustedMessage({source:null,origin,data:{}},null,origin),false);
});
test('overlay requires visible guest and explicit composer confirmation; sends once',async()=>{
  const keys=['location','document','window','crossOriginIsolated','fetch'];
  const saved=new Map(keys.map(k=>[k,Object.getOwnPropertyDescriptor(globalThis,k)]));
  const sent=[],completed=[],dispatches=[],classes=new Set();let listener,frame;
  const root={hidden:true},header={tagName:'HEADER'},controls={tagName:'SECTION'},overlay={hidden:false,children:[header,controls]},view={append:f=>{frame=f;}},state={},panel={setAttribute(){}},close={},confirm={};
  const globals={
    location:{origin:'https://app.example',href:'https://app.example/infinite-prompts/'},
    window:{addEventListener:(name,fn)=>{if(name==='message')listener=fn;}},
    document:{body:{classList:{remove:(...xs)=>xs.forEach(x=>classes.delete(x)),toggle:x=>classes.has(x)?(classes.delete(x),false):(classes.add(x),true)}},createElement:()=>({contentWindow:{postMessage:(data,origin)=>sent.push({data,origin})},remove(){this.removed=true;}})},
    crossOriginIsolated:true,fetch:async()=>({ok:true,json:async()=>({protocol:3})})
  };
  try{
    for(const [k,v] of Object.entries(globals))Object.defineProperty(globalThis,k,{value:v,configurable:true,writable:true});
    const workspace=createBrowserWorkspace({root,overlay,view,state,panel,close,confirm,status(){},onDownload:row=>completed.push(row),onDispatch:row=>dispatches.push(row)});
    const relay='wss://relay.example/';
    assert.equal(root.hidden,false);assert.equal(controls.inert,true);assert.equal(workspace.session(),null);
    await assert.rejects(workspace.send('A prompt.',null),/sign in/);
    await workspace.open('midjourney',relay);
    assert.match(frame.src,/browser-runtime\/vm\.html/);assert.equal(sent.length,0);assert.equal(controls.inert,true);
    const first=frame;const emit=data=>listener({source:frame.contentWindow,origin:location.origin,data});
    listener({source:{},origin:location.origin,data:{type:'infinite-ready',ok:true}});
    assert.equal(confirm.disabled,true);
    emit({type:'infinite-ready',ok:true});assert.equal(confirm.disabled,false);assert.equal(controls.inert,true);
    const failed=confirm.onclick();
    assert.equal(sent[0].data.type,'infinite-check');assert.equal(sent[0].data.prompt,undefined);
    emit({type:'infinite-result',id:sent[0].data.id,ok:false,message:'Composer not found.'});await failed;
    assert.equal(controls.inert,true);
    const check=confirm.onclick();
    emit({type:'infinite-result',id:sent[1].data.id,ok:true,state:'ready',message:'Visible composer.'});await check;
    assert.equal(controls.inert,false);const session=workspace.session();assert.notEqual(session,null);
    panel.onclick();assert.equal(classes.has('panel-hidden'),true);panel.onclick();assert.equal(classes.has('panel-hidden'),false);
    const request=workspace.send('Unrealized possibility.',session);
    assert.equal(sent[2].data.type,'infinite-send');assert.equal(sent[2].data.prompt,'Unrealized possibility.');
    assert.equal(sent[2].data.provider,'midjourney');assert.equal(sent[2].data.submit,undefined);
    emit({type:'infinite-result',id:sent[2].data.id,ok:true,state:'clicked',message:'Submit clicked.'});await request;
    assert.deepEqual(dispatches,[{id:sent[2].data.id,provider:'midjourney',prompt:'Unrealized possibility.'}]);
    const record={id:'image-1',filename:'render.png',bytes:100};
    listener({source:{},origin:location.origin,data:{type:'infinite-download',record}});
    emit({type:'infinite-download',record:{...record,bytes:0}});assert.deepEqual(completed,[]);
    emit({type:'infinite-download',record});assert.deepEqual(completed,[record]);
    await workspace.open('chatgpt',relay);assert.equal(first.removed,true);assert.equal(controls.inert,true);
    await assert.rejects(workspace.send('Stale premise.',session),/sign in/);
    assert.equal(sent.length,3);
    listener({source:first.contentWindow,origin:location.origin,data:{type:'infinite-ready',ok:true}});assert.equal(confirm.disabled,true);
    close.onclick();assert.equal(root.hidden,false);assert.equal(overlay.hidden,false);assert.notEqual(header.inert,true);assert.equal(controls.inert,true);
  }finally{for(const [k,d] of saved){if(d)Object.defineProperty(globalThis,k,d);else delete globalThis[k];}}
});
test('entry point has only an overlay, not a standalone generator or alternate dispatch',async()=>{
  const {readFileSync}=await import('node:fs');const read=p=>readFileSync(new URL(p,import.meta.url),'utf8');
  const html=read('../app/index.html'),app=read('../app/app.mjs'),study=read('../app/evaluation.html');
  // Visible but locked at launch: never hidden, every section after the title inert.
  assert.match(html,/<div class="browser-stage"><div id="browser-view"[^>]*><\/div><main id="prompt-overlay">/);
  assert.equal((html.match(/ inert>/g)??[]).length,5);
  assert.match(html,/<details id="study-overlay">/);
  assert.doesNotMatch(html,/id="(?:browser-external|browser-submit|bridge|generate|copy)"/);
  assert.doesNotMatch(app,/window\.open\(|chrome\.runtime\.sendMessage|clipboard\.writeText/);
  assert.match(study,/http-equiv="refresh"/);assert.doesNotMatch(study,/evaluation\.mjs/);
});
