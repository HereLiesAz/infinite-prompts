import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';

const read = path => readFileSync(new URL(path, import.meta.url), 'utf8');

test('public application and extension names match the project name', () => {
  const page = read('../app/index.html');
  assert.match(page, /<title>Infinite Prompts<\/title>/);
  assert.match(page, /<h1>Infinite Prompts<\/h1>/);
  const manifest = JSON.parse(read('../app/manifest.webmanifest'));
  assert.equal(manifest.name, 'Infinite Prompts');
  assert.equal(manifest.short_name, 'Infinite Prompts');
  assert.equal(manifest.id, './');
  assert.equal(JSON.parse(read('../extension/manifest.json')).name, 'Infinite Prompts Desktop Bridge');
  assert.equal(JSON.parse(read('../package.json')).name, 'infinite-prompts');
});
