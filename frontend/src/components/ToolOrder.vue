<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { GripVertical, ChevronUp, ChevronDown, X, Plus, Lock } from '@lucide/vue'
import { native, prefs, setPref, state } from '../state'
import { maxToolbarMiddle, normalizeToolbar } from '../toolbar'
import BaseModal from './BaseModal.vue'
const props = defineProps<{ name: string; label: string }>()
const fallback = { agent:'小蓝', menu: '更多', clipboard: '剪贴板', emoji: '表情', edit: '文字编辑', voice: '语音', hide: '收起', layout: '输入方式', ink: '手写', ai: 'AI 助手', ai_mode: 'AI 输入', settings: '设置', theme: '主题', private: '私密', ime: '系统输入法', left: '光标左', right: '光标右', phrases: '常用语', resize: '键盘调节', haptics: '音效与振动', toolbar: '定制工具栏', bottom_adjust: '底栏调节', night: '夜间模式', undo: '撤回', redo: '重做' }
const actions = computed<Record<string, string>>(() => state.value?.actions ?? fallback)
const fixedEnds = computed(() => props.name === 'toolbar')
const limit = computed(() => fixedEnds.value ? maxToolbarMiddle : 6)
const items = ref<string[]>([])
const dragging = ref('')
const draggingIndex = ref(-1)
const original = ref<string[]>([])
const fromAvailable = ref(false)
const pendingItems=ref<string[]|null>(null)
let dragPointer = -1
let startX = 0, startY = 0, moved = false, suppressAddClick = false
watch(() => prefs[props.name], value => {
  if (dragging.value) return
  items.value = fixedEnds.value ? normalizeToolbar(typeof value === 'string' ? value : undefined, Object.keys(actions.value)).slice(1, -1)
    : String(value).split(',').filter(id => actions.value[id]).slice(0, 6)
}, { immediate: true })
const remaining = computed(() => Object.entries(actions.value).filter(([id]) => !fixedEnds.value || ((!items.value.includes(id) || (fromAvailable.value && dragging.value === id)) && id !== 'menu' && id !== 'hide')))
function save() {
 const next=(fixedEnds.value?['menu',...items.value,'hide']:items.value).join(',')
 if(next===prefs[props.name])return
 if(!fixedEnds.value&&items.value.length>2&&prefs.spaceTouchpad&&prefs.touchpadLocation==='bottom'){
  pendingItems.value=[...items.value];items.value=String(prefs[props.name]).split(',').filter(Boolean);return
 }
 setPref(props.name,next)
}
function allowCenterTools(){if(!pendingItems.value)return;items.value=pendingItems.value;pendingItems.value=null;setPref(props.name,items.value.join(','),true)}
function add(id: string) {
  if (suppressAddClick) return
  if (!native.value || !actions.value[id] || (fixedEnds.value && items.value.includes(id)) || items.value.length >= limit.value || (fixedEnds.value && (id === 'menu' || id === 'hide'))) return
  items.value.push(id); save()
}
function remove(index: number) {
  if (!native.value || (!fixedEnds.value && items.value.length <= 1)) return
  items.value.splice(index, 1); save()
}
function move(index: number, offset: number) {
  const to = index + offset
  if (!native.value || to < 0 || to >= items.value.length) return
  const [item] = items.value.splice(index, 1)
  items.value.splice(to, 0, item); save()
}
function start(event: PointerEvent, id: string, available = false, index = -1) {
  if (!native.value || event.button !== 0 || dragging.value || (available && items.value.length >= limit.value)) return
  original.value = [...items.value]; dragging.value = id; fromAvailable.value = available; draggingIndex.value = index
  startX = event.clientX; startY = event.clientY; moved = false; suppressAddClick = false
  dragPointer = event.pointerId
  // Window listeners survive keyed DOM movement and restore the original list on cancellation.
  window.addEventListener('pointermove', drag)
  window.addEventListener('pointerup', finishDrag)
  window.addEventListener('pointercancel', cancelDrag)
  window.addEventListener('blur', cancelDrag)
  ;(event.currentTarget as HTMLElement).setPointerCapture(event.pointerId)
}
function zoneAt(event: PointerEvent) { return document.elementFromPoint(event.clientX, event.clientY)?.closest<HTMLElement>(`[data-order-zone="${props.name}"]`) }
function drag(event: PointerEvent) {
  if (!dragging.value || event.pointerId !== dragPointer) return
  moved ||= Math.hypot(event.clientX - startX, event.clientY - startY) > 6
  if (!moved) return
  const zone = zoneAt(event)
  const target = document.elementFromPoint(event.clientX, event.clientY)?.closest<HTMLElement>(`[data-order="${props.name}"]`)
  if (zone) {
    const from = draggingIndex.value
    const index = target?.dataset.index ? Number(target.dataset.index) : items.value.length
    const to = Math.max(0, index)
    if (from < 0 && fromAvailable.value && items.value.length < limit.value) { items.value.splice(to, 0, dragging.value); draggingIndex.value = to }
    else if (from >= 0 && target && to !== from) { items.value.splice(to, 0, items.value.splice(from, 1)[0]); draggingIndex.value = Math.min(to, items.value.length - 1) }
  }
  if (event.clientY < 100) window.scrollBy(0, -8)
  if (event.clientY > window.innerHeight - 100) window.scrollBy(0, 8)
}
function drop(cancel = false) {
  if (!dragging.value) return
  if (cancel) items.value = original.value
  dragging.value = ''; fromAvailable.value = false; draggingIndex.value = -1; dragPointer = -1
  window.removeEventListener('pointermove', drag)
  window.removeEventListener('pointerup', finishDrag)
  window.removeEventListener('pointercancel', cancelDrag)
  window.removeEventListener('blur', cancelDrag)
  if (!cancel) save()
}
function finishDrag(event: PointerEvent) {
  if (event.pointerId !== dragPointer) return
  suppressAddClick = fromAvailable.value && moved
  drop(fromAvailable.value && !zoneAt(event))
  setTimeout(() => { suppressAddClick = false }, 0)
}
function cancelDrag() { drop(true) }
onBeforeUnmount(cancelDrag)
</script>

<template>
  <div class="order-list" :data-order-zone="name" role="list" :aria-label="label">
    <div v-if="fixedEnds" class="order-row fixed-tool" role="listitem"><Lock aria-hidden="true"/><span class="order-label">{{ actions.menu }}</span><span>固定左侧</span></div>
    <div v-for="(id, index) of items" :key="`${id}-${index}`" class="order-row" :class="{ dragging: draggingIndex === index }" :data-order="name" :data-id="id" :data-index="index" role="listitem">
      <button class="drag-handle icon-button" :aria-label="`拖动${actions[id]}；也可使用右侧上移下移`" :disabled="!native" @pointerdown="start($event, id, false, index)"><GripVertical/></button>
      <span class="order-number">{{ String(index + 1).padStart(2, '0') }}</span><span class="order-label">{{ actions[id] }}</span>
      <button class="icon-button" :disabled="!native || index === 0" :aria-label="`上移${actions[id]}`" @click="move(index, -1)"><ChevronUp/></button>
      <button class="icon-button" :disabled="!native || index === items.length - 1" :aria-label="`下移${actions[id]}`" @click="move(index, 1)"><ChevronDown/></button>
      <button class="icon-button" :disabled="!native || (!fixedEnds && items.length === 1)" :aria-label="`移除${actions[id]}`" @click="remove(index)"><X/></button>
    </div>
    <p v-if="items.length === 0" class="empty-middle">可从下方点按添加工具</p>
    <div v-if="fixedEnds" class="order-row fixed-tool" role="listitem"><Lock aria-hidden="true"/><span class="order-label">{{ actions.hide }}</span><span>固定右侧</span></div>
  </div>
  <p class="footnote compact-note">{{ fixedEnds ? '中间' : '' }} {{ items.length }} / {{ limit }} 项 · 拖动把手排序，也可使用上下按钮。{{ fixedEnds ? '更多与收起固定在两端。' : '底部允许重复添加同一功能，全部工具仍只列一项。' }}</p>
  <div class="available-tools" :aria-label="`可加入${label}的工具`">
    <button v-for="[id, title] of remaining" :key="id" class="available-tool" :disabled="!native || items.length >= limit" :aria-label="`添加${title}`" @click="add(id)"><Plus aria-hidden="true"/>{{ title }}</button>
  </div>
  <BaseModal :open="!!pendingItems" title="添加中间工具并关闭底栏触摸板？" @close="pendingItems=null"><p>中间工具与底栏触摸板使用同一片区域。继续会关闭光标触摸板，并保存你刚刚选择的工具排列。可以之后在触摸板设置中重新选择位置。</p><template #footer><button class="button secondary" @click="pendingItems=null">取消</button><button class="button primary" :disabled="!native" @click="allowCenterTools">关闭触摸板并添加</button></template></BaseModal>
</template>

<style scoped>
.fixed-tool{padding-inline:18px;gap:14px;color:var(--muted)}.fixed-tool>svg{width:16px;height:16px}.fixed-tool>span:last-child{font-size:10px}.empty-middle{padding:20px 18px;font-size:12px;color:var(--muted);text-align:center}.available-tools{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px;padding:0 18px 18px}.available-tool{display:flex;align-items:center;justify-content:center;gap:5px;min-height:42px;padding:6px;border:1px solid var(--line);border-radius:8px;background:var(--bg);font-size:11px;touch-action:pan-y}.available-tool>svg{width:13px;height:13px;flex-shrink:0}.available-tool:not(:disabled):hover:where(html[data-hover="true"] *){border-color:var(--accent);color:var(--accent)}
</style>
