<script setup lang="ts">
import { computed,nextTick,onBeforeUnmount,ref,useId,watch } from 'vue'
import BaseModal from './BaseModal.vue'
import UiIcon from './UiIcon.vue'

const props=defineProps<{modelValue:string;label:string;disabled?:boolean}>()
const emit=defineEmits<{'update:modelValue':[value:string]}>()
const uid=useId(),open=ref(false),trigger=ref<HTMLButtonElement|null>(null),panel=ref<HTMLElement|null>(null)
const draft=ref(''),touched=ref(false)
const normalized=computed(()=>/^#[0-9a-f]{6}$/i.test(draft.value.trim())?draft.value.trim().toUpperCase():'')
const current=computed(()=>/^#[0-9a-f]{6}$/i.test(props.modelValue.trim())?props.modelValue.trim():'')
const channels=computed(()=>normalized.value?[1,3,5].map(index=>parseInt(normalized.value.slice(index,index+2),16)):null)
let focusRevision=0
function viewport(){
  const dialog=panel.value?.closest('dialog');if(!dialog)return
  const visual=window.visualViewport,height=visual?.height??window.innerHeight
  dialog.style.setProperty('--color-control-height',`${height}px`)
  const covered=height<window.innerHeight-80
  dialog.style.top=covered?`${(visual?.offsetTop??0)+12}px`:''
  dialog.style.bottom=covered?'auto':'';dialog.style.marginTop=covered?'0':'';dialog.style.marginBottom=covered?'0':''
}
function listen(enabled:boolean){
  for(const event of ['resize','scroll'])window.visualViewport?.[enabled?'addEventListener':'removeEventListener'](event,viewport)
  window[enabled?'addEventListener':'removeEventListener']('resize',viewport)
}
function show(){if(props.disabled)return;draft.value=props.modelValue;touched.value=false;open.value=true}
function channel(index:number,value:string){
  if(!channels.value||props.disabled)return
  const next=[...channels.value],number=Number(value);if(!Number.isFinite(number))return
  next[index]=Math.max(0,Math.min(255,Math.round(number)))
  draft.value='#'+next.map(part=>part.toString(16).padStart(2,'0')).join('').toUpperCase()
}
function apply(){touched.value=true;if(props.disabled||!normalized.value)return;emit('update:modelValue',normalized.value);open.value=false}
watch(open,async value=>{
  const revision=++focusRevision;listen(value)
  await nextTick();await nextTick()
  if(revision!==focusRevision)return
  if(value){viewport();panel.value?.querySelector<HTMLInputElement>(normalized.value?'input[type=range]':'[data-color-hex]')?.focus({preventScroll:true})}
  else trigger.value?.focus({preventScroll:true})
})
watch(()=>props.disabled,value=>{if(value)open.value=false})
onBeforeUnmount(()=>{focusRevision++;listen(false)})
</script>

<template>
  <div class="color-control">
    <button ref="trigger" type="button" class="color-control-trigger" data-color-control :disabled="disabled" :aria-label="`${label}：${current||'尚未选择'}`" aria-haspopup="dialog" :aria-expanded="open" @click="show"><span class="color-control-swatch" :style="{background:current||'var(--soft)'}" aria-hidden="true"></span><span class="color-control-value">{{ current?.toUpperCase()||'选择颜色' }}</span><UiIcon name="chevron-down" :size="15"/></button>
    <BaseModal :open="open" :title="label" @close="open=false">
      <form :id="`${uid}-form`" ref="panel" class="color-control-panel" data-color-dialog novalidate @submit.prevent="apply">
        <div class="color-control-preview" :style="{background:normalized||'var(--soft)'}" aria-hidden="true"></div>
        <label class="color-control-hex" :for="`${uid}-hex`"><span>HEX 颜色</span><input :id="`${uid}-hex`" v-model="draft" type="text" data-color-hex maxlength="16" placeholder="#RRGGBB" autocomplete="off" autocapitalize="characters" spellcheck="false" :disabled="disabled" :aria-invalid="touched&&!normalized" :aria-describedby="`${uid}-hint`" @blur="touched=true"></label>
        <p :id="`${uid}-hint`" class="color-control-hint" :class="{error:touched&&!normalized}" :role="touched&&!normalized?'alert':undefined">{{ touched&&!normalized?'请输入 # 和 6 位十六进制数字，如 #123ABC。':'输入 HEX，或拖动下方 RGB 滑块。' }}</p>
        <div class="color-control-sliders"><label v-for="(name,index) in ['红 R','绿 G','蓝 B']" :key="name" :for="`${uid}-channel-${index}`"><span>{{ name }}</span><input :id="`${uid}-channel-${index}`" type="range" min="0" max="255" step="1" :value="channels?.[index]??0" :disabled="disabled||!channels" @input="channel(index,($event.target as HTMLInputElement).value)"><output :for="`${uid}-channel-${index}`">{{ channels?.[index]??'—' }}</output></label></div>
      </form>
      <template #footer><div class="color-control-actions"><button type="button" class="button secondary" @click="open=false">取消</button><button type="submit" class="button primary" data-color-apply :form="`${uid}-form`" :disabled="disabled||!normalized">应用颜色</button></div></template>
    </BaseModal>
  </div>
</template>

<style scoped>
.color-control{display:inline-flex;min-width:0;max-width:100%;vertical-align:middle}.color-control-trigger{display:flex;align-items:center;justify-content:space-between;gap:9px;min-height:42px;max-width:100%;padding:7px 10px;border:1px solid var(--line);background:var(--surface);color:var(--text);font:inherit;font-size:12px;cursor:pointer}.color-control-swatch{display:block;width:28px;height:28px;flex:none;border:1px solid var(--line)}.color-control-value{font-variant-numeric:tabular-nums;overflow-wrap:anywhere}.color-control-trigger:focus-visible{outline:2px solid var(--accent);outline-offset:2px}.color-control-trigger:active:not(:disabled){background:var(--soft)}.color-control-trigger:disabled{opacity:.5;cursor:default}.color-control-panel{display:grid;gap:14px;min-width:0}.color-control-preview{height:74px;border:1px solid var(--line)}.color-control-hex{display:grid;grid-template-columns:auto minmax(0,1fr);align-items:center;gap:14px;color:var(--text);font-size:13px}.color-control-hex input{width:100%;min-width:0;min-height:44px;padding:10px 12px;background:var(--surface);color:var(--text);border:1px solid var(--line);font:inherit;font-size:14px;font-variant-numeric:tabular-nums}.color-control-hex input:focus-visible{outline:2px solid var(--accent);outline-offset:1px}.color-control-hint{font-size:11px;line-height:1.7;color:var(--muted);margin:0}.color-control-hint.error{color:var(--danger,#b34b46)}.color-control-sliders{display:grid;gap:14px}.color-control-sliders>label{display:grid;grid-template-columns:42px minmax(0,1fr) 28px;align-items:center;gap:12px;min-height:36px;font-size:12px;color:var(--muted)}.color-control-sliders input{min-width:0;width:100%;min-height:32px;margin:0;accent-color:var(--accent)}.color-control-sliders output{text-align:right;font-variant-numeric:tabular-nums}.color-control-actions{display:grid;grid-template-columns:1fr 1fr;gap:10px;width:100%}.color-control-actions .button{justify-content:center;min-height:44px}:global(dialog.base-modal:has([data-color-dialog])){width:min(420px,calc(100vw - 24px));max-height:calc(var(--color-control-height,100dvh) - 24px)}:global(dialog.base-modal:has([data-color-dialog]) .modal-body){min-height:0;overflow-y:auto;overscroll-behavior:contain}:global(dialog.base-modal:has([data-color-dialog]) .modal-header),:global(dialog.base-modal:has([data-color-dialog]) .modal-footer){flex-shrink:0}@media(hover:hover){.color-control-trigger:hover:not(:disabled){border-color:var(--accent)}}@media(max-width:400px){.color-control-hex{grid-template-columns:minmax(0,1fr);gap:7px}.color-control-preview{height:58px}.color-control-value{font-size:11px}.color-control-sliders>label{gap:8px}}
</style>
