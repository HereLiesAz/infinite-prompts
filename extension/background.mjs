// Retired desktop bridge: no website access, navigation, or dispatch.
chrome.runtime.onMessageExternal.addListener((_message,_sender,respond)=>{
  respond({ok:false,message:'Desktop bridge retired. Use the live provider overlay.'});return false;
});
