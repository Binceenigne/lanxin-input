import { test } from 'node:test'
import assert from 'node:assert/strict'
import { displayedReviewWords,pendingExpansionWords,pendingNewCount,pendingReviewCount,pendingReviewWords,resumableReview,reviewDateRange,reviewProgress,reviewSourceLabel,reviewStageLabel,reviewWordTotal,runningReview,selectedReviewPeriod,sortedReviewWords } from '../src/vocabulary-review.ts'

const word=(value={})=>({word:'蓝心',language:'zh',count:4,sources:['local'],isNew:false,reviewedCount:0,reviewedNew:false,...value})
const current={id:'current',startAt:0,endAt:7*86400000,words:[word(),word({word:'新术语',count:0,isNew:true}),word({word:'Ready',language:'en',count:7})]}
const review={periodDays:7,due:false,current,archives:[{...current,id:'old',words:[]}],scenes:[],expanded:[],checkpoint:null}

test('review selectors preserve original word records while showing coarse frequency and added sources',()=>{
  assert.deepEqual(sortedReviewWords(current,'frequency').map(word=>word.word),['Ready','蓝心'])
  assert.deepEqual(sortedReviewWords(current,'new').map(word=>word.word),['新术语'])
  assert.deepEqual(sortedReviewWords(current,'frequency',' REA ').map(word=>word.word),['Ready'])
  assert.deepEqual(current.words.map(word=>word.word),['蓝心','新术语','Ready'])
})
test('incremental review includes unreviewed counts and zero-use added words exactly once',()=>{
  const period={...current,words:[word({count:9,reviewedCount:9}),word({word:'更新',count:10,reviewedCount:9}),word({word:'自造词',count:0,isNew:true}),word({word:'已整理新增',count:0,isNew:true,reviewedNew:true})]}
  assert.deepEqual(pendingReviewWords(period).map(word=>word.word),['更新','自造词'])
  assert.deepEqual(pendingReviewWords(null),[])
})
test('current and historical periods stay explicit and disappeared selections fall back safely',()=>{
  assert.equal(selectedReviewPeriod(review,'old').id,'old')
  assert.equal(selectedReviewPeriod(review,'removed').id,'current')
  assert.equal(selectedReviewPeriod(null,'old'),null)
  assert.ok(reviewDateRange(current).includes(' — '))
})
test('paused and failed tasks require an explicit resume and complete does not remain busy',()=>{
  for(const stage of ['paused','failed']){
    assert.equal(resumableReview({...review,checkpoint:{stage}}),true)
    assert.equal(runningReview({...review,checkpoint:{stage}}),false)
  }
  assert.equal(resumableReview({...review,checkpoint:{stage:'complete'}}),false)
  assert.equal(runningReview({...review,status:'analysis'}),true)
  assert.equal(runningReview({...review,status:'saving'}),true)
  assert.equal(runningReview({...review,status:'complete'}),false)
  assert.equal(reviewStageLabel('unknown'),'等待手动开始')
})
test('result retries include only unprocessed candidates, without another mandatory confirmation',()=>{
  assert.deepEqual(pendingExpansionWords({...review,checkpoint:{candidates:[{word:'新增',accepted:false},{word:'已加入',accepted:true},{word:'新增',accepted:false}]}}),['新增'])
  assert.deepEqual(pendingExpansionWords(null),[])
  assert.equal(reviewSourceLabel('untrusted-package-or-source'),'本地确认')
})
test('bounded bridge previews keep real totals and do not turn a hidden pending word into an empty period',()=>{
  const period={...current,words:[word({count:4,reviewedCount:4})],totalWordCount:4000,totalNewCount:700,totalFrequencyCount:3300,totalPendingCount:600,wordsTruncated:true}
  const bounded={...review,current:period,highFrequency:[word({word:'最高频',count:900})],newWords:[word({word:'本期新增',count:0,isNew:true})]}
  assert.equal(pendingReviewCount(period),600)
  assert.equal(reviewWordTotal(period,'frequency'),3300)
  assert.equal(reviewWordTotal(period,'new'),700)
  assert.deepEqual(displayedReviewWords(bounded,period,'frequency').map(word=>word.word),['最高频'])
  assert.deepEqual(displayedReviewWords(bounded,period,'new').map(word=>word.word),['本期新增'])
})
test('cold restored checkpoints show saved stage progress even when controller counters start at zero',()=>{
  const checkpoint={stage:'paused',completedSceneIds:['first','second'],scenes:[{id:'first'},{id:'second'},{id:'third'}]}
  assert.deepEqual(reviewProgress({...review,status:'idle',completedScenes:0,totalScenes:0,checkpoint}),{completed:2,total:3})
  assert.deepEqual(reviewProgress({...review,busy:true,status:'analysis',completedScenes:0,totalScenes:0,checkpoint}),{completed:0,total:0})
})

test('new-word evidence takes priority over counts and bounded totals remain honest',()=>{
  assert.equal(pendingNewCount(current),1)
  assert.equal(pendingNewCount({...current,totalPendingNewCount:480,words:[]}),480)
  assert.equal(pendingNewCount({...current,words:[word({isNew:true,reviewedNew:true})]}),0)
  assert.equal(pendingNewCount(null),0)
})
test('scheduled retry remains active and cannot be mistaken for failed or completed',()=>{
  assert.equal(runningReview({...review,status:'waiting'}),true)
  assert.equal(reviewStageLabel('waiting'),'限流等待 · 自动继续')
  assert.equal(resumableReview({...review,status:'waiting',checkpoint:{stage:'expansion'}}),false)
})
