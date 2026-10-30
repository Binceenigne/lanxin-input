<script setup lang="ts">
import { computed } from 'vue'
import { allResourcesReady, native, send, state } from '../state'
import UiIcon from './UiIcon.vue'
defineProps<{onboarding?:boolean}>()
const resources=computed(()=>state.value?.resources)
const progress=computed(()=>allResourcesReady.value?100:resources.value?.percent??-1)
const waitingForInk=computed(()=>resources.value?.phase==='ink')
const label=computed(()=>allResourcesReady.value?'全部准备完成':!native.value?'等待本机连接':resources.value?.phase==='error'?'准备遇到问题':waitingForInk.value?'等待手写模型安装确认':resources.value?.running?'正在下载与校验':resources.value?.consented?'下载已暂停':'等待下载许可')
</script>
<template>
 <section class="resource-dashboard card resource-bundle">
  <div class="resource-bundle-heading"><span class="settings-symbol"><UiIcon :name="allResourcesReady?'check-circle':'download'" :size="27"/></span><h2>一次下载，全部就绪</h2></div>
  <div class="resource-total"><span>{{ label }}</span><strong>{{ progress>=0?`${Math.round(progress)}%`:'等待实际进度' }}</strong></div>
  <div class="settings-progress" role="progressbar" :aria-valuenow="progress>=0?progress:undefined" aria-valuemin="0" aria-valuemax="100" aria-label="全部本机资源总进度"><span v-if="progress>=0" :style="{transform:`scaleX(${progress/100})`}"></span><span v-else-if="resources?.running" class="indeterminate"></span></div>
  <div class="inline-actions"><button v-if="!allResourcesReady" class="button primary" :disabled="!native" @click="send(resources?.running?'pauseResources':'prepare')"><UiIcon :name="resources?.running?'pause':'download'" :size="17"/>{{ resources?.running?'暂停全部下载':resources?.consented?'继续 / 重试全部下载':'同意并下载全部模型' }}</button><span v-else class="resource-ready"><UiIcon name="check" :size="18"/>全部模型已校验就绪</span></div>
  <p v-if="waitingForInk" class="resource-sdk-note">手写服务不提供字节进度，确认就绪后总进度才会到 100%。</p>
  <p v-if="resources?.error" class="resource-error" role="alert">{{ resources.error }}</p>
  <p class="settings-footnote">可后台下载，全部就绪后完成首次设置。</p>
  <p v-if="resources?.pauseNotice" class="settings-footnote">{{ resources.pauseNotice }}</p>
 </section>
</template>
