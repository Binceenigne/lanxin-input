import {test} from 'node:test'
import assert from 'node:assert/strict'
import {demoCatalog,demoDefinition,demoFeature,demoFeatures,settingDemo,settingDemos} from '../src/demos.ts'
import {appDemoFeatures} from '../src/app-demos.ts'
import {demoGuide} from '../src/demo-guides.ts'
import {entryDemos} from '../src/settings-help.ts'

test('automatic demos cover every agreed native feature with distinct operation lists',()=>{
 const nativeIds=['completion','spell','inline','panel','gestures','reply','write','proofread','translate','default_action','ai_stop','ai_input','text_keyword','voice_wake','space_voice','space_select','bottom_select','edge_repeat','flick','delete_preedit','delete_all','handwriting','all']
 assert.deepEqual([...demoFeatures].sort(),nativeIds.sort())
 assert.deepEqual(demoCatalog.map(item=>item.id).sort(),[...nativeIds,...appDemoFeatures].sort())
 assert.equal(new Set(demoCatalog.map(item=>item.id)).size,25)
 for(const item of demoCatalog){
  assert.equal(demoDefinition(item.id),item)
  assert(item.title&&item.before&&item.after,item.id)
  assert(item.controls.length>=3&&item.steps.length>=3,item.id)
  assert.equal(new Set(item.controls).size,item.controls.length,item.id)
  const guide=demoGuide(item.id)
  assert(guide.intro,item.id)
  assert.equal(guide.steps.length,3,item.id)
 }
})

test('existing help aliases and every gesture preference lead to their specific native demo',()=>{
 assert.equal(demoFeature('spelling'),'spell')
 assert.equal(demoFeature('prediction'),'inline')
 assert.equal(demoFeature('assistant'),'panel')
 for(const [pref,id] of Object.entries({swipeDeletePreedit:'delete_preedit',doubleSwipeDeleteAll:'delete_all',spaceDoubleSwipeSelect:'space_select',spaceHoldVoice:'space_voice',touchpadEdgeRepeat:'edge_repeat',globalHandwriting:'handwriting',flick:'flick',longPressHints:'flick',editTouchpad:'gestures'}))assert.equal(settingDemo(pref),id,pref)
 for(const [pref,id] of Object.entries(settingDemos))assert([...demoFeatures,...appDemoFeatures].includes(id),pref)
 assert.equal(settingDemo('hardwareStripCandidates'),undefined)
 assert.equal(settingDemo('aiKeywordReview'),'domain_keywords')
 assert.equal(settingDemo('backgroundPaletteEnabled'),'theme_generate')
 assert.equal(settingDemo('touchpadMode'),'gestures')
 assert.equal(entryDemos.ai,'all')
 assert.equal(entryDemos.prediction,'inline')
 assert.equal(settingDemo('apiBase'),undefined)
})

test('active AI scenes and native panel actions have separate reachable coverage',()=>{
 for(const id of ['reply','write','proofread','translate','default_action','ai_stop','ai_input','text_keyword','voice_wake'])assert.equal(demoDefinition(id).id,id)
 assert(demoDefinition('reply').controls.includes('错误重试'))
 assert(demoDefinition('completion').controls.includes('长按刷新'))
 assert(demoDefinition('panel').controls.includes('菜单点按'))
 assert(demoDefinition('default_action').controls.includes('菜单长按默认动作'))
 assert(demoDefinition('handwriting').steps.some(text=>text.includes('不会展示示例识别候选')))
 assert(demoDefinition('voice_wake').steps.some(text=>text.includes('不打开麦克风')))
})
test('new assistant settings and tutorial copy describe one writing result and both output targets',()=>{
 for(const [setting,id] of Object.entries({aiReplyProfiles:'reply',aiWriteThinking:'write',aiWriteOutput:'write',aiPolishScenes:'proofread',aiPolishOutput:'proofread',aiTranslateLanguage:'translate',aiTranslateThinking:'translate',aiTranslateOutput:'translate'}))assert.equal(settingDemo(setting),id)
 for(const id of ['reply','write','proofread','translate'])assert.equal(entryDemos[id],id)
 assert(demoGuide('write').steps.some(x=>x.includes('直接流式')))
 assert(!JSON.stringify(demoDefinition('write')).includes('多条结果'))
 assert(demoDefinition('translate').controls.includes('快捷翻译指令栏'))
})
