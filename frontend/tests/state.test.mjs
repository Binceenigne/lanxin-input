import { test } from 'node:test'
import assert from 'node:assert/strict'
import { watch } from 'vue'

// A browser-free unit boundary. This file is never imported by the production app.
globalThis.window = {}
const { state, prefs, defaults, allResourcesReady, basicInputReady, speechReady, handwritingReady, setPref } = await import('../src/state.ts')
const base = () => ({ resources: { phase: 'ready', rime: true, grammar: true, speech: true, error: '' }, requiredInk: ['zh-Hans','en-US'], ink: {'zh-Hans':true,'en-US':true} })

test('aggregate engine readiness only reports genuinely completed resources', () => {
  state.value = null
  assert.equal(allResourcesReady.value, false)
  for (const phase of ['idle', 'rime', 'speech', 'error']) {
    state.value = { ...base(), resources: { ...base().resources, phase } }
    assert.equal(allResourcesReady.value, false, phase)
  }
  for (const missing of ['rime', 'grammar', 'speech']) {
    state.value = { ...base(), resources: { ...base().resources, [missing]: false } }
    assert.equal(allResourcesReady.value, false, missing)
  }
  state.value = base()
  assert.equal(allResourcesReady.value, true)
})
test('aggregate engine readiness includes every selected handwriting language', () => {
  state.value = { ...base(), requiredInk: ['zh-Hans', 'en-US'], ink: { 'zh-Hans': true, 'en-US': false } }
  assert.equal(allResourcesReady.value, false)
  state.value.ink['en-US'] = true
  assert.equal(allResourcesReady.value, true)
  state.value.requiredInk = ['zh-Hans', 'unsupported']
  assert.equal(allResourcesReady.value, false)
  state.value.requiredInk = ['zh-Hans']
  assert.equal(allResourcesReady.value, true)
})
test('dictionary readiness releases basic input while the mandatory bundle is unfinished', () => {
  state.value = { ...base(), resources: { phase: 'speech', rime: true, speech: false, error: '' }, ink: { 'zh-Hans': false } }
  assert.equal(basicInputReady.value, true)
  assert.equal(speechReady.value, false)
  assert.equal(handwritingReady.value, false)
  assert.equal(allResourcesReady.value, false)
  state.value.resources.phase = 'error'
  state.value.resources.error = 'Optional model was not installed'
  assert.equal(basicInputReady.value, true)
  state.value.ink['zh-Hans'] = true
  assert.equal(handwritingReady.value, true)
  state.value.resources.rime = false
  assert.equal(basicInputReady.value, false)
})
test('cloud speech readiness requires a verified selected backend without completing local model setup',()=>{
 prefs.speechBackend='bailian'
 state.value={...base(),resources:{...base().resources,speech:false},cloudSpeechConfigured:false}
 assert.equal(speechReady.value,false)
 state.value.cloudSpeechConfigured=true
 assert.equal(speechReady.value,true)
 assert.equal(allResourcesReady.value,false)
 prefs.speechBackend='local'
 assert.equal(speechReady.value,false)
 state.value.resources.speech=true
 assert.equal(speechReady.value,true)
})

test('mandatory English handwriting cannot be omitted by an empty requested-language list',()=>{
  state.value={...base(),requiredInk:[],ink:{'zh-Hans':true},resources:{...base().resources,allReady:true}}
  assert.equal(allResourcesReady.value,false)
  state.value.ink['en-US']=true
  assert.equal(allResourcesReady.value,true)
})

test('stale ready flags cannot finish setup while native checks or transfers remain active',()=>{
 for(const pending of [{checking:true},{running:true},{allReady:false}]){
  state.value={...base(),resources:{...base().resources,...pending}}
  assert.equal(allResourcesReady.value,false)
 }
})

test('native snapshots do not toggle unchanged preferences through defaults',()=>{
  prefs.aiConsent=true
  const changes=[]
  const stop=watch(()=>prefs.aiConsent,value=>changes.push(value),{flush:'sync'})
  window.onNativeState({...base(),prefs:{aiConsent:true,toolbar:defaults.toolbar}})
  assert.deepEqual(changes,[])
  window.onNativeState({...base(),prefs:{aiConsent:false,toolbar:defaults.toolbar}})
  assert.deepEqual(changes,[false])
  stop()
})

test('confirmed touchpad changes retain explicit user confirmation in the native command',()=>{
  const messages=[]
  window.Jiayu={postMessage:message=>messages.push(JSON.parse(message))}
  setPref('touchpadLocation','bottom',true)
  assert.deepEqual(messages,[{action:'set',key:'touchpadLocation',value:'bottom',confirmed:true}])
  delete window.Jiayu
})
test('offline defaults and native preference contract are preserved', () => {
  assert.equal(defaults.aiConsent, false)
  assert.equal(defaults.aiApps,'me.djyx.modularime')
  for (const flag of ['aiInline', 'aiInputMode', 'aiProofread', 'aiWake', 'aiKeywordReview']) assert.equal(defaults[flag], false)
  assert.equal(defaults.apiBase, '')
  assert.equal(defaults.fimBaseUrl, '')
  assert.equal(defaults.aiCompletionMode, 'chat')
  assert.equal(defaults.aiCompatibility, true)
  assert.equal(defaults.aiPartialMode, false)
  assert.equal(defaults.speechBackend,'local')
  assert.equal(defaults.cloudSpeechModel,'qwen3-asr-flash-realtime')
  assert.equal(defaults.speechLively,false)
  assert.equal(defaults.speechExpressionStyle,'emoji')
  assert.equal(defaults.model, '')
  assert.equal(defaults.aiWakeWord, '小蓝')
  assert.equal(defaults.aiPreviewMode, 'composing')
  assert.equal(defaults.aiDelay, 500)
  assert.equal(defaults.aiInlineDelay, 500)
  assert.equal(defaults.aiSpellDelay, 1000)
  assert.equal(defaults.aiWriteVariants, 1)
  assert.equal(defaults.aiKeywords, '')
  assert.equal(defaults.aiLength, 60)
  assert.equal(defaults.aiVariants, 3)
  assert.equal(defaults.aiThinking, 'low')
  for(const key of ['aiCompletionThinking','aiSpellingThinking','aiAssociationThinking'])assert.equal(defaults[key],'disabled')
  assert.equal(defaults.clipboardHistory, true)
  assert.equal(defaults.haptic, true)
  assert.equal(defaults.vibrationPolicy, 'follow_dnd')
  assert.equal(defaults.rowHeight, 62)
  assert.equal(defaults.bottomMargin, 16)
  assert.equal(defaults.bottomIconSize, 28)
  assert.equal(defaults.bottomHeight, 54)
  assert.equal(defaults.keyboardWidth, 100)
  assert.equal(defaults.bottomMode, 'system')
  assert.equal(defaults.touchpadEdgeRepeat,false)
  assert.equal(defaults.touchpadMode,'follow')
  assert.equal(defaults.screenPreeditLocation,'menu')
  assert.equal(defaults.toolbar, 'menu,clipboard,emoji,edit,voice,hide')
  const messages = []
  window.Jiayu = { postMessage: message => messages.push(JSON.parse(message)) }
  setPref('vibrationPolicy', 'always')
  assert.deepEqual(messages, [{ action: 'set', key: 'vibrationPolicy', value: 'always' }])
  assert.equal(prefs.vibrationPolicy, 'always')
  delete window.Jiayu
})
