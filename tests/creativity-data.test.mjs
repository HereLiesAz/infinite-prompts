import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {CONCEPT_ROWS,MECHANISM_DEFINITIONS,associationHistory} from '../app/creativity.mjs';

const rows=CONCEPT_ROWS.map(x=>x.split('\t'));
const legacy=JSON.parse(readFileSync(new URL('./fixtures/creativity-legacy-ids.json',import.meta.url),'utf8'));

test('ids that stored history refers to are frozen, with their role and domain',()=>{
  const byId=new Map(rows.map(r=>[r[0],r]));
  for(const old of legacy){const row=byId.get(old.id);assert.ok(row,`missing ${old.id}`);assert.equal(row[1],old.role,old.id);assert.equal(row[2],old.domain,old.id);}
});
test('catalog is well formed: unique ids, every bridge declared, every mechanism defined',()=>{
  const ids=rows.map(r=>r[0]);assert.equal(new Set(ids).size,ids.length);
  const bridges=new Set(rows.filter(r=>r[1]==='MECHANISM_BRIDGE').map(r=>r[0]));
  for(const r of rows)for(const b of r[3].split('|').filter(Boolean))assert.ok(bridges.has(b),`${r[0]} -> ${b}`);
  for(const b of bridges)assert.ok(MECHANISM_DEFINITIONS[b],`no definition for ${b}`);
});
test('image-premise pool keeps the app tensions; library tensions stay out',()=>{
  const tensions=rows.filter(r=>r[1]==='PROBLEM_TENSION').map(r=>r[0]);
  assert.deepEqual(tensions,legacy.filter(x=>x.role==='PROBLEM_TENSION').map(x=>x.id));
  assert.ok(rows.filter(r=>r[1]==='DOMAIN_VEHICLE').length>150);
});
test('every app tension reaches many library vehicles through a shared mechanism',()=>{
  const vehicles=rows.filter(r=>r[1]==='DOMAIN_VEHICLE');
  for(const t of rows.filter(r=>r[1]==='PROBLEM_TENSION')){
    const own=new Set(t[3].split('|'));
    const reach=vehicles.filter(v=>v[2]!==t[2]&&v[3].split('|').some(b=>own.has(b)));
    assert.ok(reach.length>=15,`${t[0]} reaches ${reach.length}`);
  }
});
test('history saved before the library was added still validates',()=>{
  const old={core:'x',anchor:'the necessity of giving up',remote:'phase transitions',bridges:['threshold','irreversible commitment']};
  assert.deepEqual(associationHistory([old]),[old]);
});
test('no vehicle is unrankable: each shares a mechanism with a tension from another domain',()=>{
  const tensions=rows.filter(r=>r[1]==='PROBLEM_TENSION');
  const dead=rows.filter(r=>r[1]==='DOMAIN_VEHICLE'&&!tensions.some(t=>t[2]!==r[2]&&t[3].split('|').some(b=>r[3].split('|').includes(b)))).map(r=>r[0]);
  assert.deepEqual(dead,[]);
});
