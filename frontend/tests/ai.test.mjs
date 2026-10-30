import { test } from 'node:test'
import assert from 'node:assert/strict'
import { allowedApps, defaultScenario, defaultWakeRules, scenarioFor, scenarios, serializeWakeRules, validKeywords, wakeRules, withScenario } from '../src/ai.ts'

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

test('wake rules share panel aliases and keep explicit actions and disabled words', () => {
  assert.deepEqual(defaultWakeRules, [
    { word: '小蓝', action: 'panel', enabled: true }, { word: '小兰', action: 'panel', enabled: true },
    { word: '写作', action: 'write', enabled: true }, { word: '回复', action: 'reply', enabled: true },
  ])
  const rules = [{ word: ' 我的助手 ', action: 'panel', enabled: false }, { word: '润色', action: 'proofread', enabled: true }]
  assert.deepEqual(wakeRules(serializeWakeRules(rules)), [{ ...rules[0], word: '我的助手' }, rules[1]])
  assert.deepEqual(wakeRules('[]'), [])
  const recovered = wakeRules('broken')
  recovered[0].word = 'changed'
  assert.equal(defaultWakeRules[0].word, '小蓝')
})
test('wake rules reject duplicates, controls, unknown actions and excessive configuration', () => {
  const base = { word: '助手', action: 'panel', enabled: true }
  for (const rules of [[{ ...base, word: '' }], [{ ...base, word: 'a\nb' }], [{ ...base, action: 'execute' }], [{ ...base, enabled: 'true' }], [base, base], Array.from({ length: 17 }, (_, i) => ({ ...base, word: `助手${i}` }))]) {
    assert.throws(() => serializeWakeRules(rules))
  }
  assert.deepEqual(wakeRules('[{"word":"助手","action":"panel","enabled":true,"url":"https://example.com"}]'), defaultWakeRules)
  assert.throws(() => serializeWakeRules([{ ...base, word: 'a'.repeat(25) }]))
})
test('domain keywords allow bounded user-authored lines without control characters', () => {
  assert.equal(validKeywords('医学\n产品 A，常用术语'), true)
  assert.equal(validKeywords('x'.repeat(512)), true)
  assert.equal(validKeywords('x'.repeat(513)), false)
  assert.equal(validKeywords('a\u0000b'), false)
  assert.equal(validKeywords('a\tb'), false)
})
import {aiBindingConfigured,aiCompletionModeLabel,aiServiceConfigured,completionModeCommand,normalizedCompletionMode,normalizedModelId,normalizedServiceBase} from '../src/ai.ts'

test('provider model IDs preserve visible routing characters and reject blanks or controls',()=>{
 for(const value of ['deepseek-flash','provider/model:version','模型-v2.1_id'])assert.equal(normalizedModelId(` ${value} `),value)
 for(const value of ['', ' ', 'a b', 'a\tb', 'a\u0085b', 'a\u3000b', 'a'.repeat(161)])assert.throws(()=>normalizedModelId(value))
 assert.equal(normalizedModelId('a'.repeat(160)).length,160)
})
test('an empty provider configuration never enables a connection request',()=>{
 assert.equal(aiServiceConfigured('','',true),false)
 for(const [base,model,key] of [['','vendor/model',true],['https://provider.invalid/v1','',true],['https://provider.invalid/v1','vendor/model',false],['http://provider.invalid/v1','vendor/model',true],['https://user:secret@provider.invalid/v1','vendor/model',true]])assert.equal(aiServiceConfigured(base,model,key),false)
 assert.equal(aiServiceConfigured(' https://provider.invalid/v1 ',' vendor/model:fast ',true),true)
})
test('optional FIM addresses share the primary HTTPS boundary without inventing a default endpoint',()=>{
 assert.equal(normalizedServiceBase('  https://provider.invalid/fim/v1///  '),'https://provider.invalid/fim/v1')
 assert.equal(normalizedServiceBase(' ',true),'')
 for(const value of ['', 'http://provider.invalid/v1','https://user:key@provider.invalid/v1','https://@provider.invalid/v1','https://provider.invalid/v1?key=hidden','https://provider.invalid/v1?','https://provider.invalid/v1#part','https://provider.invalid/v1#','https://provider.invalid/a\nb','https://provider.invalid/a b','https://provider.invalid/'+ 'a'.repeat(2048)])assert.throws(()=>normalizedServiceBase(value))
 for(const fim of ['', 'https://fim.provider.invalid/v1'])assert.equal(aiBindingConfigured('https://provider.invalid/v1','vendor/model',true,fim),true)
 for(const fim of ['http://fim.provider.invalid/v1','https://provider.invalid/v1?token=value'])assert.equal(aiBindingConfigured('https://provider.invalid/v1','vendor/model',true,fim),false)
 assert.equal(aiBindingConfigured('https://provider.invalid/v1','vendor/model',false,''),false)
})
test('completion interfaces are independent explicit choices with Chat as the default',()=>{
 assert.equal(normalizedCompletionMode(undefined),'chat')
 assert.equal(normalizedCompletionMode('automatic'),'chat')
 assert.equal(aiCompletionModeLabel('chat'),'Chat（默认）')
 assert.equal(aiCompletionModeLabel('fim'),'FIM')
 assert.equal(aiCompletionModeLabel('partial'),'百炼前缀续写')
 for(const mode of ['chat','fim','partial']){
  assert.deepEqual(completionModeCommand(mode,false),{action:'selectCompletionMode',mode})
  assert.deepEqual(completionModeCommand(mode,false),completionModeCommand(mode,false))
 }
 assert.throws(()=>completionModeCommand('chat',true),/保存/)
 assert.throws(()=>completionModeCommand('automatic',false))
})
