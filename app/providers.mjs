/** Web client destinations. app/ and extension/ copies must stay identical (ProvidersDriftTest). */
export const providers = {
  midjourney:{name:'Midjourney',url:'https://www.midjourney.com/imagine',direct:true},
  chatgpt:{name:'ChatGPT',url:'https://chatgpt.com/',direct:false},
  gemini:{name:'Gemini',url:'https://gemini.google.com/app',direct:false},
  flux:{name:'FLUX',url:'https://dashboard.bfl.ai/',direct:true},
};
export function providerPrompt(id,prompt){
  if(!providers[id])throw new Error('Unknown provider');
  return providers[id].direct?prompt:`Generate an image: ${prompt}`;
}
