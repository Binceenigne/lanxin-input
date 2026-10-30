<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { native, send, state } from '../state'
import { demoDefinition, demoFeature } from '../demos'
import { appDemoFeatures, isAppDemo, type AppDemoFeature } from '../app-demos'
import AppFeatureDemo from './AppFeatureDemo.vue'
import UiIcon from './UiIcon.vue'
const props=withDefaults(defineProps<{kind?:string;inline?:boolean}>(),{kind:'completion',inline:false})
const pending=ref(false),owned=ref(''),startStatus=ref('')
const appKind=ref<AppDemoFeature|null>(null),appRef=ref<InstanceType<typeof AppFeatureDemo>|null>(null),appPlaying=ref(false),appProgress=ref({index:0,count:0,status:''})
let playRevision=0,allAppsStarted=false,awaitingNativeStart=false
const feature=computed(()=>demoFeature(props.kind))
const copy=computed(()=>demoDefinition(feature.value))
const localFeature=computed(()=>isAppDemo(feature.value)?feature.value:undefined)
const activeNative=computed(()=>owned.value===feature.value&&!!state.value?.nativeTour?.active&&state.value.nativeTour.feature===feature.value)
const playing=computed(()=>pending.value||activeNative.value||appPlaying.value)
const current=computed(()=>state.value?.nativeTour?.feature===feature.value?state.value.nativeTour:undefined)
const stepCount=computed(()=>Math.max(0,current.value?.stepCount??0)),stepIndex=computed(()=>Math.min(stepCount.value,Math.max(0,current.value?.stepIndex??0)))
function stop(){playRevision++;appRef.value?.stop();appPlaying.value=false;appKind.value=null;allAppsStarted=false;awaitingNativeStart=false;if(owned.value)send('nativeTour',{feature:owned.value,step:'stop'});owned.value='';pending.value=false}
function play(){stop();startStatus.value=current.value?.status??'';if(send('nativeTour',{feature:feature.value,step:'play'})){owned.value=feature.value;pending.value=true;awaitingNativeStart=true}}
async function playAllApps(revision:number){
 allAppsStarted=true;appPlaying.value=true
 for(const kind of appDemoFeatures){
  if(revision!==playRevision)return
  appKind.value=kind;await nextTick()
  if(revision!==playRevision||!await appRef.value?.play()){appPlaying.value=false;return}
 }
 if(revision===playRevision)appPlaying.value=false
}
watch(()=>state.value?.nativeTour,tour=>{
 if(tour?.feature!==owned.value)return
 if(tour.active)awaitingNativeStart=false
 if(tour.active||tour.status!==startStatus.value)pending.value=false
 if(feature.value==='all'&&!awaitingNativeStart&&tour.completed&&!tour.active&&!allAppsStarted&&(tour.stepCount??0)>0&&tour.stepIndex===tour.stepCount)void playAllApps(playRevision)
},{deep:true})
watch(()=>props.kind,stop)
onBeforeUnmount(stop)
</script>
<template>
 <section class="feature-tour" :class="{'is-inline':inline}" :data-demo-feature="feature" :aria-label="`${copy.title}使用说明`">
  <div class="tour-example">
   <div class="tour-example-label"><UiIcon :name="copy.icon" :size="17"/><span>预设演示 · 不联网 · 仅本 App 测试框</span></div>
   <p class="tour-before">{{ copy.before }}</p>
   <p class="tour-after" :class="{'tour-ghost':feature==='completion'}"><UiIcon v-if="feature!=='completion'" name="sparkles" :size="15"/>{{ copy.after }}</p>
   <small>AI 文案为明确标示的示例；真实拼音候选仍来自本机引擎。不录音、不截图，也不模拟语音或手写识别结果。</small>
  </div>
  <ol class="tour-steps"><li v-for="(line,index) in copy.steps" :key="line"><span>{{ String(index+1).padStart(2,'0') }}</span><p>{{ line }}</p></li></ol>
  <details class="tour-coverage"><summary>这次会演示哪些操作</summary><ul><li v-for="control in copy.controls" :key="control">{{ control }}</li></ul></details>
  <AppFeatureDemo v-if="localFeature" :kind="localFeature"/>
  <div v-else class="tour-real">
   <div><strong>看一遍完整操作</strong><p>App 自动在自己的测试框中播放真实控件操作，可以随时停止。</p></div>
   <button v-if="!playing" class="button secondary" :disabled="!native" @click="play"><UiIcon name="play" :size="18"/>{{ current?.completed?'再看一遍':'播放完整演示' }}</button>
   <button v-else class="button secondary" @click="stop"><UiIcon name="stop" :size="17"/>停止演示</button>
   <div v-if="owned&&stepCount>0" class="tour-step-progress"><div role="progressbar" :aria-valuenow="stepIndex" :aria-valuemin="0" :aria-valuemax="stepCount" aria-label="原生演示步骤"><i :style="{transform:`scaleX(${stepIndex/stepCount})`}"></i></div><span>{{ stepIndex }} / {{ stepCount }}</span></div>
   <p v-if="pending||current?.status" class="tour-native-status" role="status">{{ pending?'等待本机开始演示…':current?.status }}</p>
   <template v-if="appKind"><AppFeatureDemo :key="appKind" ref="appRef" :kind="appKind" managed @progress="appProgress=$event"/><p class="tour-native-status" role="status">{{ appProgress.status }}</p><span class="app-demo-count">本地预设已操作 {{ appProgress.index }} / {{ appProgress.count }} 步</span></template>
  </div>
 </section>
</template>
