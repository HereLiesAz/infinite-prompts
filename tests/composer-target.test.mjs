import test from 'node:test';
import assert from 'node:assert/strict';
import {adapters,fillAndMaybeSubmit} from '../extension/composer.mjs';

/** A minimal DOM fixture with fixed physical coordinates and two separate composers. */
function fixture(run) {
  class Element {
    constructor(tag, attrs={}, children=[]) {
      this.tagName=tag; this.attrs=attrs; this.id=attrs.id||''; this.children=children;
      this.parentElement=null; this.isConnected=true; this.innerText=''; this.textContent='';
      this.isContentEditable=attrs.contenteditable==='true'; this.disabled=false; this.readOnly=false;
      this.clicks=0; this.focuses=0; this.events=0;
      children.forEach(child=>child.parentElement=this);
    }
    getAttribute(name){return this.attrs[name]??null;}
    getClientRects(){return this.attrs.hidden?[]:[{}];}
    matches(selector) {
      return selector.split(',').some(s=>{
        s=s.trim();
        if(s==='textarea'||s==='input'||s==='button'||s==='form'||s==='rich-textarea')return this.tagName.toLowerCase()===s;
        if(s==='[id]')return !!this.id;
        if(s==='[contenteditable="true"]'||s==='[contenteditable=""]'||s==='[contenteditable="plaintext-only"]')
          return this.attrs.contenteditable===s.split('"')[1];
        if(s==='textarea[aria-label*="prompt" i]')return this.tagName==='TEXTAREA'&&/prompt/i.test(this.attrs['aria-label']||'');
        if(s==='button[aria-label="Send message"]')return this.tagName==='BUTTON'&&this.attrs['aria-label']==='Send message';
        if(s==='button[aria-label="Submit"]')return this.tagName==='BUTTON'&&this.attrs['aria-label']==='Submit';
        if(s==='button[aria-label="Send"]')return this.tagName==='BUTTON'&&this.attrs['aria-label']==='Send';
        if(s==='[aria-hidden="true"]')return this.attrs['aria-hidden']==='true';
        return false;
      });
    }
    querySelectorAll(selector){return this.children.flatMap(child=>[...(child.matches(selector)?[child]:[]),...child.querySelectorAll(selector)]);}
    closest(selector){return this.matches(selector)?this:this.parentElement?.closest(selector)||null;}
    contains(node){return this===node||this.children.some(child=>child.contains(node));}
    focus(){this.focuses++;}
    click(){this.clicks++;}
    dispatchEvent(){this.events++;}
  }
  class Textarea extends Element {
    constructor(attrs){super('TEXTAREA',attrs);this._value='';}
    get value(){return this._value;}
    set value(v){this._value=v;}
  }
  class Input extends Element {
    constructor(attrs){super('INPUT',attrs);this.type=attrs.type||'text';this._value='';}
    get value(){return this._value;}
    set value(v){this._value=v;}
  }
  const other=new Textarea({id:'old','aria-label':'Prompt'});
  const chosen=new Textarea({id:'image','placeholder':'Describe your image'});
  const otherButton=new Element('BUTTON',{'aria-label':'Send message'});
  const button=new Element('BUTTON',{'aria-label':'Send message'});
  const first=new Element('FORM',{},[other,otherButton]);
  const second=new Element('FORM',{},[chosen,button]);
  const body=new Element('BODY',{},[first,second]);
  const root=new Element('HTML',{},[body]);
  let hit=chosen;
  const doc={readyState:'complete',documentElement:root,body,
    querySelectorAll:s=>root.querySelectorAll(s),
    elementFromPoint:(x,y)=>x===60&&y===320?hit:null};
  const location={protocol:'https:',hostname:'gemini.google.com',href:'https://gemini.google.com/app'};
  const globals={document:doc,location,window:{visualViewport:{offsetLeft:10,offsetTop:20,width:200,height:400}},
    HTMLTextAreaElement:Textarea,HTMLInputElement:Input,getComputedStyle:()=>({visibility:'visible'}),Event:class{}};
  const saved=Object.fromEntries(Object.keys(globals).map(k=>[k,Object.getOwnPropertyDescriptor(globalThis,k)]));
  Object.assign(globalThis,globals);
  const target={x:0.25,y:0.75};
  return Promise.resolve().then(()=>run({other,chosen,otherButton,button,second,location,target,setHit:e=>{hit=e;},Element,Input}))
    .finally(()=>{for(const [k,descriptor] of Object.entries(saved)){if(descriptor)Object.defineProperty(globalThis,k,descriptor);else delete globalThis[k];}});
}

test('the orb selects the unknown image composer; confirmation does not focus, write or click',()=>fixture(async f=>{
  const result=await fillAndMaybeSubmit(adapters.gemini,'',false,true,f.target);
  assert.equal(result.state,'ready');
  assert.ok(result.targetKey.includes('image'));
  assert.equal(f.chosen.value,'');
  assert.equal(f.chosen.focuses,0);
  assert.equal(f.button.clicks,0);
  assert.equal(f.otherButton.clicks,0);
  const sent=await fillAndMaybeSubmit(adapters.gemini,'A premise',true,false,{...f.target,key:result.targetKey});
  assert.equal(sent.state,'clicked');
  assert.equal(f.chosen.value,'A premise');
  assert.equal(f.chosen.events,1);
  assert.equal(f.other.value,'');
  assert.equal(f.button.clicks,1);
  assert.equal(f.otherButton.clicks,0);
}));

test('a missed orb, invalid point or wrong host never falls back to a recognized field',()=>fixture(async f=>{
  assert.equal((await fillAndMaybeSubmit(adapters.gemini,'',false,true)).state,'ready');
  assert.equal((await fillAndMaybeSubmit(adapters.gemini,'',false,true,{x:0.5,y:0.75})).state,'waiting');
  assert.equal((await fillAndMaybeSubmit(adapters.gemini,'',false,true,{x:-0.1,y:0.75})).state,'stop');
  f.location.hostname='example.com';
  assert.equal((await fillAndMaybeSubmit(adapters.gemini,'',false,true,f.target)).state,'stop');
  assert.equal(f.chosen.value,'');
  assert.equal(f.other.value,'');
}));

test('changed target, missing confirmation, nonempty draft and credential field are refused',()=>fixture(async f=>{
  const result=await fillAndMaybeSubmit(adapters.gemini,'',false,true,f.target);
  assert.equal((await fillAndMaybeSubmit(adapters.gemini,'p',true,false,f.target)).state,'stop');
  f.setHit(f.other);
  assert.equal((await fillAndMaybeSubmit(adapters.gemini,'p',true,false,{...f.target,key:result.targetKey})).state,'stop');
  f.setHit(f.chosen);
  f.chosen.value='User draft';
  assert.equal((await fillAndMaybeSubmit(adapters.gemini,'',false,true,f.target)).state,'stop');
  const password=new f.Input({type:'password'});
  f.setHit(password);
  assert.equal((await fillAndMaybeSubmit(adapters.gemini,'',false,true,f.target)).state,'waiting');
  const username=new f.Input({autocomplete:'username'});
  f.setHit(username);
  assert.equal((await fillAndMaybeSubmit(adapters.gemini,'',false,true,f.target)).state,'waiting');
  assert.equal(f.other.value,'');
  assert.equal(f.chosen.value,'User draft');
  assert.equal(f.button.clicks,0);
}));

test('an ambiguous or unrelated submit control is never clicked',()=>fixture(async f=>{
  const duplicate=new f.Element('BUTTON',{'aria-label':'Send message'});
  duplicate.parentElement=f.second;
  f.second.children.push(duplicate);
  const result=await fillAndMaybeSubmit(adapters.gemini,'',false,true,f.target);
  const sent=await fillAndMaybeSubmit(adapters.gemini,'A premise',true,false,{...f.target,key:result.targetKey});
  assert.equal(sent.state,'filled');
  assert.equal(f.chosen.value,'A premise');
  assert.equal(f.button.clicks,0);
  assert.equal(duplicate.clicks,0);
  assert.equal(f.otherButton.clicks,0);
}));

test('without an orb target, a page-wide submit control outside the composer is never clicked',()=>fixture(async f=>{
  const adapter={hosts:['gemini.google.com'],inputs:['textarea[aria-label*="prompt" i]'],buttons:['button[aria-label="Submit"]'],labels:[]};
  const feedback=new f.Element('BUTTON',{'aria-label':'Submit'});
  const dialog=new f.Element('FORM',{},[feedback]);
  dialog.parentElement=f.second.parentElement;f.second.parentElement.children.push(dialog);
  const sent=await fillAndMaybeSubmit(adapter,'A premise',true);
  assert.equal(sent.state,'filled');
  assert.equal(feedback.clicks,0);
}));

test('without an orb target, the composer\'s own submit control is clicked',()=>fixture(async f=>{
  const adapter={hosts:['gemini.google.com'],inputs:['textarea[aria-label*="prompt" i]'],buttons:['button[aria-label="Send message"]'],labels:[]};
  assert.equal((await fillAndMaybeSubmit(adapter,'A premise',true)).state,'clicked');
  assert.equal(f.otherButton.clicks,1);
  assert.equal(f.button.clicks,0);
}));
