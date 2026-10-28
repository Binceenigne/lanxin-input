<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { GripVertical, ChevronUp, ChevronDown, X, Plus } from '@lucide/vue'
import { native, prefs, setPref, state } from '../state'
const props = defineProps<{ name: string; label: string }>()
const fallback = { menu: '更多', clipboard: '剪贴板', emoji: '表情', edit: '文字编辑', voice: '语音', hide: '收起', layout: '输入方式', ink: '手写', ai: 'AI 补全', settings: '设置', theme: '主题', private: '私密', ime: '系统输入法', left: '光标左', right: '光标右', phrases: '常用语' }
const actions = computed<Record<string, string>>(() => state.value?.actions ?? fallback)
const items = ref<string[]>([])
const dragging = ref('')
const original = ref<string[]>([])
const addValue = ref('')
let dragPointer = -1
watch(() => prefs[props.name], value => { if (!dragging.value) items.value = String(value).split(',').filter(id => actions.value[id]) }, { immediate: true })
const remaining = computed(() => Object.entries(actions.value).filter(([id]) => !items.value.includes(id)))
function save() { setPref(props.name, items.value.join(',')) }
function move(index: number, offset: number) {
  const to = index + offset
  if (to < 0 || to >= items.value.length) return
  const [item] = items.value.splice(index, 1)
  items.value.splice(to, 0, item)
  save()
}
function start(event: PointerEvent, id: string) {
  if (!native.value || event.button !== 0 || dragging.value) return
  original.value = [...items.value]; dragging.value = id
  dragPointer = event.pointerId
  // Moving keyed DOM nodes can release element pointer capture. Window listeners survive the
  // reorder and guarantee that pointerup saves it, with cancellation restoring the original list.
  window.addEventListener('pointermove', drag)
  window.addEventListener('pointerup', finishDrag)
  window.addEventListener('pointercancel', cancelDrag)
  window.addEventListener('blur', cancelDrag)
  ;(event.currentTarget as HTMLElement).setPointerCapture(event.pointerId)
}
function drag(event: PointerEvent) {
  if (!dragging.value || event.pointerId !== dragPointer) return
  const target = document.elementFromPoint(event.clientX, event.clientY)?.closest<HTMLElement>(`[data-order="${props.name}"]`)
  if (target?.dataset.id && target.dataset.id !== dragging.value) {
    const from = items.value.indexOf(dragging.value), to = items.value.indexOf(target.dataset.id)
    items.value.splice(to, 0, items.value.splice(from, 1)[0])
  }
  if (event.clientY < 100) window.scrollBy(0, -8)
  if (event.clientY > window.innerHeight - 100) window.scrollBy(0, 8)
}
function drop(cancel = false) {
  if (!dragging.value) return
  if (cancel) items.value = original.value
  dragging.value = ''
  dragPointer = -1
  window.removeEventListener('pointermove', drag)
  window.removeEventListener('pointerup', finishDrag)
  window.removeEventListener('pointercancel', cancelDrag)
  window.removeEventListener('blur', cancelDrag)
  if (!cancel) save()
}
function finishDrag(event: PointerEvent) { if (event.pointerId === dragPointer) drop() }
function cancelDrag() { drop(true) }
onBeforeUnmount(cancelDrag)
</script>

<template>
  <div class="order-list" role="list" :aria-label="label">
    <div v-for="(id, index) of items" :key="id" class="order-row" :class="{ dragging: dragging === id }" :data-order="name" :data-id="id" role="listitem">
      <button class="drag-handle icon-button" :aria-label="`拖动${actions[id]}；也可使用右侧上移下移`" :disabled="!native" @pointerdown="start($event, id)"><GripVertical/></button>
      <span class="order-number">{{ String(index + 1).padStart(2, '0') }}</span><span class="order-label">{{ actions[id] }}</span>
      <button class="icon-button" :disabled="!native || index === 0" :aria-label="`上移${actions[id]}`" @click="move(index, -1)"><ChevronUp/></button>
      <button class="icon-button" :disabled="!native || index === items.length - 1" :aria-label="`下移${actions[id]}`" @click="move(index, 1)"><ChevronDown/></button>
      <button class="icon-button" :disabled="!native || items.length === 1" :aria-label="`移除${actions[id]}`" @click="items.splice(index, 1); save()"><X/></button>
    </div>
  </div>
  <div class="order-add"><label class="sr-only" :for="`add-${name}`">选择要添加的工具</label><select :id="`add-${name}`" v-model="addValue" :disabled="!native || items.length >= 6"><option value="" disabled>添加一个工具</option><option v-for="[id, title] of remaining" :key="id" :value="id">{{ title }}</option></select><button class="button secondary" :disabled="!native || !addValue || items.length >= 6" @click="items.push(addValue); save(); addValue = ''"><Plus/>添加</button></div>
  <p class="footnote compact-note">{{ items.length }} / 6 项 · 拖动左侧把手排序，也可使用上下按钮。</p>
</template>
