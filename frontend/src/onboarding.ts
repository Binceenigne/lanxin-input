export type SetupPage = 'welcome' | 'resources' | 'enable' | 'select' | 'api-question' | 'api-config' | 'ai-enable' | 'completion-interface' | 'speech-backend' | 'speech-lively' | 'completion' | 'spelling' | 'prediction' | 'assistant' | 'reply' | 'write' | 'proofread' | 'translate' | 'accessibility' | 'size' | 'bottom' | 'keys' | 'layout' | 'feedback' | 'textures' | 'colors' | 'complete'
export const setupPages: SetupPage[] = ['welcome','resources','enable','select','api-question','api-config','ai-enable','completion-interface','speech-backend','speech-lively','completion','spelling','prediction','assistant','reply','write','proofread','translate','accessibility','textures','colors','size','bottom','keys','layout','feedback','complete']
export const assistantSetupPages=['reply','write','proofread','translate'] as const
export type SetupConditions={apiBound?:boolean;bailian?:boolean;cloudSpeech?:boolean}
export function setupPageAvailable(page:SetupPage,largeScreen:boolean,conditions:SetupConditions={}){
 if(page==='layout')return largeScreen
 if(page==='completion-interface')return !!conditions.apiBound
 if(page==='speech-backend')return !!conditions.apiBound&&!!conditions.bailian
 if(page==='speech-lively')return !!conditions.apiBound&&!!conditions.bailian&&!!conditions.cloudSpeech
 return true
}
export function chapterFor(page: SetupPage) {
  const index = setupPages.indexOf(page)
  return index < setupPages.indexOf('enable') ? 0 : index < setupPages.indexOf('api-question') ? 1 : index < setupPages.indexOf('textures') ? 2 : 3
}
export function adjacentSetupPage(page: SetupPage, direction: 1 | -1, largeScreen: boolean,conditions:SetupConditions={}): SetupPage {
  let index = setupPages.indexOf(page) + direction
  while(index>=0&&index<setupPages.length&&!setupPageAvailable(setupPages[index]!,largeScreen,conditions))index+=direction
  return setupPages[Math.max(0, Math.min(setupPages.length - 1, index))]!
}
export function onboardingCanFinish(resourcesReady: boolean, enabled: boolean, selected: boolean) {
  return resourcesReady && enabled && selected
}
export function routeDepth(page: string) {
  return page === 'root' ? 0 : ['reply','write','proofread','translate'].includes(page)?3:['completion','prediction','spelling','assistant','keywords','vocabulary-report','speech-api'].includes(page) ? 2 : 1
}
