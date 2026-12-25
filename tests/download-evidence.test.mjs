import test from 'node:test';
import assert from 'node:assert/strict';
import {downloadObserver} from '../app/guest-downloads.mjs';
import {loadDownloadEvidence,recordDispatch,recordDownload,attributeDownload,effectiveRatings,removeDownload} from '../app/download-evidence.mjs';
import {SUFFIX} from '../app/grammar.mjs';
const prompt=core=>core+' '+SUFFIX;
test('native download events require actual positive-byte completion and image filename',()=>{
  const observed=[],event=downloadObserver(row=>observed.push(row));
  event('Browser.downloadWillBegin',{guid:'a',suggestedFilename:'first.png',url:'https://private.example/token'});
  event('Browser.downloadProgress',{guid:'a',state:'inProgress',receivedBytes:19});
  assert.deepEqual(observed,[]);
  event('Browser.downloadProgress',{guid:'a',state:'completed',receivedBytes:19,filePath:'/private/file'});
  event('Browser.downloadProgress',{guid:'a',state:'completed',receivedBytes:19});
  for(const [id,name,state,bytes] of [['b','second.jpg','canceled',20],['c','file.zip','completed',30],['d','zero.png','completed',0],['e','../image.png','completed',30]]){
    event('Browser.downloadWillBegin',{guid:id,suggestedFilename:name});event('Browser.downloadProgress',{guid:id,state,receivedBytes:bytes});
  }
  event('Browser.downloadProgress',{guid:'unknown',state:'completed',receivedBytes:100});
  assert.deepEqual(observed,[{id:'a',filename:'first.png',bytes:19}]);
});
test('never infer provenance from latest dispatch; one positive per core; explicit votes prevail',()=>{
  let state=loadDownloadEvidence(null);
  state=recordDispatch(state,{id:'old',provider:'midjourney',prompt:prompt('Old premise.')});
  state=recordDispatch(state,{id:'new',provider:'chatgpt',prompt:prompt('New premise.')});
  state=recordDownload(state,{id:'image-1',filename:'first.png',bytes:42});
  state=recordDownload(state,{id:'image-2',filename:'second.jpg',bytes:55});
  assert.deepEqual(effectiveRatings([],state),[]);
  state=attributeDownload(state,'image-1','old');state=attributeDownload(state,'image-2','old');
  assert.deepEqual(effectiveRatings([],state),[{core:'Old premise.',vote:1}]);
  assert.deepEqual(effectiveRatings([{core:'Old premise.',vote:-1}],state),[{core:'Old premise.',vote:-1}]);
  assert.equal(recordDownload(state,{id:'image-1',filename:'first.png',bytes:42}),state);
  const persisted=loadDownloadEvidence(JSON.parse(JSON.stringify({...state,dispatches:[]})));
  assert.deepEqual(effectiveRatings([],persisted),[{core:'Old premise.',vote:1}]);
  state=attributeDownload(state,'image-1',null);state=removeDownload(state,'image-2');
  assert.deepEqual(effectiveRatings([],state),[]);
  assert.equal(attributeDownload(state,'image-1','missing'),state);
});

test('explicit likes come before download-derived ones in the bounded context',async()=>{
  const {effectiveRatings}=await import('../app/download-evidence.mjs');
  const row=core=>({id:core,attribution:{prompt:prompt(core)}});
  const out=effectiveRatings([{core:'Liked.',vote:1}],{downloads:[row('Old A.'),row('Old B.'),row('Liked.')]});
  assert.deepEqual(out.map(x=>x.core),['Liked.','Old A.','Old B.']);
});
