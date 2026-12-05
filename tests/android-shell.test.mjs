import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync,existsSync} from 'node:fs';
import {providers} from '../app/providers.mjs';

const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const kotlin='android/app/src/main/kotlin/com/hereliesaz/infiniteprompts/';

test('native provider table matches app/providers.mjs',()=>{
  const source=read(kotlin+'Providers.kt');
  for(const [id,p] of Object.entries(providers))assert.ok(source.includes(`Provider("${id}", "${p.url}"`),id);
  assert.equal([...source.matchAll(/Provider\("/g)].length,Object.keys(providers).length);
});

test('the shell serves the composer and model pins that scripts/model.py enforces',()=>{
  const py=read('scripts/model.py'),manifest=read(kotlin+'ModelManifest.kt');
  for(const key of ['REV','WEIGHT_SIZE','WEIGHT_SHA']){
    const value=py.match(new RegExp(`^${key} = ['"]?([0-9a-f_]+)`,'m'))[1].replaceAll('_','');
    assert.ok(manifest.replaceAll('_','').includes(value),key);
  }
});

test('the overlay never ships the service worker, WASM VM or relay into the Android assets',()=>{
  const gradle=read('android/app/build.gradle.kts');
  assert.match(gradle,/exclude\("browser-runtime\/\*\*", "sw\.js"\)/);
  assert.ok(existsSync(new URL('../extension/composer.mjs',import.meta.url)));
});
