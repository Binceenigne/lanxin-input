export interface ResourceProgressState {
 phase:string;percent?:number;checking?:boolean;indeterminate?:boolean;progressStage?:string
 downloadPercent?:number;running?:boolean;consented?:boolean;allReady?:boolean
}
/** Keep accepted/background work reachable throughout setup, errors and process restarts. */
export function resourceBannerVisible(resource?:ResourceProgressState,ready=false,onboarding=false){
 if(!resource||ready||resource.allReady===true)return false
 return !!resource.consented||!!resource.running||resource.phase==='error'||
  (!onboarding&&(resource.checking===true||resource.phase==='checking'))
}
export function resourcePresentation(resource?:ResourceProgressState,ready=resource?.allReady===true){
 if(!resource)return {kind:'idle',label:'等待下载许可',percent:null as number|null}
 if(resource.checking||resource.phase==='checking'||resource.progressStage==='checking')return {kind:'checking',label:'正在检查本机资源',percent:null as number|null}
 if(ready)return {kind:'ready',label:'全部准备完成',percent:100}
 const value=resource.percent??-1
 const percent=!resource.indeterminate&&Number.isFinite(value)&&value>=0&&value<100?value:null
 if(resource.phase==='error')return {kind:'error',label:'资源准备遇到问题',percent}
 const transfer=resource.progressStage==='download'||(!resource.progressStage&&percent!==null&&resource.phase!=='ink')
 if(resource.running&&transfer)return {kind:'downloading',label:'正在下载本机资源',percent}
 if(resource.progressStage==='preparing'||resource.phase==='ink'||(resource.running&&!transfer))return {kind:'preparing',label:'正在准备本机资源',percent:null as number|null}
 if(resource.consented)return {kind:'paused',label:'本机资源已暂停',percent}
 return {kind:'idle',label:'等待下载许可',percent:null as number|null}
}
