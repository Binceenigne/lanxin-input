<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { native, prefs, send, setPref, state } from '../state'
import { themes as referenceThemes } from '../data/palettes'
import UiIcon from './UiIcon.vue'
import BaseModal from './BaseModal.vue'
const props = defineProps<{ compact?: boolean; manage?: boolean }>()
const emit=defineEmits<{edit:[id:string]}>()
const themes = computed(() => state.value?.themes.length ? state.value.themes : referenceThemes.map(t => ({ id:t.id,title:t.name,dark:t.mode==='dark',colors:{canvas:t.bg,label:t.text,accent:t.accent,accent2:t.accent2,fill:t.surface,candidate:t.soft} })))
const backgroundActive=computed(()=>!!(state.value?.backgroundConfigured&&prefs.backgroundEnabled))
function selected(id: string, dark: boolean) {
  if(prefs.colorMode==='system')return prefs[dark?'themeDark':'themeLight']===id
  if(prefs.colorMode==='light'||prefs.colorMode==='dark')return (prefs.colorMode==='dark')===dark&&prefs[dark?'themeDark':'themeLight']===id
  return prefs.theme===id
}
function choose(id: string, dark: boolean) {
  if(longPressed){longPressed=false;return}
  if (backgroundActive.value) return
  if (prefs.colorMode === 'system') setPref(dark ? 'themeDark' : 'themeLight', id)
  else {if(prefs.colorMode!=='custom')setPref('colorMode','custom');setPref('theme', id)}
}
const managing=ref(''),removing=ref(false),removeRequest=ref(''),removeError=ref('')
const managed=computed(()=>themes.value.find(theme=>theme.id===managing.value))
let pressTimer:ReturnType<typeof setTimeout>|undefined,pressAt:{x:number;y:number}|undefined,longPressed=false
function stopPress(){clearTimeout(pressTimer);pressTimer=undefined;pressAt=undefined}
function openManagement(id:string){if(!props.manage||!native.value||!id.startsWith('custom_'))return;longPressed=true;removeError.value='';managing.value=id}
function beginPress(id:string,event:PointerEvent){
 stopPress();longPressed=false
 if(!props.manage||!native.value||!id.startsWith('custom_')||event.button!==0)return
 pressAt={x:event.clientX,y:event.clientY};pressTimer=setTimeout(()=>{pressTimer=undefined;openManagement(id)},500)
}
function movePress(event:PointerEvent){if(pressAt&&Math.hypot(event.clientX-pressAt.x,event.clientY-pressAt.y)>10)stopPress()}
function edit(){const id=managing.value;managing.value='';emit('edit',id)}
function remove(){
 if(!managed.value||removing.value)return
 removeError.value='';removeRequest.value=`remove-theme-${Date.now()}-${Math.random().toString(36).slice(2,8)}`
 removing.value=send('removeTheme',{id:managed.value.id,requestId:removeRequest.value})
}
watch(()=>state.value?.lastOperation,operation=>{
 if(!operation||operation.id!==removeRequest.value)return
 removing.value=false;removeRequest.value=''
 if(operation.success)managing.value='';else removeError.value=operation.message
})
watch(managing,value=>{if(!value)longPressed=false})
onBeforeUnmount(stopPress)
</script>
<template>
  <div class="theme-picker" :class="{compact:props.compact}">
    <div v-for="dark in [false,true]" :key="String(dark)" class="theme-group">
      <div class="theme-group-label"><UiIcon :name="dark?'moon':'sun'" :size="16"/><span>{{ dark?'深色 · 夜幕之间':'浅色 · 日光之下' }}</span><span class="theme-line"></span></div>
      <div class="theme-grid">
        <button v-for="theme in themes.filter(t=>!!t.dark===dark)" :key="theme.id" class="theme-choice" :class="{selected:selected(theme.id,dark)}" :aria-pressed="selected(theme.id,dark)" :aria-label="manage&&theme.id.startsWith('custom_')?`${theme.title}，长按或按 Shift F10 编辑、删除`:theme.title" :disabled="!native || (backgroundActive&&!(manage&&theme.id.startsWith('custom_')))" @click="choose(theme.id,dark)" @pointerdown="beginPress(theme.id,$event)" @pointermove="movePress" @pointerup="stopPress" @pointercancel="stopPress" @pointerleave="stopPress" @contextmenu.prevent="openManagement(theme.id)" @keydown.shift.f10.prevent="openManagement(theme.id)">
          <span class="palette-sample" :style="{'--sample-bg':theme.colors.canvas,'--sample-text':theme.colors.label}">
            <span class="palette-letter" aria-hidden="true">Aa<span>蓝</span></span>
            <span class="palette-accents" role="img" :aria-label="`主强调色 ${theme.colors.accent}，辅助强调色 ${theme.colors.accent2}`"><i :style="{background:theme.colors.accent}" :title="`主强调色 ${theme.colors.accent}`" data-color-slot="accent"></i><i :style="{background:theme.colors.accent2}" :title="`辅助强调色 ${theme.colors.accent2}`" data-color-slot="accent2"></i></span>
            <span v-if="selected(theme.id,dark)" class="palette-selected"><UiIcon name="check" :size="13"/></span>
          </span><span class="palette-name theme-name" :title="theme.title">{{ theme.title }}</span>
        </button>
      </div>
    </div>
  </div>
  <BaseModal :open="!!managing" :title="managed?.title||'管理配色'" @close="managing=''">
    <p class="setting-detail">编辑这套自定义配色，或删除它。删除当前配色后会恢复同类默认配色。</p><p v-if="removeError" class="theme-error" role="alert">{{ removeError }}</p>
    <template #footer><button class="button secondary" :disabled="removing" @click="edit"><UiIcon name="pen" :size="16"/>编辑配色</button><button class="button danger" :disabled="removing" @click="remove"><UiIcon name="trash" :size="16"/>{{ removing?'正在删除…':'删除配色' }}</button></template>
  </BaseModal>
</template>
<style scoped>
.theme-choice{user-select:none;-webkit-user-select:none;-webkit-touch-callout:none;width:100%}
.palette-sample{display:grid;grid-template-rows:minmax(0,1fr) 18px;position:relative;isolation:isolate;width:100%;height:84px;overflow:hidden;border:1px solid var(--line);background:var(--sample-bg);color:var(--sample-text)}
.palette-letter{display:flex;align-items:center;gap:5px;padding:5px 9px;font-family:var(--sans);font-size:26px;line-height:1;min-width:0}
.palette-letter>span{font-size:14px}
.palette-accents{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));min-width:0;border-top:1px solid color-mix(in srgb,var(--sample-text) 12%,transparent)}
.palette-accents>i{display:block;min-width:0;min-height:0}
.palette-accents>i+i{border-left:1px solid color-mix(in srgb,var(--sample-text) 12%,transparent)}
.palette-selected{position:absolute;right:0;top:0;display:grid;place-items:center;width:19px;height:19px;background:var(--accent);color:var(--on-accent)}
.palette-name{display:block;max-width:100%;margin-top:6px;font-size:11px;line-height:1.4;font-weight:500;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.theme-choice.selected .palette-sample{outline:2px solid var(--accent);outline-offset:2px}
.theme-choice.selected>.palette-name{color:var(--accent)}
.theme-choice:focus-visible .palette-sample{outline:2px solid var(--accent);outline-offset:3px}
@media(max-height:620px){.palette-sample{height:46px;grid-template-rows:minmax(0,1fr) 14px}.palette-letter{font-size:20px;padding:4px 6px}.palette-letter>span{font-size:11px}.palette-name{margin-top:4px;font-size:10px}.palette-selected{width:16px;height:16px}.palette-selected>.ui-icon{width:11px;height:11px}}
@media(max-height:340px){.palette-sample{height:36px;grid-template-rows:minmax(0,1fr) 12px}.palette-letter{font-size:16px;padding:2px 4px}.palette-letter>span{font-size:10px}.palette-name{margin-top:3px;font-size:9px}}
</style>
