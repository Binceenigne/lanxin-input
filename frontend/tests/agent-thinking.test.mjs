import {test} from 'node:test'
import assert from 'node:assert/strict'
import {agentThinkingOptions,agentThinkingValue} from '../src/assistant.ts'

test('assistant offers four plain labels backed by available provider values',()=>{
 const capability={options:['disabled','minimal','low','medium','high','xhigh','max'].map(id=>[id,id])}
 assert.deepEqual(agentThinkingOptions(capability),[['disabled','不思考'],['low','轻思考'],['high','深度思考'],['max','最高思考']])
 assert.equal(agentThinkingValue('medium',capability),'high')
 assert.equal(agentThinkingValue('xhigh',capability),'max')
})
test('assistant keeps unknown and switch-only capabilities honest',()=>{
 assert.deepEqual(agentThinkingOptions(),[['default','跟随模型']])
 assert.deepEqual(agentThinkingOptions({options:[['disabled','off'],['enabled','on']]}),[['disabled','不思考'],['enabled','深度思考']])
 assert.deepEqual(agentThinkingOptions({options:[['high','high'],['xhigh','xhigh']]}),[['high','深度思考'],['xhigh','最高思考']])
})
