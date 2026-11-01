import {test} from 'node:test'
import assert from 'node:assert/strict'
import {demoTiming} from '../src/demo-timing.ts'
test('a real observation dwell advances against its published start without resetting on renders',()=>{
 const step={active:true,startedAt:10000,durationMs:1800}
 assert.equal(demoTiming(step,10000).progress,0)
 assert.equal(demoTiming(step,10900).progress,.5)
 assert.equal(demoTiming(step,10900).remaining,1)
 assert.equal(demoTiming(step,13000).progress,1)
 assert.equal(demoTiming(step,13000).remaining,0)
 assert.equal(demoTiming({...step,startedAt:13000},13000).progress,0)
})
test('unknown engine waits and stopped steps never masquerade as timed completions',()=>{
 for(const step of [{active:true,startedAt:10000,durationMs:0},{active:false,startedAt:10000,durationMs:1800},{active:true,startedAt:0,durationMs:1800},{active:true,startedAt:NaN,durationMs:Infinity}])assert.deepEqual(demoTiming(step,20000),{timed:false,progress:0,remaining:0})
 assert.equal(demoTiming({active:true,startedAt:10000,durationMs:1800},9999).progress,0)
})
