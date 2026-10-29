<script setup lang="ts">
import { computed, ref } from 'vue'
import { ArrowRight, ExternalLink, LockKeyhole, RotateCcw } from '@lucide/vue'
import Control from './SettingControl.vue'
import { announce, native, prefs, send, setPref, state } from '../state'
import { allowedApps, scenarioFor, scenarioOptions, withScenario } from '../ai'

const apiKey = ref(''), showKey = ref(false), search = ref('')
const allowed = computed(() => allowedApps(prefs.aiApps))
const excluded = computed(() => allowedApps(prefs.excludedApps))
const appList = computed(() => {
  const apps = new Map((state.value?.installedApps ?? []).map(app => [app.packageName, app]))
  for (const packageName of [...allowed.value, state.value?.editorPackage].filter(Boolean) as string[]) {
    if (!apps.has(packageName)) apps.set(packageName, { packageName, label: packageName })
  }
  const query = search.value.trim().toLocaleLowerCase()
  return [...apps.values()].filter(app => !query || `${app.label} ${app.packageName}`.toLocaleLowerCase().includes(query))
    .sort((a, b) => Number(allowed.value.includes(b.packageName)) - Number(allowed.value.includes(a.packageName)) || a.label.localeCompare(b.label))
})
const canTest = computed(() => native.value && prefs.aiConsent && !prefs.private && state.value?.apiKeyConfigured &&
  allowed.value.includes('me.djyx.modularime') && !excluded.value.includes('me.djyx.modularime'))
function allowApp(packageName: string, enabled: boolean) {
  setPref('aiApps', (enabled ? [...new Set([...allowed.value, packageName])] : allowed.value.filter(value => value !== packageName)).join('\n'))
}
function setScenario(packageName: string, scenario: string) {
  try { setPref('aiScenarios', withScenario(prefs.aiScenarios, packageName, scenario)) }
  catch (error) { announce(error instanceof Error ? error.message : '无法保存应用场景') }
}
function saveKey() { if (send('saveKey', { value: apiKey.value })) { apiKey.value = ''; showKey.value = false } }
</script>

<template>
  <div class="privacy-banner"><LockKeyhole/><p>云端 AI 默认关闭。需先开启总授权，再逐个允许应用。密码、数字、验证码、私密和禁止学习字段始终拦截。</p></div>
  <div class="section-heading"><h2>使用方式</h2></div>
  <div class="surface">
    <Control name="aiConsent" label="允许云端 AI" detail="仅在已授权应用中发送当前输入与有限上下文；请确认服务商的数据政策。"/>
    <Control name="aiInline" label="内联预测" detail="停顿后生成建议，先预览，再由你采用。"/>
    <Control name="aiInputMode" label="AI 输入模式" detail="在输入框预览灰色补全；回车采用、退格舍弃，也可刷新建议。"/>
    <Control name="aiProofread" label="AI 校对" detail="拼音校对先预览后采用；语音结束后自动校对原段，输入变化时取消。"/>
    <Control name="aiWake" label="助手唤醒" detail="点选文字唤醒候选，或在主动录音时以唤醒词开头；不会在后台监听。"/>
    <Control v-if="prefs.aiWake" name="aiWakeWord" label="唤醒词" kind="text" placeholder="小蓝" detail="1–24 个字符，仍需当前应用授权。"/>
  </div>
  <div class="section-heading"><h2>截图方式</h2><span>{{ state?.accessibilityCaptureReady ? '无障碍已连接' : '系统逐次确认' }}</span></div>
  <div class="surface"><div class="setting-field">
    <p class="setting-label">开启一次，主动截图免重复确认</p>
    <p class="setting-detail">在系统无障碍中开启“蓝心 · 主动截图回复”。之后点击截屏回复才取一张当前画面，发送给已配置的 AI。只需截图能力，不读取界面文字节点或监听按键；当前应用仍须获得 AI 授权。</p>
    <p v-if="native && !state?.accessibilityCaptureSupported" class="setting-detail">无障碍截图需要 Android 11 或更高版本；本机继续使用系统截图确认。</p>
    <p v-else class="setting-detail">{{ state?.accessibilityCaptureReady ? '服务已连接，可在这里进入系统设置随时关闭。' : '未连接时使用系统截图确认；开启服务后返回本页查看状态。' }}</p>
    <button class="button secondary" :disabled="!native || !state?.accessibilityCaptureSupported" @click="send('openAccessibilityCapture')">{{ state?.accessibilityCaptureReady ? '管理无障碍截图' : '开启无障碍截图' }}<ExternalLink/></button>
  </div></div>
  <div class="section-heading"><h2>应用与场景</h2><span>{{ allowed.length }} 个已允许</span></div>
  <div class="surface">
    <div class="setting-field">
      <label class="setting-label" for="ai-app-search">查找本机应用</label>
      <input id="ai-app-search" v-model="search" type="search" placeholder="搜索名称或包名" autocomplete="off" :disabled="!native">
      <p class="setting-detail">微信、QQ 默认使用回复场景，其他应用默认使用写作场景。可逐个更改。</p>
      <div class="button-row"><button class="text-button" :disabled="!native || state?.appsLoading" @click="send('refreshApps')"><RotateCcw/>{{ state?.appsLoading ? '读取应用中…' : '刷新列表' }}</button><button v-if="state?.editorPackage && !allowed.includes(state.editorPackage)" class="text-button" :disabled="!native" @click="allowApp(state.editorPackage, true)">允许来源应用<ArrowRight/></button></div>
      <p v-if="state?.appsError" class="setting-detail" role="status">{{ state.appsError }}</p>
    </div>
    <div class="ai-app-list" role="group" aria-label="应用 AI 授权和场景">
      <div v-for="app of appList" :key="app.packageName" class="ai-app-row">
        <div class="ai-app-consent"><label :for="`app-${app.packageName}`" class="row-copy"><span class="setting-label">{{ app.label }}</span><span class="setting-detail">{{ app.packageName }}</span><span v-if="excluded.includes(app.packageName)" class="setting-detail">已被隐私设置排除，AI 不会请求</span></label><label class="switch"><input :id="`app-${app.packageName}`" type="checkbox" :checked="allowed.includes(app.packageName)" :disabled="!native" @change="allowApp(app.packageName, ($event.target as HTMLInputElement).checked)"><span aria-hidden="true"></span></label></div>
        <div class="ai-app-scenario"><label :for="`scenario-${app.packageName}`">默认场景</label><select :id="`scenario-${app.packageName}`" :value="scenarioFor(prefs.aiScenarios, app.packageName)" :disabled="!native" @change="setScenario(app.packageName, ($event.target as HTMLSelectElement).value)"><option v-for="[id, title] of scenarioOptions" :key="id" :value="id">{{ title }}</option></select></div>
      </div>
      <p v-if="!appList.length" class="footnote app-empty">{{ state?.appsLoading ? '正在读取可启动应用…' : native ? '没有匹配的应用。可刷新列表或在下方填写包名。' : '在 Android 应用中查看本机应用列表。' }}</p>
    </div>
    <details class="app-manual"><summary>手动填写应用包名</summary><Control name="aiApps" label="允许的应用包名" kind="area" detail="每行一个精确包名，不支持通配符。留空即不允许任何应用。" placeholder="me.djyx.modularime"/></details>
  </div>
  <div class="section-heading"><h2>生成偏好</h2></div>
  <div class="surface"><Control name="aiDelay" label="停顿后请求" kind="range" :min="200" :max="2000" unit="ms"/><Control name="aiLength" label="补全长度" kind="range" :min="20" :max="300" unit="字" detail="限制内联与灰色补全长度；校对会保留完整原文。"/><Control name="aiVariants" label="回复数量" kind="range" :min="1" :max="3" unit="条" detail="第一条快速生成，后续回复增加思考。"/><Control name="aiThinking" label="写作思考强度" kind="select" :options="[['disabled','关闭'],['low','低'],['medium','中'],['high','高']]" detail="默认轻思考；强度越高，等待时间可能越长。"/></div>
  <div class="section-heading"><h2>模型服务</h2><span>Chat Completions</span></div>
  <div class="surface"><Control name="apiBase" label="HTTPS Base URL" kind="text" placeholder="https://nl.easyclin.cn/v1" detail="默认 https://nl.easyclin.cn/v1；不含账号、查询参数或片段。"/><div class="setting-field"><label class="setting-label" for="ai-model">模型名称</label><input id="ai-model" value="deepseek-flash" readonly aria-describedby="ai-model-detail"><p id="ai-model-detail" class="setting-detail">当前版本统一使用 deepseek-flash。</p></div><div class="setting-field"><div class="field-heading"><label for="api-key">API Key</label><span class="key-status">{{ state?.apiKeyConfigured ? '已加密保存' : '尚未配置' }}</span></div><div class="key-input"><input id="api-key" v-model="apiKey" :type="showKey ? 'text' : 'password'" :disabled="!native" autocomplete="off" autocapitalize="off" spellcheck="false" maxlength="8192" placeholder="输入新密钥，留空保存可清除"><button class="text-button" :disabled="!native" @click="showKey = !showKey">{{ showKey ? '隐藏' : '显示' }}</button></div><p class="setting-detail">通过 Android Keystore 加密保存；已保存的密钥不会回传页面，也不包含在 .bset 备份中。</p><button class="button secondary" :disabled="!native" @click="saveKey"><LockKeyhole/>加密保存</button></div></div>
  <div class="section-heading"><h2>连接测试</h2></div><div class="surface"><div class="setting-field"><p class="setting-detail">发送固定测试句“你好，今天”。需配置密钥、开启云端总授权并允许蓝心输入法；不会读取测试框内容。</p><div class="button-row"><button class="button secondary" :disabled="!canTest" @click="send('testAi')">测试连接<ExternalLink/></button><button class="text-button" :disabled="!native" @click="send('cancelAi')">取消请求</button></div></div></div>
</template>
