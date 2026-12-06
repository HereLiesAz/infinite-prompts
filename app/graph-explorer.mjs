import {CONCEPT_ROWS,MECHANISM_DEFINITIONS,rankCurrentAssociations} from './creativity.mjs';

const concepts=new Map(CONCEPT_ROWS.map(row=>{
  const [id,role,domain]=row.split('\t');return [id,{id,role,domain}];
}));
const SVG='http://www.w3.org/2000/svg';
const VISIBLE=24;

/** Project actual ranked paths into an inspectable graph; never infer extra edges or rank in JS. */
export function graphProjection(ranked,anchor,remote,history=[],ratings=[]){
  const all=ranked.filter(row=>row.anchor===anchor);
  const selected=all.find(row=>row.remote===remote)??all[0]??null;
  // The catalog holds ~190 vehicles per tension; draw the selected one and the most novel others.
  const candidates=selected?[selected,...all.filter(row=>row!==selected).sort((a,b)=>b.novelty-a.novelty).slice(0,VISIBLE-1)]:[];
  const bridges=[...new Set(candidates.flatMap(row=>row.bridges))].sort();
  const nodes=[
    {id:anchor,role:'anchor',domain:concepts.get(anchor)?.domain??''},
    ...bridges.map(id=>({id,role:'bridge',domain:''})),
    ...candidates.map(row=>({id:row.remote,role:'remote',domain:concepts.get(row.remote)?.domain??''}))
  ];
  const edges=bridges.map(id=>({from:anchor,to:id,active:selected?.bridges.includes(id)??false}));
  for(const row of candidates)for(const bridge of row.bridges)edges.push({from:bridge,to:row.remote,active:row===selected});
  const votes=new Map(ratings.map(row=>[row.core,row.vote]));
  const evidence=selected?history.filter(row=>row.anchor===anchor&&row.remote===selected.remote)
    .map(row=>({...row,vote:votes.get(row.core)??null})):[];
  return {nodes,edges,candidates,selected,evidence};
}

/** Match stored successful synthesis provenance exactly, never attribute edited/grammar text by guess. */
export function currentAssociation(core,history){
  return history.find(row=>row.core===core.trim())??null;
}

function el(tag,attrs={},content){
  const node=document.createElementNS(SVG,tag);
  for(const [key,value] of Object.entries(attrs))node.setAttribute(key,String(value));
  if(content!==undefined)node.textContent=content;
  return node;
}

function lines(text,max=29){
  const result=[];let line='';
  for(const word of text.split(' ')){
    if(line&&(line+' '+word).length>max){result.push(line);line=word;}
    else line=line?line+' '+word:word;
  }
  if(line)result.push(line);
  return result;
}

/** Draw the selected anchor's real ranked neighborhood, with keyboard-selectable remote nodes. */
function draw(view,projection,selectRemote){
  const columns=['anchor','bridge','remote'].map(role=>projection.nodes.filter(n=>n.role===role));
  const height=Math.max(180,54+Math.max(...columns.map(c=>c.length))*64);
  const width=860, nodeWidth=246, nodeHeight=54;
  const svg=el('svg',{viewBox:'0 0 '+width+' '+height,role:'group','aria-label':'Concept graph: tension, shared mechanisms and remote concepts'});
  const positions=new Map();
  for(let col=0;col<columns.length;col++){
    const items=columns[col],x=12+col*295;
    svg.append(el('text',{x:x+nodeWidth/2,y:20,'text-anchor':'middle',class:'graph-column'},['TENSION','MECHANISM','REMOTE CONCEPT'][col]));
    items.forEach((node,i)=>{
      const y=38+(height-48-items.length*64)/2+i*64;
      positions.set(node.id,{x,y,node});
    });
  }
  for(const edge of projection.edges){
    const a=positions.get(edge.from),b=positions.get(edge.to);
    if(!a||!b)continue;
    const x1=a.x+nodeWidth,y1=a.y+nodeHeight/2,x2=b.x,y2=b.y+nodeHeight/2,mid=(x1+x2)/2;
    svg.append(el('path',{d:'M '+x1+' '+y1+' C '+mid+' '+y1+', '+mid+' '+y2+', '+x2+' '+y2,class:'graph-edge'+(edge.active?' active':'')}));
  }
  for(const {x,y,node} of positions.values()){
    const active=node.role==='anchor'||projection.selected?.remote===node.id||projection.selected?.bridges.includes(node.id);
    const group=el('g',{class:'graph-node '+node.role+(active?' active':'')});
    group.append(el('rect',{x,y,width:nodeWidth,height:nodeHeight,rx:6}));
    const title=el('text',{x:x+nodeWidth/2,y:y+16,'text-anchor':'middle',class:'graph-label'});
    const textLines=lines(node.id.replaceAll('_',' '));
    textLines.slice(0,3).forEach((line,i)=>title.append(el('tspan',{x:x+nodeWidth/2,dy:i===0?0:15},line)));
    group.append(title,el('title',{},node.id+(node.domain?' ('+node.domain+')':'')+(node.role==='bridge'&&MECHANISM_DEFINITIONS[node.id]?': '+MECHANISM_DEFINITIONS[node.id]:'')));
    if(node.role==='remote'){
      group.setAttribute('tabindex','0');group.setAttribute('role','button');
      group.setAttribute('aria-label','Inspect '+node.id+(node.domain?', '+node.domain:''));
      group.setAttribute('aria-pressed',String(active));
      group.addEventListener('click',()=>selectRemote(node.id));
      group.addEventListener('keydown',event=>{if(event.key==='Enter'||event.key===' '){event.preventDefault();selectRemote(node.id);}});
    }
    svg.append(group);
  }
  view.replaceChildren(svg);
}

function options(select,values,selected){
  select.replaceChildren();
  for(const id of values){const option=document.createElement('option');option.value=id;option.textContent=id.replaceAll('_',' ');select.append(option);}
  select.value=values.includes(selected)?selected:(values[0]??'');
}

/** Lazy, read-only explorer backed by the exact generation ranking and local provenance. */
export function createGraphExplorer({details,anchor,remote,current,view,metrics,history,notice,readState,rank=rankCurrentAssociations,explain=null}){
  let ranked=[],loadedHistory=null,loadedRatings=null,pendingHistory=null,selectedRemote='',epoch=0,loading=false;
  const anchors=[...concepts.values()].filter(n=>n.role==='PROBLEM_TENSION').map(n=>n.id);
  options(anchor,anchors,anchors[0]);
  current.disabled=true;
  function render(){
    const state=readState();
    const model=graphProjection(ranked,anchor.value,selectedRemote,state.associations,state.ratings);
    selectedRemote=model.selected?.remote??'';
    options(remote,model.candidates.map(row=>row.remote),selectedRemote);
    loadedRatings=state.ratings;
    remote.disabled=!model.selected;
    if(!model.selected){view.replaceChildren();metrics.textContent='No eligible association.';history.replaceChildren();return;}
    draw(view,model,id=>{selectedRemote=id;render();remote.focus?.();});
    const row=model.selected;
    const distance=Number.isFinite(row.semanticDistance)?row.semanticDistance.toFixed(3):'not available';
    metrics.textContent='Cosine distance: '+distance+' · Novelty score: '+row.novelty.toFixed(3)+' · Recorded uses: '+row.observed+' · Shared mechanisms: '+row.bridges.join(', ')+'.';
    if(explain){
      const base=metrics.textContent,pair=row;
      explain(row).then(info=>{
        if(selectedRemote!==pair.remote||anchor.value!==pair.anchor||!info?.chain)return;
        metrics.textContent=base+' Association chain ('+info.from+' to '+info.to+', cost '+info.cost.toFixed(2)+'): '+info.chain.join(' > ')+'.';
      }).catch(()=>{
        if(selectedRemote!==pair.remote||anchor.value!==pair.anchor)return;
        metrics.textContent=base+' Association chain unavailable.';
      });
    }
    history.replaceChildren();
    if(!model.evidence.length){const p=document.createElement('p');p.textContent='No locally recorded generated prompts for this pair.';history.append(p);}
    for(const item of model.evidence){
      const entry=document.createElement('p');
      const vote=item.vote===1?'Liked':item.vote===-1?'Disliked':'Unrated';
      const provenance=Number.isFinite(item.semanticDistance)&&typeof item.embeddingRevision==='string'?' · Distance at synthesis '+item.semanticDistance.toFixed(3)+' ('+item.embeddingRevision.slice(0,7)+')':'';
      entry.textContent=vote+' · '+item.core+provenance;
      history.append(entry);
    }
  }
  async function refresh(){
    const state=readState(),version=++epoch;
    loading=true;notice.textContent='Loading concept graph…';
    try{
      const result=await rank(state.associations);
      if(version!==epoch||!details.open)return;
      ranked=result.ranked;loadedHistory=state.associations;
      notice.textContent='Current ranking from '+result.embeddingMetadata.model+'. Scores are heuristics, not probabilities.';
      render();
    }catch(error){
      if(version!==epoch||!details.open)return;
      ranked=[];loadedHistory=null;view.replaceChildren();history.replaceChildren();metrics.textContent='';
      notice.textContent='Graph unavailable: '+error.message;
    }finally{if(version===epoch)loading=false;}
  }
  function sync(){
    const state=readState(),record=currentAssociation(state.core,state.associations);
    current.disabled=!record;
    if(!details.open)return;
    if(state.associations!==loadedHistory){
      // Start a replacement request if provenance changed while ranking was running.
      if(!loading||state.associations!==pendingHistory){pendingHistory=state.associations;return refresh();}
    }else if(!loading&&state.ratings!==loadedRatings)render();
  }
  details.addEventListener('toggle',()=>{
    if(details.open)return sync();
    epoch++;loading=false;
  });
  anchor.onchange=()=>{selectedRemote='';if(!loading)render();};
  remote.onchange=()=>{selectedRemote=remote.value;if(!loading)render();};
  current.onclick=()=>{
    const state=readState(),record=currentAssociation(state.core,state.associations);
    if(!record)return;
    anchor.value=record.anchor;selectedRemote=record.remote;
    if(!loading)render();
  };
  return {sync};
}
