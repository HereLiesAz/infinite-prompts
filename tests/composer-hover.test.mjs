import test from 'node:test';
import assert from 'node:assert/strict';
import {adapters,underOrb} from '../extension/composer.mjs';

/** underOrb only classifies the element at the orb's point; a minimal element per case is enough. */
class Textarea {}
class Input {}
async function under(element, host = 'chatgpt.com') {
  Object.assign(globalThis, {
    location: {protocol: 'https:', hostname: host}, window: {innerWidth: 400, innerHeight: 800},
    document: {elementFromPoint: () => element}, getComputedStyle: () => ({visibility: 'visible'}),
    HTMLTextAreaElement: Textarea, HTMLInputElement: Input,
  });
  return (await underOrb(adapters.chatgpt, {x: 0.5, y: 0.5})).kind;
}
const node = (props, Type = Object) => Object.assign(new Type(), {parentElement: null, closest: () => null}, props);
const image = (size, naturalSize = 512) => {
  const img = node({complete: true, naturalWidth: naturalSize, naturalHeight: naturalSize, getBoundingClientRect: () => ({width: size, height: size})});
  img.closest = selector => selector === 'img' ? img : null;
  return img;
};

test('a writable text box, or anything inside one, is a text target', async () => {
  assert.equal(await under(node({}, Textarea)), 'text');
  assert.equal(await under(node({type: 'search'}, Input)), 'text');
  assert.equal(await under(node({parentElement: node({isContentEditable: true})})), 'text');
});

test('a substantial image is an image target; an icon is not', async () => {
  assert.equal(await under(image(200)), 'image');
  assert.equal(await under(image(24)), 'none');
  assert.equal(await under(image(200, 32)), 'none');
});

test('everything else is nothing', async () => {
  assert.equal(await under(node({})), 'none');
  assert.equal(await under(null), 'none');
  assert.equal(await under(node({type: 'password'}, Input)), 'none');
  assert.equal(await under(node({disabled: true}, Textarea)), 'none');
  assert.equal(await under(node({}, Textarea), 'example.com'), 'none');
});
