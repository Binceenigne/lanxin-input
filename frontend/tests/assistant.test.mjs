import {test} from 'node:test'
import assert from 'node:assert/strict'
import {defaultReplies,defaultScenes,replyProfiles,polishScenes,moveScene,languageOptions,normalizeThinking,reasoningOptions,sceneDraftError} from '../src/assistant.ts'

test('scene creation validates its name before prompting and accepts only a complete bounded draft',()=>{
 assert.equal(sceneDraftError('高情商','','name'),'')
 assert.notEqual(sceneDraftError('六个字的名称','','name'),'')
 assert.notEqual(sceneDraftError('高情商','','instruction'),'')
 assert.equal(sceneDraftError(' 高情商 ',' 保留原意\n礼貌表达 '),'')
 assert.notEqual(sceneDraftError('高情商','a'.repeat(1001)),'')
 assert.notEqual(sceneDraftError('新\n名字','保留原意'),'')
 assert.equal(sceneDraftError('😀😀😀😀😀','保留原意'),'')
})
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
test('unknown services show one honest default state instead of fabricated thinking controls',()=>{
 assert.deepEqual(reasoningOptions(),[['default','跟随模型（未识别能力）']])
 assert.equal(normalizeThinking('high'),'default');assert.equal(normalizeThinking('disabled'),'default')
})
test('always-on models never offer or display a disabled state inherited from saved profiles',()=>{
 const cap={options:[['low','轻思考'],['high','深度思考'],['max','最高思考']],defaultThinking:'low',canDisable:false,controllable:true}
 assert.equal(normalizeThinking('disabled',cap),'low');assert.equal(normalizeThinking('medium',cap),'high')
 assert.deepEqual(reasoningOptions(cap).map(([id])=>id),['low','high','max'])
 assert.equal(normalizeThinking('max',cap),'max')
})
test('binary and fixed-thinking models do not turn old low/medium/high preferences into fake levels',()=>{
 const binary={options:[['disabled','不思考'],['enabled','开启思考']],defaultThinking:'enabled'}
 assert.equal(normalizeThinking('high',binary),'enabled');assert.equal(normalizeThinking('disabled',binary),'disabled')
 const fixed={options:[['enabled','始终思考']],defaultThinking:'enabled'}
 assert.equal(normalizeThinking('disabled',fixed),'enabled');assert.equal(reasoningOptions(fixed).length,1)
})
test('Qwen3.8 canonical xhigh and expanded saved effort values survive frontend parsing',()=>{
 const cap={options:[['disabled','不思考'],['low','轻思考'],['medium','适中'],['xhigh','更深思考']],defaultThinking:'low'}
 assert.equal(normalizeThinking('high',cap),'xhigh');assert.equal(normalizeThinking('medium',cap),'medium')
 assert.equal(polishScenes(JSON.stringify([{id:'effort',name:'情景',instruction:'清晰表达',thinking:'max'}]))[0].thinking,'max')
})
