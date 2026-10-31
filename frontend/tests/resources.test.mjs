import {test} from 'node:test'
import assert from 'node:assert/strict'
import {resourceBannerVisible,resourcePresentation} from '../src/resources.ts'

test('cold-start checks never look like a stuck 99 percent download',()=>{
 const checking={phase:'checking',checking:true,indeterminate:true,progressStage:'checking',percent:99,downloadPercent:100,consented:true,running:false}
 assert.deepEqual(resourcePresentation(checking),{kind:'checking',label:'正在检查本机资源',percent:null})
 const preparing={...checking,phase:'ink',checking:false,progressStage:'preparing',percent:-1}
 assert.deepEqual(resourcePresentation(preparing),{kind:'preparing',label:'正在准备本机资源',percent:null})
 assert.equal(resourcePresentation({...preparing,percent:100,indeterminate:false}).percent,null)
})

test('only real transfer reports download progress and completion requires actual readiness',()=>{
 const transfer={phase:'speech',progressStage:'download',percent:43,downloadPercent:43,running:true,consented:true,indeterminate:false}
 assert.deepEqual(resourcePresentation(transfer),{kind:'downloading',label:'正在下载本机资源',percent:43})
 assert.equal(resourcePresentation({...transfer,running:false}).kind,'paused')
 assert.equal(resourcePresentation({...transfer,percent:-1,indeterminate:true}).percent,null)
 assert.equal(resourcePresentation({...transfer,percent:100}).percent,null)
 assert.deepEqual(resourcePresentation({...transfer,phase:'ready',allReady:true},true),{kind:'ready',label:'全部准备完成',percent:100})
})

test('setup keeps the banner through accepted download, pause, failure and restart',()=>{
 for(const phase of ['dictionary','grammar','speech','ink','error','paused','idle','checking']){
  const resource={phase,consented:true,running:phase==='speech',allReady:false}
  assert.equal(resourceBannerVisible(resource,false,true),true,phase)
  assert.equal(resourceBannerVisible(resource,false,false),true,phase)
 }
 assert.equal(resourceBannerVisible({phase:'speech',running:true},false,true),true)
 assert.equal(resourceBannerVisible({phase:'error'},false,true),true)
})

test('a new setup does not invent download work and actual completion dismisses the banner',()=>{
 assert.equal(resourceBannerVisible(undefined,false,true),false)
 assert.equal(resourceBannerVisible({phase:'checking',checking:true},false,true),false)
 assert.equal(resourceBannerVisible({phase:'idle'},false,true),false)
 assert.equal(resourceBannerVisible({phase:'checking',checking:true},false,false),true)
 assert.equal(resourceBannerVisible({phase:'ready',consented:true,allReady:true},true,true),false)
})
