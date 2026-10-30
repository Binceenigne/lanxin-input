import {normalizedModelId} from './ai.ts'
export function speechBackendCommand(backend:string,model:unknown){
 if(backend==='local')return {action:'selectSpeechBackend',backend:'local'}
 if(backend==='bailian')return {action:'selectSpeechBackend',backend:'bailian',model:normalizedModelId(model)}
 throw Error('请选择本地或千问云语音。')
}
