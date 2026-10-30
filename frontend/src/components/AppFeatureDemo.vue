<script setup lang="ts">
import {computed,nextTick,onBeforeUnmount,ref,watch} from 'vue'
import {prefs,state} from '../state'
import {appDemoSteps,keywordExample,themeExample,type AppDemoFeature} from '../app-demos'
import UiIcon from './UiIcon.vue'
const props=defineProps<{kind:AppDemoFeature;managed?:boolean}>()
const emit=defineEmits<{progress:[value:{active:boolean;completed:boolean;index:number;count:number;status:string}]}>()
const root=ref<HTMLElement|null>(null),running=ref(false),completed=ref(false),index=ref(0),status=ref('')
const source=ref(false),suggestion=ref(false),keywords=ref(''),intention=ref(''),palette=ref(false),refine=ref(false),accent=ref(themeExample.colors.accent),name=ref(''),applied=ref(false)
const count=computed(()=>appDemoSteps[props.kind].length),reduced=computed(()=>!!state.value?.reduceMotion||!prefs.animations)
let revision=0,animation:Animation|undefined
function publish(){emit('progress',{active:running.value,completed:completed.value,index:index.value,count:count.value,status:status.value})}
function reset(){source.value=false;suggestion.value=false;keywords.value='';intention.value='';palette.value=false;refine.value=false;accent.value=themeExample.colors.accent;name.value='';applied.value=false;index.value=0;completed.value=false}
function stop(){revision++;animation?.cancel();animation=undefined;if(running.value){running.value=false;status.value='已停止本地预设演示';publish()}}
async function play(){
 stop();reset();const current=++revision;running.value=true;status.value='开始本地预设教学';publish();await nextTick()
 for(const step of appDemoSteps[props.kind]){
  if(current!==revision)return false
  const target=root.value?.querySelector<HTMLElement>(`[data-app-demo-control="${step.target}"]`)
  if(!target){running.value=false;status.value='预设控件未就绪，未继续播放';publish();return false}
  status.value=step.status;publish();target.scrollIntoView({block:'nearest',behavior:'instant'})
  if(!reduced.value){animation=target.animate([{outline:'2px solid transparent',outlineOffset:'3px'},{outline:'2px solid var(--accent)',outlineOffset:'3px'},{outline:'2px solid transparent',outlineOffset:'3px'}],{duration:650,easing:'ease-in-out'});await animation.finished.catch(()=>{})}
  else await nextTick()
  if(current!==revision)return false
  if(step.action==='click')target.click()
  else {const field=target as HTMLInputElement|HTMLTextAreaElement;field.value=step.value??'';field.dispatchEvent(new Event('input',{bubbles:true}));field.dispatchEvent(new Event('change',{bubbles:true}))}
  await nextTick();if(current!==revision)return false;index.value++;publish()
 }
 running.value=false;completed.value=true;status.value='本地预设流程已完成；没有联网或保存设置';publish();return true
}
watch(()=>props.kind,()=>{stop();reset()})
onBeforeUnmount(stop)
defineExpose({play,stop})
</script>
<template>
 <section ref="root" class="app-feature-demo" :class="{'is-playing':running}" :data-app-demo="kind" :aria-busy="running">
  <p class="app-demo-note"><UiIcon name="shield" :size="16"/>本地预设教学 · 不联网 · 不保存真实设置</p>
  <p class="app-demo-caption">这里的控件与内容用于说明操作。真实页面仍需你的服务授权，预设结果不代表模型已生成。</p>
  <div v-if="kind==='domain_keywords'" class="app-demo-workbench">
   <button class="button secondary" data-app-demo-control="source" @click="source=true">查看示例词条</button>
   <div v-if="source" class="app-demo-words"><span v-for="word in keywordExample.words" :key="word">{{ word }}</span></div>
   <button v-if="source" class="button secondary" data-app-demo-control="suggest" @click="suggestion=true">展示预设整理建议</button>
   <div v-if="suggestion" class="app-demo-result"><span class="eyebrow">预设建议</span><p>{{ keywordExample.suggestion }}</p><button class="text-button" data-app-demo-control="adopt" @click="keywords=keywordExample.suggestion">采用到本演示<UiIcon name="check" :size="16"/></button></div>
   <label v-if="suggestion" class="app-demo-field">本演示的领域关键词<textarea v-model="keywords" data-app-demo-control="keywords" rows="3" spellcheck="false"/></label>
  </div>
  <div v-else class="app-demo-workbench">
   <label class="app-demo-field">本演示的意象<textarea v-model="intention" data-app-demo-control="intention" rows="2" spellcheck="false"/></label>
   <button class="button secondary" data-app-demo-control="generate" @click="palette=true">展示预设配色</button>
   <div v-if="palette" class="app-demo-result app-demo-palette" :class="{'is-applied':applied}" :style="{'--demo-canvas':themeExample.colors.canvas,'--demo-accent':accent}"><span class="eyebrow">{{ applied?'已应用到本演示':'预设配色预览' }}</span><strong>{{ name||'未命名预设' }}</strong><div class="app-demo-swatches"><i v-for="(color,slot) in themeExample.colors" :key="slot" :style="{background:slot==='accent'?accent:color}"/></div><p>{{ applied?'仅此预览更新，真实键盘主题没有改变。':'这是一组固定配色，不是服务生成结果。' }}</p></div>
   <button v-if="palette" class="text-button" data-app-demo-control="refine" @click="refine=true">微调这组预设<UiIcon name="sliders" :size="16"/></button>
   <div v-if="refine" class="app-demo-refine"><label class="app-demo-field">强调色<input v-model="accent" data-app-demo-control="accent" type="color"></label><label class="app-demo-field">预设名称<input v-model="name" data-app-demo-control="name" maxlength="40"></label></div>
   <button v-if="palette" class="button secondary" data-app-demo-control="apply" @click="applied=true">应用到本演示预览<UiIcon name="check" :size="16"/></button>
  </div>
  <div v-if="!managed" class="app-demo-playback"><button v-if="!running" class="button secondary" @click="play"><UiIcon name="play" :size="18"/>{{ completed?'重播本地预设':'播放完整预设流程' }}</button><button v-else class="button secondary" @click="stop"><UiIcon name="stop" :size="17"/>停止演示</button><p v-if="status" class="tour-native-status" role="status">{{ status }}</p><span v-if="running||completed" class="app-demo-count">已操作 {{ index }} / {{ count }} 步</span></div>
 </section>
</template>
