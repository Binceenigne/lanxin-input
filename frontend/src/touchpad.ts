export function bottomEdges(value: unknown): string[] {
  const items=String(value??'').split(',').filter(Boolean)
  return items.length>2?[items[0]!,items[items.length-1]!]:items
}
export function bottomTouchpadConflict(value: unknown): boolean {
  return String(value??'').split(',').filter(Boolean).length>2
}
