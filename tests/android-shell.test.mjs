import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync,existsSync,readdirSync} from 'node:fs';
import {providers} from '../app/providers.mjs';

const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const kotlin='android/app/src/main/kotlin/com/hereliesaz/infiniteprompts/';
const shared='shared/src/commonMain/kotlin/com/hereliesaz/infiniteprompts/';

test('shared provider table matches app/providers.mjs',()=>{
  const source=read(shared+'Providers.kt');
  for(const [id,p] of Object.entries(providers)){
    const row=source.split('\n').find(line=>line.includes(`Provider("${id}", "${p.name}", "${p.url}"`));
    assert.ok(row?.trim().endsWith(`, ${p.direct}),`),id);
  }
  assert.equal([...source.matchAll(/Provider\("/g)].length,Object.keys(providers).length);
});

test('the shell serves the composer and model pins that scripts/model.py enforces',()=>{
  const py=read('scripts/model.py'),manifest=read(shared+'ModelManifest.kt');
  for(const key of ['REV','WEIGHT_SIZE','WEIGHT_SHA']){
    const value=py.match(new RegExp(`^${key} = ['"]?([0-9a-f_]+)`,'m'))[1].replaceAll('_','');
    assert.ok(manifest.replaceAll('_','').includes(value),key);
  }
  assert.equal(manifest.match(/const val REPO = "([^"]+)"/)[1],py.match(/^REPO = '([^']+)'/m)[1]);
  const weights=py.match(/^WEIGHTS = '([^']+)'/m)[1];
  const names=(text,open)=>[...text.slice(text.indexOf(open)+open.length).split(')')[0].matchAll(/'([^']+)'|"([^"]+)"|\bWEIGHTS\b/g)].map(m=>m[1]??m[2]??weights).sort();
  assert.deepEqual(names(manifest,'val FILES = setOf('),names(py,'FILES = ('));
});

test('the app bundles only the composer adapters: no PWA, service worker, WASM VM or relay',()=>{
  const gradle=read('android/app/build.gradle.kts');
  assert.ok(!gradle.includes('File(repoRoot, "app")'),'the web client directory must not be packaged');
  assert.ok(!/npm|buildGraph|transformers/i.test(gradle),'no web runtime is built into the app');
  assert.match(gradle,/from\(File\(repoRoot, "extension\/composer\.mjs"\)\)/);
  assert.ok(existsSync(new URL('../extension/composer.mjs',import.meta.url)));
});

test('Android consumes the shared provider module instead of carrying its own table',()=>{
  assert.ok(!existsSync(new URL('../'+kotlin+'Providers.kt',import.meta.url)));
  assert.match(read('android/settings.gradle.kts'),/includeBuild\("\.\.\/shared"\)/);
  assert.match(read('android/app/build.gradle.kts'),/infinite-prompts-shared/);
});

test('the release signing key file can never be packaged: nothing from the repository app/ directory is copied',()=>{
  // The central release workflow copies the key file to app/keystore.jks. The shell packages only composer.mjs.
  const gradle=read('android/app/build.gradle.kts');
  assert.ok(!gradle.includes('"app"'));
  assert.ok(!/\.jks|\.p12|\.keystore/.test(gradle.replace(/KEYSTORE_FILE[^\n]*/g,'')),'no key file path is referenced besides the injected one');
});

test('Android has no native bridge for any page but the composer result listener',()=>{
  for(const name of readdirSync(new URL('../'+kotlin,import.meta.url)))
    assert.ok(!read(kotlin+name).includes('addJavascriptInterface'),name);
  assert.ok(!existsSync(new URL('../'+kotlin+'OverlayBridge.kt',import.meta.url)));
});

test('app versions come from version.properties, never from a literal',()=>{
  const gradle=read('android/app/build.gradle.kts'),shared=read('shared/build.gradle.kts');
  assert.ok(!/versionName\s*=\s*"/.test(gradle)&&!/versionCode\s*=\s*\d/.test(gradle));
  assert.match(gradle,/version\.properties/);assert.match(shared,/version\.properties/);
  assert.ok(!/^version = "/m.test(shared));
  for(const key of ['versionMajor','versionMinor','versionPatch','versionBuild'])assert.match(read('version.properties'),new RegExp('^'+key+'=\\d+$','m'));
});

test('signing is injected through the environment the central workflows set, with no committed material',()=>{
  const gradle=read('android/app/build.gradle.kts');
  for(const name of ['KEYSTORE_FILE','KEYSTORE_PASSWORD','KEY_ALIAS','KEY_PASSWORD'])assert.ok(gradle.includes(`"${name}"`),name);
  assert.match(gradle,/versionCodeOverride/);assert.match(gradle,/versionNameOverride/);
});
