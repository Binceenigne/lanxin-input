export type Thinking='default'|'disabled'|'enabled'|'minimal'|'low'|'medium'|'high'|'xhigh'|'max'
export const passiveThinkingDefaults={aiCompletionThinking:'disabled',aiSpellingThinking:'disabled',aiAssociationThinking:'disabled'} as const
export type ReasoningCapability={id:string;title:string;detail:string;options:[Thinking,string][];defaultThinking:Thinking;canDisable:boolean;controllable:boolean;requiresStreaming?:boolean}
export type ReplyProfile={instruction:string;thinking:Thinking}
export type PolishScene=ReplyProfile&{id:string;name:string}
export function sceneDraftError(name:string,instruction:string,step:'name'|'instruction'='instruction'):string {
 const title=name.trim(),prompt=instruction.trim()
 if(!title||Array.from(title).length>5||/[\u0000-\u001f\u007f-\u009f]/u.test(title))return '名称请填写1–5个字'
 if(step==='name')return ''
 if(!prompt||Array.from(prompt).length>1000||/[\u0000-\u0009\u000b-\u001f\u007f-\u009f]/u.test(prompt))return '润色要求请填写1–1000字'
 return ''
}
export const thinkingOptions=[['default','跟随模型'],['disabled','不思考'],['enabled','开启思考'],['minimal','最少思考'],['low','轻思考'],['medium','适中'],['high','深度思考'],['xhigh','更深思考'],['max','最高思考']] as const
export function reasoningOptions(capability?:ReasoningCapability):readonly (readonly [Thinking,string])[]{return capability?.options?.length?capability.options:[['default','跟随模型（未识别能力）']]}
export function agentThinkingOptions(capability?:ReasoningCapability):[Thinking,string][]{
 const ids=new Set(reasoningOptions(capability).map(([id])=>id)),result:[Thinking,string][]=[]
 for(const [order,label] of [[['disabled'],'不思考'],[['low','minimal'],'轻思考'],[['high','medium','enabled'],'深度思考'],[['max','xhigh'],'最高思考']] as [Thinking[],string][]){const id=order.find(value=>ids.has(value));if(id)result.push([id,label])}
 return result.length?result:[[reasoningOptions(capability)[0]![0],'跟随模型']]
}
export function agentThinkingValue(value:Thinking,capability?:ReasoningCapability):Thinking {
 const options=agentThinkingOptions(capability),normalized=normalizeThinking(value,capability)
 if(options.some(([id])=>id===normalized))return normalized
 const group=normalized==='minimal'?'轻思考':normalized==='medium'||normalized==='enabled'?'深度思考':'最高思考'
 return options.find(([,label])=>label===group)?.[0]??options[0]![0]
}
export function normalizeThinking(value:unknown,capability?:ReasoningCapability):Thinking{
 const ids=reasoningOptions(capability).map(([id])=>id),level=String(value)
 if(ids.includes(level as Thinking))return level as Thinking
 if(ids.length===1)return ids[0]!
 const fallback=capability?.defaultThinking??ids.find(id=>id!=='disabled')??ids[0]!
 if(level==='default'||level==='enabled')return fallback
 if(level==='disabled')return ids.find(id=>id!=='disabled')??fallback
 if(level==='minimal'&&ids.includes('low'))return 'low'
 if(['low','medium'].includes(level)&&ids.includes('high'))return 'high'
 if(['high','max'].includes(level)&&ids.includes('xhigh'))return 'xhigh'
 if(['xhigh','max'].includes(level)&&ids.includes('max'))return 'max'
 if(['xhigh','max'].includes(level)&&ids.includes('high'))return 'high'
 if(ids.includes('enabled'))return 'enabled'
 return fallback
}
export const assistantEntries=[{id:'reply',label:'回复',description:'每条回复有自己的要求与思考深度',icon:'reply'},{id:'write',label:'写作',description:'一句要求，直接输入或先预览',icon:'write'},{id:'proofread',label:'润色',description:'按情景调整表达，选文或整段都适用',icon:'proofread'},{id:'translate',label:'翻译',description:'常用语言与快捷翻译',icon:'translate'}]
export const defaultReplies:ReplyProfile[]=[{instruction:'自然得体、简洁有礼',thinking:'disabled'},{instruction:'热情洋溢、真诚友好',thinking:'low'},{instruction:'思考周全、有分寸',thinking:'medium'}]
export const defaultScenes:PolishScene[]=[{id:'natural',name:'自然润色',instruction:'保留原意，让表达清晰、自然、流畅',thinking:'low'},{id:'kind',name:'高情商',instruction:'有礼貌、得体，不令人尴尬，保留原意',thinking:'low'},{id:'concise',name:'精简表达',instruction:'删去冗余，简洁直接，保留全部关键信息',thinking:'low'}]
export const languageOptions=[['en','英语'],['zh','简体中文'],['zh-Hant','繁体中文'],['ja','日语'],['ko','韩语'],['fr','法语'],['de','德语'],['es','西班牙语'],['ru','俄语'],['pt','葡萄牙语'],['it','意大利语'],['ar','阿拉伯语'],['th','泰语'],['vi','越南语'],['id','印度尼西亚语'],['hi','印地语'],['mn','蒙古语'],['ug','维吾尔语'],['bo','藏语'],['lzh','文言文']] as const
export function replyProfiles(raw:unknown):ReplyProfile[]{try{const items=JSON.parse(String(raw));if(!Array.isArray(items)||items.length<1||items.length>3)throw 0;return defaultReplies.map((fallback,index)=>({...fallback,...items[index]}))}catch{return defaultReplies.map(item=>({...item}))}}
export function polishScenes(raw:unknown):PolishScene[]{try{const items=JSON.parse(String(raw));if(!Array.isArray(items)||items.length<1||items.length>12||items.some(item=>!item.id||!item.name||!item.instruction||!thinkingOptions.some(([id])=>id===item.thinking)))throw 0;return items}catch{return defaultScenes.map(item=>({...item}))}}
export function moveScene(items:PolishScene[],from:number,to:number):PolishScene[]{if(from===to||from<0||to<0||from>=items.length||to>=items.length)return items;const result=[...items],item=result.splice(from,1)[0]!;result.splice(to,0,item);return result}
