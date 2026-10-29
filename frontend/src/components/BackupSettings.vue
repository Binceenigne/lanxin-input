<script setup lang="ts">
import { computed, ref } from 'vue'
import { ArrowDownToLine, ArrowUpFromLine, ShieldCheck } from '@lucide/vue'
import { native, send, state } from '../state'
const sections = [
  { id: 'settings', label: '设置', detail: '键盘外观、布局、触感、工具与 AI 生成偏好；不含图片和音频文件。' },
  { id: 'phrases', label: '常用语', detail: '你保存的常用短句。' },
  { id: 'usage', label: '符号与表情习惯', detail: '累计使用次数与近期热度，不含逐次输入记录。' },
  { id: 'dictionaries', label: '个人词库', detail: '手动词语、Rime 中文用户词库与英文词频。中文词库按 Rime 规则合并，手动词语和英文词频覆盖。' },
]
const selected = ref(['settings', 'phrases', 'usage', 'dictionaries'])
const confirmation = ref<HTMLDialogElement | null>(null)
const ready = computed(() => native.value && selected.value.length > 0 && !state.value?.bundleBusy)
function restore() { if (send('importBundle', { groups: selected.value })) confirmation.value?.close() }
</script>
<template>
  <div class="privacy-banner"><ShieldCheck/><p>.bset 是带校验清单的 ZIP 文件。选择要导出或恢复的分组，文件位置由系统文件选择器决定。</p></div>
  <div class="section-heading"><h2>选择分组</h2><span>{{ selected.length }} / {{ sections.length }}</span></div>
  <div class="surface"><label v-for="section of sections" :key="section.id" class="backup-section"><input v-model="selected" type="checkbox" :value="section.id" :disabled="!native || state?.bundleBusy"><span class="row-copy"><span class="setting-label">{{ section.label }}</span><span class="setting-detail">{{ section.detail }}</span></span></label></div>
  <p class="footnote">文件不加密，请妥善保存。API 密钥、服务连接配置、云端授权、应用允许/排除名单与剪贴板不进入备份。恢复设置会关闭云端总授权并清空 AI 允许名单，需要重新授权。</p>
  <div class="button-row bundle-actions"><button class="button primary" :disabled="!ready" @click="send('exportBundle', { groups: selected })"><ArrowUpFromLine/>导出 .bset</button><button class="button secondary" :disabled="!ready" @click="confirmation?.showModal()"><ArrowDownToLine/>从文件恢复</button></div>
  <p v-if="state?.bundleBusy" class="footnote" role="status">正在处理所选备份，请稍候…</p>
  <dialog ref="confirmation" class="confirmation" aria-labelledby="restore-title" aria-describedby="restore-detail"><h2 id="restore-title">恢复所选分组？</h2><p id="restore-detail">文件中的已选分组会覆盖对应本机数据，中文个人词库按 Rime 规则合并。未勾选的分组保持不变，请先导出需要保留的数据。恢复“设置”后，需要重新授权云端 AI。</p><div class="button-row"><button class="button secondary" @click="confirmation?.close()">取消</button><button class="button primary" :disabled="!ready" @click="restore">选择 .bset 文件</button></div></dialog>
</template>
