import {test} from 'node:test'
import assert from 'node:assert/strict'
import {connectionPresentation} from '../src/connection-status.ts'
test('test results use distinct success, failure and progress states with text as well as color',()=>{
 const fixture={busy:false,success:false,status:'固定检测结果',revision:1}
 assert.equal(connectionPresentation({...fixture,phase:'success'}).tone,'success')
 assert.equal(connectionPresentation({...fixture,phase:'failure'}).tone,'error')
 assert.equal(connectionPresentation({...fixture,phase:'running'}).tone,'progress')
 for(const phase of ['cancelled','stale','idle'])assert.equal(connectionPresentation({...fixture,phase}).tone,'neutral')
 assert.notEqual(connectionPresentation({...fixture,phase:'failure'}).label,connectionPresentation({...fixture,phase:'success'}).label)
})
test('empty, cancelled and configuration-changed tests cannot appear as connection failures',()=>{
 assert.equal(connectionPresentation().phase,'idle')
 assert.equal(connectionPresentation({phase:'stale',busy:false,success:false,status:'请重新测试',revision:2}).label,'需要重测')
 assert.equal(connectionPresentation({phase:'cancelled',busy:false,success:false,status:'已取消',revision:3}).label,'已取消')
})
