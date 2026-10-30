import { reactive } from 'vue'
import { state as nativeState, prefs, setPref, send, announce } from './state'
import { routeDepth } from './onboarding'
export { themes } from './data/palettes'

/** The supplied workspace interaction model, backed exclusively by Android state. */
export const state = reactive({
  nav: 'home', settingPage: 'root', appearanceTab: 0, onboardingStep: 0, onboardingOpen: false,
  settingsSearch: '', navigationDirection: 'forward', completionReveal: 0,
  get theme() { return String(prefs.theme) },
  set theme(value: string) { setPref('theme', value) },
  get texture() { return String(prefs.texture) },
  set texture(value: string) { setPref('texture', value) },
  get followSystem() { return prefs.colorMode === 'system' },
  set followSystem(value: boolean) { setPref('colorMode', value ? 'system' : 'custom') },
  get reducedMotion() { return !!nativeState.value?.reduceMotion || !prefs.animations },
  get imeEnabled() { return !!nativeState.value?.enabled },
  get imeSelected() { return !!nativeState.value?.selected },
  get modelProgress() { return nativeState.value?.resources.percent ?? -1 },
  get modelStatus() {
    const r = nativeState.value?.resources
    if (!r) return 'idle'
    if (r.phase === 'ready') return 'ready'
    if (r.running) return 'downloading'
    if (r.phase === 'error') return 'error'
    return r.consented ? 'paused' : 'idle'
  },
  get cloudEnabled() { return !!prefs.aiConsent },
  get toast() { return '' },
})
const pages = new Set(['root','models','ai','completion','prediction','spelling','assistant','keywords','authorization','service','privacy','about','toolbar','enhancement','vocabulary','backup','licenses'])
export const routeScroll = new Map<string, number>()
export function closeActiveModal(){const open=document.querySelectorAll<HTMLDialogElement>('dialog[open]');const dialog=open.item(open.length-1);if(!dialog)return false;dialog.dispatchEvent(new Event('cancel',{cancelable:true}));return true}
export function navigate(page: string, section = 'root') {
  if (page === 'ai') { page = 'settings'; section = section === 'root' ? 'ai' : section }
  if (section === 'keyboard') { page = 'appearance'; section = 'root'; state.appearanceTab = 3 }
  if (!['home','appearance','settings'].includes(page)) page = 'home'
  const target=pages.has(section)?section:'root'
  state.navigationDirection=page===state.nav?(routeDepth(target)<routeDepth(state.settingPage)?'back':'forward'):['home','appearance','settings'].indexOf(page)<['home','appearance','settings'].indexOf(state.nav)?'back':'forward'
  state.nav = page; state.settingPage = target
  const hash = `#/${page}${state.settingPage === 'root' ? '' : `/${state.settingPage}`}`
  if (typeof location !== 'undefined' && location.hash !== hash) location.hash = hash
}
export function initRouter() {
  const read = () => { if (location.hash.startsWith('#/')) { const [page, section] = location.hash.slice(2).split('/'); navigate(page, section) } }
  window.addEventListener('hashchange', read); read()
  return () => window.removeEventListener('hashchange', read)
}
export function openSettings(page: string) { navigate('settings', page) }
export function restartOnboarding() { state.onboardingStep = 0; state.onboardingOpen = true }
export function completeOnboarding() { send('finishOnboarding') }
export function startDownload() { send('prepare') }
export function pauseDownload() { send('pauseResources') }
export const notify = announce
