import { test } from 'node:test'
import assert from 'node:assert/strict'
import { allowedApps, defaultScenario, scenarioFor, scenarios, withScenario } from '../src/ai.ts'

test('AI app defaults choose reply for WeChat and QQ, write elsewhere', () => {
  assert.equal(defaultScenario('com.tencent.mm'), 'reply')
  assert.equal(defaultScenario('com.tencent.mobileqq'), 'reply')
  assert.equal(defaultScenario('me.djyx.modularime'), 'write')
  assert.equal(defaultScenario('com.tencent.mm.evil'), 'write')
})
test('app scenarios validate values and preserve independent application choices', () => {
  const first = withScenario('{}', 'com.tencent.mm', 'translate')
  const second = withScenario(first, 'com.example.editor', 'proofread')
  assert.equal(scenarioFor(second, 'com.tencent.mm'), 'translate')
  assert.equal(scenarioFor(second, 'com.example.editor'), 'proofread')
  assert.equal(scenarioFor(second, 'com.example.other'), 'write')
  assert.throws(() => withScenario(second, '*', 'reply'))
  assert.throws(() => withScenario(second, 'com.example.editor', 'unknown'))
})
test('malformed saved scenarios and package wildcards cannot become app grants', () => {
  assert.deepEqual(scenarios('{broken'), {})
  assert.deepEqual(scenarios('null'), {})
  assert.deepEqual(scenarios('[]'), {})
  assert.deepEqual(scenarios('{"com.tencent.mm":"unknown","*":"reply","com.example.editor":"write"}'), { 'com.example.editor': 'write' })
  assert.deepEqual(allowedApps(' com.tencent.mm \ncom.tencent.mm\n*\ncom.example.editor\nhttps://example.com'), ['com.tencent.mm', 'com.example.editor'])
})
