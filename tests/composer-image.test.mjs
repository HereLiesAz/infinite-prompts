import test from 'node:test';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {adapters,inspectImage} from '../extension/composer.mjs';

/** A synthetic live provider viewport: no live login, fetch or page mutation is required. */
function fixture(run) {
    const location = new URL('https://www.midjourney.com/create');
    const image = {
        complete: true, naturalWidth: 1024, naturalHeight: 1024, isConnected: true,
        currentSrc: 'https://cdn.example/result-a.webp',
        getBoundingClientRect: () => ({left: 20, top: 100, right: 220, bottom: 300, width: 200, height: 200}),
        closest(selector) { return selector === 'img' ? this : null; },
    };
    let hit = image;
    const calls = [];
    const doc = {readyState: 'complete', elementFromPoint(x, y) {
        calls.push([x, y]);
        return x === 120 && y === 200 ? hit : null;
    }};
    const globals = {location, document: doc, window: {visualViewport: {offsetLeft: 20, offsetTop: 100, width: 200, height: 200}},
        getComputedStyle: () => ({visibility: 'visible'})};
    const saved = Object.fromEntries(Object.keys(globals).map(k => [k, Object.getOwnPropertyDescriptor(globalThis,k)]));
    for (const [key,value] of Object.entries(globals)) Object.defineProperty(globalThis,key,{value,configurable:true,writable:true});
    return Promise.resolve().then(() => run({image, location, calls, setHit: v => {hit = v;}, point: {x:0.5,y:0.5}}))
        .finally(() => {for (const [key,descriptor] of Object.entries(saved)) if (descriptor) Object.defineProperty(globalThis,key,descriptor); else delete globalThis[key];});
}

test('the normalized drop identifies only the underlying image, returning no raw URL or pixels', () => fixture(async f => {
    const result = await inspectImage(adapters.midjourney, f.point);
    const expected = createHash('sha256').update('https://www.midjourney.com\nhttps://cdn.example/result-a.webp').digest('hex');
    assert.deepEqual(result, {state:'image-hit',digest:expected});
    assert.deepEqual(f.calls, [[120,200],[120,200]]);
    assert.equal(f.image.currentSrc, 'https://cdn.example/result-a.webp');
    assert.deepEqual(await inspectImage(adapters.midjourney,{x:0.9,y:0.1}), {state:'image-miss'});
}));

test('unloaded, tiny, hidden, covered, out-of-bounds and wrong-provider images are rejected', () => fixture(async f => {
    const miss = {state:'image-miss'};
    f.image.complete=false;
    assert.deepEqual(await inspectImage(adapters.midjourney,f.point),miss);
    f.image.complete=true; f.image.naturalWidth=32;
    assert.deepEqual(await inspectImage(adapters.midjourney,f.point),miss);
    f.image.naturalWidth=1024;
    const closest=f.image.closest;
    f.image.closest=function(s){return s==='[aria-hidden="true"]'?this:closest.call(this,s);};
    assert.deepEqual(await inspectImage(adapters.midjourney,f.point),miss);
    f.image.closest=closest;
    f.setHit({closest:()=>null});
    assert.deepEqual(await inspectImage(adapters.midjourney,f.point),miss);
    f.setHit(f.image);
    assert.deepEqual(await inspectImage(adapters.midjourney,{x:1,y:0.5}),miss);
    assert.deepEqual(await inspectImage(adapters.gemini,f.point),miss);
}));

test('a changed resource during asynchronous fingerprinting cannot be selected', () => fixture(async f => {
    const pending = inspectImage(adapters.midjourney,f.point);
    f.image.currentSrc = 'https://cdn.example/result-b.webp';
    assert.deepEqual(await pending,{state:'image-miss'});
}));
