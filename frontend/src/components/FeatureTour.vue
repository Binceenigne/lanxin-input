<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { native, send, state } from '../state'
import UiIcon from './UiIcon.vue'
const props=withDefaults(defineProps<{kind?:string;inline?:boolean}>(),{kind:'completion',inline:false})
const pending=ref(false),owned=ref(''),startStatus=ref('')
const copy=computed(()=>({
 completion:{title:'输入补全',icon:'pen',before:'今天想去',after:'湖边走走，看看风景。',steps:['已有文字后，AI 可以给出灰色续写。','点铅笔键采用；长按换一条，退格舍弃。','组合文本模式属于输入框内容；独立预览只在点按采用时写入。']},
 spelling:{title:'拼写建议',icon:'sparkles',before:'qian hou duan lian tiao',after:'前后端联调',steps:['输入拼音或手写，停顿后查看右上角带星建议。','主要参考当前音节，领域关键词帮助消歧。','点建议才采用；继续输入取消旧建议，本地候选栏保持独立。']},
 prediction:{title:'智能联想',icon:'text',before:'今天想去',after:'公园散步',steps:['先输入或选词，把文字真正上屏。','等待后，右上角可以出现下一小段建议。','点按采用；聚焦输入框或接受输入补全不会触发这项联想。']},
 assistant:{title:'AI 键与主动助手',icon:'wand',before:'点击键盘上的 AI 键',after:'回复 · 写作 · 润色 · 翻译',steps:['AI 键根据当前应用场景进入回复或写作。','回复可以主动截取当前画面；写作使用单独的指令输入区。','润色与翻译先预览再采用；生成中可停止，最后由你发送。']},
 gestures:{title:'光标与选择',icon:'hand',before:'拖动光标，停住，再选择',after:'跟手移动 · 按住选择',steps:['在触摸板内小幅拖动，光标跟随手指。','底栏按住不动 400 毫秒，再拖动选区端点。','外圈持续移动默认关闭，开启后才会在外圈连续移动。']},
 } as Record<string,{title:string;icon:string;before:string;after:string;steps:string[]}>)[props.kind]??{title:'功能说明',icon:'info',before:'',after:'',steps:[]})
const feature=computed(()=>({spelling:'spell',prediction:'inline',assistant:'panel',gestures:'gestures'} as Record<string,string>)[props.kind]??'completion')
const activeNative=computed(()=>owned.value===feature.value&&!!state.value?.nativeTour?.active&&state.value.nativeTour.feature===feature.value)
const playing=computed(()=>pending.value||activeNative.value)
const current=computed(()=>state.value?.nativeTour?.feature===feature.value?state.value.nativeTour:undefined)
const stepCount=computed(()=>Math.max(0,current.value?.stepCount??0)),stepIndex=computed(()=>Math.min(stepCount.value,Math.max(0,current.value?.stepIndex??0)))
function stop(){if(owned.value)send('nativeTour',{feature:owned.value,step:'stop'});owned.value='';pending.value=false}
function play(){startStatus.value=current.value?.status??'';if(send('nativeTour',{feature:feature.value,step:'play'})){owned.value=feature.value;pending.value=true}}
watch(()=>state.value?.nativeTour,tour=>{if(tour?.feature===owned.value&&(tour.active||tour.status!==startStatus.value))pending.value=false},{deep:true})
watch(()=>props.kind,stop)
onBeforeUnmount(stop)
</script>
<template><section class="feature-tour" :class="{'is-inline':inline}" :aria-label="`${copy.title}使用说明`"><div class="tour-example"><div class="tour-example-label"><UiIcon :name="copy.icon" :size="17"/><span>预设演示 · 不联网 · 仅本 App 测试框</span></div><p class="tour-before">{{ copy.before }}</p><p class="tour-after" :class="{'tour-ghost':kind==='completion'}"><UiIcon v-if="kind!=='completion'" name="sparkles" :size="15"/>{{ copy.after }}</p><small>AI 文案为明确标示的示例；真实拼音候选仍来自本机引擎，不模拟语音或手写识别结果。</small></div><ol class="tour-steps"><li v-for="(line,index) in copy.steps" :key="line"><span>0{{ index+1 }}</span><p>{{ line }}</p></li></ol><div class="tour-real"><div><strong>看一遍完整操作</strong><p>App 自动在自己的测试框中播放真实控件操作，可以随时停止。</p></div><button v-if="!playing" class="button secondary" :disabled="!native" @click="play"><UiIcon name="play" :size="18"/>{{ current?.completed?'再看一遍':'播放完整演示' }}</button><button v-else class="button secondary" @click="stop"><UiIcon name="stop" :size="17"/>停止演示</button><div v-if="owned&&stepCount>0" class="tour-step-progress"><div role="progressbar" :aria-valuenow="stepIndex" :aria-valuemin="0" :aria-valuemax="stepCount" aria-label="原生演示步骤"><i :style="{transform:`scaleX(${stepIndex/stepCount})`}"></i></div><span>{{ stepIndex }} / {{ stepCount }}</span></div><p v-if="pending||current?.status" class="tour-native-status" role="status">{{ pending?'等待本机开始演示…':current?.status }}</p></div></section></template>
