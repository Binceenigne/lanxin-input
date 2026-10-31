import {test} from 'node:test'
import assert from 'node:assert/strict'
import {defaultReplies,defaultScenes,replyProfiles,polishScenes,moveScene,languageOptions} from '../src/assistant.ts'
test('each reply owns its instruction and thinking rather than inheriting another row',()=>{
 const profiles=replyProfiles(JSON.stringify([{instruction:'高情商',thinking:'disabled'},{instruction:'周全',thinking:'high'}]))
 assert.equal(profiles[0].thinking,'disabled');assert.equal(profiles[1].thinking,'high');assert.equal(profiles[2].instruction,defaultReplies[2].instruction)
 profiles[0].instruction='changed';assert.notEqual(defaultReplies[0].instruction,'changed')
})
test('polish order defines the first default without losing prompts or IDs',()=>{
 const moved=moveScene(polishScenes(''),2,0);assert.equal(moved[0].id,defaultScenes[2].id)
 assert.equal(moved[0].instruction,defaultScenes[2].instruction);assert.equal(defaultScenes[0].id,'natural')
 assert.deepEqual(moveScene(moved,-1,0),moved)
})
test('translation choices include common and regional targets',()=>{
 const ids=languageOptions.map(([id])=>id);assert.equal(ids.length,new Set(ids).size)
 for(const id of ['en','zh','ja','ko','mn','ug','lzh'])assert.ok(ids.includes(id))
})
