<script setup lang="ts">
import { computed } from 'vue'
import { allResourcesReady, native, send, state } from '../state'
import UiIcon from './UiIcon.vue'
import { resourcePresentation } from '../resources'
defineProps<{onboarding?:boolean}>()
const resources=computed(()=>state.value?.resources)
const presentation=computed(()=>resourcePresentation(resources.value,allResourcesReady.value))
const progress=computed(()=>presentation.value.percent)
const waitingForInk=computed(()=>resources.value?.phase==='ink')
const label=computed(()=>!native.value?'等待本机连接':presentation.value.label)
</script>
<template>
 <section class="resource-dashboard card resource-bundle">
  <div class="resource-bundle-heading"><span class="settings-symbol"><UiIcon :name="allResourcesReady?'check-circle':'download'" :size="27"/></span><h2>一次下载，全部就绪</h2></div>
  <div class="resource-total" role="status"><span>{{ label }}</span><strong v-if="progress!==null">{{ Math.round(progress) }}%</strong></div>
  <div v-if="progress!==null" class="settings-progress" role="progressbar" :aria-valuenow="progress" aria-valuemin="0" aria-valuemax="100" aria-label="全部本机资源总进度"><span :style="{transform:`scaleX(${progress/100})`}"></span></div>
  <div class="inline-actions"><button v-if="!allResourcesReady" class="button primary" :disabled="!native||presentation.kind==='checking'" @click="send(resources?.running?'pauseResources':'prepare')"><UiIcon :name="resources?.running?'pause':'download'" :size="17"/>{{ presentation.kind==='checking'?'检查本机资源中':resources?.running?(presentation.kind==='downloading'?'暂停全部下载':'暂停资源准备'):resources?.consented?'继续 / 重试全部下载':'同意并下载全部模型' }}</button><span v-else class="resource-ready"><UiIcon name="check" :size="18"/>全部模型已校验就绪</span></div>
  <p v-if="waitingForInk" class="resource-sdk-note">手写服务不提供字节进度，确认就绪后总进度才会到 100%。</p>
  <p v-if="resources?.error" class="resource-error" role="alert">{{ resources.error }}</p>
  <p class="settings-footnote">可后台下载，全部就绪后完成首次设置。</p>
  <p v-if="resources?.pauseNotice" class="settings-footnote">{{ resources.pauseNotice }}</p>
 </section>
</template>
