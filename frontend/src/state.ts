import { computed, reactive, ref } from 'vue'
import type {AgentState} from './agent'
import { defaultToolbar, normalizeToolbar } from './toolbar.ts'
import { hardwareDefaults } from './hardware.ts'
import type { ReasoningCapability } from './assistant.ts'
import { passiveThinkingDefaults } from './assistant.ts'
import type { PersonalWord,PersonalWordPage,ExternalDictionary,ExternalDictionaryPreview } from './lexicon.ts'
import type { VocabularyReviewState,ReviewReport,ReviewSceneDetail } from './vocabulary-review.ts'
import type { ApiCheck,ApiCheckKind } from './connection-status.ts'

export type PrefValue = string | number | boolean
export interface ResourceTask {
  id: string; title: string; state: string; bytesDownloaded: number; bytesTotal: number
  percent: number; source: string; error: string; ready: boolean; indeterminate: boolean
}
export interface PaletteFace {face:string;glyph:string;hint:string}
export interface ThemeDefinition { id: string; title: string; dark?: boolean; colors: Record<string, string>;previewFaces?:{letter:PaletteFace;function:PaletteFace;enter:PaletteFace;shadow:string} }
export interface PaletteKeyboard {signature:string;mode:string;toolbar:string[];rows:{label:string;action:string;hint:string;weight:number;icon:string}[][]}
export interface NativeState {
  agent?:AgentState
  quickExpansion?:AgentState
  stylus?:{state:'unchecked'|'checking'|'checked'|'error';devices:{name:string;pressure:boolean;haptic:boolean}[]}
  paletteKeyboard?:PaletteKeyboard
  personalWords?: PersonalWord[]
  vocabularyPage?:PersonalWordPage
  vocabularyTab?:string
  vocabularyStatus?:string
  vocabularyReview?:VocabularyReviewState
  vocabularyReport?:ReviewReport
  vocabularyScene?:ReviewSceneDetail
  externalDictionaries?:ExternalDictionary[]
  externalDictionaryPreview?:ExternalDictionaryPreview
  dictionaryBusy?: boolean
  lastOperation?: {id:string;success:boolean;message:string}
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
  resources: { phase: string; rime: boolean; speech: boolean; error: string; failedStage?: string;
    checking?: boolean; indeterminate?: boolean; progressStage?: string; downloadPercent?: number; grammar?: boolean; consented?: boolean; running?: boolean; canFinish?: boolean; allReady?: boolean; wifiOnly?: boolean;
    bytesDownloaded?: number; bytesTotal?: number; percent?: number; source?: string; current?: string; pauseNotice?: string; tasks?: ResourceTask[] }
  largeScreen?: boolean
  imeVisible?: boolean
  apiTest?: ApiCheck
  apiChecks?: Partial<Record<ApiCheckKind,ApiCheck>>
  reasoning?: ReasoningCapability
  reasoningFormats?: [string,string][]
  cloudSpeechTest?: {busy:boolean;status:string;success:boolean;revision:number}
  cloudSpeechSupported?: boolean
  cloudSpeechConfigured?: boolean
  nativeTour?: {active:boolean;feature:string;status:string;stepIndex?:number;stepCount?:number;completed?:boolean;stepMessage?:string;stepPhase?:string;stepStartedAt?:number;stepDurationMs?:number}
  ink: Record<string, boolean>
  inkDownloading: string[]
  inkErrors: Record<string, string>
  requiredInk: string[]
  speechApiKeyConfigured?: boolean
  apiKeyConfigured: boolean
  accessibilityCaptureSupported?: boolean
  accessibilityCaptureReady?: boolean
  formAccessibilityReady?: boolean
  accessibilityCaptureStatus?: 'unsupported'|'disabled'|'disconnected'|'ready'
  editorPackage: string
  installedApps?: { packageName: string; label: string; icon?:string }[]
  appsLoading?: boolean
  appsError?: string
  bundleBusy?: boolean
  navigation?: { id: number; page: string; feature?: string; section?:string }
  keywordReview?: { busy: boolean; status: string; suggestion: string; lastAt: number }
  backgroundConfigured: boolean
  soundConfigured: boolean
  backgroundPreview?: string
  appearancePreview?: { active: boolean; editorVisible: boolean }
  themeGeneration?: { busy: boolean; status: string; result?: { name: string; dark: boolean; colors: Record<string, string> }; revision: number }
  themes: ThemeDefinition[]
  actions: Record<string, string>
}

declare global {
  interface Window {
    Jiayu?: { postMessage: (message: string) => void }
    onNativeState?: (state: NativeState) => void
    onNativeNotice?: (message: string) => void
    onNativeBack?: () => void
    onBetaEnrollment?: (value:{accepted:boolean;base?:string;model?:string}) => void
  }
}

export const defaults: Record<string, PrefValue> = {
  ...hardwareDefaults,
  appTheme: 'system', colorMode: 'custom', theme: 'porcelain', themeLight: 'porcelain', themeDark: 'ink',
  texture: 'jelly', customThemes: '[]', keyStyle: 'bare', mode: 'ZH26',
  bottomMode: 'system', toolbar: defaultToolbar.join(','), bottomActions: 'ime,hide',
  rowHeight: 62, keyboardWidth: 100, keyboardOffset: 50, keyFontSize: 20, radiusDp: 8, borderDp: 0,
  gapDp: 2, bottomMargin: 16, bottomIconSize: 28, bottomHeight: 54, clipboardHistory: true, imageOpacity: 60, haptic: true, vibrationPolicy: 'follow_dnd', vibrationMs: 0,
  keyGapHorizontalDp:2,keyGapVerticalDp:2,
  amplitude: 80, sound: false, volume: 25, flick: true, longPressHints: true, flickDp: 16,
  animations: true, flickMap: '', aiConsent: false, aiUndoBadge: true, aiUndoPosition:'caret', aiUndoFade:true, aiUndoDuration:1500,
  apiBase: '', fimBaseUrl: '', aiCompletionMode:'chat', aiCompatibility: true, aiPartialMode: false, aiReasoningFormat:'auto', model: '', aiApps: 'me.djyx.modularime', aiDelay: 500, excludedApps: '', private: false,
  speechIndependentApi:false,speechApiBase:'',speechApiModel:'',speechBackend:'local', cloudSpeechModel:'qwen3-asr-flash-realtime', speechLively:false, speechExpressionEngine:'llm',speechExpressionStyle:'emoji',
  aiPreviewMode: 'composing', aiInline: false, aiInputMode: false, aiProofread: false, aiWake: false, aiWakeWord: '小蓝',
  aiInlineDelay: 500, aiSpellDelay: 1000, aiWriteVariants: 1, aiKeywords: '', aiKeywordReview: false,
  aiWakeRules: '[{"word":"小蓝","action":"panel","enabled":true},{"word":"小兰","action":"panel","enabled":true},{"word":"写作","action":"write","enabled":true},{"word":"回复","action":"reply","enabled":true}]',
  aiLength: 60, aiVariants: 3, aiThinking: 'low', aiScenarios: '{}',
  ...passiveThinkingDefaults,
  aiReplyProfiles:'',aiPolishScenes:'',aiWriteThinking:'low',aiWriteOutput:'host',aiPolishOutput:'preview',aiTranslateOutput:'preview',aiTranslateThinking:'low',aiTranslateLanguage:'en',aiTranslateLanguages:'',
  learning: true,
  vocabularyReviewReminder:true,
  layout: 'full', splitGap: 18, oneHandSide: 'right', oneHandWidth: 75,
  keyWidthPercent: 100, keyHeightPercent: 100, fontScale: 100,
  backgroundTextColor: 'auto', backgroundAverage: '#EFF1F5', imageScale: 100, imageOffsetX: 50, imageOffsetY: 50,
  floatWidth: 70, floatX: 50, floatY: 0, downloadWifi: true,
  swipeDeletePreedit: true, doubleSwipeDeleteAll: false, spaceTouchpad: true, spaceDoubleSwipeSelect: true,
  spaceHoldVoice: true, globalHandwriting: true, stylusQuickInk:true,stylusHaptic:true,stylusHapticStrength:45,editTouchpad: false, soundPreset: 'system', touchpadLocation:'space', touchpadMode:'follow', touchpadEdgeRepeat:false, touchpadJoystickSpeed:100,
  backgroundEnabled: true, backgroundKeyboard:true,backgroundToolbar:false,backgroundBottomBar:false,backgroundPaletteEnabled: false, backgroundBarColor: 'auto', backgroundBottomAverage: '#EFF1F5', floatHeight: 100,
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
export function setPref(key: string, value: PrefValue, confirmed = false) {
  if (send('set', { key, value, ...(confirmed?{confirmed:true}:{}) })) prefs[key] = value
}
export const allResourcesReady = computed(() => {
  const s = state.value
  return !!s && s.resources.phase === 'ready' && !s.resources.checking && !s.resources.running && s.resources.allReady!==false && s.resources.rime && s.resources.grammar===true && s.resources.speech
    && ['zh-Hans','en-US',...s.requiredInk].every(language => s.ink[language])
})
// A prepared dictionary can type while the complete mandatory resource bundle downloads.
export const basicInputReady = computed(() => !!state.value?.resources.rime)
export const speechReady = computed(() => prefs.speechBackend==='bailian'?!!state.value?.cloudSpeechConfigured:!!state.value?.resources.speech)
export const handwritingReady = computed(() => !!state.value?.ink['zh-Hans'])

window.onNativeState = next => {
  const merged = {...defaults,...next.prefs}
  for(const key of ['keyGapHorizontalDp','keyGapVerticalDp'])if(!(key in next.prefs))merged[key]=Math.max(0,Math.min(8,Number(next.prefs.gapDp??defaults.gapDp)))
  merged.toolbar = normalizeToolbar(String(merged.toolbar)).join(',')
  for(const [key,value] of Object.entries(merged))if(prefs[key]!==value)prefs[key]=value
  state.value = next
}
window.onNativeNotice = announce
