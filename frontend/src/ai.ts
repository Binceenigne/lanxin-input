export const scenarioOptions = [['reply', '回复'], ['write', '写作'], ['proofread', '校对'], ['translate', '翻译']] as const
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
