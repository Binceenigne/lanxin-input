export const maxToolbarMiddle = 5
export const defaultToolbarMiddle = ['clipboard', 'emoji', 'edit', 'voice']
export const defaultToolbar = ['menu', ...defaultToolbarMiddle, 'hide']
export const toolbarActionIds = ['menu', 'clipboard', 'emoji', 'edit', 'voice', 'hide', 'layout', 'ink', 'ai', 'agent', 'quick_write', 'quick_translate', 'ai_mode', 'settings', 'theme', 'private', 'ime', 'left', 'right', 'phrases', 'resize', 'haptics', 'toolbar', 'bottom_adjust', 'night', 'undo', 'redo']
const legacyDefault = ['menu', ...defaultToolbarMiddle, 'ai_mode'].join(',')
export function normalizeToolbar(value: string | null | undefined, known: readonly string[] = toolbarActionIds): string[] {
  if (value == null) return [...defaultToolbar]
  const items = value.split(',').map(id => id.trim()).filter(Boolean)
  if (items.join(',') === legacyDefault) return [...defaultToolbar]
  return ['menu', ...[...new Set(items.filter(id => id !== 'menu' && id !== 'hide' && known.includes(id)))].slice(0, maxToolbarMiddle), 'hide']
}
export function validToolbar(value: string, known: readonly string[] = toolbarActionIds): boolean {
  const items = value.split(',')
  return items.length >= 2 && items.length <= maxToolbarMiddle + 2 && items[0] === 'menu' && items[items.length - 1] === 'hide'
    && new Set(items).size === items.length && items.every(id => known.includes(id))
}
export function normalizeToolbarForImport(value: string, known: readonly string[] = toolbarActionIds): string {
  const items = value === '' ? [] : value.split(',')
  if (items.length > maxToolbarMiddle + 2 || new Set(items).size !== items.length || items.some(id => !known.includes(id))
    || (items.length === maxToolbarMiddle + 2 && !validToolbar(value, known))) throw Error('工具栏格式无效')
  return normalizeToolbar(value, known).join(',')
}
