import test from 'node:test';
import assert from 'node:assert/strict';
import {loadRatings,rate,examples,preferenceScorer,prefer} from '../app/feedback.mjs';
import {generate} from '../app/grammar.mjs';

test('legacy negatives migrate once; duplicate and invalid stored entries are ignored',()=>{
  assert.deepEqual(loadRatings(null,['Old rejection.','Old rejection.','']),[{core:'Old rejection.',vote:-1}]);
  assert.deepEqual(loadRatings([],['Old rejection.']),[]);
  assert.deepEqual(loadRatings([{core:' A ',vote:1},{core:'A',vote:-1},{core:'B',vote:0},null]),[{core:'A',vote:1}]);
});
test('one reversible vote per prompt, changing a vote removes its previous evidence',()=>{
  let ratings=rate([],'  A premise. ',1);
  assert.deepEqual(examples(ratings),{liked:['A premise.'],rejected:[]});
  ratings=rate(ratings,'A premise.',-1);
  assert.deepEqual(examples(ratings),{liked:[],rejected:['A premise.']});
  ratings=rate(ratings,'A premise.',-1);
  assert.deepEqual(ratings,[]);
  assert.deepEqual(rate(ratings,'   ',1),[]);
});
test('feedback generalizes to unseen phrases and cancels conflicting evidence',()=>{
  const like={core:'Dignity became indispensable.',vote:1};
  const dislike={core:'Certainty became indispensable.',vote:-1};
  const score=preferenceScorer([like,dislike]);
  assert.ok(score('The last occasion on which dignity mattered.')>0);
  assert.ok(score('The last occasion on which certainty mattered.')<0);
  assert.equal(score('Indispensable.'),0);
  assert.equal(score('Unfamiliarity.'),0);
  assert.equal(preferenceScorer([])('Dignity.'),0);
});
test('selection exploits preferences but preserves an unbiased exploration path',()=>{
  const candidates=[{core:'The disappearance of certainty.'},{core:'The disappearance of dignity.'}];
  const ratings=[{core:'Dignity became indispensable.',vote:1}];
  assert.equal(prefer(candidates,ratings,()=>0.9),candidates[1]);
  assert.equal(prefer(candidates,ratings,()=>0.1),candidates[0]);
  assert.equal(prefer(candidates,[{core:'Dignity became indispensable.',vote:-1}],()=>0.9),candidates[0]);
});
test('production grammar changes distribution toward liked content without collapsing diversity',()=>{
  function sample(ratings){
    let state=71;const rng=()=>{state=(Math.imul(state,1664525)+1013904223)>>>0;return state/4294967296;};
    const cores=Array.from({length:1000},()=>generate({family:'reversal',rng,ratings}).core);
    return {dignity:cores.filter(core=>/\bdignity\b/i.test(core)).length,diversity:new Set(cores).size};
  }
  const baseline=sample([]);
  const liked=sample([{core:'Dignity.',vote:1}]);
  const disliked=sample([{core:'Dignity.',vote:-1}]);
  assert.ok(liked.dignity>baseline.dignity*1.5,JSON.stringify({baseline,liked}));
  assert.ok(disliked.dignity<baseline.dignity,JSON.stringify({baseline,disliked}));
  assert.ok(liked.diversity>25);
});
test('rated generation honors exact exclusions even when the pool cannot be filled',()=>{
  assert.throws(()=>generate({family:'reversal',ratings:[{core:'Dignity.',vote:1}],avoid:['How sincerity eventually became a matter of convenience.'],rng:()=>0}),/fresh premise/);
  const result=generate({family:'reversal',ratings:[{core:'Dignity.',vote:1}],rng:()=>0});
  assert.equal(result.family,'reversal');
  assert.equal(result.core,'How sincerity eventually became a matter of convenience.');
});
