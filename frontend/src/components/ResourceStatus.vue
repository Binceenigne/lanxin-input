<script setup lang="ts">
import { computed } from 'vue'
import { BookOpen, Mic, Check, RotateCw, CircleAlert, PenLine, ArrowDownToLine, LoaderCircle } from '@lucide/vue'
import { state, send, native } from '../state'
defineProps<{ onboarding?: boolean }>()
const resources = computed(() => state.value?.resources)
const busy = computed(() => ['rime', 'speech'].includes(resources.value?.phase ?? ''))
const languages = [['zh-Hans', '中文手写'], ['en-US', '英文手写']]
function selectInk(language: string, value: boolean) {
  const required = new Set(state.value?.requiredInk ?? [])
  if (value) required.add(language)
  else required.delete(language)
  send('requireInk', { languages: [...required] })
}
</script>

<template>
  <div class="resource-list" aria-live="polite" aria-atomic="false">
    <div class="resource-item" :class="{ ready: resources?.rime, working: resources?.phase === 'rime' }">
      <span class="resource-symbol"><Check v-if="resources?.rime"/><BookOpen v-else/></span>
      <div class="row-copy"><h3>中文词库<span class="resource-tag">随包</span></h3><p>{{ resources?.rime ? 'Rime · 白霜词库已部署并打开方案' : resources?.phase === 'rime' ? '正在校验、部署拼音与九键方案…' : resources?.failedStage === 'rime' ? '词库部署未完成' : native ? '等待准备' : '未连接本机资源服务' }}</p></div>
      <span v-if="resources?.rime" class="status-text">就绪</span><LoaderCircle v-else-if="resources?.phase === 'rime'" class="loading-icon"/>
    </div>
    <div class="resource-item" :class="{ ready: resources?.speech, working: resources?.phase === 'speech' }">
      <span class="resource-symbol"><Check v-if="resources?.speech"/><Mic v-else/></span>
      <div class="row-copy"><h3>离线语音<span class="resource-tag">随包</span></h3><p>{{ resources?.speech ? 'SenseVoice ONNX · 已校验并初始化' : resources?.phase === 'speech' ? '正在校验模型，并初始化本机识别器…' : resources?.failedStage === 'speech' ? '语音模型初始化未完成' : '无需下载 · 准备完成后可离线使用' }}</p></div>
      <span v-if="resources?.speech" class="status-text">就绪</span><LoaderCircle v-else-if="resources?.phase === 'speech'" class="loading-icon"/>
    </div>
    <div v-if="resources?.error" class="inline-error" role="alert"><CircleAlert/><div><strong>准备遇到问题</strong><p>{{ resources.error }}</p><button class="text-button" @click="send('prepare')"><RotateCw/>重试准备</button></div></div>
    <button v-else-if="native && resources?.phase === 'idle'" class="button secondary resource-start" @click="send('prepare')">开始准备<BookOpen/></button>
    <p v-if="busy" class="resource-foot"><span class="activity-line"></span>正在执行实际准备步骤，请稍候。当前接口不提供百分比进度。</p>
  </div>
  <div class="section-heading"><h2>{{ onboarding ? '也准备好手写？' : '手写语言包' }}</h2><span>可选下载</span></div>
  <div class="surface">
    <div v-for="[language, title] of languages" :key="language" class="ink-resource">
      <div class="setting-row"><PenLine class="row-icon"/><div class="row-copy"><h3>{{ title }}</h3><p>{{ state?.ink[language] ? '语言包已下载，可在本机识别' : state?.inkDownloading.includes(language) ? '已请求下载 · 等待 Wi-Fi 或下载完成…' : '通过 ML Kit 经 Wi-Fi 下载语言包' }}</p></div><Check v-if="state?.ink[language]" class="success-icon"/><LoaderCircle v-else-if="state?.inkDownloading.includes(language)" class="loading-icon"/></div>
      <div v-if="onboarding" class="ink-choice"><label :for="`ink-${language}`"><input :id="`ink-${language}`" type="checkbox" :checked="state?.requiredInk.includes(language)" :disabled="!native" @change="selectInk(language, ($event.target as HTMLInputElement).checked)">加入本次准备，完成后再继续</label></div>
      <div v-if="state?.inkErrors[language]" class="ink-error" role="alert">{{ state.inkErrors[language] }}</div>
      <button v-if="!state?.ink[language]" class="text-button ink-download" :disabled="!native || state?.inkDownloading.includes(language)" @click="send('downloadInk', { language })"><ArrowDownToLine/>{{ state?.inkErrors[language] ? '重试下载' : '下载语言包' }}</button>
    </div>
  </div>
  <p class="footnote">词库和语音均随安装包提供，准备过程无需联网。手写下载会连接 Google 模型服务；勾选的语言包全部就绪后，才能完成本次引导。</p>
</template>
