// Retain the historical cache namespace so upgrades remove stale shells without re-downloading the model.
const SHELL_CACHE='otherwise-v14';
const ASSET_CACHE='otherwise-lfm3-9cda8fa-runtime-4.3.2';
/** Cross-origin isolation for the WASM kernel and workers on static HTTPS hosts. */
function isolated(response){if(!response||response.status!==200||response.type==='opaque')return response;const headers=new Headers(response.headers);headers.set('Cross-Origin-Opener-Policy','same-origin');headers.set('Cross-Origin-Embedder-Policy','require-corp');return new Response(response.body,{status:response.status,statusText:response.statusText,headers});}
const SHELL=['./','./index.html','./evaluation.html','./evaluation.mjs','./evaluation-study.mjs','./download-evidence.mjs','./style.css','./app.mjs','./browser-workspace.mjs','./grammar.mjs','./feedback.mjs','./creativity.mjs','./creativity-data.mjs','./graph-explorer.mjs','./model.mjs','./model-worker.mjs','./providers.mjs','./manifest.webmanifest','./icon.svg','./icon-192.png','./icon-512.png'];
self.addEventListener('install',event=>event.waitUntil(caches.open(SHELL_CACHE).then(c=>c.addAll(SHELL)).then(()=>self.skipWaiting())));
self.addEventListener('activate',event=>event.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(k=>k.startsWith('otherwise-')&&![SHELL_CACHE,ASSET_CACHE].includes(k)).map(k=>caches.delete(k)))).then(()=>self.clients.claim())));
self.addEventListener('fetch',event=>{
  const url=new URL(event.request.url),scope=new URL(self.registration.scope);
  if(event.request.method!=='GET'||url.origin!==scope.origin||!url.pathname.startsWith(scope.pathname)||event.request.headers.has('range'))return;
  const relative=url.pathname.slice(scope.pathname.length);
  const asset=relative.startsWith('runtime/')||relative.startsWith('models/lfm3-9cda8fa/');
  const graphAsset=relative.startsWith('creativity-runtime/');
  if(asset){
    // Keep complete, successful responses only; a browser may still evict the cache.
    const request=event.request;
    const task=(async()=>{const cache=await caches.open(ASSET_CACHE);const hit=await cache.match(request);if(hit)return {response:hit,saved:Promise.resolve()};const response=await fetch(request);const saved=response.status===200?cache.put(request,response.clone()).catch(()=>{}):Promise.resolve();return {response,saved};})();
    event.respondWith(task.then(x=>isolated(x.response)));event.waitUntil(task.then(x=>x.saved));return;
  }
  // Code and graph data change between releases under stable names: revalidate with the network
  // first, so an update never depends on a hand-bumped cache name. The cache is the offline copy.
  const task=(async()=>{
    const cache=await caches.open(SHELL_CACHE);
    try{
      const response=await fetch(event.request,{cache:'no-cache'});
      let saved=Promise.resolve();
      if(response.status===200&&(graphAsset||await cache.match(event.request)))saved=cache.put(event.request,response.clone()).catch(()=>{});
      return {response,saved};
    }catch(error){
      const hit=await cache.match(event.request)||(event.request.mode==='navigate'&&!relative.startsWith('browser-runtime/')?await cache.match('./index.html'):undefined);
      if(hit)return {response:hit,saved:Promise.resolve()};
      throw error;
    }
  })();
  event.respondWith(task.then(x=>isolated(x.response)));event.waitUntil(task.then(x=>x.saved,()=>{}));
});
