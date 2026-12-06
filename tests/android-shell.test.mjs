import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync,existsSync} from 'node:fs';
import {providers} from '../app/providers.mjs';

const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const kotlin='android/app/src/main/kotlin/com/hereliesaz/infiniteprompts/';
const shared='shared/src/commonMain/kotlin/com/hereliesaz/infiniteprompts/';

test('shared provider table matches app/providers.mjs',()=>{
  const source=read(shared+'Providers.kt');
  for(const [id,p] of Object.entries(providers))assert.ok(source.includes(`Provider("${id}", "${p.name}", "${p.url}"`)&&source.includes(`, ${p.direct})`),id);
  assert.equal([...source.matchAll(/Provider\("/g)].length,Object.keys(providers).length);
});

test('the shell serves the composer and model pins that scripts/model.py enforces',()=>{
  const py=read('scripts/model.py'),manifest=read(shared+'ModelManifest.kt');
  for(const key of ['REV','WEIGHT_SIZE','WEIGHT_SHA']){
    const value=py.match(new RegExp(`^${key} = ['"]?([0-9a-f_]+)`,'m'))[1].replaceAll('_','');
    assert.ok(manifest.replaceAll('_','').includes(value),key);
  }
});

test('the overlay never ships the service worker, WASM VM or relay into the Android assets',()=>{
  const gradle=read('android/app/build.gradle.kts');
  assert.match(gradle,/exclude\("browser-runtime\/\*\*", "sw\.js"/);
  assert.ok(existsSync(new URL('../extension/composer.mjs',import.meta.url)));
});

test('Android consumes the shared provider module instead of carrying its own table',()=>{
  assert.ok(!existsSync(new URL('../'+kotlin+'Providers.kt',import.meta.url)));
  assert.match(read('android/settings.gradle.kts'),/includeBuild\("\.\.\/shared"\)/);
  assert.match(read('android/app/build.gradle.kts'),/infinite-prompts-shared/);
});

test('the release signing keystore can never be packaged into the APK',()=>{
  // The central release workflow copies the keystore to app/keystore.jks, inside the directory the build bundles.
  const gradle=read('android/app/build.gradle.kts');
  for(const pattern of ['**/*.jks','**/*.keystore','**/*.p12'])assert.ok(gradle.includes(`"${pattern}"`),pattern);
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
