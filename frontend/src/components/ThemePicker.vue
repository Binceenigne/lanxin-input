<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { native, prefs, send, setPref, state } from '../state'
import { themes as referenceThemes } from '../data/palettes'
import { textOnColor } from '../data/keyboardTheme.js'
import UiIcon from './UiIcon.vue'
import BaseModal from './BaseModal.vue'
import '../texture-picker.css'
const props = defineProps<{ compact?: boolean; manage?: boolean }>()
const emit=defineEmits<{edit:[id:string]}>()
const themes = computed(() => state.value?.themes.length ? state.value.themes : referenceThemes.map(t => ({ id:t.id,title:t.name,dark:t.mode==='dark',colors:{canvas:t.bg,label:t.text,muted:t.muted,accent:t.accent,accent2:t.accent2,fill:t.surface,candidate:t.soft,border:t.line} })))
function sampleStyle(colors:Record<string,string>){
  return Object.fromEntries([...Object.entries(colors).map(([slot,color])=>[`--keyboard-${slot}`,color]),['--keyboard-on-accent',textOnColor(colors.accent)]])
}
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
  <div class="theme-picker texture-picker" :class="{compact:props.compact}">
    <div v-for="dark in [false,true]" :key="String(dark)" class="theme-group">
      <div class="theme-group-label"><UiIcon :name="dark?'moon':'sun'" :size="16"/><span>{{ dark?'深色 · 夜幕之间':'浅色 · 日光之下' }}</span><span class="theme-line"></span></div>
      <div class="theme-grid">
        <button v-for="theme in themes.filter(t=>!!t.dark===dark)" :key="theme.id" type="button" class="theme-choice texture-choice" :class="[`texture-choice-${prefs.texture}`,{selected:selected(theme.id,dark)}]" :aria-pressed="selected(theme.id,dark)" :aria-label="manage&&theme.id.startsWith('custom_')?`${theme.title}，长按或按 Shift F10 编辑、删除`:theme.title" :disabled="!native || (backgroundActive&&!(manage&&theme.id.startsWith('custom_')))" @click="choose(theme.id,dark)" @pointerdown="beginPress(theme.id,$event)" @pointermove="movePress" @pointerup="stopPress" @pointercancel="stopPress" @pointerleave="stopPress" @contextmenu.prevent="openManagement(theme.id)" @keydown.shift.f10.prevent="openManagement(theme.id)">
          <span class="palette-copy"><span class="palette-name theme-name" :title="theme.title">{{ theme.title }}</span><UiIcon v-if="selected(theme.id,dark)" class="palette-selected" name="check" :size="12"/></span>
          <span class="palette-sample" role="img" :aria-label="`按钮色 ${theme.colors.fill}，拼色按钮，强调色1 ${theme.colors.accent}，强调色2 ${theme.colors.accent2}`">
            <span class="texture-mini" :class="`texture-mini-${prefs.texture}`" :style="sampleStyle(theme.colors)">
              <svg class="palette-letter" viewBox="0 0 64 22" aria-hidden="true"><text x="0" y="11" dominant-baseline="central">文 / A</text></svg>
              <span class="texture-mini-row palette-mini-row palette-main-row" aria-hidden="true"><span v-for="key in 4" :key="key" class="texture-mini-key" :style="{background:theme.colors.fill}"></span></span>
              <span class="texture-mini-bottom palette-mini-bottom" aria-hidden="true">
                <span class="texture-mini-space palette-fill" :style="{background:theme.colors.fill,color:theme.colors.label}" data-color-slot="fill"><i class="texture-mini-mark"></i></span>
                <span class="texture-mini-space palette-mixed" data-color-slot="mixed"><i class="texture-mini-mark"></i></span>
                <span class="texture-mini-return" :style="{background:theme.colors.accent,color:textOnColor(theme.colors.accent)}" data-color-slot="accent"><i class="texture-mini-mark"></i></span>
                <span class="texture-mini-space palette-accent2" :style="{background:theme.colors.accent2,color:textOnColor(theme.colors.accent2)}" data-color-slot="accent2"><i class="texture-mini-mark"></i></span>
              </span>
            </span>
          </span>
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
.theme-picker .theme-grid{grid-template-columns:repeat(2,minmax(0,1fr));gap:6px}
.theme-picker .theme-group+.theme-group{margin-top:14px}
.theme-picker .theme-group-label{margin-bottom:8px}
.theme-picker .theme-choice{user-select:none;-webkit-user-select:none;-webkit-touch-callout:none;grid-template-columns:minmax(0,1fr) 72px;height:64px;gap:6px;padding:8px}
.palette-copy{display:flex;align-items:center;gap:4px;min-width:0}
.theme-picker .palette-copy .palette-name{display:block;min-width:0;margin:0;font-size:11px;line-height:1.4;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.palette-selected{flex:none;color:var(--accent)}
.theme-choice.selected .palette-name{color:var(--accent)}
.palette-sample{display:block;width:72px;height:48px;overflow:hidden;justify-self:end}
.theme-picker .palette-sample .texture-mini{width:72px;height:48px;transform:none;background:var(--keyboard-canvas)}
.theme-picker .palette-mini-row,.theme-picker .palette-mini-bottom{grid-template-columns:repeat(4,minmax(0,1fr))}
.palette-letter{display:block;flex:none;width:100%;height:20px;fill:var(--keyboard-label);font:500 20px var(--sans)}
/* Keep all four colour roles visible even when Jelly leaves ordinary keys bare. */
.theme-picker .palette-mini-bottom>span{border:0;border-radius:1px;box-shadow:none}
.theme-picker .palette-mini-bottom>.palette-mixed{background:color-mix(in srgb,var(--keyboard-accent2) 15%,var(--keyboard-fill));color:var(--keyboard-label)}
.theme-picker .palette-mini-bottom .texture-mini-mark{width:6px}
@container(min-width:560px){.theme-picker .theme-grid{grid-template-columns:repeat(3,minmax(0,1fr));gap:8px}}
@media(max-width:359px){.theme-picker .theme-choice{grid-template-columns:minmax(0,1fr) 64px;padding-inline:6px;gap:4px}.palette-sample{width:64px}.theme-picker .palette-sample .texture-mini{width:64px}.theme-picker .palette-copy .palette-name{font-size:10px}}
</style>
