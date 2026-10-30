import {test} from 'node:test'
import assert from 'node:assert/strict'
import {speechBackendCommand} from '../src/speech-settings.ts'
test('local speech can always be selected without a valid cloud model and cloud selections remain explicit',()=>{
 assert.deepEqual(speechBackendCommand('local','invalid model'),{action:'selectSpeechBackend',backend:'local'})
 const expected={action:'selectSpeechBackend',backend:'bailian',model:'qwen3-asr-flash-realtime'}
 assert.deepEqual(speechBackendCommand('bailian','qwen3-asr-flash-realtime'),expected)
 assert.deepEqual(speechBackendCommand('bailian','qwen3-asr-flash-realtime'),expected)
 assert.throws(()=>speechBackendCommand('bailian','invalid model'))
 assert.throws(()=>speechBackendCommand('automatic','qwen3-asr-flash-realtime'))
})
