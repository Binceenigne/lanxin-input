<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { FlaskConical, ChevronDown, RotateCcw, ArrowRight, ShieldCheck, CircleAlert } from '@lucide/vue'
import App from '../src/App.vue'
import type { createDemoController } from './controller.ts'
import { answer, prompt } from './host.ts'

const props = defineProps<{ controller: ReturnType<typeof createDemoController> }>()
const view = shallowRef(props.controller.snapshot())
const unsubscribe = props.controller.subscribe(value => { view.value = value })
onBeforeUnmount(unsubscribe)
const panelOpen = ref(false), appVersion = ref(0)
const permissionDialog = ref<HTMLDialogElement | null>(null)
const resetDialog = ref<HTMLDialogElement | null>(null)
const instruction = computed(() => ({
  enable: {title:'模拟系统启用',detail:'在真实 Android 应用中，这里会打开系统输入法设置。演示只更新当前浏览器里的启用状态。',button:'模拟启用甲鱼'},
  select: {title:'模拟输入法切换器',detail:'在真实 Android 应用中，这里会显示系统输入法列表。演示不会更改电脑或手机的输入法。',button:'模拟选择甲鱼'},
  microphone: {title:'模拟麦克风授权',detail:'用于体验授权后的界面状态。不会请求浏览器录音权限，也不会开启麦克风。',button:'模拟允许'},
})[prompt.value ?? 'enable'])
watch(prompt, async kind => {
  if (kind) { await nextTick(); permissionDialog.value?.showModal() }
  else permissionDialog.value?.close()
})
function startGuide() { answer(false); props.controller.scenario('guide'); appVersion.value++; panelOpen.value = false; window.scrollTo(0,0) }
function directHome() { props.controller.scenario('home'); appVersion.value++; panelOpen.value = false; window.scrollTo(0,0) }
function reset() { resetDialog.value?.close(); answer(false); props.controller.reset(); appVersion.value++; panelOpen.value = false; window.scrollTo(0,0) }
const demoStyle = computed(() => ({
  '--demo-background-image': view.value.image ? `url("${view.value.image.url}")` : 'none',
  '--demo-image-opacity': Number(view.value.state.prefs.imageOpacity) / 100,
  '--demo-key-padding': `${Math.max(3,(Number(view.value.state.prefs.rowHeight) - 27) / 3)}px`,
  '--demo-key-size': `${Number(view.value.state.prefs.keyFontSize) - 7}px`,
  '--demo-key-radius': `${Number(view.value.state.prefs.radiusDp) / 2}px`,
  '--demo-key-gap': `${Number(view.value.state.prefs.gapDp)}px`,
}))
</script>

<template>
  <div class="demo-container" :style="demoStyle">
    <div class="demo-dock">
      <div class="demo-bar"><span class="demo-title"><FlaskConical/><strong>Vue 交互演示</strong><span>原生能力为模拟状态</span></span><button class="demo-panel-toggle" :aria-expanded="panelOpen" aria-controls="demo-controls" @click="panelOpen = !panelOpen">演示面板<ChevronDown :class="{ flipped:panelOpen }"/></button></div>
      <div v-if="panelOpen" id="demo-controls" class="demo-panel">
        <p><ShieldCheck/>完全离线。设置只保存于本浏览器；API 密钥、测试框内容与导入文件不会持久化或上传。</p>
        <div class="demo-actions"><button @click="startGuide"><RotateCcw/>从头体验引导</button><button @click="directHome">直接体验设置<ArrowRight/></button><button @click="controller.scenario('rime')">模拟词库错误</button><button @click="controller.scenario('speech')">模拟语音错误</button><button @click="controller.scenario('ink')">下次手写下载失败</button><button @click="controller.scenario('ai')">下次 AI 连接失败</button><button @click="resetDialog?.showModal()">重置演示设置</button></div>
        <div class="demo-meta"><span>{{ view.storageAvailable ? '设置可在刷新后恢复' : '当前浏览器限制存储，设置仅保留在本次会话' }}</span><span>{{ view.aiBusy ? '正在演示 AI 等待状态' : '没有真实网络请求' }}</span></div>
        <div v-if="view.image || view.audio" class="demo-assets"><figure v-if="view.image"><img :src="view.image.url" alt="本次演示导入的键盘背景"><figcaption>{{ view.image.name }} · 刷新后需重新选择</figcaption></figure><div v-if="view.audio"><label for="demo-audio">试听：{{ view.audio.name }}</label><audio id="demo-audio" :src="view.audio.url" controls preload="metadata"></audio></div></div>
      </div>
    </div>
    <App :key="appVersion"/>
    <dialog ref="permissionDialog" class="confirmation" aria-labelledby="demo-prompt-title" aria-describedby="demo-prompt-detail" @cancel.prevent="answer(false)"><h2 id="demo-prompt-title">{{ instruction.title }}</h2><p id="demo-prompt-detail">{{ instruction.detail }}</p><div class="button-row"><button class="button secondary" @click="answer(false)">取消</button><button class="button primary" @click="answer(true)">{{ instruction.button }}</button></div></dialog>
    <dialog ref="resetDialog" class="confirmation" aria-labelledby="demo-reset-title"><h2 id="demo-reset-title">重置这个演示？</h2><p>清除本演示保存的设置并重新开始引导。不会影响 Android 应用或其他文件。</p><div class="button-row"><button class="button secondary" @click="resetDialog?.close()">取消</button><button class="button primary" @click="reset">确认重置演示</button></div></dialog>
  </div>
</template>

<style>
.demo-dock{position:sticky;top:0;z-index:10;background:var(--surface);border-bottom:1px solid var(--line)}.demo-bar{max-width:1180px;margin:auto;min-height:48px;display:flex;align-items:center;justify-content:space-between;gap:16px;padding:8px 26px}.demo-title{display:flex;align-items:center;gap:8px;font-size:11px;color:var(--accent)}.demo-title>svg{width:17px;height:17px}.demo-title strong{font-weight:600;white-space:nowrap}.demo-title>span{font-size:10px;color:var(--muted)}.demo-panel-toggle{display:flex;align-items:center;gap:5px;font-size:11px;color:var(--muted);min-height:32px;white-space:nowrap}.demo-panel-toggle svg{width:14px;height:14px;transition:transform .2s}.demo-panel-toggle svg.flipped{transform:rotate(180deg)}.demo-panel{max-width:1180px;margin:auto;padding:5px 26px 20px;max-height:45dvh;overflow:auto}.demo-panel>p{display:flex;align-items:flex-start;gap:8px;font-size:11px;color:var(--muted);line-height:1.8}.demo-panel>p svg{width:15px;height:15px;margin-top:2px}.demo-actions{display:flex;flex-wrap:wrap;gap:8px;margin:14px 0}.demo-actions button{border:1px solid var(--line);background:var(--bg);padding:9px 11px;border-radius:8px;font-size:11px;display:inline-flex;align-items:center;gap:6px;min-height:38px}.demo-actions button:hover{background:var(--accent-soft);border-color:var(--accent)}.demo-actions button svg{width:14px;height:14px}.demo-meta{display:flex;flex-wrap:wrap;gap:5px 18px;font-size:10px;color:var(--muted);line-height:1.7}.demo-assets{display:flex;flex-wrap:wrap;gap:20px;margin-top:15px}.demo-assets figure{margin:0}.demo-assets img{display:block;max-height:100px;max-width:180px;border-radius:8px;object-fit:cover}.demo-assets figcaption,.demo-assets label{font-size:10px;color:var(--muted);display:block;margin-top:7px;max-width:250px;overflow-wrap:anywhere}.demo-assets audio{display:block;width:260px;max-width:100%;height:36px;margin-top:8px}.demo-container .keyboard-preview{position:relative;isolation:isolate}.demo-container .keyboard-preview:before{content:'';position:absolute;inset:0;background-image:var(--demo-background-image);background-size:cover;background-position:center;opacity:var(--demo-image-opacity);border-radius:inherit;z-index:-1;pointer-events:none}.demo-container .preview-key-row{gap:var(--demo-key-gap)}.demo-container .preview-key-row span{padding-block:var(--demo-key-padding);font-size:var(--demo-key-size);border-radius:var(--demo-key-radius)}
@media(max-width:480px){.demo-bar{padding-inline:20px;gap:8px}.demo-title{gap:6px}.demo-title>span{display:none}.demo-panel{padding-inline:20px}.demo-panel>p{font-size:10px}}
</style>
