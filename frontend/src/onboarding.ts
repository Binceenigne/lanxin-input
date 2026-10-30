export type SetupPage = 'welcome' | 'resources' | 'activate' | 'enable' | 'select' | 'ai-intro' | 'api-question' | 'api-config' | 'ai-enable' | 'completion' | 'spelling' | 'prediction' | 'assistant' | 'accessibility' | 'appearance-intro' | 'size' | 'bottom' | 'keys' | 'layout' | 'feedback' | 'textures' | 'colors' | 'complete'
export const setupPages: SetupPage[] = ['welcome','resources','activate','enable','select','ai-intro','api-question','api-config','ai-enable','completion','spelling','prediction','assistant','accessibility','appearance-intro','textures','colors','size','bottom','keys','layout','feedback','complete']
export function chapterFor(page: SetupPage) {
  const index = setupPages.indexOf(page)
  return index < 2 ? 0 : index < 5 ? 1 : index < 14 ? 2 : 3
}
export function adjacentSetupPage(page: SetupPage, direction: 1 | -1, largeScreen: boolean): SetupPage {
  let index = setupPages.indexOf(page) + direction
  if (setupPages[index] === 'layout' && !largeScreen) index += direction
  return setupPages[Math.max(0, Math.min(setupPages.length - 1, index))]!
}
export function onboardingCanFinish(resourcesReady: boolean, enabled: boolean, selected: boolean) {
  return resourcesReady && enabled && selected
}
export function routeDepth(page: string) {
  return page === 'root' ? 0 : ['completion','prediction','spelling','assistant','keywords'].includes(page) ? 2 : 1
}
