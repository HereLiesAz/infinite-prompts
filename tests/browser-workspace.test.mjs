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
test('opening and switching never submit; a subsequent click sends the exact prompt',async()=>{
  const saved=new Map(['location','document','window','crossOriginIsolated','fetch'].map(k=>[k,Object.getOwnPropertyDescriptor(globalThis,k)]));
  const sent=[], notices=[], completed=[], dispatches=[], classes=new Set();let listener, frame;
  const source={postMessage:(data,origin)=>sent.push({data,origin})};
  const attrs={};
  const root={hidden:true},view={append:f=>{frame=f;}},state={},panel={setAttribute:(k,v)=>attrs[k]=v},close={};
  const globals={
    location:{origin:'https://app.example',href:'https://app.example/infinite-prompts/'},
    window:{addEventListener:(name,fn)=>{if(name==='message')listener=fn;}},
    document:{body:{classList:{add:(...xs)=>xs.forEach(x=>classes.add(x)),remove:(...xs)=>xs.forEach(x=>classes.delete(x)),toggle:x=>classes.has(x)?(classes.delete(x),false):(classes.add(x),true)}},createElement:()=>({contentWindow:source,remove(){}})},
    crossOriginIsolated:true,
    fetch:async()=>({ok:true,json:async()=>({protocol:2})})
  };
  try{
    for(const [k,v] of Object.entries(globals))Object.defineProperty(globalThis,k,{value:v,configurable:true,writable:true});
    const workspace=createBrowserWorkspace({root,view,state,panel,close,status:m=>notices.push(m),onDownload:row=>completed.push(row),onDispatch:row=>dispatches.push(row)});
    const relay='wss://relay.example/';
    await workspace.send('midjourney','Unrealized possibility.',relay,true);
    assert.equal(root.hidden,false);assert.equal(sent.length,0);assert.match(frame.src,/browser-runtime\/vm\.html/);
    await assert.rejects(workspace.send('midjourney','Unrealized possibility.',relay,true),/still starting/);
    listener({source:{},origin:location.origin,data:{type:'infinite-ready',ok:true}});
    await assert.rejects(workspace.send('midjourney','Unrealized possibility.',relay,true),/still starting/);
    listener({source,origin:location.origin,data:{type:'infinite-ready',ok:true}});
    const pending=workspace.send('midjourney','Unrealized possibility.',relay,false);
    assert.equal(sent.length,1);
    assert.equal(sent[0].data.prompt,'Unrealized possibility.');
    assert.equal(sent[0].data.submit,false);
    listener({source,origin:location.origin,data:{type:'infinite-result',id:sent[0].data.id,ok:true,message:'Prompt filled.'}});
    await pending;
    assert.deepEqual(dispatches,[{id:sent[0].data.id,provider:'midjourney',prompt:'Unrealized possibility.'}]);
    const record={id:'image-1',filename:'render.png',bytes:100};
    listener({source:{},origin:location.origin,data:{type:'infinite-download',record}});
    listener({source,origin:location.origin,data:{type:'infinite-download',record:{...record,bytes:0}}});
    assert.deepEqual(completed,[]);
    listener({source,origin:location.origin,data:{type:'infinite-download',record}});
    assert.deepEqual(completed,[record]);
    await workspace.send('chatgpt','Another premise.',relay,true);
    assert.deepEqual(sent[1].data,{type:'navigate',url:'https://chatgpt.com/'});
    close.onclick();assert.equal(root.hidden,true);
  }finally{for(const [k,d] of saved){if(d)Object.defineProperty(globalThis,k,d);else delete globalThis[k];}}
});
