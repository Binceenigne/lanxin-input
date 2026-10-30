<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { native, prefs, send, setPref, state } from '../state'
import { themes as referenceThemes } from '../data/palettes'
import UiIcon from './UiIcon.vue'
import BaseModal from './BaseModal.vue'
const props = defineProps<{ compact?: boolean; manage?: boolean }>()
const emit=defineEmits<{edit:[id:string]}>()
const themes = computed(() => state.value?.themes.length ? state.value.themes : referenceThemes.map(t => ({ id:t.id,title:t.name,dark:t.mode==='dark',colors:{canvas:t.bg,label:t.text,accent:t.accent,fill:t.surface,candidate:t.soft} })))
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
  <div class="theme-picker" :class="{compact:props.compact}" :data-texture="prefs.texture">
    <div v-for="dark in [false,true]" :key="String(dark)" class="theme-group">
      <div class="theme-group-label"><UiIcon :name="dark?'moon':'sun'" :size="16"/><span>{{ dark?'深色 · 夜幕之间':'浅色 · 日光之下' }}</span><span class="theme-line"></span></div>
      <div class="theme-grid">
        <button v-for="theme in themes.filter(t=>!!t.dark===dark)" :key="theme.id" class="theme-choice" :class="{selected:selected(theme.id,dark)}" :aria-pressed="selected(theme.id,dark)" :aria-label="manage&&theme.id.startsWith('custom_')?`${theme.title}，长按或按 Shift F10 编辑、删除`:theme.title" :disabled="!native || (backgroundActive&&!(manage&&theme.id.startsWith('custom_')))" @click="choose(theme.id,dark)" @pointerdown="beginPress(theme.id,$event)" @pointermove="movePress" @pointerup="stopPress" @pointercancel="stopPress" @pointerleave="stopPress" @contextmenu.prevent="openManagement(theme.id)" @keydown.shift.f10.prevent="openManagement(theme.id)">
          <span class="theme-miniature" :style="{'--sample-bg':theme.colors.canvas,'--sample-text':theme.colors.label,'--sample-accent':theme.colors.accent,'--sample-surface':theme.colors.fill,'--sample-tint':theme.colors.candidate}"><span class="theme-letter">Aa<span>蓝</span></span><span class="theme-mini-keys"><i v-for="i in 6" :key="i"></i></span><span v-if="selected(theme.id,dark)" class="theme-selected"><UiIcon name="check" :size="14"/></span></span><span class="theme-name" :title="theme.title">{{ theme.title }}</span>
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
.theme-choice{user-select:none;-webkit-user-select:none;-webkit-touch-callout:none;width:100%}.theme-name{max-width:100%;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
</style>
