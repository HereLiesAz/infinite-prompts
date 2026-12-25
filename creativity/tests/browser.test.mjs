import test from 'node:test';
import {readFileSync} from 'node:fs';
import assert from 'node:assert/strict';
import {embeddingRows,embeddingMetadata} from '../../app/creativity-runtime/embeddings.mjs';
import {rankAssociations,imageSynthesisInstruction,synthesisInstructionFor,synthesisPromptFor,parseConceptRows,synthesisContextFor,synthesisPromptWithContext,AssociationIndex} from '../../app/creativity-runtime/index.mjs';
import {CONCEPT_ROWS,nextAssociation,rememberAssociation,selectAssociation} from '../../app/creativity.mjs';

test('compiled Kotlin export ranks only eligible typed pairs and penalizes actual reuse',()=>{
  const rows=['loss\tPROBLEM_TENSION\thuman\tthreshold','thermal change\tDOMAIN_VEHICLE\tphysics\tthreshold','exclusion\tDOMAIN_VEHICLE\teconomics\tthreshold','same domain\tDOMAIN_VEHICLE\thuman\tthreshold','unbridged\tDOMAIN_VEHICLE\tlaw\t','threshold\tMECHANISM_BRIDGE\t\t'];
  const ranked=rankAssociations(rows,['loss\texclusion']).map(x=>x.split('\t'));
  assert.deepEqual(ranked.map(x=>x[1]),['thermal change','exclusion']);
  assert.equal(Number(ranked[0][3]),0);
  assert.equal(Number(ranked[1][3]),1);
  assert.equal(ranked[0][4],'threshold');
  assert.match(imageSynthesisInstruction(),/visually underdetermined/);
});
test('production adapter uses compiled graph, never immediately repeats a successful association',async()=>{
  assert.ok(CONCEPT_ROWS.length>20);
  const first=await nextAssociation([],[],()=>0.1);
  const history=rememberAssociation([],'The impossible privilege of certainty.',first);
  const second=await nextAssociation(history,[{core:history[0].core,vote:1}],()=>0.1);
  assert.notDeepEqual([first.anchor,first.remote],[second.anchor,second.remote]);
  assert.equal(second.observed,0);
  assert.ok(first.bridges.length>0);
});

test('real encoder output is normalized and reaches the compiled cosine ranking',()=>{
  assert.equal(embeddingMetadata.dimension,384);
  assert.equal(embeddingMetadata.model,'sentence-transformers/all-MiniLM-L6-v2');
  const concepts=CONCEPT_ROWS.map(x=>x.split('\t')).filter(x=>x[1]!=='MECHANISM_BRIDGE').map(x=>x[0]);
  assert.equal(embeddingRows.length,concepts.length);
  assert.deepEqual(embeddingRows.map(x=>x.split('\t')[0]),concepts);
  assert.equal(new Set(embeddingRows).size,concepts.length);
  const vectors=embeddingRows.map(row=>row.split('\t')[1].split(',').map(Number));
  for(const v of vectors){assert.equal(v.length,384);assert.ok(v.every(Number.isFinite));assert.ok(Math.abs(v.reduce((s,x)=>s+x*x,0)-1)<0.001);}
  assert.notDeepEqual(vectors[0],vectors[1]);
  const ranked=rankAssociations(CONCEPT_ROWS,[],embeddingRows).map(row=>row.split('\t'));
  assert.ok(ranked.length>0);
  assert.ok(ranked.every(x=>x[5]!==''&&Number(x[5])>=0&&Number(x[5])<=2));
  assert.ok(new Set(ranked.map(x=>x[5])).size>1);
});
test('compiled distance matches independently known orthogonal and identical vectors',()=>{
  const rows=['a\tPROBLEM_TENSION\thuman\tb','x\tDOMAIN_VEHICLE\tphysics\tb','y\tDOMAIN_VEHICLE\tlaw\tb','b\tMECHANISM_BRIDGE\t\t'];
  const ranked=rankAssociations(rows,[],['a\t1,0','x\t0,1','y\t1,0']).map(x=>x.split('\t'));
  assert.deepEqual(ranked.map(x=>[x[1],Number(x[5])]),[['x',1],['y',0]]);
  assert.throws(()=>rankAssociations(rows,[],['a\t1,0','x\t1']));
});

test('synthesis exports expose every mode and the exact Kotlin prompt shape',()=>{
  assert.equal(synthesisInstructionFor('IMAGE_PREMISE'),imageSynthesisInstruction());
  assert.match(synthesisInstructionFor('PROBLEM_SOLVING'),/three causal principles/);
  assert.match(synthesisInstructionFor('RHETORICAL_REFRAME','antithesis'),/rhetorical device: antithesis/);
  assert.match(synthesisInstructionFor('CREATIVE_WRITING'),/subtext/);
  assert.equal(synthesisPromptFor('loss','hysteresis','threshold|irreversibility','CREATIVE_WRITING'),
    synthesisInstructionFor('CREATIVE_WRITING')+'\nAnchor: loss\nRemote domain: hysteresis\nShared mechanisms: threshold; irreversibility');
  assert.match(synthesisPromptFor('a','b','','PROBLEM_SOLVING'),/Shared mechanisms: No typed mechanism established/);
  assert.throws(()=>synthesisInstructionFor('NOPE'));
});

test('compiled row parser accepts the bundled library and names the bad line',()=>{
  const text=readFileSync(new URL('../data/library.tsv',import.meta.url),'utf8');
  assert.equal(parseConceptRows(text).length,387);
  assert.throws(()=>parseConceptRows('a\tDOMAIN_VEHICLE\tx\tmissing'),/missing/);
});

test('compiled prompt context: meanings for images, words only for text modes, plain prompt otherwise',()=>{
  const defs='threshold\tA state change that happens only once a level is crossed.';
  const lex=readFileSync(new URL('../data/lexicon.tsv',import.meta.url),'utf8');
  assert.equal(synthesisPromptWithContext('a','b','threshold','PROBLEM_SOLVING'),synthesisPromptFor('a','b','threshold','PROBLEM_SOLVING'));
  const image=synthesisContextFor('IMAGE_PREMISE','threshold',defs,lex,'');
  assert.match(image,/^Mechanism meanings:\n- threshold: A state change/);assert.doesNotMatch(image,/Lexical material/);
  const text=synthesisPromptWithContext('a','b','threshold','CREATIVE_WRITING','chiasmus',defs,lex,'');
  assert.match(text,/Lexical material \(WordNet, VerbNet/);assert.match(text,/- threshold: threshold|- threshold: limen/);
});

test('compiled association index reproduces the bundled SWOW graph and feeds remoteness into ranking',()=>{
  const index=new AssociationIndex(readFileSync(new URL('../data/swow/edges.tsv',import.meta.url),'utf8'));
  assert.equal(index.words,24907);
  const [hops,cost,chain]=index.path('wave','forest').split('\t');
  assert.equal(chain.split(' > ')[0],'wave');assert.equal(chain.split(' > ').at(-1),'forest');assert.equal(Number(hops),chain.split(' > ').length-1);assert.ok(Number(cost)>0);
  assert.equal(index.path('wave','no-such-word'),'');
  const words=readFileSync(new URL('../data/swow-words.tsv',import.meta.url),'utf8');
  const rows=['surge_then_lull\tPROBLEM_TENSION\tgeneral\tb','mast_seeding\tDOMAIN_VEHICLE\tbiology\tb','coral_bleaching\tDOMAIN_VEHICLE\tecology\tb','b\tMECHANISM_BRIDGE\t\t'];
  const costs=index.costs(words,rows);
  assert.equal(costs.length,2);
  const plain=rankAssociations(rows,[]).map(x=>x.split('\t'));
  const weighted=rankAssociations(rows,[],[],costs,0.25).map(x=>x.split('\t'));
  assert.deepEqual(plain.map(x=>x[6]),['','']);assert.ok(weighted.every(x=>Number(x[6])>0));
  for(const p of plain)assert.ok(Number(weighted.find(w=>w[1]===p[1])[2])>=Number(p[2]));
  assert.ok(weighted.some(w=>Number(w[2])>Number(plain.find(p=>p[1]===w[1])[2])),'remoteness must raise at least one score');
});

test('compiled idiom block reaches the writing modes and never image premises',()=>{
  const idioms=readFileSync(new URL('../data/idioms.tsv',import.meta.url),'utf8');
  const writing=synthesisPromptWithContext('a','b','friction','CREATIVE_WRITING','chiasmus','','','',idioms);
  assert.match(writing,/Idioms \(IdiomKB, matched to each mechanism by embedding at cosine >= 0.4/);
  assert.equal(synthesisContextFor('IMAGE_PREMISE','friction','','','',idioms),'');
  assert.doesNotMatch(synthesisPromptWithContext('a','b','friction','PROBLEM_SOLVING','chiasmus','','','',idioms),/Idioms/);
});
