<script setup lang="ts">
import { computed,nextTick,onBeforeUnmount,ref,useId,watch } from 'vue'
import BaseModal from './BaseModal.vue'
import UiIcon from './UiIcon.vue'

const props=defineProps<{modelValue:string|number|boolean;options:readonly (readonly [string,string])[];label:string;disabled?:boolean;id?:string;sheet?:boolean}>()
const emit=defineEmits<{'update:modelValue':[value:string];change:[value:string]}>()
const uid=useId(),open=ref(false),trigger=ref<HTMLButtonElement|null>(null),panel=ref<HTMLElement|null>(null),active=ref(0)
const selected=computed(()=>String(props.modelValue))
const title=computed(()=>props.options.find(([value])=>value===selected.value)?.[1]??'请选择')
let focusRevision=0
function viewport(){
  const dialog=panel.value?.closest('dialog');if(!dialog)return
  const visual=window.visualViewport,height=visual?.height??window.innerHeight
  dialog.style.setProperty('--inline-control-height',`${height}px`)
  const covered=height<window.innerHeight-80
  dialog.style.top=covered?`${(visual?.offsetTop??0)+12}px`:''
  dialog.style.bottom=covered?'auto':'';dialog.style.marginTop=covered?'0':'';dialog.style.marginBottom=covered?'0':''
}
function listen(enabled:boolean){
  for(const event of ['resize','scroll'])window.visualViewport?.[enabled?'addEventListener':'removeEventListener'](event,viewport)
  window[enabled?'addEventListener':'removeEventListener']('resize',viewport)
}
function show(){if(!props.disabled)open.value=true}
function choose(value:string){if(props.disabled)return;emit('update:modelValue',value);emit('change',value);open.value=false}
function focusOption(){
  const option=panel.value?.querySelectorAll<HTMLButtonElement>('[role=option]')[active.value]
  option?.focus({preventScroll:true})
  const body=panel.value?.closest<HTMLElement>('.modal-body')
  if(!option||!body)return
  const item=option.getBoundingClientRect(),bounds=body.getBoundingClientRect()
  const top=bounds.top+body.clientTop,bottom=top+body.clientHeight
  // Scroll only this dialog. Focusing an off-screen selected option must not
  // move the underlying settings list or leave keyboard navigation invisible.
  if(item.top<top)body.scrollTop-=top-item.top
  else if(item.bottom>bottom)body.scrollTop+=item.bottom-bottom
}
function keys(event:KeyboardEvent){
  if(!['ArrowDown','ArrowUp','Home','End'].includes(event.key)||!props.options.length)return
  event.preventDefault()
  active.value=event.key==='Home'?0:event.key==='End'?props.options.length-1:
    (active.value+(event.key==='ArrowDown'?1:-1)+props.options.length)%props.options.length
  focusOption()
}
watch(open,async value=>{
  const revision=++focusRevision;listen(value)
  await nextTick();await nextTick()
  if(revision!==focusRevision)return
  if(value){
    viewport();active.value=Math.max(0,props.options.findIndex(([option])=>option===selected.value))
    focusOption()
  }else trigger.value?.focus({preventScroll:true})
})
watch(()=>props.disabled,value=>{if(value)open.value=false})
onBeforeUnmount(()=>{focusRevision++;listen(false)})
</script>

<template>
  <div class="inline-select">
    <button :id="id||`${uid}-trigger`" ref="trigger" class="inline-select-trigger" type="button" data-inline-select :disabled="disabled" :aria-label="`${label}：${title}`" aria-haspopup="dialog" :aria-expanded="open" :aria-controls="`${uid}-options`" @click="show" @keydown.down.prevent="show" @keydown.up.prevent="show"><span>{{ title }}</span><UiIcon name="chevron-down" :size="16"/></button>
    <BaseModal :open="open" :sheet="sheet" :title="label" @close="open=false">
      <div :id="`${uid}-options`" ref="panel" class="inline-select-options" data-inline-select-dialog role="listbox" :aria-label="label" @keydown="keys">
        <button v-for="([value,text],index) in options" :key="value" type="button" role="option" :data-option="value" :aria-selected="selected===value" :tabindex="active===index?0:-1" :disabled="disabled" @focus="active=index" @click="choose(value)"><span>{{ text }}</span><UiIcon v-if="selected===value" name="check" :size="19"/><span v-else class="inline-select-check-space" aria-hidden="true"></span></button>
        <p v-if="!options.length" class="inline-select-empty">暂无可选项</p>
      </div>
    </BaseModal>
  </div>
</template>

<style scoped>
.inline-select{display:inline-flex;min-width:0;max-width:100%;vertical-align:middle}.inline-select-trigger{display:flex;align-items:center;justify-content:space-between;gap:12px;width:100%;min-width:104px;max-width:100%;min-height:42px;padding:9px 12px;border:1px solid var(--line);background:var(--surface);color:var(--text);font:inherit;font-size:13px;line-height:1.5;text-align:left;cursor:pointer}.inline-select-trigger>span{min-width:0;overflow-wrap:anywhere}.inline-select-trigger>.ui-icon{flex:none}.inline-select-trigger:focus-visible{outline:2px solid var(--accent);outline-offset:2px}.inline-select-trigger:active:not(:disabled){background:var(--soft)}.inline-select-trigger:disabled{opacity:.5;cursor:default}.inline-select-options{display:grid;gap:5px;min-width:0}.inline-select-options>button{display:flex;align-items:center;justify-content:space-between;gap:16px;min-width:0;min-height:46px;padding:12px 14px;border:1px solid transparent;background:transparent;color:var(--text);font:inherit;font-size:14px;line-height:1.6;text-align:left;cursor:pointer}.inline-select-options>button>span:first-child{min-width:0;overflow-wrap:anywhere}.inline-select-options>button[aria-selected=true]{color:var(--accent);background:var(--tint)}.inline-select-options>button:focus-visible{outline:2px solid var(--accent);outline-offset:-2px}.inline-select-options>button:active{background:var(--soft)}.inline-select-check-space{width:19px;flex:none}.inline-select-empty{padding:18px;color:var(--muted);font-size:13px;text-align:center}:global(dialog.base-modal:has([data-inline-select-dialog])){width:min(420px,calc(100vw - 24px));max-height:calc(var(--inline-control-height,100dvh) - 24px)}:global(dialog.base-modal:has([data-inline-select-dialog]) .modal-body){min-height:0;padding:10px;overflow-y:auto;overscroll-behavior:contain}@media(hover:hover){.inline-select-trigger:hover:not(:disabled){border-color:var(--accent)}.inline-select-options>button:hover{background:var(--soft)}}
</style>
