<script setup lang="ts">
import { computed,onBeforeUnmount,ref,watch } from 'vue'
import { native,prefs,send,state } from '../state'
import { navigate } from '../workspace'
import UiIcon from './UiIcon.vue'
import FeatureHelp from './FeatureHelp.vue'
import ColorControl from './ColorControl.vue'
import { aiServiceConfigured } from '../ai'
import { keyboardColorSlots } from '../data/keyboardTheme.js'
import { currentGeneratedTheme,normalizedThemeIntention,validThemeColors } from '../theme-flow'
import '../theme-editor.css'
const props=defineProps<{ai?:boolean;fromBackground?:boolean;themeId?:string}>(),emit=defineEmits(['close'])
const activeTheme=computed(()=>{
 if(props.themeId)return state.value?.themes.find(theme=>theme.id===props.themeId)
 const mode=String(prefs.colorMode),isDark=mode==='dark'||(mode==='system'&&state.value?.darkSystem)
 const id=mode==='custom'?prefs.theme:prefs[isDark?'themeDark':'themeLight']
 return state.value?.themes.find(theme=>theme.id===id)??state.value?.themes[0]
})
const colors=ref<Record<string,string>>(Object.fromEntries(keyboardColorSlots.map(slot=>[slot.key,String(prefs[`color.${activeTheme.value?.id}.${slot.key}`]||activeTheme.value?.colors[slot.key]||'#000000')])) )
const name=ref(props.themeId?activeTheme.value?.title??'我的配色':'我的配色'),dark=ref(!!activeTheme.value?.dark),intention=ref('')
const phase=ref<'idea'|'generating'|'refine'>(props.ai?'idea':'refine'),hasGenerated=ref(false),editing=ref(!props.ai)
const requested=ref(false),seenBusy=ref(false),startRevision=ref(-1),startStatus=ref(''),generationError=ref('')
const colorError=ref(''),saving=ref(false),saveRequest=ref('')
const generationBlockReason=computed(()=>{
 if(!native.value)return '请在蓝心应用中连接本机设置。'
 if(!aiServiceConfigured(prefs.apiBase,prefs.model,!!state.value?.apiKeyConfigured))return '请先配置服务地址、模型与密钥。配置完成后默认允许蓝心自用。'
 if(prefs.private)return '私密输入期间不联网，请先关闭私密输入。'
 if(String(prefs.excludedApps).split(/\s+/).includes('me.djyx.modularime'))return '蓝心已列入停用应用，请先从停用列表移除。'
 if(!prefs.aiConsent)return 'AI 服务已配置，请开启云端总授权后生成。'
 if(!String(prefs.aiApps).split(/\s+/).includes('me.djyx.modularime'))return '蓝心的自用授权已关闭，请在应用授权中允许。'
 return ''
})
const canGenerate=computed(()=>!generationBlockReason.value)
const canApply=computed(()=>native.value&&!saving.value&&!requested.value&&!state.value?.themeGeneration?.busy&&(!props.ai||hasGenerated.value)&&validThemeColors(colors.value)&&!(state.value?.backgroundConfigured&&prefs.backgroundEnabled&&!props.fromBackground&&!props.themeId))
const journey=computed(()=>phase.value==='idea'?0:phase.value==='generating'?1:2)
function preview(){if(validThemeColors(colors.value))send('previewTheme',{name:name.value,dark:dark.value,colors:colors.value,fromBackground:!!props.fromBackground})}
watch([colors,dark],preview,{deep:true})
watch(()=>state.value?.themeGeneration,generation=>{
 if(!requested.value||!generation)return
 if(generation.busy){seenBusy.value=true;return}
 if(currentGeneratedTheme(generation.result,generation.revision,startRevision.value)){
  requested.value=false;hasGenerated.value=true;colors.value={...generation.result.colors};name.value=generation.result.name;dark.value=generation.result.dark;phase.value='refine';editing.value=false;generationError.value='';return
 }
 if(seenBusy.value||generation.status!==startStatus.value){requested.value=false;phase.value='idea';generationError.value=generation.status||'这次未能生成配色，请重试。'}
},{deep:true})
watch(()=>state.value?.lastOperation,operation=>{
 if(!operation||operation.id!==saveRequest.value)return
 saving.value=false;saveRequest.value=''
 if(operation.success)emit('close');else colorError.value=operation.message
})
function generate(){
 const idea=normalizedThemeIntention(intention.value)
 if(!canGenerate.value||!idea)return
 startRevision.value=state.value?.themeGeneration?.revision??-1;startStatus.value=state.value?.themeGeneration?.status??'';seenBusy.value=false;generationError.value='';colorError.value=''
 if(send('generateTheme',{intention:idea,fromBackground:!!props.fromBackground})){requested.value=true;phase.value='generating'}
}
function stop(){if(send('cancelThemeGeneration')){requested.value=false;phase.value='idea';generationError.value=''}}
function anotherIdea(){send('cancelThemePreview');phase.value='idea';editing.value=false;generationError.value=''}
function save(){
 if(!canApply.value)return
 if(!name.value.trim()){colorError.value='请给配色取一个名字';editing.value=true;return}
 saveRequest.value=`theme-${Date.now()}-${Math.random().toString(36).slice(2,8)}`
 saving.value=send('saveTheme',{...(props.themeId?{id:props.themeId}:{}),name:name.value.trim(),dark:dark.value,colors:colors.value,fromBackground:!!props.fromBackground,requestId:saveRequest.value})
}
onBeforeUnmount(()=>{send('cancelThemePreview');if(props.ai)send('cancelThemeGeneration')})
</script>
<template>
 <section class="studio-subpage theme-studio" :class="{'is-ai':ai}" aria-label="自定义配色编辑器">
  <header class="studio-subpage-heading"><button class="settings-back" @click="emit('close')"><UiIcon name="arrow-left" :size="18"/>返回配色</button><h2>{{ ai?'万象主题':themeId?'编辑配色':'自定义八色' }}<FeatureHelp v-if="ai" kind="theme_generate"/></h2></header>
  <ol v-if="ai" class="theme-journey" aria-label="配色生成步骤"><li v-for="(step,index) in ['意象','生成','预览与应用']" :key="step" :class="{active:journey===index,done:journey>index}" :aria-current="journey===index?'step':undefined"><span>0{{ index+1 }}</span>{{ step }}</li></ol>
  <section v-if="ai&&phase==='idea'" class="theme-idea-stage">
   <div class="theme-idea-intro"><div><span class="eyebrow">A COLOR FROM A THOUGHT</span><h3>让一个意象，<br>有自己的颜色。</h3></div><div class="theme-idea-art" aria-hidden="true"><i v-for="(slot,index) in keyboardColorSlots.slice(0,4)" :key="slot.key" :style="{'--swatch':colors[slot.key],'--layer':index}"></i></div></div>
   <label class="setting-label" for="theme-intention">想把什么留在指尖？</label><textarea id="theme-intention" v-model="intention" maxlength="160" rows="2" placeholder="例如：雨后森林，清透的绿色与温暖光线" :disabled="!native"></textarea>
   <div class="theme-idea-seeds" aria-label="意象灵感"><button v-for="seed in ['深海','雨后森林','日落胶片','黑客终端']" :key="seed" :disabled="!native" @click="intention=seed">{{ seed }}<UiIcon name="plus" :size="12"/></button></div>
   <p class="theme-network-note"><UiIcon name="shield" :size="15"/>{{ fromBackground?'仅发送意象和背景平均色，照片不会上传。':'只发送你填写的意象，使用已配置的模型服务。' }}</p>
   <div v-if="!canGenerate" class="theme-permission"><p>{{ generationBlockReason }}</p><button class="text-button" @click="navigate('settings',aiServiceConfigured(prefs.apiBase,prefs.model,!!state?.apiKeyConfigured)?'ai':'service')">{{ aiServiceConfigured(prefs.apiBase,prefs.model,!!state?.apiKeyConfigured)?'查看 AI 授权':'配置 AI 服务' }}<UiIcon name="arrow-right" :size="15"/></button></div>
   <p v-if="generationError" class="theme-error" role="alert">{{ generationError }}</p>
  </section>
  <section v-else-if="ai&&phase==='generating'" class="theme-generating-stage" role="status"><div class="theme-generating-mark" aria-hidden="true"><UiIcon name="sparkles" :size="35"/></div><h3>{{ state?.themeGeneration?.busy?'正在生成你的配色':'等待本机服务响应' }}</h3><p>{{ state?.themeGeneration?.busy?state.themeGeneration.status:'请求已提交，结果返回后会自动进入预览。' }}</p><button class="button secondary" @click="stop"><UiIcon name="stop" :size="16"/>停止生成</button></section>
  <section v-else class="theme-refine-stage">
   <div v-if="ai" class="theme-result-card" :class="{dark}" :style="{'--result-canvas':colors.canvas,'--result-text':colors.label,'--result-accent':colors.accent,'--result-fill':colors.fill}"><span class="theme-result-label">YOUR PALETTE</span><h3 :title="name">{{ name }}</h3><div class="theme-result-swatches" aria-label="生成的八色配色"><i v-for="slot in keyboardColorSlots" :key="slot.key" :style="{background:colors[slot.key]}" :title="slot.label"></i></div><p>配色已进入真实键盘预览。</p></div>
   <div v-if="editing" class="theme-refine-fields"><div class="theme-editor-meta"><label>配色名称<input v-model="name" maxlength="40" :disabled="!native||saving" placeholder="给喜欢的颜色取个名字"></label><div class="settings-segments" role="group" aria-label="配色明暗"><button :disabled="!native||saving" :aria-pressed="!dark" :class="{selected:!dark}" @click="dark=false"><UiIcon name="sun" :size="16"/>浅色</button><button :disabled="!native||saving" :aria-pressed="dark" :class="{selected:dark}" @click="dark=true"><UiIcon name="moon" :size="16"/>深色</button></div></div><div class="eight-colors"><div v-for="slot in keyboardColorSlots" :key="slot.key" class="color-slot"><ColorControl v-model="colors[slot.key]" :label="slot.label" :disabled="!native||saving"/><span><strong>{{ slot.label }}</strong><input v-model="colors[slot.key]" :aria-label="`${slot.label}十六进制`" maxlength="7" :disabled="!native||saving" spellcheck="false"></span></div></div></div>
   <p v-if="colorError" class="theme-error" role="alert">{{ colorError }}</p>
  </section>
  <footer v-if="phase!=='generating'" class="theme-editor-actions theme-stage-actions" :class="{'theme-refine-tools':ai&&phase==='refine'}"><template v-if="ai&&phase==='idea'"><button class="button primary" :disabled="!canGenerate||!intention.trim()" @click="generate"><UiIcon name="sparkles" :size="17"/>生成我的配色</button><button v-if="hasGenerated" class="text-button" @click="phase='refine';preview()">返回已有预览</button></template><template v-else><button class="button primary theme-apply" :disabled="!canApply" @click="save">{{ saving?'正在保存…':ai?'应用这套配色':'保存并应用' }}<UiIcon name="check" :size="17"/></button><button v-if="ai" class="text-button" :aria-expanded="editing" @click="editing=!editing"><UiIcon name="sliders" :size="15"/>{{ editing?'收起':'微调' }}</button><button v-if="ai" class="text-button" :disabled="saving" @click="anotherIdea">换个意象</button></template></footer>
 </section>
</template>
