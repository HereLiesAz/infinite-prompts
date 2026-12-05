import test from 'node:test';import assert from 'node:assert/strict';import {readFileSync} from 'node:fs';
let listener;let tabCreates=0;
globalThis.chrome={runtime:{onMessageExternal:{addListener(fn){listener=fn;}}},tabs:{create(){tabCreates++;throw Error('Unexpected navigation');}}};
await import('../extension/background.mjs');
test('retired extension rejects all requests and has no dispatch permissions',()=>{
  for(const url of ['http://127.0.0.1:8765/','https://example.com/'])for(const msg of [{type:'ping'},{type:'dispatch',provider:'chatgpt',prompt:'test',submit:true}]){
    let response;listener(msg,{url},r=>response=r);assert.equal(response.ok,false);
  }
  assert.equal(tabCreates,0);
  const manifest=JSON.parse(readFileSync(new URL('../extension/manifest.json',import.meta.url),'utf8'));
  assert.equal(manifest.permissions,undefined);assert.equal(manifest.host_permissions,undefined);assert.equal(manifest.externally_connectable,undefined);
});
