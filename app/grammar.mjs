import {prefer} from './feedback.mjs';
/** A non-LLM grammar: each production encodes a distinct conceptual relationship. */
export const SUFFIX = 'Monochromatic, minimalistic dark dramatic lighting, nearly silhouetted with an emotionally charged composition.';
const split = s => s.split('|');
const lex = Object.fromEntries(Object.entries({
  good: 'a worthwhile ambition|an admirable intention|a generous impulse|a reasonable expectation|an innocent preference|a perfectly modest hope|a legitimate grievance|an extraordinary achievement|a sincere conviction|a harmless indulgence|an act of decency|a necessary concession|a little independence|a measure of dignity|an honest mistake',
  act: 'being reasonable|trying to help|being taken seriously|doing exactly what was expected|remaining consistent|being understood|being forgiven|getting precisely what was wanted|trying to be useful|keeping a promise|refusing to compromise|being entirely correct|being patient|trying to belong|being considerate|making oneself indispensable|doing the right thing|being spared the consequences|expecting very little|being content',
  loss: 'everything worth preserving|what little had been achieved|the possibility of something better|the only thing that mattered|the reason for continuing|the difference it was supposed to make|the freedom to choose otherwise|what had made it worthwhile|the right to expect more|the possibility of being understood|everything that had not yet happened|the little that had been promised',
  adj: 'entirely avoidable|perfectly reasonable|unnecessarily elaborate|embarrassingly predictable|meticulously justified|extraordinarily considerate|painstakingly sincere|completely inadvertent|perfectly innocent|peculiarly dignified|quietly disproportionate|thoroughly well-intentioned|unnecessarily permanent|remarkably efficient|entirely rational|inexplicably generous',
  become: 'expecting more became inappropriate|it was no longer reasonable to try|nothing better could be permitted|the exception became indispensable|the original intention became an inconvenience|being understood became undesirable|disappointment became a privilege|the best possible outcome became unacceptable|the difference no longer mattered|there was nothing left to disagree about|success became a liability|the only alternative became unthinkable|it became impolite to remember|being forgiven ceased to be enough|the original question became irrelevant|it became necessary to be grateful',
  end: 'nobody could afford to want anything else|everyone agreed that nothing had been lost|nothing could be changed without making things worse|the distinction could no longer be maintained|no one was entitled to complain|everyone had been proved right|the only reasonable response was to continue|there was no longer any need to pretend|nothing could be improved without admitting what had happened|there was no longer a reason to disagree|all the original objections had become irrelevant|everything had gone according to plan',
  quality: 'sincerity|decency|patience|generosity|dignity|innocence|independence|certainty|consistency|compassion|modesty|prudence|faithfulness|fairness|discretion|honesty|competence|optimism',
  practice: 'a matter of convenience|a condition of acceptance|a necessary exception|an obligation|a kind of entitlement|an unfortunate necessity|a customary indulgence|a reasonable compromise|a prerequisite for forgiveness|an administrative inconvenience|a question of etiquette|an acceptable substitute|a purely ceremonial distinction',
  time: 'before it was necessary|after it was no longer possible|long before anyone thought to ask|when it was already too late|before anyone had agreed what it meant|after the distinction ceased to matter|before there was any reason for it|after everyone had learned to do without it',
  entity: 'something nobody had intended|something everyone had understood differently|something nobody had thought worth preserving|something that was never meant to last|something that should have been unnecessary|something everyone had taken for granted|something nobody could quite justify|something that had never been particularly useful|something that had once seemed sufficient',
  belief: 'that everything was negotiable|that nothing important had changed|that the distinction was necessary|that everyone wanted the same thing|that there would always be another opportunity|that being useful was enough|that good intentions were sufficient|that everything could be made right|that nothing worthwhile had been lost|that everyone understood the terms|that the alternative was worse',
  relative: 'what nobody had intended|what had always been considered sufficient|what everyone had agreed to forget|what had once been unthinkable|what had never been promised|what was meant to be temporary|what had been mistaken for progress|what everyone had meant to prevent|what had previously required no explanation',
}).map(([k,v])=>[k,split(v)]));
/** Recursive rules are bounded. Independent clauses are composed by semantic role. */
export const rules = {
  consequence: [
    'The <adj> consequences of <act>', 'How <good> inadvertently made it necessary to give up <loss>',
    'What was sacrificed in the interest of <quality>', 'Everything that became possible at the expense of <loss>',
    'The unforeseen difficulty of <act> once <end>', 'The peculiar things that became necessary because of <good>',
  ],
  reversal: [
    'How <quality> eventually became <practice>', 'The circumstances under which <become>',
    'The day <become>', 'When <good> was no longer an adequate excuse',
    'The last time <quality> could be mistaken for something worthwhile', 'How <relative> became the only acceptable alternative',
  ],
  complicity: [
    'Everything that happened while everyone concentrated on <act>', 'The <adj> way in which everyone came to believe <belief>',
    'What nobody was willing to prevent for fear of being unreasonable', 'How everyone managed to justify <relative>',
    'What happened instead of <relative>', 'The day <end>',
  ],
  epistemic: [
    'The implications of discovering <belief> <time>', 'What could only be understood <time>',
    'The extraordinary misunderstanding that made <entity> indispensable', 'Why <relative> was never considered worth explaining',
    'The unfortunate necessity of believing <belief>', 'The <adj> discovery that <end>',
  ],
  absurdity: [
    'The <adj> necessity of <act> in order to justify <good>', 'The extraordinary effort required to make <entity> seem inevitable',
    'How <quality> became the principal obstacle to <act>', 'An entirely convincing justification for <relative>',
    'The most <qualityAdj> thing that could have happened once <end>', 'The <adj> circumstances that made <entity> obsolete',
  ],
  renunciation: [
    'Everything that could have been had <quality> been enough', 'What was left of <good> once <end>',
    'The last occasion on which <good> seemed sufficient', 'How <loss> came to be considered an extravagance',
    'What became of <entity> when <become>', 'The <adj> circumstances in which <loss> ceased to be worth the trouble',
  ],
  displacement: [
    'An entirely ordinary explanation for <relative> <time>', 'What might have happened had <good> not been necessary',
    'How <entity> came to be considered inevitable', 'Something that became indispensable <time>',
    'What would have been considered <practice> under entirely different circumstances',
    'The first time <relative> was considered a matter of <quality>',
  ],
  estrangement: [
    'The earliest known instance of <quality> being considered <practice>',
    'The <adj> disappearance of something nobody had yet learned to appreciate',
    'The last surviving evidence of a distinction nobody alive could understand',
    'What a future that never happened would have considered embarrassingly ordinary',
    'The one aspect of existence that made <act> seem unnatural',
    'A historical account of <quality> written by something incapable of experiencing it',
    'What was considered an extraordinary achievement long before anyone understood why',
    'The entirely unintended significance of <entity> after <end>',
    'The most unfortunate thing about a world in which <end>',
    'What might once have been regarded as <practice> if <end>',
  ],
  nested: [
    '<reversal>, and <afterthought>', '<consequence>, without anyone having intended it',
    '<renunciation>, for reasons that were entirely reasonable', '<epistemic>, long after it could have mattered',
  ],
  afterthought: ['why nobody objected','what was never mentioned again','why it was considered an improvement','why everyone was relieved','why nothing could be done about it'],
  qualityAdj: ['dignified','considerate','practical','reasonable','sincere','generous','innocent','appropriate'],
};
export const families = ['consequence','reversal','complicity','epistemic','absurdity','renunciation','displacement','estrangement','nested'];
function choose(values, rng) { return values[Math.floor(rng()*values.length)]; }
function expand(key, rng, depth=0) {
  if (depth>8) throw new Error('Grammar depth exceeded');
  const values=rules[key] || lex[key];
  if (!values) throw new Error(`Unknown grammar symbol ${key}`);
  return choose(values,rng).replace(/<([a-zA-Z]+)>/g,(_,child)=>expand(child,rng,depth+1));
}
/** Generate a premise, not a visual specification. The suffix is appended unchanged. */
export function generate({family='any',rng=Math.random,avoid=[],ratings=[]}={}) {
  if (family!=='any'&&!families.includes(family)) throw new Error('Unknown family');
  const seen=new Set(avoid);
  const candidates=[];
  const poolSize=ratings.length?6:1;
  for(let i=0;i<100&&candidates.length<poolSize;i++){
    const selected=family==='any'?choose(families,rng):family;
    let core=expand(selected,rng).replace(/\s+/g,' ').trim();
    core=core[0].toUpperCase()+core.slice(1)+'.';
    if(seen.has(core))continue;
    seen.add(core);
    candidates.push({core,family:selected,prompt:`${core} ${SUFFIX}`});
  }
  if(candidates.length)return prefer(candidates,ratings,rng);
  throw new Error('Could not find a fresh premise');
}
