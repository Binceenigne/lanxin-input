<script setup lang="ts">
import {computed,nextTick,onBeforeUnmount,ref,watch} from 'vue'
import {prefs,state} from '../state'
import {appDemoSteps,keywordExample,themeExample,type AppDemoFeature} from '../app-demos'
import UiIcon from './UiIcon.vue'
import ColorControl from './ColorControl.vue'
import DemoStepCaption from './DemoStepCaption.vue'
import pointerAsset from '../../../app/src/main/assets/icons/pointer.svg?url'
const props=defineProps<{kind:AppDemoFeature;managed?:boolean}>()
const emit=defineEmits<{progress:[value:{active:boolean;completed:boolean;index:number;count:number;status:string}]}>()
const root=ref<HTMLElement|null>(null),running=ref(false),completed=ref(false),index=ref(0),status=ref('')
const pointerHost=ref<HTMLElement|null>(null),pointerAt=ref({left:0,top:0})
const startedAt=ref(0),durationMs=ref(0),phase=ref('action'),captionDialog=ref<HTMLElement|null>(null)
const captionHost=computed(()=>(captionDialog.value??root.value?.closest('dialog'))?.querySelector<HTMLElement>(':scope > [data-demo-caption-host]')??null)
const source=ref(false),suggestion=ref(false),keywords=ref(''),intention=ref(''),palette=ref(false),refine=ref(false),accent=ref(themeExample.colors.accent),name=ref(''),applied=ref(false)
const count=computed(()=>appDemoSteps[props.kind].length),reduced=computed(()=>!!state.value?.reduceMotion||!prefs.animations)
let revision=0,animation:Animation|undefined
function publish(){emit('progress',{active:running.value,completed:completed.value,index:index.value,count:count.value,status:status.value})}
function reset(){source.value=false;suggestion.value=false;keywords.value='';intention.value='';palette.value=false;refine.value=false;accent.value=themeExample.colors.accent;name.value='';applied.value=false;index.value=0;completed.value=false}
function reveal(target:HTMLElement){
 // scrollIntoView also scrolls the dialog itself, hiding its fixed explanation.
 // Reveal controls inside the work area without moving the window or header.
 const boundary=target.closest('dialog')??root.value?.closest('.setup-stage')
 for(let parent=target.parentElement;parent&&parent!==boundary;parent=parent.parentElement){
  if(!/auto|scroll/.test(getComputedStyle(parent).overflowY))continue
  const box=parent.getBoundingClientRect(),at=target.getBoundingClientRect()
  if(at.bottom>box.bottom-8)parent.scrollTop+=at.bottom-box.bottom+8
  else if(at.top<box.top+8)parent.scrollTop-=box.top-at.top+8
 }
}
function stop(){revision++;animation?.cancel();animation=undefined;pointerHost.value=null;captionDialog.value=null;if(running.value){running.value=false;status.value='已停止本地预设演示';publish()}}
async function play(){
 stop();reset();const current=++revision;running.value=true;status.value='开始本地预设教学';publish();await nextTick()
 for(const [at,step] of appDemoSteps[props.kind].entries()){
  if(current!==revision)return false
  let target:HTMLElement|null|undefined
  for(let frame=0;frame<30;frame++){
   target=step.global?document.querySelector<HTMLElement>(`dialog[open] [${step.target}]`):step.target==='accent'?root.value?.querySelector<HTMLElement>('[data-app-demo-control="accent"] [data-color-control]'):root.value?.querySelector<HTMLElement>(`[data-app-demo-control="${step.target}"]`)
   if(target?.isConnected&&target.getClientRects().length&&!(target instanceof HTMLButtonElement&&target.disabled))break
   target=null;await nextTick();await new Promise<void>(resolve=>requestAnimationFrame(()=>resolve()))
   if(current!==revision)return false
  }
  if(!target){running.value=false;status.value='预设控件未就绪，未继续播放';publish();return false}
  index.value=at+1;status.value=step.status;startedAt.value=Date.now();durationMs.value=1800;phase.value='action';publish();reveal(target)
  const host=target.closest<HTMLElement>('dialog')??root.value!
  captionDialog.value=host.closest('dialog')
  const bounds=target.getBoundingClientRect(),hostBounds=host.getBoundingClientRect()
  pointerHost.value=host;pointerAt.value={left:bounds.left-hostBounds.left+bounds.width/2-12,top:bounds.top-hostBounds.top+bounds.height/2-3}
  await nextTick()
  const frames=reduced.value?[{outline:'2px solid var(--accent)',outlineOffset:'3px'},{outline:'2px solid var(--accent)',outlineOffset:'3px'}]:[{outline:'2px solid transparent',outlineOffset:'3px'},{outline:'2px solid var(--accent)',outlineOffset:'3px'},{outline:'2px solid transparent',outlineOffset:'3px'}]
  animation=target.animate(frames,{duration:1800,easing:reduced.value?'linear':'ease-in-out'});await animation.finished.catch(()=>{})
  if(current!==revision)return false
  if(step.action==='click')target.click()
  else {const field=target as HTMLInputElement|HTMLTextAreaElement;field.value=step.value??'';field.dispatchEvent(new Event('input',{bubbles:true}));field.dispatchEvent(new Event('change',{bubbles:true}))}
  // showModal/close run in BaseModal's nextTick watcher. The explanation must
  // follow the top layer during the resulting observation dwell, too.
  await nextTick();await nextTick();if(current!==revision)return false
  const top=Array.from(document.querySelectorAll<HTMLElement>('dialog[open]')).at(-1)??null
  captionDialog.value=top
  if(top!==host)pointerHost.value=null
  startedAt.value=Date.now();durationMs.value=1200;phase.value='observe';publish()
  await new Promise(resolve=>setTimeout(resolve,1200));if(current!==revision)return false
 }
 pointerHost.value=null;running.value=false;completed.value=true;status.value='本地预设流程已完成；没有联网或保存设置';publish();return true
}
watch(()=>props.kind,()=>{stop();reset()})
onBeforeUnmount(stop)
defineExpose({play,stop})
</script>
<template>
 <section ref="root" class="app-feature-demo" :class="{'is-playing':running}" :data-app-demo="kind" :aria-busy="running">
  <Teleport :to="captionHost??'body'" :disabled="!captionHost"><DemoStepCaption :active="running" :message="status" :index="index" :count="count" :started-at="startedAt" :duration-ms="durationMs" :phase="phase" :kind="kind"/></Teleport>
  <p class="app-demo-note">预设操作区 · 不保存真实设置</p>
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
   <div v-if="refine" class="app-demo-refine"><div class="app-demo-field" data-app-demo-control="accent"><ColorControl v-model="accent" label="强调色"/></div><label class="app-demo-field">预设名称<input v-model="name" data-app-demo-control="name" maxlength="40"></label></div>
   <button v-if="palette" class="button secondary" data-app-demo-control="apply" @click="applied=true">应用到本演示预览<UiIcon name="check" :size="16"/></button>
  </div>

 </section>
 <Teleport v-if="pointerHost" :to="pointerHost"><img class="app-demo-pointer" :src="pointerAsset" alt="" aria-hidden="true" :style="{left:`${pointerAt.left}px`,top:`${pointerAt.top}px`}"></Teleport>
</template>
