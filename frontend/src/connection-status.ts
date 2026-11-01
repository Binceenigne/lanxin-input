export type ApiCheckKind='binding'|'completion'|'reasoning'
export type ApiCheckPhase='idle'|'running'|'success'|'failure'|'cancelled'|'stale'
export interface ApiCheck {busy:boolean;status:string;success:boolean;revision:number;mode?:string;reason?:string;compatibility?:boolean;partialMode?:boolean;configSaved?:boolean;kind?:ApiCheckKind;phase?:ApiCheckPhase;target?:string}
export function connectionPresentation(test?:ApiCheck){
 const phase:ApiCheckPhase=test?.phase??(test?.busy?'running':test?.success?'success':test?.status?'failure':'idle')
 const label={idle:'尚未检测',running:'正在检测',success:'连接成功',failure:'连接失败',cancelled:'已取消',stale:'需要重测'}[phase]
 const tone=phase==='success'?'success':phase==='failure'?'error':phase==='running'?'progress':'neutral'
 const icon=phase==='success'?'check-circle':phase==='failure'?'warning':phase==='running'?'refresh':'info'
 return {phase,label,tone,icon}
}
