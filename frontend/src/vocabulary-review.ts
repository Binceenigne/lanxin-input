/** Confirmed-word aggregates and explicit foreground review state; never input events. */
export type ReviewWord={word:string;language:'zh'|'en';count:number;sources:string[];isNew:boolean;reviewedCount?:number;reviewedNew?:boolean}
export type ReviewPeriod={id:string;startAt:number;endAt:number;words:ReviewWord[];reviewedAt?:number;overflowCount?:number;totalWordCount?:number;totalNewCount?:number;totalFrequencyCount?:number;totalPendingCount?:number;totalPendingNewCount?:number;wordsTruncated?:boolean}
export type ReviewScene={id:string;title:string;description:string;seedWords:string[];updatedAt?:number;expandedCount?:number}
export type ReviewCandidate={word:string;language:'zh'|'en';sceneId:string;accepted?:boolean}
export type ReviewCheckpoint={runId:string;periodId:string;stage:string;words:ReviewWord[];scenes:ReviewScene[];completedSceneIds:string[];candidates:ReviewCandidate[];startedAt:number;updatedAt:number;thinking:string;error?:string;totalCandidateCount?:number;acceptedCandidateCount?:number;pendingCandidateCount?:number;candidatesTruncated?:boolean;parallelism?:number;retryAt?:number;retryAttempt?:number;rateLimitCount?:number;duplicateCount?:number;rejectedCount?:number}
export type ReviewReport=ReviewCheckpoint&{domainSupport?:Record<string,{words:number;uses:number;eligible:boolean}>;offset?:number;limit?:number;sceneId?:string;filteredCount?:number;hasMore?:boolean;sceneCounts?:Record<string,number>;scenePreviews?:Record<string,ReviewCandidate[]>}
export type ReviewSceneDetail={scene?:ReviewScene;items?:ReviewCandidate[];offset?:number;limit?:number;total?:number;hasMore?:boolean}
export type ReviewReportSummary={runId:string;periodId:string;stage:string;startedAt:number;updatedAt:number;sceneCount:number;wordCount:number;newCount:number}
export type VocabularyReviewState={
  periodDays:3|7;due:boolean;current:ReviewPeriod;archives:ReviewPeriod[];scenes:ReviewScene[];
  expanded:ReviewCandidate[];checkpoint:ReviewCheckpoint|null;reports?:ReviewReportSummary[];snoozedUntil?:number;storageError?:string;
  highFrequency?:ReviewWord[];newWords?:ReviewWord[];totalSceneCount?:number;scenesTruncated?:boolean;totalExpandedCount?:number;expandedTruncated?:boolean;
  busy?:boolean;status?:string;message?:string;completedScenes?:number;totalScenes?:number;thinking?:boolean;parallelism?:number;activeRequests?:number;retryAt?:number;retryAttempt?:number;rateLimitCount?:number
}
export type VocabularyReviewAction='refreshVocabularyReview'|'setVocabularyReviewPeriod'|'startVocabularyExpansion'|'pauseVocabularyExpansion'|'resumeVocabularyExpansion'|'cancelVocabularyExpansion'|'acceptVocabularyExpansion'|'snoozeVocabularyReview'|'clearVocabularyReview'|'openVocabularyReport'|'queryVocabularyScene'

export function selectedReviewPeriod(review:VocabularyReviewState|null|undefined,id:string):ReviewPeriod|null {
  if(!review)return null
  return [review.current,...review.archives].find(period=>period.id===id)??review.current
}
export function pendingReviewWords(period:ReviewPeriod|null|undefined):ReviewWord[] {
  return (period?.words??[]).filter(word=>word.count>(word.reviewedCount??0)||(word.isNew&&!word.reviewedNew))
}
export function pendingReviewCount(period:ReviewPeriod|null|undefined):number {
  return period?.totalPendingCount??pendingReviewWords(period).length
}
export function pendingNewCount(period:ReviewPeriod|null|undefined):number {
  return period?.totalPendingNewCount??(period?.words??[]).filter(word=>word.isNew&&!word.reviewedNew).length
}
export function reviewWordTotal(period:ReviewPeriod|null|undefined,tab:'frequency'|'new'):number {
  return (tab==='new'?period?.totalNewCount:period?.totalFrequencyCount)??(period?.words??[]).filter(word=>tab==='new'?word.isNew:word.count>0).length
}
export function displayedReviewWords(review:VocabularyReviewState|null|undefined,period:ReviewPeriod|null|undefined,tab:'frequency'|'new',query=''):ReviewWord[] {
  const projected=period?.id===review?.current.id?(tab==='new'?review?.newWords:review?.highFrequency):undefined
  return sortedReviewWords(projected&&period?{...period,words:projected}:period,tab,query)
}
export function sortedReviewWords(period:ReviewPeriod|null|undefined,tab:'frequency'|'new',query=''):ReviewWord[] {
  const needle=query.trim().toLocaleLowerCase()
  return (period?.words??[]).filter(word=>(tab==='new'?word.isNew:word.count>0)&&(!needle||word.word.toLocaleLowerCase().includes(needle)))
    .slice().sort((a,b)=>b.count-a.count||a.word.localeCompare(b.word,'zh-CN'))
}
export function reviewDateRange(period:Pick<ReviewPeriod,'startAt'|'endAt'>):string {
  const format=(timestamp:number)=>{
    const date=new Date(timestamp)
    return Number.isFinite(date.getTime())?`${date.getMonth()+1}月${date.getDate()}日`:'日期未知'
  }
  // The end is exclusive; display the final day whose words belong to this period.
  return `${format(period.startAt)} — ${format(Math.max(period.startAt,period.endAt-1))}`
}
export function reviewStageLabel(stage:string|undefined):string {
  return ({analysis:'分析使用场景',expansion:'按场景拓展',waiting:'限流等待 · 自动继续',saving:'本机校验与保存',paused:'已暂停',failed:'尚未完成',complete:'本次整理完成',cancelled:'本次已结束',idle:'等待手动开始'} as Record<string,string>)[stage??'idle']??'等待手动开始'
}
export function reviewSourceLabel(source:string):string {
  return ({local:'本地确认',manual:'手动添加',import:'导入',imported:'导入',ai:'AI 拓词',rime:'拼音选词',english:'英文确认',custom:'自造词',association:'联想选词',phrase:'常用语',handwriting:'手写确认',learned:'本地学习'} as Record<string,string>)[source]??'本地确认'
}
export function resumableReview(review:VocabularyReviewState|null|undefined):boolean {
  return !!review?.checkpoint&&['paused','failed'].includes(review.checkpoint.stage)
}
export function runningReview(review:VocabularyReviewState|null|undefined):boolean {
  return !!review?.busy||['analysis','expansion','waiting','saving'].includes(review?.status??'')
}
export function reviewProgress(review:VocabularyReviewState|null|undefined):{completed:number;total:number} {
  const checkpoint=review?.checkpoint
  return runningReview(review)?{completed:review?.completedScenes??checkpoint?.completedSceneIds.length??0,total:review?.totalScenes??checkpoint?.scenes.length??0}
    :{completed:checkpoint?.completedSceneIds.length??review?.completedScenes??0,total:checkpoint?.scenes.length??review?.totalScenes??0}
}
export function pendingExpansionWords(review:VocabularyReviewState|null|undefined):string[] {
  return [...new Set((review?.checkpoint?.candidates??[]).filter(candidate=>!candidate.accepted).map(candidate=>candidate.word))]
}
