import { test } from 'node:test'
import assert from 'node:assert/strict'
import { adjacentSetupPage, assistantSetupPages, chapterFor, onboardingCanFinish, setupPageAvailable, setupPages } from '../src/onboarding.ts'
import { bottomEdges, bottomTouchpadConflict } from '../src/touchpad.ts'

test('phone setup retains every actual setup step and skips only the large-screen layout',()=>{
  const visited=['welcome']
  while(visited.at(-1)!=='complete')visited.push(adjacentSetupPage(visited.at(-1),1,false))
  assert.deepEqual(visited,setupPages.filter(page=>setupPageAvailable(page,false)))
  assert.equal(adjacentSetupPage('feedback',-1,false),'keys')
  assert.equal(adjacentSetupPage('keys',1,true),'layout')
  assert.equal(adjacentSetupPage('feedback',-1,true),'layout')
  assert.equal(adjacentSetupPage('welcome',-1,false),'welcome')
  assert.equal(adjacentSetupPage('accessibility',1,false),'textures')
  assert.equal(adjacentSetupPage('resources',1,false),'enable')
  assert.equal(adjacentSetupPage('select',1,false),'api-question')
  assert.equal(adjacentSetupPage('textures',1,false),'colors')
  assert.equal(adjacentSetupPage('colors',1,false),'size')
  assert.equal(adjacentSetupPage('size',-1,false),'colors')
  assert.equal(adjacentSetupPage('colors',-1,false),'textures')
  assert.equal(adjacentSetupPage('feedback',1,false),'complete')
})
test('optional interface and speech chapters require a real saved binding and verified backend',()=>{
 const bound={apiBound:true},bailian={apiBound:true,bailian:true},cloud={...bailian,cloudSpeech:true}
 assert.equal(adjacentSetupPage('ai-enable',1,false),'completion')
 assert.equal(adjacentSetupPage('ai-enable',1,false,bound),'completion-interface')
 assert.equal(adjacentSetupPage('completion-interface',1,false,bound),'completion')
 assert.equal(adjacentSetupPage('completion-interface',1,false,bailian),'speech-backend')
 assert.equal(adjacentSetupPage('speech-backend',1,false,bailian),'completion')
 assert.equal(adjacentSetupPage('speech-backend',1,false,cloud),'speech-lively')
 assert.equal(adjacentSetupPage('completion',-1,false,cloud),'speech-lively')
 assert.equal(adjacentSetupPage('completion',-1,false,bailian),'speech-backend')
 assert.equal(setupPageAvailable('speech-lively',false,{apiBound:false,bailian:true,cloudSpeech:true}),false)
 assert.equal(setupPageAvailable('speech-backend',false,{apiBound:true,bailian:false}),false)
})

test('only the first chapter has a hero; later chapters open their actual controls',()=>{
  for(const [page,chapter] of [['welcome',0],['resources',0],['enable',1],['select',1],['api-question',2],['accessibility',2],['textures',3],['colors',3]])assert.equal(chapterFor(page),chapter)
})
test('each current assistant workflow has its own forward and backward onboarding stage',()=>{
 let page='assistant'
 for(const feature of assistantSetupPages){assert.equal(adjacentSetupPage(page,1,false),feature);assert.equal(adjacentSetupPage(feature,-1,false),page);assert.equal(chapterFor(feature),2);page=feature}
 assert.equal(adjacentSetupPage(page,1,false),'accessibility')
})

test('onboarding completion requires the full resource bundle and both Android activation states',()=>{
  for(let mask=0;mask<8;mask++)assert.equal(onboardingCanFinish(!!(mask&1),!!(mask&2),!!(mask&4)),mask===7)
})

test('bottom touchpad preserves real edge actions and identifies center-tool conflicts',()=>{
  assert.deepEqual(bottomEdges('ime,clipboard,edit,hide'),['ime','hide'])
  assert.deepEqual(bottomEdges('ime,hide'),['ime','hide'])
  assert.deepEqual(bottomEdges('ime'),['ime'])
  assert.equal(bottomTouchpadConflict('ime,hide'),false)
  assert.equal(bottomTouchpadConflict('ime,clipboard,hide'),true)
})
