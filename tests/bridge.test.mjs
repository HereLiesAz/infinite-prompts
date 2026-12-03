import test from 'node:test';import assert from 'node:assert/strict';
let listener;let tabCreates=0;
globalThis.chrome={runtime:{onMessageExternal:{addListener(fn){listener=fn;}}},tabs:{create(){tabCreates++;throw Error('Unexpected provider navigation');}}};
await import('../extension/background.mjs');
const invoke=(msg,url)=>{let response;listener(msg,{url},r=>response=r);return response;};
const local='http://127.0.0.1:8765/';
test('bridge accepts only exact local origin',()=>{assert.equal(invoke({type:'ping'},local).ok,true);assert.equal(invoke({type:'ping'},'http://127.0.0.1:1234/').ok,false);assert.equal(invoke({type:'ping'},'https://example.com/').ok,false);});
test('bridge rejects arbitrary destinations and invalid payloads without navigation',()=>{assert.equal(invoke({type:'dispatch',provider:'other',prompt:'test',submit:true},local).ok,false);assert.equal(invoke({type:'dispatch',provider:'chatgpt',prompt:'',submit:true},local).ok,false);assert.equal(invoke({type:'dispatch',provider:'chatgpt',prompt:'test',submit:'yes'},local).ok,false);assert.equal(tabCreates,0);});
