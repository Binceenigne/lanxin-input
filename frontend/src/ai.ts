export const scenarioOptions = [['reply', '回复'], ['write', '写作'], ['proofread', '润色'], ['translate', '翻译']] as const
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

export const wakeActionOptions = [['panel', '助手指令（通用写作）'], ['write', '进入写作'], ['reply', '进入回复'], ['proofread', '进入润色'], ['translate', '进入翻译']] as const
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
export const aiFeatureOptions = [['ghost', '灰色补全'], ['inline', '短语预测'], ['spell', '拼写联想'], ['write', '写作'], ['reply', '回复'], ['proofread', '润色'], ['translate', '翻译'], ['wake', '关键词唤醒'], ['keywords', '领域关键词']] as const
export function validKeywords(value: string): boolean {
  return value.length <= 512 && !/[\u0000-\u0009\u000b-\u001f\u007f-\u009f]/u.test(value)
}
