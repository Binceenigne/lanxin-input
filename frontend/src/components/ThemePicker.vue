<script setup lang="ts">
import { computed } from 'vue'
import { native, prefs, setPref, state } from '../state'
import { themes as referenceThemes } from '../data/palettes'
import UiIcon from './UiIcon.vue'
const props = defineProps<{ compact?: boolean }>()
const themes = computed(() => state.value?.themes.length ? state.value.themes : referenceThemes.map(t => ({ id:t.id,title:t.name,dark:t.mode==='dark',colors:{canvas:t.bg,label:t.text,accent:t.accent,fill:t.surface,candidate:t.soft} })))
const backgroundActive=computed(()=>!!(state.value?.backgroundConfigured&&prefs.backgroundEnabled))
function selected(id: string, dark: boolean) {
  if(prefs.colorMode==='system')return prefs[dark?'themeDark':'themeLight']===id
  if(prefs.colorMode==='light'||prefs.colorMode==='dark')return (prefs.colorMode==='dark')===dark&&prefs[dark?'themeDark':'themeLight']===id
  return prefs.theme===id
}
function choose(id: string, dark: boolean) {
  if (backgroundActive.value) return
  if (prefs.colorMode === 'system') setPref(dark ? 'themeDark' : 'themeLight', id)
  else {if(prefs.colorMode!=='custom')setPref('colorMode','custom');setPref('theme', id)}
}
</script>
<template>
  <div class="theme-picker" :class="{compact:props.compact}" :data-texture="prefs.texture">
    <div v-for="dark in [false,true]" :key="String(dark)" class="theme-group">
      <div class="theme-group-label"><UiIcon :name="dark?'moon':'sun'" :size="16"/><span>{{ dark?'深色 · 夜幕之间':'浅色 · 日光之下' }}</span><span class="theme-line"></span></div>
      <div class="theme-grid">
        <button v-for="theme in themes.filter(t=>!!t.dark===dark)" :key="theme.id" class="theme-choice" :class="{selected:selected(theme.id,dark)}" :aria-pressed="selected(theme.id,dark)" :disabled="!native || backgroundActive" @click="choose(theme.id,dark)">
          <span class="theme-miniature" :style="{'--sample-bg':theme.colors.canvas,'--sample-text':theme.colors.label,'--sample-accent':theme.colors.accent,'--sample-surface':theme.colors.fill,'--sample-tint':theme.colors.candidate}"><span class="theme-letter">Aa<span>蓝</span></span><span class="theme-mini-keys"><i v-for="i in 6" :key="i"></i></span><span v-if="selected(theme.id,dark)" class="theme-selected"><UiIcon name="check" :size="14"/></span></span><span class="theme-name">{{ theme.title }}</span>
        </button>
      </div>
    </div>
  </div>
</template>
