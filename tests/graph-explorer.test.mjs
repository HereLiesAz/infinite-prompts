import test from 'node:test';
import assert from 'node:assert/strict';
import {graphProjection,currentAssociation,createGraphExplorer} from '../app/graph-explorer.mjs';
const a='unrealized potential',b='the necessity of giving up',x='hysteresis',y='sunk cost',z='phase transitions',m='irreversible commitment',n='opportunity cost',o='threshold';
const ranked=[
  {anchor:a,remote:x,bridges:[m],semanticDistance:.8,novelty:2,observed:1},
  {anchor:a,remote:y,bridges:[n],semanticDistance:.7,novelty:1.9,observed:0},
  {anchor:b,remote:z,bridges:[o,m],semanticDistance:.9,novelty:2.1,observed:1}
];
const records=[{core:'Recorded premise.',anchor:b,remote:z,bridges:[o,m],semanticDistance:.9,embeddingRevision:'revision'},{core:'Other premise.',anchor:a,remote:x,bridges:[m]}];
test('projection exposes only actual ranked paths and exact pair feedback',()=>{
  const graph=graphProjection(ranked,a,x,records,[{core:'Other premise.',vote:-1}]);
  assert.deepEqual(graph.nodes.map(row=>row.id),[a,m,n,x,y]);
  assert.deepEqual(graph.edges,[{from:a,to:m,active:true},{from:a,to:n,active:false},{from:m,to:x,active:true},{from:n,to:y,active:false}]);
  assert.equal(graph.evidence.length,1);assert.equal(graph.evidence[0].vote,-1);
  assert.equal(graphProjection(ranked,a,y,records,[]).evidence.length,0);
  assert.equal(currentAssociation(' Recorded premise. ',records),records[0]);
  assert.equal(currentAssociation('Edited premise.',records),null);
});
test('actual controller supports keyboard selection and current association while loading',async()=>{
  const original=Object.getOwnPropertyDescriptor(globalThis,'document');
  function node(tag='node'){
    const attrs=new Map(),events=new Map();
    return {tag,children:[],value:'',textContent:'',open:false,
      setAttribute:(k,v)=>attrs.set(k,String(v)),getAttribute:k=>attrs.get(k),
      append(...xs){this.children.push(...xs);},replaceChildren(...xs){this.children=[...xs];},
      addEventListener:(name,fn)=>events.set(name,fn),emit:(name,event={})=>events.get(name)?.(event)};
  }
  Object.defineProperty(globalThis,'document',{value:{createElement:node,createElementNS:(_,tag)=>node(tag)},configurable:true});
  try{
    const controls=Object.fromEntries(['details','anchor','remote','current','view','metrics','history','notice'].map(k=>[k,node(k)]));
    let state={core:'Recorded premise.',associations:records,ratings:[{core:'Recorded premise.',vote:1}]},resolve;
    const explorer=createGraphExplorer({...controls,readState:()=>state,rank:()=>new Promise(r=>{resolve=r;})});
    explorer.sync();assert.equal(controls.current.disabled,false);assert.equal(controls.view.children.length,0);
    controls.details.open=true;
    const loading=controls.details.emit('toggle');controls.current.onclick();
    resolve({ranked,embeddingMetadata:{model:'actual fixture'}});await loading;
    assert.equal(controls.anchor.value,b);assert.equal(controls.remote.value,z);
    assert.match(controls.metrics.textContent,/0\.900/);
    assert.match(controls.history.children[0].textContent,/Liked · Recorded premise/);
    controls.anchor.value=a;controls.anchor.onchange();
    const groups=controls.view.children[0].children.filter(row=>row.tag==='g'&&row.getAttribute('role')==='button');
    const target=groups.find(row=>row.getAttribute('aria-label').includes(y));
    let prevented=false;target.emit('keydown',{key:'Enter',preventDefault(){prevented=true;}});
    assert.equal(prevented,true);assert.equal(controls.remote.value,y);assert.match(controls.metrics.textContent,/0\.700/);
    state={...state,core:'Edited premise.'};explorer.sync();assert.equal(controls.current.disabled,true);
    controls.details.open=false;controls.details.emit('toggle');
  }finally{if(original)Object.defineProperty(globalThis,'document',original);else delete globalThis.document;}
});

test('explorer appends the association chain for the selected pair and ignores stale or failed lookups',async()=>{
  const original=Object.getOwnPropertyDescriptor(globalThis,'document');
  const attrs=()=>new Map();
  const node=tag=>{const a=attrs(),e=new Map();return {tag,children:[],value:'',textContent:'',open:false,setAttribute:(k,v)=>a.set(k,String(v)),getAttribute:k=>a.get(k),append(...xs){this.children.push(...xs);},replaceChildren(...xs){this.children=[...xs];},addEventListener:(n,f)=>e.set(n,f),emit:(n,ev={})=>e.get(n)?.(ev)};};
  Object.defineProperty(globalThis,'document',{value:{createElement:node,createElementNS:(_,tag)=>node(tag)},configurable:true});
  try{
    const c=Object.fromEntries(['details','anchor','remote','current','view','metrics','history','notice'].map(k=>[k,node(k)]));
    const asked=[];
    const explorer=createGraphExplorer({...c,readState:()=>({core:'',associations:[],ratings:[]}),rank:async()=>({ranked,embeddingMetadata:{model:'m'}}),
      explain:async row=>{asked.push(row.remote);return {from:'wave',to:'fire',cost:5.594956,chain:['wave',row.remote,'fire']};}});
    c.details.open=true;await c.details.emit('toggle');await new Promise(r=>setTimeout(r,0));
    assert.deepEqual(asked,[x]);assert.equal(c.remote.value,x);
    assert.match(c.metrics.textContent,/Association chain \(wave to fire, cost 5\.59\): wave > hysteresis > fire\./);
    const failing=createGraphExplorer({...c,readState:()=>({core:'',associations:[],ratings:[]}),rank:async()=>({ranked,embeddingMetadata:{model:'m'}}),explain:async()=>{throw Error('offline');}});
    c.metrics.textContent='';c.details.open=true;await c.details.emit('toggle');await new Promise(r=>setTimeout(r,0));
    assert.match(c.metrics.textContent,/Cosine distance/);assert.doesNotMatch(c.metrics.textContent,/Association chain \(/);
    assert.match(c.metrics.textContent,/Association chain unavailable\./);
    void failing;
    // A lookup that resolves after the selection changed must not write to the metrics line.
    const pendings=[];
    const racing=createGraphExplorer({...c,readState:()=>({core:'',associations:[],ratings:[]}),rank:async()=>({ranked,embeddingMetadata:{model:'m'}}),
      explain:row=>new Promise((resolve,reject)=>pendings.push({row,resolve,reject}))});
    c.details.open=false;await c.details.emit('toggle');
    c.metrics.textContent='';c.details.open=true;await c.details.emit('toggle');await new Promise(r=>setTimeout(r,0));
    assert.equal(pendings.length,1);assert.equal(pendings[0].row.remote,x);
    c.remote.value=y;c.remote.onchange();
    assert.equal(pendings.length,2);assert.equal(pendings[1].row.remote,y);
    pendings[0].resolve({from:'wave',to:'fire',cost:1,chain:['stale']});await new Promise(r=>setTimeout(r,0));
    assert.doesNotMatch(c.metrics.textContent,/stale/);
    pendings[1].reject(Error('offline'));await new Promise(r=>setTimeout(r,0));
    assert.match(c.metrics.textContent,/Association chain unavailable\./);
    void racing;
  }finally{if(original)Object.defineProperty(globalThis,'document',original);else delete globalThis.document;}
});
