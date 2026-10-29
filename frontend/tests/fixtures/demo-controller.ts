import { serializeWakeRules, validKeywords } from '../../src/ai.ts'
import { defaults, type NativeState, type PrefValue } from '../../src/state.ts'
import { normalizeToolbarForImport, validToolbar } from '../../src/toolbar.ts'
import { choices, colorKeys, demoActions, demoThemes, ranges } from './demo-data.ts'

export const storageKey = 'jiayu-vue-interactive-demo-v1'
export type Asset = { name: string; url: string }
export type PromptKind = 'enable' | 'select' | 'microphone'
export interface DemoEnvironment {
  storage?: Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>
  notify: (message: string) => void
  prompt?: (kind: PromptKind) => Promise<boolean>
  pickAsset?: (kind: 'image' | 'audio') => Promise<Asset | null>
  schedule?: (fn: () => void, delay: number) => unknown
  cancel?: (id: unknown) => void
  systemDark?: boolean
}
export interface DemoSnapshot { state: NativeState; image: Asset | null; audio: Asset | null; storageAvailable: boolean; aiBusy: boolean }
const languages = ['zh-Hans', 'en-US']
const colorPattern = /^color\.(blue|light|mint|lavender|coral|cream|dark|amber)\.(canvas|candidate|label|muted|accent|accent2|fill|border)$/
function validPref(key: string, value: unknown, importing = false): PrefValue {
  if (key in ranges) {
    if (typeof value !== 'number' || !Number.isFinite(value)) throw Error('数值无效')
    const [min,max] = ranges[key]; return Math.round(Math.max(min,Math.min(max,value)))
  }
  if (typeof defaults[key] === 'boolean') { if (typeof value !== 'boolean') throw Error('开关无效'); return value }
  if (!(key in defaults) && !colorPattern.test(key)) throw Error('不支持的设置')
  if (typeof value !== 'string' || value.length > 8192) throw Error('设置内容过长')
  if (key === 'aiKeywords' && !validKeywords(value)) throw Error('关键词需为不超过 512 个字符的文字')
  if (key === 'aiWakeRules') serializeWakeRules(JSON.parse(value))
  if (key in choices && !choices[key].includes(value)) throw Error('选项无效')
  if (key === 'toolbar') {
    if (importing) return normalizeToolbarForImport(value, Object.keys(demoActions))
    if (!validToolbar(value, Object.keys(demoActions))) throw Error('工具栏两端固定，中间最多 5 项')
  }
  if (key === 'bottomActions') {
    const items = value.split(',')
    if (items.length < 1 || items.length > 6 || new Set(items).size !== items.length || items.some(item => !(item in demoActions))) throw Error('工具栏需保留 1–6 个不同工具')
  }
  if (colorPattern.test(key) && value !== '' && !/^#?(?:[\da-f]{6}|[\da-f]{8})$/i.test(value)) throw Error('颜色格式无效')
  return value
}

export function createDemoController(env: DemoEnvironment) {
  const schedule = env.schedule ?? ((fn, delay) => setTimeout(fn, delay))
  const cancel = env.cancel ?? (id => clearTimeout(id as number))
  const timers = new Set<unknown>()
  const listeners = new Set<(value: DemoSnapshot) => void>()
  let image: Asset | null = null, audio: Asset | null = null, epoch = 0, aiVersion = 0, aiBusy = false
  let storageAvailable = !!env.storage
  let failRime = false, failSpeech = false, failInk = false, failAi = false
  let current: NativeState = fresh()

  function fresh(): NativeState {
    return {
      prefs: {...defaults}, version: '0.1.0-alpha02 · Vue 交互演示', onboarded: false, enabled: false, selected: false,
      darkSystem: env.systemDark ?? false, microphoneGranted: false, reduceMotion: false,
      resources: {phase:'idle',rime:false,speech:false,error:''}, ink:{'zh-Hans':false,'en-US':false},
      inkDownloading:[], inkErrors:{}, requiredInk:[], apiKeyConfigured:false,
      editorPackage:'me.djyx.modularime', backgroundConfigured:false, soundConfigured:false,
      themes:structuredClone(demoThemes), actions:{...demoActions},
    }
  }
  try {
    const text = env.storage?.getItem(storageKey)
    if (text) {
      const saved = JSON.parse(text)
      for (const [key,value] of Object.entries(saved.prefs ?? {})) {
        try { current.prefs[key] = validPref(key, value, true) } catch { /* Ignore invalid stored preferences. */ }
      }
      current.onboarded = saved.onboarded === true
      current.enabled = saved.enabled === true; current.selected = current.enabled && saved.selected === true
      current.requiredInk = Array.isArray(saved.requiredInk) ? saved.requiredInk.filter((lang: unknown) => languages.includes(String(lang))) : []
      current.ink = {'zh-Hans':saved.ink?.['zh-Hans'] === true,'en-US':saved.ink?.['en-US'] === true}
    }
  } catch { storageAvailable = false }

  function persist() {
    if (!storageAvailable) return
    try {
      // Never store keys, test text, file contents, recordings, or command history.
      env.storage?.setItem(storageKey, JSON.stringify({prefs:current.prefs,onboarded:current.onboarded,
        enabled:current.enabled,selected:current.selected,requiredInk:current.requiredInk,ink:current.ink}))
    } catch { storageAvailable = false }
  }
  function snapshot(): DemoSnapshot {
    const value = structuredClone(current)
    value.themes = demoThemes.map(theme => ({...theme, colors:Object.fromEntries(colorKeys.map(key => {
      const custom = String(value.prefs[`color.${theme.id}.${key}`] ?? '').replace(/^#/,'')
      const color = custom.length === 8 ? `#${custom.slice(2)}${custom.slice(0,2)}` : custom.length === 6 ? `#${custom}` : theme.colors[key]
      return [key,color]
    }))}))
    return {state:value,image:image ? {...image} : null,audio:audio ? {...audio} : null,storageAvailable,aiBusy}
  }
  function publish() {
    const value = snapshot()
    window.onNativeState?.(value.state)
    listeners.forEach(listener => listener(value))
  }
  function later(fn: () => void, delay: number) {
    const version = epoch
    let handle: unknown
    handle = schedule(() => { timers.delete(handle); if (version === epoch) fn() }, delay)
    timers.add(handle)
  }
  function allReady() {
    return current.resources.phase === 'ready' && current.resources.rime && current.resources.speech && current.requiredInk.every(lang => current.ink[lang])
  }
  function prepare() {
    if (['rime','speech','ready'].includes(current.resources.phase)) return
    const speech = () => {
      current.resources.phase = 'speech'; publish()
      later(() => {
        if (failSpeech) {
          failSpeech = false
          current.resources = {...current.resources,phase:'error',speech:false,error:'演示错误：语音模型初始化失败。点击重试可继续体验。',failedStage:'speech'}
        } else current.resources = {phase:'ready',rime:true,speech:true,error:''}
        publish()
      }, 1200)
    }
    current.resources.error = ''; current.resources.failedStage = ''
    if (current.resources.rime) { speech(); return }
    current.resources.phase = 'rime'; publish()
    later(() => {
      if (failRime) {
        failRime = false
        current.resources = {phase:'error',rime:false,speech:false,error:'演示错误：词库部署失败。点击重试可继续体验。',failedStage:'rime'}
        publish()
      } else { current.resources.rime = true; speech() }
    }, 1200)
  }
  function downloadInk(lang: string) {
    if (!languages.includes(lang)) throw Error('语言无效')
    if (current.ink[lang] || current.inkDownloading.includes(lang)) return
    current.inkDownloading.push(lang); delete current.inkErrors[lang]; publish()
    later(() => {
      current.inkDownloading = current.inkDownloading.filter(item => item !== lang)
      if (failInk) { failInk = false; current.inkErrors[lang] = '演示错误：语言包下载失败。点击重试下载即可。' }
      else { current.ink[lang] = true; delete current.inkErrors[lang] }
      persist(); publish()
    }, 1200)
  }
  function cancelAi(announce = false) { aiVersion++; aiBusy = false; if (announce) env.notify('演示连接已取消'); publish() }
  async function dispatch(command: Record<string, unknown>) {
    try {
      switch (command.action) {
        case 'ready': publish(); prepare(); break
        case 'set': {
          const key = String(command.key)
          current.prefs[key] = validPref(key, command.value)
          if (['aiConsent','private','aiApps','excludedApps','apiBase','model'].includes(key)) cancelAi()
          persist(); publish(); break
        }
        case 'prepare': prepare(); break
        case 'requireInk': {
          const items = command.languages
          if (!Array.isArray(items) || items.length > 2 || items.some(lang => !languages.includes(lang))) throw Error('语言选择无效')
          current.requiredInk = [...new Set(items)]; persist(); publish(); current.requiredInk.forEach(downloadInk); break
        }
        case 'downloadInk': downloadInk(String(command.language)); break
        case 'finishOnboarding':
          if (!allReady() || !current.enabled || !current.selected) throw Error('请先完成资源准备，并模拟启用和选择甲鱼')
          current.onboarded = true; persist(); publish(); break
        case 'enable': case 'select': case 'microphone': {
          const kind = command.action as PromptKind, version = epoch
          if (kind === 'select' && !current.enabled) throw Error('请先模拟启用甲鱼输入法')
          if (await env.prompt?.(kind) && version === epoch) {
            if (kind === 'enable') current.enabled = true
            if (kind === 'select') current.selected = true
            if (kind === 'microphone') current.microphoneGranted = true
            persist(); publish(); env.notify('已更新演示状态，没有改变系统设置或开启麦克风')
          }
          break
        }
        case 'saveKey':
          current.apiKeyConfigured = typeof command.value === 'string' && command.value.length > 0
          command.value = ''
          publish(); env.notify(current.apiKeyConfigured ? '演示已配置：不保存密钥内容，也不会发送请求' : '演示密钥配置已清除'); break
        case 'testAi': {
          const allowed = String(current.prefs.aiApps).split('\n').map(item => item.trim()).includes('me.djyx.modularime')
          const excluded = String(current.prefs.excludedApps).split('\n').map(item => item.trim()).includes('me.djyx.modularime')
          if (!current.prefs.aiConsent || current.prefs.private || !allowed || excluded) throw Error('请先开启演示授权并允许本应用，私密模式下不能测试')
          if (!current.apiKeyConfigured || !String(current.prefs.model).trim()) throw Error('请先填写模型名称和演示密钥')
          let url: URL
          try { url = new URL(String(current.prefs.apiBase)) } catch { throw Error('请填写有效的 HTTPS Base URL') }
          if (url.protocol !== 'https:' || url.username || url.password || url.search || url.hash) throw Error('请填写不含账号、查询参数或片段的 HTTPS Base URL')
          const ticket = ++aiVersion; aiBusy = true; publish(); env.notify('正在演示连接等待状态…（不会联网）')
          later(() => {
            if (ticket !== aiVersion) return
            aiBusy = false; publish()
            if (failAi) { failAi = false; env.notify('演示连接失败：模拟超时，请重试') }
            else env.notify('演示连接完成：没有向任何服务发送请求')
          }, 1600)
          break
        }
        case 'cancelAi': cancelAi(true); break
        case 'importImage': case 'importAudio': {
          const kind = command.action === 'importImage' ? 'image' : 'audio', version = epoch
          const asset = await env.pickAsset?.(kind)
          if (asset && version === epoch) {
            const old = kind === 'image' ? image : audio
            if (old?.url.startsWith('blob:')) URL.revokeObjectURL(old.url)
            if (kind === 'image') { image = asset; current.backgroundConfigured = true }
            else { audio = asset; current.soundConfigured = true }
            publish(); env.notify('文件已载入本次演示，可在上方演示面板查看或试听')
          } else if (asset?.url.startsWith('blob:')) URL.revokeObjectURL(asset.url)
          break
        }
        case 'removeImage':
          if (image?.url.startsWith('blob:')) URL.revokeObjectURL(image.url)
          image = null; current.backgroundConfigured = false; publish(); env.notify('演示背景已移除'); break
        case 'removeAudio':
          if (audio?.url.startsWith('blob:')) URL.revokeObjectURL(audio.url)
          audio = null; current.soundConfigured = false; publish(); env.notify('演示音效已恢复默认'); break
        case 'resetToolbar':
          current.prefs.toolbar = defaults.toolbar; current.prefs.bottomActions = defaults.bottomActions
          persist(); publish(); env.notify('演示工具栏已恢复默认'); break
        case 'clearClips': env.notify('演示剪贴板历史已清空；不会读取或清空系统剪贴板'); break
        case 'resetLearning': env.notify('演示个人词频已重置；没有连接真实输入引擎'); break
        case 'close': env.notify('当前为独立演示，可直接关闭浏览器标签页'); break
        default: throw Error('演示不支持此操作')
      }
    } catch (error) { publish(); env.notify(error instanceof Error ? error.message : '操作未完成，请重试') }
  }
  function reset() {
    epoch++; timers.forEach(cancel); timers.clear(); aiVersion++; aiBusy = false
    if (image?.url.startsWith('blob:')) URL.revokeObjectURL(image.url)
    if (audio?.url.startsWith('blob:')) URL.revokeObjectURL(audio.url)
    image = null; audio = null; current = fresh()
    failRime = false; failSpeech = false; failInk = false; failAi = false
    try { env.storage?.removeItem(storageKey) } catch { storageAvailable = false }
    publish(); prepare()
  }
  function scenario(name: 'rime'|'speech'|'ink'|'ai'|'home'|'guide') {
    if (name === 'home') {
      epoch++; timers.forEach(cancel); timers.clear(); current.inkDownloading = []; cancelAi()
      current.resources = {phase:'ready',rime:true,speech:true,error:''}; current.enabled = true; current.selected = true
      current.requiredInk.forEach(lang => {current.ink[lang] = true})
      current.onboarded = true; persist(); publish(); return
    }
    if (name === 'guide') { current.onboarded = false; persist(); publish(); return }
    if (name === 'ink') { current.ink['zh-Hans'] = false; failInk = true; current.inkErrors['zh-Hans'] = ''; persist(); publish(); env.notify('下次中文手写下载将演示失败；之后可重试'); return }
    if (name === 'ai') { failAi = true; env.notify('下次连接测试将演示失败；之后可重试'); return }
    epoch++; timers.forEach(cancel); timers.clear(); current.inkDownloading = []; cancelAi()
    current.resources = {phase:'idle',rime:name === 'speech',speech:false,error:''}
    failRime = name === 'rime'; failSpeech = name === 'speech'; prepare()
  }
  return {
    snapshot, dispatch, reset, scenario,
    subscribe(listener: (value: DemoSnapshot) => void) { listeners.add(listener); listener(snapshot()); return () => listeners.delete(listener) },
    systemDark(value: boolean) { current.darkSystem = value; publish() },
  }
}
