export const scenarioOptions = [['reply', '回复'], ['write', '写作'], ['proofread', '润色'], ['translate', '翻译']] as const
export function normalizedModelId(value:unknown):string {
 const model=String(value??'').trim()
 if(!model||model.length>160||/[\p{White_Space}\u0000-\u001f\u007f-\u009f]/u.test(model))throw Error('模型 ID 需为 1–160 个字符，不能包含空白或控制字符。')
 return model
}
export function aiServiceConfigured(base:unknown,model:unknown,keyConfigured:boolean):boolean {
 if(!keyConfigured)return false
 try{
  normalizedModelId(model)
  normalizedServiceBase(base)
  return true
 }catch{return false}
}
export function normalizedServiceBase(value:unknown,allowEmpty=false):string {
 const base=String(value??'').trim().replace(/\/+$/,'')
 if(allowEmpty&&!base)return ''
 if(!base||base.length>2048||!base.startsWith('https://')||/[\p{White_Space}\u0000-\u001f\u007f-\u009f\uFEFF\\?#]/u.test(base)||/^https:\/\/[^/]*@/.test(base)||/%(?![0-9a-f]{2})/i.test(base))throw Error('服务地址需为不含账号、查询参数或片段的 HTTPS 地址。')
 let url:URL
 try{url=new URL(base)}catch{throw Error('服务地址需为有效 HTTPS 地址。')}
 if(url.protocol!=='https:'||!url.hostname||url.username||url.password||url.search||url.hash)throw Error('服务地址需为不含账号、查询参数或片段的 HTTPS 地址。')
 return base
}
export function aiBindingConfigured(base:unknown,model:unknown,keyConfigured:boolean,fimBase:unknown=''):boolean {
 if(!aiServiceConfigured(base,model,keyConfigured))return false
 try{normalizedServiceBase(fimBase,true);return true}catch{return false}
}
export type CompletionMode='chat'|'fim'|'partial'
export const completionModeOptions=[{id:'chat',label:'Chat（默认）',hint:'普通 Chat Completions'},{id:'fim',label:'FIM',hint:'自动寻找可用补全地址'},{id:'partial',label:'百炼前缀续写',hint:'需百炼及受支持的千问模型'}] as const
export function normalizedCompletionMode(value:unknown):CompletionMode{return value==='fim'||value==='partial'?value:'chat'}
export function aiCompletionModeLabel(mode:unknown):string{return completionModeOptions.find(item=>item.id===normalizedCompletionMode(mode))!.label}
export function completionModeCommand(mode:string,unsaved:boolean){
 if(!completionModeOptions.some(item=>item.id===mode))throw Error('请选择有效补全接口。')
 if(unsaved)throw Error('请先保存并测试服务配置，再选择补全接口。')
 return {action:'selectCompletionMode',mode:mode as CompletionMode}
}
export type AiScenario = typeof scenarioOptions[number][0]
export const scenarioIds = new Set<string>(scenarioOptions.map(([id]) => id))
const packagePattern = /^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$/
export const isPackage = (value: string) => value.length <= 255 && packagePattern.test(value)
export function allowedApps(value: unknown): string[] {
  return [...new Set(String(value ?? '').split('\n').map(value => value.trim()).filter(isPackage))]
}
export function scenarios(value: unknown): Record<string, AiScenario> {
  try {
    const source = JSON.parse(String(value ?? '{}'))
    if (source === null || typeof source !== 'object' || Array.isArray(source)) return {}
    return Object.fromEntries(Object.entries(source).filter(([key, value]) => isPackage(key) && typeof value === 'string' && scenarioIds.has(value))) as Record<string, AiScenario>
  } catch { return {} }
}
export function defaultScenario(packageName: string): AiScenario {
  return ['com.tencent.mm', 'com.tencent.mobileqq'].includes(packageName) ? 'reply' : 'write'
}
export function scenarioFor(value: unknown, packageName: string): AiScenario {
  return scenarios(value)[packageName] ?? defaultScenario(packageName)
}
export function withScenario(value: unknown, packageName: string, scenario: string): string {
  if (!isPackage(packageName) || !scenarioIds.has(scenario)) throw Error('无效的应用场景')
  const next = { ...scenarios(value), [packageName]: scenario }
  const serialized = JSON.stringify(next)
  if (Object.keys(next).length > 128 || serialized.length > 8192) throw Error('应用场景已达到保存上限')
  return serialized
}

export const wakeActionOptions = [['panel', '打开 AI 面板'], ['write', '进入写作'], ['reply', '进入回复'], ['proofread', '进入润色'], ['translate', '进入翻译']] as const
export type WakeAction = typeof wakeActionOptions[number][0]
export interface WakeRule { word: string; action: WakeAction; enabled: boolean }
export const defaultWakeRules: WakeRule[] = [
  { word: '小蓝', action: 'panel', enabled: true }, { word: '小兰', action: 'panel', enabled: true },
  { word: '写作', action: 'write', enabled: true }, { word: '回复', action: 'reply', enabled: true },
]
const wakeActions = new Set<string>(wakeActionOptions.map(([id]) => id))
export function serializeWakeRules(rules: WakeRule[]): string {
  if (!Array.isArray(rules) || rules.length > 16) throw Error('最多保存 16 条唤醒规则')
  const words = new Set<string>()
  const normalized = rules.map(rule => {
    if (typeof rule.word !== 'string' || typeof rule.enabled !== 'boolean' || !wakeActions.has(rule.action)) throw Error('唤醒规则格式无效')
    const word = rule.word.trim()
    if (!word || word.length > 24 || /[\u0000-\u001f\u007f-\u009f]/u.test(word)) throw Error('唤醒词需为 1–24 个可见字符')
    if (words.has(word.toLowerCase())) throw Error('唤醒词不能重复')
    words.add(word.toLowerCase())
    return { word, action: rule.action, enabled: rule.enabled }
  })
  const value = JSON.stringify(normalized)
  if (value.length > 4096) throw Error('唤醒规则已达到保存上限')
  return value
}
export function wakeRules(value: unknown): WakeRule[] {
  try {
    const raw = String(value ?? '')
    if (raw.length > 4096) throw Error('Invalid wake rules')
    const rules = JSON.parse(raw)
    if (!Array.isArray(rules) || rules.some(rule => !rule || Object.keys(rule).sort().join(',') !== 'action,enabled,word')) throw Error('Invalid wake rules')
    return JSON.parse(serializeWakeRules(rules)) as WakeRule[]
  } catch { return defaultWakeRules.map(rule => ({ ...rule })) }
}
export const aiFeatureOptions = [['ghost', '输入补全'], ['inline', '智能联想'], ['spell', '拼写建议'], ['write', '写作'], ['reply', '回复'], ['proofread', '润色'], ['translate', '翻译'], ['wake', '关键词唤醒'], ['keywords', '领域关键词']] as const
export function validKeywords(value: string): boolean {
  return value.length <= 512 && !/[\u0000-\u0009\u000b-\u001f\u007f-\u009f]/u.test(value)
}
