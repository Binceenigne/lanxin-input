<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { native, send, state } from '../state'
import { demoFeature } from '../demos'
import { demoGuide } from '../demo-guides'
import { appDemoFeatures, isAppDemo, type AppDemoFeature } from '../app-demos'
import AppFeatureDemo from './AppFeatureDemo.vue'
import UiIcon from './UiIcon.vue'
import DemoStepCaption from './DemoStepCaption.vue'
const props=withDefaults(defineProps<{kind?:string;inline?:boolean}>(),{kind:'completion',inline:false})
const root=ref<HTMLElement|null>(null)
const captionHost=computed(()=>root.value?.closest('dialog')?.querySelector<HTMLElement>(':scope > [data-demo-caption-host]')??null)
const pending=ref(false),owned=ref(''),startStatus=ref('')
const appKind=ref<AppDemoFeature|null>(null),appRef=ref<InstanceType<typeof AppFeatureDemo>|null>(null),appPlaying=ref(false),appProgress=ref({index:0,count:0,status:''})
let playRevision=0,allAppsStarted=false,awaitingNativeStart=false
const feature=computed(()=>demoFeature(props.kind))
const guide=computed(()=>demoGuide(feature.value))
const hasPlayed=ref(false)
const canPlay=computed(()=>!!localFeature.value||native.value)
const actionLabel=computed(()=>playing.value?'停止演示':hasPlayed.value?'再看一遍':'观看演示')
const localFeature=computed(()=>isAppDemo(feature.value)?feature.value:undefined)
const activeNative=computed(()=>owned.value===feature.value&&!!state.value?.nativeTour?.active&&state.value.nativeTour.feature===feature.value)
const playing=computed(()=>pending.value||activeNative.value||appPlaying.value)
const current=computed(()=>state.value?.nativeTour?.feature===feature.value?state.value.nativeTour:undefined)
const stepCount=computed(()=>Math.max(0,current.value?.stepCount??0)),stepIndex=computed(()=>Math.min(stepCount.value,Math.max(0,current.value?.stepIndex??0)))
function stop(notifyNative=true){playRevision++;appRef.value?.stop();appPlaying.value=false;appKind.value=null;allAppsStarted=false;awaitingNativeStart=false;if(notifyNative&&owned.value)send('nativeTour',{feature:owned.value,step:'stop'});owned.value='';pending.value=false}
async function play(){
 // The native play command already cancels the previous generation. Sending a
 // separate stop would hide/blur the editor immediately before restarting it.
 stop(false);hasPlayed.value=true
 if(localFeature.value){
  const revision=playRevision;appKind.value=localFeature.value;appPlaying.value=true;await nextTick()
  const result=await appRef.value?.play();if(revision===playRevision)appPlaying.value=false
  return result
 }
 startStatus.value=current.value?.status??''
 if(send('nativeTour',{feature:feature.value,step:'play'})){owned.value=feature.value;pending.value=true;awaitingNativeStart=true}
}
function toggle(){if(playing.value)stop();else void play()}
async function playAllApps(revision:number){
 allAppsStarted=true;appPlaying.value=true
 for(const kind of appDemoFeatures){
  if(revision!==playRevision)return
  appKind.value=kind;await nextTick()
  if(revision!==playRevision)return
  const completed=await appRef.value?.play()
  if(revision!==playRevision)return
  if(!completed){appPlaying.value=false;return}
 }
 if(revision===playRevision)appPlaying.value=false
}
watch(()=>state.value?.nativeTour,tour=>{
 if(tour?.feature!==owned.value)return
 if(tour.active)awaitingNativeStart=false
 if(tour.active||tour.status!==startStatus.value)pending.value=false
 if(feature.value==='all'&&!awaitingNativeStart&&tour.completed&&!tour.active&&!allAppsStarted&&(tour.stepCount??0)>0&&tour.stepIndex===tour.stepCount)void playAllApps(playRevision)
},{deep:true})
watch(()=>props.kind,()=>{stop();hasPlayed.value=false})
watch(activeNative,async active=>{if(active&&props.inline){await nextTick();root.value?.scrollIntoView({block:'start',behavior:'instant'})}})
onBeforeUnmount(stop)
defineExpose({toggle,stop,playing,canPlay,actionLabel})
</script>
<template>
 <section ref="root" class="feature-tour" :class="{'is-inline':inline}" :data-demo-feature="feature" :aria-label="`${feature}使用说明`">
  <Teleport :to="captionHost??'body'" :disabled="!captionHost"><DemoStepCaption v-if="playing&&!appKind" :active="playing" :kind="feature" :message="pending?'正在准备本机键盘，接下来会自动操作。':current?.stepMessage||'正在准备本机键盘，接下来会自动操作。'" :index="stepIndex+1" :count="pending?0:stepCount" :started-at="pending?0:current?.stepStartedAt??0" :duration-ms="pending?0:current?.stepDurationMs??0" :phase="pending?'':current?.stepPhase??''"/></Teleport>
  <template v-if="!playing"><p class="tour-intro">{{ guide.intro }}</p><ol class="tour-steps"><li v-for="(line,index) in guide.steps" :key="line"><span>{{ String(index+1).padStart(2,'0') }}</span><p>{{ line }}</p></li></ol></template>
  <div class="tour-playback-state">
   <p class="tour-scope">预设演示 · 不联网 · 不录音 · 不截图</p>
   <div v-if="owned&&stepCount>0" class="tour-step-progress"><div role="progressbar" :aria-valuenow="stepIndex" :aria-valuemin="0" :aria-valuemax="stepCount" aria-label="原生演示步骤"><i :style="{transform:`scaleX(${stepIndex/stepCount})`}"></i></div><span>{{ stepIndex }} / {{ stepCount }}</span></div>
   <p v-if="hasPlayed&&!playing&&current?.status&&!localFeature" class="tour-native-status" role="status">{{ current?.status }}</p>
   <template v-if="appKind"><AppFeatureDemo :key="appKind" ref="appRef" :kind="appKind" managed @progress="appProgress=$event"/><p v-if="!appPlaying" class="tour-native-status" role="status">{{ appProgress.status }}</p></template>
  </div>
  <footer v-if="inline" class="tour-inline-actions"><button class="button secondary" data-demo-play :disabled="!canPlay" @click="toggle"><UiIcon :name="playing?'stop':'play'" :size="17"/>{{ actionLabel }}</button></footer>
 </section>
</template>
