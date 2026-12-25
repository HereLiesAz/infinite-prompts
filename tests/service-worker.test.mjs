import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync,existsSync} from 'node:fs';

const source=readFileSync(new URL('../app/sw.js',import.meta.url),'utf8');
const scope='https://app.example/x/';

function worker(){
  const listeners={},stored=new Map([[scope+'app.mjs','old']]);
  const net={online:true,body:'new',requests:0};
  const key=r=>new URL(typeof r==='string'?r:r.url,scope).href;
  const cache={match:async r=>stored.has(key(r))?new Response(stored.get(key(r))):undefined,put:async(r,res)=>{stored.set(key(r),await res.text());},addAll:async()=>{}};
  vm.runInNewContext(source,{URL,Headers,Response,caches:{open:async()=>cache,keys:async()=>[]},
    fetch:async()=>{net.requests++;if(!net.online)throw Error('offline');return new Response(net.body,{status:200});},
    self:{addEventListener:(n,f)=>{listeners[n]=f;},registration:{scope},location:{origin:'https://app.example'}}});
  async function get(path){
    let response;const waits=[];
    listeners.fetch({request:{url:scope+path,method:'GET',mode:'cors',headers:new Headers()},respondWith:p=>{response=p;},waitUntil:p=>waits.push(p)});
    const out=await response;const text=await out.text();await Promise.all(waits);return text;
  }
  return {get,net,stored};
}

test('code and graph data update without a cache-name bump, and still work offline',async()=>{
  const w=worker();
  assert.equal(await w.get('app.mjs'),'new');
  assert.equal(await w.get('creativity-runtime/catalog.json'),'new');
  w.net.online=false;
  assert.equal(await w.get('app.mjs'),'new');
  assert.equal(await w.get('creativity-runtime/catalog.json'),'new');
});

test('pinned model assets stay cache-first',async()=>{
  const w=worker();
  w.stored.set(scope+'runtime/a.wasm','pinned');
  assert.equal(await w.get('runtime/a.wasm'),'pinned');
  assert.equal(w.net.requests,0);
});

test('every precached file exists',()=>{
  const list=source.match(/const SHELL=\[([^\]]*)\]/)[1].split(',').map(x=>x.slice(1,-1)).filter(x=>x!=='./');
  for(const path of list)assert.ok(existsSync(new URL('../app/'+path,import.meta.url)),path);
});
