import { test } from 'node:test'
import assert from 'node:assert/strict'

// A browser-free unit boundary. This file is never imported by the production app.
globalThis.window = {}
const { state, prefs, defaults, allResourcesReady, setPref } = await import('../src/state.ts')
const base = () => ({ resources: { phase: 'ready', rime: true, speech: true, error: '' }, requiredInk: [], ink: {} })

test('only actual completed resources release the setup gate', () => {
  state.value = null
  assert.equal(allResourcesReady.value, false)
  for (const phase of ['idle', 'rime', 'speech', 'error']) {
    state.value = { ...base(), resources: { ...base().resources, phase } }
    assert.equal(allResourcesReady.value, false, phase)
  }
  for (const missing of ['rime', 'speech']) {
    state.value = { ...base(), resources: { ...base().resources, [missing]: false } }
    assert.equal(allResourcesReady.value, false, missing)
  }
  state.value = base()
  assert.equal(allResourcesReady.value, true)
})
test('every selected handwriting language is mandatory until deselected', () => {
  state.value = { ...base(), requiredInk: ['zh-Hans', 'en-US'], ink: { 'zh-Hans': true, 'en-US': false } }
  assert.equal(allResourcesReady.value, false)
  state.value.ink['en-US'] = true
  assert.equal(allResourcesReady.value, true)
  state.value.requiredInk = ['zh-Hans', 'unsupported']
  assert.equal(allResourcesReady.value, false)
  state.value.requiredInk = ['zh-Hans']
  assert.equal(allResourcesReady.value, true)
})
test('offline defaults and native preference contract are preserved', () => {
  assert.equal(defaults.aiConsent, false)
  assert.equal(defaults.clipboardHistory, false)
  assert.equal(defaults.haptic, true)
  assert.equal(defaults.vibrationPolicy, 'follow_dnd')
  assert.equal(defaults.rowHeight, 54)
  assert.equal(defaults.keyboardWidth, 100)
  assert.equal(defaults.bottomMode, 'system')
  const messages = []
  window.Jiayu = { postMessage: message => messages.push(JSON.parse(message)) }
  setPref('vibrationPolicy', 'always')
  assert.deepEqual(messages, [{ action: 'set', key: 'vibrationPolicy', value: 'always' }])
  assert.equal(prefs.vibrationPolicy, 'always')
  delete window.Jiayu
})
