import {MODEL_ID,messagesFor,cleanPremise} from './model.mjs';
let generator;
const progress=message=>self.postMessage({type:'progress',message});
/** Initialize the same-origin runtime and checkpoint; never fall back to a remote host. */
async function loadModel(){
  if(generator)return generator;
  if(!navigator.gpu||!await navigator.gpu.requestAdapter())throw Error('WebGPU is unavailable on this device.');
  progress('Loading local LFM3 (first use downloads approximately 900 MB of weights).');
  const {env,pipeline}=await import('./runtime/transformers.web.min.js');
  env.allowLocalModels=true;env.allowRemoteModels=false;env.localModelPath=new URL('./models/',import.meta.url).href;
  env.useBrowserCache=false; // The service worker owns the persistent same-origin asset cache.
  env.backends.onnx.wasm.wasmPaths=new URL('./runtime/',import.meta.url).href;
  env.backends.onnx.wasm.numThreads=1;
  generator=await pipeline('text-generation',MODEL_ID,{device:'webgpu',dtype:'q4f16',progress_callback:p=>{
    if(p.status==='progress'&&Number.isFinite(p.progress))progress(`Loading ${p.file||'model'}: ${Math.floor(p.progress)}%`);
  }});
  return generator;
}
self.onmessage=async({data})=>{
  try{
    const pipe=await loadModel();progress('Generating locally…');
    const messages=messagesFor(data);
    for(let attempt=0;attempt<3;attempt++){
      const output=await pipe(messages,{max_new_tokens:96,do_sample:true,temperature:0.95,top_k:50,repetition_penalty:1.1,tokenizer_encode_kwargs:{enable_thinking:false}});
      const candidate=output[0]?.generated_text?.at(-1)?.content;
      const text=cleanPremise(candidate,[...data.recent,...data.rejected,...data.liked]);
      if(text){self.postMessage({type:'result',text});return;}
    }
    throw Error('The model did not return a usable original premise.');
  }catch(error){self.postMessage({type:'error',message:error.message||String(error)});}
};
