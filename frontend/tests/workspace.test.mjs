import {test} from 'node:test'
import assert from 'node:assert/strict'
globalThis.window={}
const {state:nativeState}=await import('../src/state.ts')
const {state:ui,navigate,restartOnboarding,settingsParent,openSpeechApi}=await import('../src/workspace.ts')
test('system and visual back have the same parent for nested AI pages',()=>{
 for(const page of ['completion','prediction','spelling','assistant','keywords'])assert.equal(settingsParent(page),'ai')
 for(const page of ['reply','write','proofread','translate']){navigate('settings',page);assert.equal(ui.settingPage,page);assert.equal(settingsParent(page),'assistant')}
 assert.equal(settingsParent('ai'),'root');assert.equal(settingsParent('licenses'),'about')
})

test('completed users open actual settings while resource checks are still pending',()=>{
 nativeState.value={onboarded:true,resources:{checking:true,allReady:false,phase:'checking'}}
 for(const page of ['input-method','models','speech','demos','hardware','service','authorization']){
  restartOnboarding()
  navigate('settings',page)
  assert.equal(ui.nav,'settings')
  assert.equal(ui.settingPage,page)
  assert.equal(ui.onboardingOpen,false,page)
 }
})

test('a destination does not release the mandatory first-run setup gate',()=>{
 nativeState.value={onboarded:false,resources:{checking:true,allReady:false,phase:'checking'}}
 restartOnboarding()
 navigate('settings','service')
 assert.equal(ui.onboardingOpen,true)
 assert.equal(nativeState.value.onboarded,false)
 nativeState.value={onboarded:true,resources:{checking:true,allReady:false,phase:'checking'}}
 navigate('settings','service')
 assert.equal(ui.onboardingOpen,false)
})

test('both voice API entrances share one page and return to their own parent',()=>{
 nativeState.value={onboarded:true}
 for(const origin of ['speech','service']){
  openSpeechApi(origin)
  assert.equal(ui.settingPage,'speech-api')
  assert.equal(settingsParent('speech-api'),origin)
  navigate('settings',settingsParent('speech-api'))
  assert.equal(ui.settingPage,origin)
 }
})
