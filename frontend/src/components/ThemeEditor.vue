<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { native, prefs, send, state } from '../state'
import UiIcon from './UiIcon.vue'
import { keyboardColorSlots } from '../data/keyboardTheme.js'
const props = defineProps<{ ai?: boolean; fromBackground?: boolean }>()
const emit = defineEmits(['close'])
const activeTheme = computed(()=>{
  const mode=String(prefs.colorMode),dark=mode==='dark'||(mode==='system'&&state.value?.darkSystem)
  const id=mode==='custom'?prefs.theme:prefs[dark?'themeDark':'themeLight']
  return state.value?.themes.find(t=>t.id===id)??state.value?.themes[0]
})
const colors = ref<Record<string,string>>(Object.fromEntries(keyboardColorSlots.map(slot=>[slot.key,String(prefs[`color.${activeTheme.value?.id}.${slot.key}`]||activeTheme.value?.colors[slot.key]||'#000000')])) )
const name = ref('我的配色'), dark = ref(!!activeTheme.value?.dark), intention = ref('')
const canGenerate = computed(()=>native.value&&prefs.aiConsent&&!prefs.private&&state.value?.apiKeyConfigured&&String(prefs.aiApps).split(/\s+/).includes('me.djyx.modularime')&&!String(prefs.excludedApps).split(/\s+/).includes('me.djyx.modularime'))
const colorError = ref(''),saving=ref(false),saveRequest=ref('')
function preview() { if (keyboardColorSlots.every(s=>/^#[0-9a-f]{6}$/i.test(colors.value[s.key]??''))) send('previewTheme',{name:name.value,dark:dark.value,colors:colors.value,fromBackground:!!props.fromBackground}) }
watch(colors,preview,{deep:true})
watch(dark,preview)
watch(()=>state.value?.themeGeneration?.revision,()=>{
  const result=state.value?.themeGeneration?.result
  if (result) {colors.value={...result.colors};name.value=result.name;dark.value=result.dark;preview()}
})
watch(()=>state.value?.lastOperation,operation=>{
  if(!operation||operation.id!==saveRequest.value)return
  saving.value=false;saveRequest.value=''
  if(operation.success)emit('close')
  else colorError.value=operation.message
})
function save() {
  if (!name.value.trim()) {colorError.value='请给配色取一个名字';return}
  if (!keyboardColorSlots.every(s=>/^#[0-9a-f]{6}$/i.test(colors.value[s.key]??''))) {colorError.value='请填写八种有效的 #RRGGBB 颜色';return}
  saveRequest.value=`theme-${Date.now()}-${Math.random().toString(36).slice(2,8)}`
  saving.value=send('saveTheme',{name:name.value.trim(),dark:dark.value,colors:colors.value,fromBackground:!!props.fromBackground,requestId:saveRequest.value})
}
onBeforeUnmount(()=>{send('cancelThemePreview');if(props.ai)send('cancelThemeGeneration')})
</script>
<template>
  <section class="studio-subpage" aria-label="自定义配色编辑器">
    <header class="studio-subpage-heading"><button class="settings-back" @click="emit('close')"><UiIcon name="arrow-left" :size="18"/>返回配色</button><h2>{{ ai?'万象主题':'自定义八色' }}</h2></header>
    <template v-if="ai"><label class="setting-label" for="theme-intention">写下一个意象</label><textarea id="theme-intention" v-model="intention" maxlength="160" rows="2" placeholder="深海、马卡龙、黑客帝国…" :disabled="!native || state?.themeGeneration?.busy"></textarea><p class="row-description">{{ fromBackground ? '仅发送意象与本机提取的背景平均色、底部平均色，不上传照片。' : '仅发送这里的意象词。' }}使用已配置的 DeepSeek Flash 生成名称、明暗与八色，先在真实键盘预览。</p><p v-if="!canGenerate" class="inline-state">请在「设置 → AI 能力」开启云授权、允许蓝心应用并配置密钥；私密输入期间不联网。</p><div class="inline-actions"><button class="button primary" :disabled="!canGenerate || !intention.trim() || state?.themeGeneration?.busy" @click="send('generateTheme',{intention:intention.trim(),fromBackground:!!props.fromBackground})"><UiIcon name="sparkles" :size="17"/>{{ state?.themeGeneration?.busy?'正在生成…':'生成配色' }}</button><button v-if="state?.themeGeneration?.busy" class="button secondary" @click="send('cancelThemeGeneration')">停止</button></div><p v-if="state?.themeGeneration?.status" role="status" class="inline-state">{{ state.themeGeneration.status }}</p></template>
    <div class="theme-editor-meta"><label>配色名称<input v-model="name" maxlength="40" :disabled="!native" placeholder="给喜欢的颜色取个名字"></label><div class="settings-segments" role="group" aria-label="配色明暗"><button :aria-pressed="!dark" :class="{selected:!dark}" @click="dark=false"><UiIcon name="sun" :size="16"/>浅色</button><button :aria-pressed="dark" :class="{selected:dark}" @click="dark=true"><UiIcon name="moon" :size="16"/>深色</button></div></div>
    <div class="eight-colors"><label v-for="slot in keyboardColorSlots" :key="slot.key" class="color-slot"><input v-model="colors[slot.key]" type="color" :aria-label="slot.label" :disabled="!native"><span><strong>{{ slot.label }}</strong><input v-model="colors[slot.key]" :aria-label="`${slot.label}十六进制`" maxlength="7" :disabled="!native" spellcheck="false"></span></label></div>
    <p v-if="colorError" role="alert" class="inline-state">{{ colorError }}</p><button class="button primary" :disabled="!native || saving || state?.themeGeneration?.busy || !!(state?.backgroundConfigured && prefs.backgroundEnabled && !props.fromBackground)" @click="save">{{ saving?'正在保存…':'命名保存并应用' }}<UiIcon name="check" :size="17"/></button>
  </section>
</template>
