<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { native, prefs, send, setPref, state } from '../state'
import { themes as referenceThemes } from '../data/palettes'
import UiIcon from './UiIcon.vue'
import BaseModal from './BaseModal.vue'
import PaletteKeyboardMini from './PaletteKeyboardMini.vue'
import PaletteSchemeMini from './PaletteSchemeMini.vue'
import type {PaletteKeyboard} from '../state'
const props = defineProps<{ compact?: boolean; manage?: boolean; realtime?: boolean }>()
const emit=defineEmits<{edit:[id:string]}>()
const themes = computed(() => state.value?.themes.length ? state.value.themes : referenceThemes.map(t => ({ id:t.id,title:t.name,dark:t.mode==='dark',colors:{canvas:t.bg,label:t.text,muted:t.muted,accent:t.accent,accent2:t.accent2,fill:t.surface,candidate:t.soft,border:t.line} })))
let lastKeyboard:PaletteKeyboard|undefined
const keyboard=computed(()=>{const value=state.value?.paletteKeyboard;if(value?.signature!==lastKeyboard?.signature)lastKeyboard=value;return lastKeyboard})
const backgroundActive=computed(()=>!!(state.value?.backgroundConfigured&&prefs.backgroundEnabled&&(prefs.backgroundKeyboard||prefs.backgroundToolbar||prefs.backgroundBottomBar)))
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
        <button v-for="theme in themes.filter(t=>!!t.dark===dark)" :key="theme.id" type="button" class="theme-choice" :class="{selected:selected(theme.id,dark)}" :aria-pressed="selected(theme.id,dark)" :aria-label="manage&&theme.id.startsWith('custom_')?`${theme.title}，长按或按 Shift F10 编辑、删除`:theme.title" :disabled="!native || (backgroundActive&&!(manage&&theme.id.startsWith('custom_')))" @click="choose(theme.id,dark)" @pointerdown="beginPress(theme.id,$event)" @pointermove="movePress" @pointerup="stopPress" @pointercancel="stopPress" @pointerleave="stopPress" @contextmenu.prevent="openManagement(theme.id)" @keydown.shift.f10.prevent="openManagement(theme.id)">
          <span class="palette-sample"><PaletteKeyboardMini v-if="props.realtime" :theme="theme" :model="keyboard" :texture="String(prefs.texture)"/><PaletteSchemeMini v-else :theme="theme" :texture="String(prefs.texture)"/></span>
          <span class="palette-caption"><span class="palette-name theme-name" :title="theme.title">{{ theme.title }}</span><UiIcon v-if="selected(theme.id,dark)" class="palette-selected" name="check" :size="11"/></span>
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
.theme-picker .theme-grid{grid-template-columns:repeat(4,minmax(0,1fr));gap:8px}
.theme-picker .theme-group+.theme-group{margin-top:16px}
.theme-picker .theme-group-label{margin-bottom:8px}
.theme-picker .theme-choice{display:flex;flex-direction:column;gap:5px;width:100%;min-height:44px;min-width:0;padding:0;border:0;background:transparent;text-align:left;user-select:none;-webkit-user-select:none;-webkit-touch-callout:none;touch-action:manipulation;-webkit-tap-highlight-color:transparent}
.palette-sample{display:block;position:relative;width:100%;min-width:0;border:1px solid var(--line);background:var(--surface)}
.palette-caption{display:flex;align-items:center;gap:3px;min-width:0;width:100%}
.palette-selected{flex:none;color:var(--accent)}
.theme-picker .palette-name{display:block;width:100%;min-width:0;margin:0;font-size:11px;line-height:1.4;font-weight:500;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.theme-choice.selected .palette-sample{border-color:var(--accent);box-shadow:0 0 0 1px var(--accent)}
.theme-choice.selected .palette-name{color:var(--accent)}
.theme-choice:focus-visible{outline:0}.theme-choice:focus-visible .palette-sample{outline:2px solid var(--accent);outline-offset:2px}
@media(max-width:359px){.theme-picker .theme-grid{gap:6px}.theme-picker .palette-name{font-size:10px}}
@media(max-height:340px){.theme-picker .theme-choice{gap:3px}}
</style>
