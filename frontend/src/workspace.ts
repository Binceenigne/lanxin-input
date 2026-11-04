import { reactive } from 'vue'
import { state as nativeState, prefs, setPref, send, announce, allResourcesReady } from './state.ts'
import { routeDepth } from './onboarding.ts'
import { resourcePresentation } from './resources.ts'
import { closeTopModal } from './modal-stack.ts'
export { themes } from './data/palettes.ts'

/** The supplied workspace interaction model, backed exclusively by Android state. */
export const state = reactive({
  nav: 'home', settingPage: 'root', appearanceTab: 0, onboardingStep: 0, onboardingOpen: false,
  settingsSearch: '', navigationDirection: 'forward', completionReveal: 0,
  nativeToolbarOpen:false,
  vocabularyReportId:'',
  vocabularyTab:'mine', speechApiOrigin:'speech' as 'speech'|'service',
  get theme() { return String(prefs.theme) },
  set theme(value: string) { setPref('theme', value) },
  get texture() { return String(prefs.texture) },
  set texture(value: string) { setPref('texture', value) },
  get followSystem() { return prefs.colorMode === 'system' },
  set followSystem(value: boolean) { setPref('colorMode', value ? 'system' : 'custom') },
  get reducedMotion() { return !!nativeState.value?.reduceMotion || !prefs.animations },
  get imeEnabled() { return !!nativeState.value?.enabled },
  get imeSelected() { return !!nativeState.value?.selected },
  get modelProgress() { return resourcePresentation(nativeState.value?.resources,allResourcesReady.value).percent ?? -1 },
  get modelStatus() {
    return resourcePresentation(nativeState.value?.resources,allResourcesReady.value).kind
  },
  get cloudEnabled() { return !!prefs.aiConsent },
  get toast() { return '' },
})
const pages = new Set(['appearance','root','input-method','models','speech','speech-api','ai','completion','prediction','spelling','assistant','reply','write','proofread','translate','keywords','authorization','service','privacy','about','hardware','stylus','enhancement','vocabulary','vocabulary-report','backup','licenses','demos'])
export function openNativeToolbar(){if(send('appearanceAction',{tool:'toolbar'}))state.nativeToolbarOpen=true}
export function closeNativeToolbar(){if(state.nativeToolbarOpen){state.nativeToolbarOpen=false;send('appearancePreview',{enabled:false})}}
export const routeScroll = new Map<string, number>()
export const closeActiveModal=closeTopModal
export function openSpeechApi(origin:'speech'|'service'){state.speechApiOrigin=origin;navigate('settings','speech-api')}
export function settingsParent(page:string):string {
  if(page==='speech-api')return state.speechApiOrigin
  if(page==='vocabulary-report')return 'vocabulary'
  if(['reply','write','proofread','translate'].includes(page))return 'assistant'
  if(['completion','prediction','spelling','assistant','keywords'].includes(page))return 'ai'
  return page==='licenses'?'about':'root'
}
export function navigate(page: string, section = 'root') {
  // A completed user's explicit destination exits an optional guide replay.
  // First-run setup stays mounted until Android verifies the complete model bundle.
  if(nativeState.value?.onboarded)state.onboardingOpen=false
  if(page==='settings'&&section==='toolbar'){navigate('settings');openNativeToolbar();return}
  if(page==='settings'&&section==='appearance'){page='appearance';section='root'}
  if (page === 'ai') { page = 'settings'; section = section === 'root' ? 'ai' : section }
  if (section === 'keyboard') { page = 'appearance'; section = 'root'; state.appearanceTab = 3 }
  if (!['home','agent','appearance','settings'].includes(page)) page = 'home'
  const target=pages.has(section)?section:'root'
  if(page!==state.nav||target!==state.settingPage)closeNativeToolbar()
  state.navigationDirection=page===state.nav?(routeDepth(target)<routeDepth(state.settingPage)?'back':'forward'):['home','agent','appearance','settings'].indexOf(page)<['home','agent','appearance','settings'].indexOf(state.nav)?'back':'forward'
  state.nav = page; state.settingPage = target
  const reportQuery=page==='settings'&&target==='vocabulary-report'&&state.vocabularyReportId?`?run=${encodeURIComponent(state.vocabularyReportId)}`:''
  const hash = `#/${page}${state.settingPage === 'root' ? '' : `/${state.settingPage}`}${reportQuery}`
  if (typeof location !== 'undefined' && location.hash !== hash) location.hash = hash
}
export function initRouter() {
  const read = () => { if (location.hash.startsWith('#/')) {
    const [page, segment] = location.hash.slice(2).split('/'),[section,query]=(segment??'root').split('?')
    if(section==='vocabulary-report'){const id=new URLSearchParams(query).get('run')??'';state.vocabularyReportId=/^[A-Za-z0-9_-]{1,80}$/.test(id)?id:''}
    navigate(page, section)
  } }
  window.addEventListener('hashchange', read); read()
  return () => window.removeEventListener('hashchange', read)
}
export function openSettings(page: string) { navigate('settings', page) }
export function restartOnboarding() { state.onboardingStep = 0; state.onboardingOpen = true }
export function completeOnboarding() { send('finishOnboarding') }
export function startDownload() { send('prepare') }
export function pauseDownload() { send('pauseResources') }
export const notify = announce
