import { computed, reactive, ref } from 'vue'
import { defaultToolbar, normalizeToolbar } from './toolbar.ts'

export type PrefValue = string | number | boolean
export interface NativeState {
  phrasePreviews?: string[]
  phraseRevision?: number
  prefs: Record<string, PrefValue>
  version: string
  onboarded: boolean
  enabled: boolean
  selected: boolean
  darkSystem: boolean
  microphoneGranted: boolean
  reduceMotion: boolean
  resources: { phase: string; rime: boolean; speech: boolean; error: string; failedStage?: string }
  ink: Record<string, boolean>
  inkDownloading: string[]
  inkErrors: Record<string, string>
  requiredInk: string[]
  apiKeyConfigured: boolean
  accessibilityCaptureSupported?: boolean
  accessibilityCaptureReady?: boolean
  editorPackage: string
  installedApps?: { packageName: string; label: string }[]
  appsLoading?: boolean
  appsError?: string
  bundleBusy?: boolean
  navigation?: { id: number; page: string; feature?: string }
  keywordReview?: { busy: boolean; status: string; suggestion: string; lastAt: number }
  backgroundConfigured: boolean
  soundConfigured: boolean
  themes: { id: string; title: string; colors: Record<string, string> }[]
  actions: Record<string, string>
}

declare global {
  interface Window {
    Jiayu?: { postMessage: (message: string) => void }
    onNativeState?: (state: NativeState) => void
    onNativeNotice?: (message: string) => void
    onNativeBack?: () => void
  }
}

export const defaults: Record<string, PrefValue> = {
  appTheme: 'system', colorMode: 'custom', theme: 'blue', keyStyle: 'bare', mode: 'ZH26',
  bottomMode: 'system', toolbar: defaultToolbar.join(','), bottomActions: 'ime,hide',
  rowHeight: 62, keyboardWidth: 100, keyboardOffset: 50, keyFontSize: 20, radiusDp: 8, borderDp: 0,
  gapDp: 2, bottomMargin: 16, bottomIconSize: 28, bottomHeight: 54, clipboardHistory: true, imageOpacity: 60, haptic: true, vibrationPolicy: 'follow_dnd', vibrationMs: 0,
  amplitude: 80, sound: false, volume: 25, flick: true, longPressHints: true, flickDp: 16,
  animations: true, flickMap: '', aiConsent: false,
  apiBase: 'https://nl.easyclin.cn/v1', model: 'deepseek-flash', aiApps: '', aiDelay: 500, excludedApps: '', private: false,
  aiPreviewMode: 'composing', aiInline: false, aiInputMode: false, aiProofread: false, aiWake: false, aiWakeWord: '小蓝',
  aiInlineDelay: 500, aiSpellDelay: 1000, aiWriteVariants: 1, aiKeywords: '', aiKeywordReview: false,
  aiWakeRules: '[{"word":"小蓝","action":"panel","enabled":true},{"word":"小兰","action":"panel","enabled":true},{"word":"写作","action":"write","enabled":true},{"word":"回复","action":"reply","enabled":true}]',
  aiLength: 60, aiVariants: 3, aiThinking: 'low', aiScenarios: '{}',
  learning: true,
}
export const prefs = reactive<Record<string, PrefValue>>({ ...defaults })
export const state = ref<NativeState | null>(null)
export const notice = ref('')
export const native = computed(() => state.value !== null && typeof window.Jiayu?.postMessage === 'function')
export const connecting = computed(() => state.value === null && typeof window.Jiayu?.postMessage === 'function')
export const previewTheme = ref<'light' | 'dark' | null>(null)
let noticeTimer: ReturnType<typeof setTimeout>
export function announce(message: string) {
  notice.value = message
  clearTimeout(noticeTimer)
  noticeTimer = setTimeout(() => { notice.value = '' }, 6000)
}
export function send(action: string, data: Record<string, unknown> = {}) {
  if (!window.Jiayu?.postMessage) {
    announce('请在 Android 应用中完成此操作。浏览器预览未连接本机服务。')
    return false
  }
  window.Jiayu.postMessage(JSON.stringify({ action, ...data }))
  return true
}
export function setPref(key: string, value: PrefValue) {
  if (send('set', { key, value })) prefs[key] = value
}
export const allResourcesReady = computed(() => {
  const s = state.value
  return !!s && s.resources.phase === 'ready' && s.resources.rime && s.resources.speech
    && s.requiredInk.every(language => s.ink[language])
})

window.onNativeState = next => {
  Object.assign(prefs, defaults, next.prefs)
  prefs.toolbar = normalizeToolbar(String(prefs.toolbar)).join(',')
  state.value = next
}
window.onNativeNotice = announce
