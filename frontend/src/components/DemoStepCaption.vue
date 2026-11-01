<script setup lang="ts">
import {computed,onBeforeUnmount,ref,watch} from 'vue'
import {demoTiming} from '../demo-timing'
const props=defineProps<{active:boolean;message:string;index:number;count:number;startedAt:number;durationMs:number;phase:string;kind?:string}>()
const now=ref(Date.now())
const clock=computed(()=>demoTiming(props,now.value))
let frame=0
function tick(){now.value=Date.now();if(clock.value.timed&&clock.value.progress<1)frame=requestAnimationFrame(tick)}
watch(()=>[props.active,props.startedAt,props.durationMs],()=>{cancelAnimationFrame(frame);tick()},{immediate:true})
onBeforeUnmount(()=>cancelAnimationFrame(frame))
const label=computed(()=>clock.value.timed?(props.phase==='observe'?'看一看操作结果':'即将自动操作'):'正在自动操作')
</script>
<template>
 <aside v-if="active" class="demo-step-caption" data-demo-caption :data-demo-phase="phase" :data-demo-kind="kind" :data-demo-step="index">
  <div class="demo-caption-heading"><span>{{ count>0?`步骤 ${Math.min(count,Math.max(1,index))} / ${count}`:'准备演示' }}</span><span>{{ label }}<template v-if="clock.timed"> · {{ clock.remaining>0?`${clock.remaining} 秒`:'即将继续' }}</template></span></div>
  <p role="status" aria-live="polite" aria-atomic="true">{{ message }}</p>
  <div class="demo-duration" :class="{'is-waiting':!clock.timed}" role="progressbar" aria-label="当前步骤停留时间" :aria-valuemin="clock.timed?0:undefined" :aria-valuemax="clock.timed?100:undefined" :aria-valuenow="clock.timed?Math.round(clock.progress*100):undefined"><i :style="{transform:`scaleX(${clock.timed?clock.progress:1})`}"></i></div>
 </aside>
</template>
