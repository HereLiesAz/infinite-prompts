import {validDownload} from './download-evidence.mjs';

/** Pair the Chromium download-start metadata with an actual completed event.
 * Cancellations, unknown GUIDs, zero bytes, duplicates and non-image filenames
 * are ignored. The event is a candidate, not proof of content or attribution. */
export function downloadObserver(emit){
  const pending=new Map(),finished=new Set();
  return (method,params)=>{
    const id=params?.guid;
    if(typeof id!=='string'||!/^[A-Za-z0-9-]{1,100}$/.test(id)||finished.has(id))return;
    if(method==='Browser.downloadWillBegin'){
      const filename=params.suggestedFilename;
      if(typeof filename!=='string')return;
      if(pending.size>=1000)pending.delete(pending.keys().next().value);
      pending.set(id,filename);
      return;
    }
    if(method!=='Browser.downloadProgress'||!['completed','canceled'].includes(params.state))return;
    const filename=pending.get(id);pending.delete(id);
    if(finished.size>=1000)finished.delete(finished.keys().next().value);
    finished.add(id);
    const record={id,filename,bytes:params.receivedBytes};
    if(params.state==='completed'&&validDownload(record))emit(record);
  };
}
