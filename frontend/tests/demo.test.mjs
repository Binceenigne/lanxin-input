import { test } from 'node:test'
import assert from 'node:assert/strict'
globalThis.window = {}
const { createDemoController, storageKey } = await import('./fixtures/demo-controller.ts')
function setup(extra={}) {
  const values=new Map(), queue=[], notices=[]
  const storage={getItem:key=>values.get(key)??null,setItem:(key,value)=>values.set(key,value),removeItem:key=>values.delete(key)}
  const controller=createDemoController({storage,notify:value=>notices.push(value),schedule:fn=>{const job={fn};queue.push(job);return job},cancel:job=>{job.cancelled=true},...extra})
  const tick=()=>{const job=queue.shift();if(job&&!job.cancelled)job.fn()}
  return {controller,values,notices,tick,flush:()=>{while(queue.length)tick()}}
}
test('demo setup still requires selected resources and simulated system activation',async()=>{
  const {controller:c,notices,flush}=setup({prompt:async()=>true})
  await c.dispatch({action:'ready'}); assert.equal(c.snapshot().state.resources.phase,'rime')
  await c.dispatch({action:'finishOnboarding'}); assert.equal(c.snapshot().state.onboarded,false)
  flush(); assert.equal(c.snapshot().state.resources.phase,'ready')
  await c.dispatch({action:'requireInk',languages:['zh-Hans']}); assert.equal(c.snapshot().state.ink['zh-Hans'],false)
  await c.dispatch({action:'enable'}); await c.dispatch({action:'select'})
  await c.dispatch({action:'finishOnboarding'}); assert.equal(c.snapshot().state.onboarded,false)
  flush(); await c.dispatch({action:'finishOnboarding'}); assert.equal(c.snapshot().state.onboarded,true)
  assert(notices.length>0)
})
test('resource and handwriting failure scenarios are retryable',async()=>{
  const {controller:c,flush}=setup()
  c.scenario('speech'); flush(); assert.equal(c.snapshot().state.resources.phase,'error'); assert.equal(c.snapshot().state.resources.rime,true)
  await c.dispatch({action:'prepare'}); flush(); assert.equal(c.snapshot().state.resources.phase,'ready')
  c.scenario('ink'); await c.dispatch({action:'downloadInk',language:'zh-Hans'}); flush()
  assert(c.snapshot().state.inkErrors['zh-Hans']); assert.equal(c.snapshot().state.ink['zh-Hans'],false)
  await c.dispatch({action:'downloadInk',language:'zh-Hans'}); flush(); assert.equal(c.snapshot().state.ink['zh-Hans'],true)
})
test('demo keys never enter storage, and AI cancellation prevents late success',async()=>{
  const {controller:c,values,notices,flush}=setup()
  for(const [key,value] of Object.entries({aiConsent:true,aiApps:'me.djyx.modularime',apiBase:'https://demo.invalid/v1',model:'demo-model'})) await c.dispatch({action:'set',key,value})
  await c.dispatch({action:'saveKey',value:'not-a-real-secret-test-value'})
  assert.equal(c.snapshot().state.apiKeyConfigured,true)
  assert(!values.get(storageKey).includes('not-a-real-secret-test-value'))
  assert(!values.get(storageKey).includes('apiKeyConfigured'))
  await c.dispatch({action:'testAi'}); assert.equal(c.snapshot().aiBusy,true)
  await c.dispatch({action:'cancelAi'}); flush(); assert.equal(c.snapshot().aiBusy,false)
  assert(!notices.some(message=>message.includes('演示连接完成')))
  await c.dispatch({action:'set',key:'private',value:true}); await c.dispatch({action:'testAi'}); assert.equal(c.snapshot().aiBusy,false)
})
test('settings clamp ranges, reject unknown actions and restore a saved toolbar',async()=>{
  const {controller:c,values,notices}=setup()
  await c.dispatch({action:'set',key:'keyboardWidth',value:3}); assert.equal(c.snapshot().state.prefs.keyboardWidth,65)
  await c.dispatch({action:'set',key:'toolbar',value:'menu,menu'}); assert.equal(c.snapshot().state.prefs.toolbar,'menu,clipboard,emoji,edit,voice,hide')
  await c.dispatch({action:'set',key:'toolbar',value:'menu,clipboard,voice,hide'}); assert.equal(c.snapshot().state.prefs.toolbar,'menu,clipboard,voice,hide')
  const restored=createDemoController({storage:{getItem:key=>values.get(key),setItem(){},removeItem(){}},notify(){}})
  assert.equal(restored.snapshot().state.prefs.toolbar,'menu,clipboard,voice,hide')
  await c.dispatch({action:'readFile',path:'not-allowed'}); assert(notices.some(message=>message.includes('不支持')))
})
test('saved legacy toolbars migrate while new commands cannot move fixed ends',async()=>{
  const storage={getItem:()=>JSON.stringify({prefs:{toolbar:'menu,clipboard,emoji,edit,voice,ai_mode'}}),setItem(){},removeItem(){}}
  const c=createDemoController({storage,notify(){}})
  assert.equal(c.snapshot().state.prefs.toolbar,'menu,clipboard,emoji,edit,voice,hide')
  await c.dispatch({action:'set',key:'toolbar',value:'menu,hide'})
  assert.equal(c.snapshot().state.prefs.toolbar,'menu,hide')
  await c.dispatch({action:'set',key:'toolbar',value:'hide,menu'})
  assert.equal(c.snapshot().state.prefs.toolbar,'menu,hide')
  await c.dispatch({action:'set',key:'toolbar',value:'menu,clipboard,emoji,edit,voice,ai_mode,hide'})
  assert.equal(c.snapshot().state.prefs.toolbar,'menu,clipboard,emoji,edit,voice,ai_mode,hide')
})
test('reset cancels pending work and restores an unconfigured demo',async()=>{
  const {controller:c,flush}=setup()
  c.scenario('ink'); await c.dispatch({action:'requireInk',languages:['zh-Hans']})
  await c.dispatch({action:'saveKey',value:'temporary-demo-only'})
  c.reset(); flush()
  const state=c.snapshot().state
  assert.equal(state.onboarded,false); assert.equal(state.apiKeyConfigured,false)
  assert.deepEqual(state.requiredInk,[]); assert.equal(state.ink['zh-Hans'],false)
  assert.equal(state.resources.phase,'ready')
})
