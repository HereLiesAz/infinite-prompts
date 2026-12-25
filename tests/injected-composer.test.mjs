import test from 'node:test';
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';

const root=fileURLToPath(new URL('..',import.meta.url));

/** scripts/browser.py ships the composer into the WASM guest as text for Runtime.evaluate;
 * a stray export there is a syntax error that leaves the web client permanently locked. */
test('the composer expression injected into the web guest is one valid function',async()=>{
  const expression=execFileSync('python3',['-B','-c',
    'import sys; sys.path.insert(0, "scripts"); from browser import composer_expression; from pathlib import Path; sys.stdout.write(composer_expression(Path("extension/composer.mjs").read_text()))'],
    {cwd:root,encoding:'utf8'});
  const send=new Function(`return (${expression})`)();
  assert.equal(send.name,'fillAndMaybeSubmit');
  assert.doesNotMatch(expression,/\bexport\b/);
  const saved=Object.getOwnPropertyDescriptor(globalThis,'location');
  Object.defineProperty(globalThis,'location',{value:{protocol:'http:',hostname:'x'},configurable:true});
  try{assert.equal((await send({hosts:[]},'',false,true)).state,'stop');}
  finally{if(saved)Object.defineProperty(globalThis,'location',saved);else delete globalThis.location;}
});
