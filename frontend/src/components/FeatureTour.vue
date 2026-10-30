<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { native, send, state } from '../state'
import UiIcon from './UiIcon.vue'
const props=withDefaults(defineProps<{kind?:string;inline?:boolean}>(),{kind:'completion',inline:false})
const tour=ref(false),stage=ref(0)
const copy=computed(()=>({
 completion:{title:'输入补全',icon:'pen',before:'今天想去',after:'湖边走走，看看风景。',steps:['已有文字后，AI 可以给出灰色续写。','点铅笔键采用；长按换一条，退格舍弃。','组合文本模式属于输入框内容；独立预览只在点按采用时写入。']},
 spelling:{title:'拼写建议',icon:'sparkles',before:'qian hou duan lian tiao',after:'前后端联调',steps:['输入拼音或手写，停顿后查看右上角带星建议。','主要参考当前音节，领域关键词帮助消歧。','点建议才采用；继续输入取消旧建议，本地候选栏保持独立。']},
 prediction:{title:'智能联想',icon:'text',before:'今天想去',after:'公园散步',steps:['先输入或选词，把文字真正上屏。','等待后，右上角可以出现下一小段建议。','点按采用；聚焦输入框或接受输入补全不会触发这项联想。']},
 assistant:{title:'AI 键与主动助手',icon:'wand',before:'点击键盘上的 AI 键',after:'回复 · 写作 · 润色 · 翻译',steps:['AI 键根据当前应用场景进入回复或写作。','回复可以主动截取当前画面；写作使用单独的指令输入区。','润色与翻译先预览再采用；生成中可停止，最后由你发送。']},
 } as Record<string,{title:string;icon:string;before:string;after:string;steps:string[]}>)[props.kind]??{title:'功能说明',icon:'info',before:'',after:'',steps:[]})
const feature=computed(()=>({spelling:'spell',prediction:'inline',assistant:'panel'} as Record<string,string>)[props.kind]??'completion')
const activeNative=computed(()=>!!state.value?.nativeTour?.active&&state.value.nativeTour.feature===feature.value)
function end(){if(tour.value)send('nativeTour',{feature:feature.value,step:'end'});tour.value=false;stage.value=0}
function action(step:string){if(send('nativeTour',{feature:feature.value,step})){tour.value=true;if(step==='begin')stage.value=0;else stage.value++}}
watch(()=>props.kind,end)
onBeforeUnmount(end)
</script>
<template><section class="feature-tour" :class="{'is-inline':inline}" :aria-label="`${copy.title}使用说明`"><div class="tour-example"><div class="tour-example-label"><UiIcon :name="copy.icon" :size="17"/><span>预设示例 · 交互说明</span></div><p class="tour-before">{{ copy.before }}</p><p class="tour-after" :class="{'tour-ghost':kind==='completion'}"><UiIcon v-if="kind!=='completion'" name="sparkles" :size="15"/>{{ copy.after }}</p><small>示例文字用来说明位置与操作，不是引擎识别或本次 AI 生成的结果。</small></div><ol class="tour-steps"><li v-for="(line,index) in copy.steps" :key="line"><span>0{{ index+1 }}</span><p>{{ line }}</p></li></ol><div class="tour-real"><div><strong>在真实键盘里试试</strong><p>只使用蓝心自己的练习输入框。由你触发真实动作，生成结果与等待状态来自本机服务。</p></div><button v-if="!tour" class="button secondary" :disabled="!native" @click="action('begin')"><UiIcon name="keyboard" :size="18"/>打开练习</button><div v-else class="inline-actions"><button class="button secondary" :disabled="!activeNative" @click="action(stage===0?'type':'accept')">{{ stage===0?'输入练习内容':'执行当前采用动作' }}<UiIcon name="arrow-right" :size="16"/></button><button class="text-button" @click="end">结束练习</button></div><p v-if="tour && state?.nativeTour?.status" class="tour-native-status" role="status">{{ state.nativeTour.status }}</p></div></section></template>
