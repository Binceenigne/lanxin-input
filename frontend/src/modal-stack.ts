// Teleport DOM order is mount order, not the order in which dialogs are opened.
// Keep Android Back consistent with the browser's visual modal stack.
const opened = new WeakMap<HTMLDialogElement, number>()
let sequence = 0
export function modalOpened(dialog: HTMLDialogElement) { opened.set(dialog, ++sequence) }
export function modalClosed(dialog: HTMLDialogElement) { opened.delete(dialog) }
export function closeTopModal() {
  let top: HTMLDialogElement | undefined
  let order = -1
  document.querySelectorAll<HTMLDialogElement>('dialog[open]').forEach(dialog => {
    const rank = opened.get(dialog) ?? 0
    if (rank >= order) { top = dialog; order = rank }
  })
  if (!top) return false
  if (top.dispatchEvent(new Event('cancel', { cancelable: true }))) {
    // Programmatic cancel has no browser default action. Framework dialogs
    // prevent it and update their own state; any unowned dialog closes here.
    top.close()
    modalClosed(top)
  }
  return true
}
