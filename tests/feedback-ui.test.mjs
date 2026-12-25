import test from 'node:test';
import assert from 'node:assert/strict';

// Exercise real app event handlers with a minimal DOM/storage fixture. No provider traffic.
test('favorites and +/- stay independent, persist and follow the current premise',async()=>{
  const keys=['document','window','location','localStorage','navigator'];
  const saved=keys.map(k=>[k,Object.getOwnPropertyDescriptor(globalThis,k)]);
  const nodes=new Map(),storage=new Map([
    ['otherwise.kept',JSON.stringify(['Saved premise.'])],
    ['otherwise.rejected',JSON.stringify(['Previously rejected.'])]
  ]);
  function node(){
    const attrs=new Map(),events=new Map();
    return {value:'',textContent:'',disabled:false,checked:false,children:[],
      setAttribute:(k,v)=>attrs.set(k,v),getAttribute:k=>attrs.get(k),
      append(...children){this.children.push(...children);},replaceChildren(){this.children=[];},
      addEventListener:(name,fn)=>events.set(name,fn),emit:name=>events.get(name)?.()};
  }
  const $=id=>{if(!nodes.has(id))nodes.set(id,node());return nodes.get(id);};
  const globals={document:{getElementById:$,createElement:node,body:{classList:{remove(){},toggle(){return false;}}}},window:{addEventListener(){},scrollTo(){}},location:{origin:'http://localhost',href:'http://localhost/'},localStorage:{getItem:k=>storage.get(k)??null,setItem:(k,v)=>storage.set(k,v)},navigator:{}};
  function current(core){$('premise').value=core;$('premise').emit('input');}
  function votes(){return JSON.parse(storage.get('otherwise.ratings'));}
  function favorites(){return JSON.parse(storage.get('otherwise.kept'));}
  try{
    for(const [k,v] of Object.entries(globals))Object.defineProperty(globalThis,k,{value:v,configurable:true,writable:true});
    $('family').value='any';
    await import('../app/app.mjs?feedback-ui-first');
    assert.notEqual($('prompt-overlay').hidden,true);
    await $('new-send').onclick();assert.equal($('premise').value,'');
    current('Previously rejected.');
    assert.equal($('dislike').getAttribute('aria-pressed'),'true');
    $('dislike').onclick();
    assert.deepEqual(votes(),[]);
    current('Saved premise.');
    assert.equal($('save').getAttribute('aria-pressed'),'true');
    assert.equal($('like').getAttribute('aria-pressed'),'false');
    $('like').onclick();
    assert.deepEqual(votes(),[{core:'Saved premise.',vote:1}]);
    $('dislike').onclick();
    assert.deepEqual(votes(),[{core:'Saved premise.',vote:-1}]);
    assert.equal($('like').getAttribute('aria-pressed'),'false');
    assert.equal($('dislike').getAttribute('aria-pressed'),'true');
    assert.deepEqual(favorites(),['Saved premise.']);
    $('save').onclick();
    assert.deepEqual(favorites(),[]);
    assert.deepEqual(votes(),[{core:'Saved premise.',vote:-1}]);
    $('save').onclick();
    current('Edited premise.');
    assert.equal($('dislike').getAttribute('aria-pressed'),'false');
    const use=$('history').children[0].children[1];
    use.onclick();
    assert.equal($('dislike').getAttribute('aria-pressed'),'true');
    // A pasted export line is the same premise, so the suffix is never doubled.
    const {SUFFIX}=await import('../app/grammar.mjs');
    current('Saved premise. '+SUFFIX);
    assert.equal($('save').getAttribute('aria-pressed'),'true');
    // A failed write is reported, not overwritten by the success message.
    const setItem=localStorage.setItem;localStorage.setItem=()=>{throw Error('quota');};
    current('Another premise.');$('save').onclick();
    assert.match($('status').textContent,/storage unavailable/);
    localStorage.setItem=setItem;$('save').onclick();
    nodes.clear();$('family').value='any';
    await import('../app/app.mjs?feedback-ui-reload');
    current('Saved premise.');
    assert.equal($('save').getAttribute('aria-pressed'),'true');
    assert.equal($('dislike').getAttribute('aria-pressed'),'true');
    $('dislike').onclick();assert.deepEqual(votes(),[]);
    current('Previously rejected.');
    assert.equal($('dislike').getAttribute('aria-pressed'),'false');
  }finally{for(const [k,d] of saved){if(d)Object.defineProperty(globalThis,k,d);else delete globalThis[k];}}
});
