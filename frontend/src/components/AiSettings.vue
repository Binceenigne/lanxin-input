<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { ArrowRight, ExternalLink, LockKeyhole, Plus, RotateCcw, Trash2 } from '@lucide/vue'
import Control from './SettingControl.vue'
import FeatureHelp from './FeatureHelp.vue'
import { announce, native, prefs, send, setPref, state } from '../state'
import { aiFeatureOptions, allowedApps, defaultWakeRules, scenarioFor, scenarioOptions, serializeWakeRules, wakeActionOptions, wakeRules, withScenario, type WakeRule } from '../ai'

const props = defineProps<{ feature?: string; navigationId?: number; pageScoped?: boolean }>()
const emit=defineEmits<{feature:[feature:string]}>()
const wakeDraft = ref<WakeRule[]>(wakeRules(prefs.aiWakeRules)), wakeError = ref('')
watch(() => prefs.aiWakeRules, value => { wakeDraft.value = wakeRules(value); wakeError.value = '' })
function saveWakeRules() {
  try { setPref('aiWakeRules', serializeWakeRules(wakeDraft.value)); wakeError.value = '' }
  catch (error) { wakeError.value = error instanceof Error ? error.message : '无法保存唤醒规则' }
}
function restoreWakeRules() { wakeDraft.value = defaultWakeRules.map(rule => ({ ...rule })); saveWakeRules() }
async function focusFeature(feature = props.feature) {
  if(props.pageScoped&&feature){emit('feature',feature);return}
  if (feature === 'panel') feature = 'proofread'
  if (!feature || !aiFeatureOptions.some(([id]) => id === feature)) return
  await nextTick()
  const target = document.getElementById(`ai-feature-${feature}`)
  target?.scrollIntoView({ block: 'start', behavior: 'instant' })
  target?.focus({ preventScroll: true })
}
onMounted(() => { if(!props.pageScoped)void focusFeature(); if (native.value) send('aiSettingsOpened') })
watch(() => [props.feature, props.navigationId], () => { if(!props.pageScoped)void focusFeature() })
watch(() => prefs.aiKeywordReview, value => { if (value && native.value) send('aiSettingsOpened') })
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
const canReviewKeywords = computed(() => canTest.value && !!prefs.learning && !state.value?.keywordReview?.busy)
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
  <div class="ai-native-content">
  <div class="privacy-banner"><LockKeyhole/><p>云端 AI 默认关闭。需先开启总授权，再逐个允许应用。密码、数字、验证码、私密和禁止学习字段始终拦截。</p></div>
  <div class="surface"><Control name="aiConsent" label="允许云端 AI" detail="仅在已授权应用中发送当前输入与有限上下文；请确认服务商的数据政策。"/></div>
  <nav class="ai-feature-nav" aria-label="AI 功能设置"><button v-for="[id, label] of aiFeatureOptions" :key="id" :class="{ active: feature === id }" @click="focusFeature(id)">{{ label }}</button></nav>
  <section id="ai-feature-ghost" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'ghost' }" aria-labelledby="ai-ghost-title">
    <div class="section-heading"><h2 id="ai-ghost-title">输入补全<FeatureHelp kind="completion"/></h2><span>输入框内预览</span></div>
    <div class="surface"><Control name="aiInputMode" label="AI 输入模式" detail="灰色建议点笔形回车键采用、长按刷新，退格舍弃。默认使用输入框组合文本。"/><Control name="aiPreviewMode" label="预览方式" kind="select" :options="[['composing','输入框组合文本（默认）'],['visual','独立幽灵文本（可选）']]" detail="组合文本属于输入框内容，直接发送可能包含尚未采用的建议。独立幽灵文本仅绘制灰字，点按采用才写入。"/><Control name="aiDelay" label="输入补全停顿时间" kind="range" :min="200" :max="2000" unit="ms"/><Control name="aiLength" label="补全长度" kind="range" :min="20" :max="300" unit="字" detail="限制输入补全建议的长度。"/></div>
  </section>
  <section id="ai-feature-inline" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'inline' }" aria-labelledby="ai-inline-title">
    <div class="section-heading"><h2 id="ai-inline-title">智能联想<FeatureHelp kind="prediction"/></h2><span>右上角短语建议</span></div>
    <div class="surface"><Control name="aiInline" label="上屏后预测" detail="只在你输入或选词上屏后，生成简短短语并显示在右上角；点按才采用。不会因聚焦、幽灵文本预览或采用补全而触发，重复建议自动隐藏。"/><Control name="aiInlineDelay" label="上屏后等待时间" kind="range" :min="200" :max="2000" unit="ms"/></div>
  </section>
  <section id="ai-feature-spell" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'spell' }" aria-labelledby="ai-spell-title">
    <div class="section-heading"><h2 id="ai-spell-title">拼写建议<FeatureHelp kind="spelling"/></h2><span>默认停顿 1 秒</span></div>
    <div class="surface"><Control name="aiProofread" label="拼写建议" detail="拼音或手写停止后，在拼写区显示云端词句建议；点选才上屏。继续输入时取消旧建议。主要依据当前音节，上下文与领域关键词仅辅助消歧。"/><Control name="aiSpellDelay" label="拼音 / 手写停顿时间" kind="range" :min="200" :max="3000" unit="ms" detail="从最后一次输入或笔画计算，默认 1000 ms。"/></div>
  </section>
  <section id="ai-feature-write" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'write' }" aria-labelledby="ai-write-title">
    <div class="section-heading"><h2 id="ai-write-title">写作<FeatureHelp kind="assistant"/></h2><span>主动生成</span></div>
    <div class="surface"><Control name="aiWriteVariants" label="写作候选数量" kind="range" :min="1" :max="3" unit="条" detail="1 条时流式写入；多条时生成可选择的不同版本。"/><Control name="aiThinking" label="写作思考强度" kind="select" :options="[['disabled','关闭'],['low','低'],['medium','中'],['high','高']]" detail="默认轻思考；强度越高，等待时间可能越长。"/></div>
  </section>
  <section id="ai-feature-reply" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'reply' }" aria-labelledby="ai-reply-title">
    <div class="section-heading"><h2 id="ai-reply-title">回复</h2><span>截图或文字上下文</span></div>
    <div class="surface"><Control name="aiVariants" label="回复候选数量" kind="range" :min="1" :max="3" unit="条" detail="第一条快速生成，后续回复增加思考。每次截图仍须主动触发。"/></div>
  </section>
  <section id="ai-feature-proofread" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'proofread' || feature === 'panel' }" aria-labelledby="ai-proofread-title">
    <div class="section-heading"><h2 id="ai-proofread-title">润色</h2><span>润色已上屏文字</span></div>
    <div class="surface"><div class="setting-field"><p class="setting-label">在助手面板主动润色</p><p class="setting-detail">润色当前已上屏文字，保留原意与完整信息；先预览结果，点选才替换。继续输入会取消旧结果。拼写区的自动词句建议使用上方独立的“拼写建议”开关与停顿时间。</p><button class="text-button" @click="focusFeature('keywords')">调整润色用词参考<ArrowRight/></button></div></div>
  </section>
  <section id="ai-feature-translate" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'translate' }" aria-labelledby="ai-translate-title">
    <div class="section-heading"><h2 id="ai-translate-title">翻译</h2><span>主动翻译与预览</span></div>
    <div class="surface"><div class="setting-field"><p class="setting-label">在助手面板主动翻译</p><p class="setting-detail">翻译当前已上屏文字，保留专名与信息；先预览结果，再由你选择采用。全局领域关键词帮助保持专业用词一致；仍需当前应用授权。</p><button class="text-button" @click="focusFeature('keywords')">调整翻译术语参考<ArrowRight/></button></div></div>
  </section>
  <section id="ai-feature-wake" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'wake' }" aria-labelledby="ai-wake-title">
    <div class="section-heading"><h2 id="ai-wake-title">关键词唤醒</h2><span>统一动作规则</span></div>
    <div class="surface"><Control name="aiWake" label="允许关键词唤醒" detail="拼音或手写在候选首位提供带星标的 AI 入口，点按后才激活。主动语音以“小蓝/小兰”开头时固定进入写作，结束后返回键盘并直接流式输入正文，不进入 AI 面板；指令不写入聊天框。仍需当前应用的 AI 授权。"/>
      <div class="setting-field"><p class="setting-detail">下方动作规则用于拼音/手写入口，仍需点按候选。语音“小蓝/小兰”固定写作，使用高思考与更高输出预算，停止保留已输入文字；对应名字规则可关闭，不在后台监听。</p>
        <div v-for="(rule, index) of wakeDraft" :key="index" class="wake-rule">
          <label class="sr-only" :for="`wake-word-${index}`">唤醒词 {{ index + 1 }}</label><input :id="`wake-word-${index}`" v-model="rule.word" :disabled="!native" maxlength="24" placeholder="唤醒词" autocomplete="off">
          <label class="sr-only" :for="`wake-action-${index}`">对应动作 {{ index + 1 }}</label><select :id="`wake-action-${index}`" v-model="rule.action" :disabled="!native"><option v-for="[id, label] of wakeActionOptions" :key="id" :value="id">{{ label }}</option></select>
          <label class="wake-enabled"><input v-model="rule.enabled" type="checkbox" :disabled="!native">启用</label><button class="icon-button" :disabled="!native" :aria-label="`删除第 ${index + 1} 条规则`" @click="wakeDraft.splice(index, 1)"><Trash2/></button>
        </div>
        <p v-if="!wakeDraft.length" class="setting-detail">没有唤醒规则；即使总开关开启，也不会通过关键词唤醒。</p><p v-if="wakeError" class="setting-detail ai-field-error" role="alert">{{ wakeError }}</p>
        <div class="button-row"><button class="button secondary" :disabled="!native" @click="saveWakeRules">保存唤醒规则</button><button class="text-button" :disabled="!native || wakeDraft.length >= 16" @click="wakeDraft.push({ word: '', action: 'panel', enabled: true })"><Plus/>添加规则</button><button class="text-button" :disabled="!native" @click="restoreWakeRules">恢复默认</button></div>
      </div>
    </div>
  </section>
  <section id="ai-feature-keywords" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'keywords' }" aria-labelledby="ai-keywords-title">
    <div class="section-heading"><h2 id="ai-keywords-title">全局领域关键词</h2><span>由你确认</span></div>
    <div class="surface"><Control name="aiKeywords" label="我的领域与常用术语" kind="area" :max-length="512" placeholder="例如：自己的专业领域、产品名、常用术语" detail="最多 512 个字符，按行或逗号分隔。用于各项 AI 请求的用词参考；填写本身不会联网，不会自动上屏。"/><Control name="aiKeywordReview" label="定期整理已有词库" detail="默认关闭。开启后，仅在打开本设置页且距上次请求满 7 天时，向已配置的 AI 发送现有英文个人词频与手动保存的常用语；蓝心应用也须单独授权。建议先预览，再由你采用。没有后台输入、按键或音频记录。"/>
      <div class="setting-field"><p class="setting-detail">可随时手动整理。不读取当前输入框，不上传中文 Rime 数据库；个人词条不足时会提示手动填写。关闭本地学习或私密输入时不请求。</p>
        <div class="button-row"><button class="button secondary" :disabled="!canReviewKeywords" @click="send('reviewKeywords')"><RotateCcw/>{{ state?.keywordReview?.busy ? '整理中…' : '从已有词库整理' }}</button><button v-if="state?.keywordReview?.busy" class="text-button" @click="send('cancelKeywordReview')">取消</button></div>
        <p v-if="state?.keywordReview?.status" class="setting-detail" role="status">{{ state.keywordReview.status }}</p><p v-else-if="!canTest" class="setting-detail">请先配置密钥、开启云端总授权，并允许蓝心输入法使用 AI。</p>
        <template v-if="state?.keywordReview?.suggestion"><label class="setting-label" for="keyword-suggestion">待确认的关键词建议</label><textarea id="keyword-suggestion" :value="state.keywordReview.suggestion" rows="3" readonly/><button class="button secondary" :disabled="!native || state.keywordReview.busy" @click="send('applyKeywordSuggestion')">采用建议，更新关键词</button></template>
      </div>
    </div>
  </section>
  <div class="ai-capture-section"><div class="section-heading"><h2>截图方式</h2><span>{{ state?.accessibilityCaptureReady ? '无障碍已连接' : '系统逐次确认' }}</span></div>
  <div class="surface"><div class="setting-field">
    <p class="setting-label">开启一次，主动截图免重复确认</p>
    <p class="setting-detail">在系统无障碍中开启“蓝心 · 主动截图回复”。之后点击截屏回复才取一张当前画面，发送给已配置的 AI。只需截图能力，不读取界面文字节点或监听按键；当前应用仍须获得 AI 授权。</p>
    <p v-if="native && !state?.accessibilityCaptureSupported" class="setting-detail">无障碍截图需要 Android 11 或更高版本；本机继续使用系统截图确认。</p>
    <p v-else class="setting-detail">{{ state?.accessibilityCaptureReady ? '服务已连接，可在这里进入系统设置随时关闭。' : '未连接时使用系统截图确认；开启服务后返回本页查看状态。' }}</p>
    <button class="button secondary" :disabled="!native || !state?.accessibilityCaptureSupported" @click="send('openAccessibilityCapture')">{{ state?.accessibilityCaptureReady ? '管理无障碍截图' : '开启无障碍截图' }}<ExternalLink/></button>
  </div></div>
  </div><div class="ai-authorization-section"><div class="section-heading"><h2>应用与场景</h2><span>{{ allowed.length }} 个已允许</span></div>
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
  </div><div class="ai-service-section"><div class="section-heading"><h2>模型服务</h2><span>Chat Completions</span></div>
  <div class="surface"><Control name="apiBase" label="HTTPS Base URL" kind="text" placeholder="https://nl.easyclin.cn/v1" detail="默认 https://nl.easyclin.cn/v1；不含账号、查询参数或片段。"/><div class="setting-field"><label class="setting-label" for="ai-model">模型名称</label><input id="ai-model" value="deepseek-flash" readonly aria-describedby="ai-model-detail"><p id="ai-model-detail" class="setting-detail">当前版本统一使用 deepseek-flash。</p></div><div class="setting-field"><div class="field-heading"><label for="api-key">API Key</label><span class="key-status">{{ state?.apiKeyConfigured ? '已加密保存' : '尚未配置' }}</span></div><div class="key-input"><input id="api-key" v-model="apiKey" :type="showKey ? 'text' : 'password'" :disabled="!native" autocomplete="off" autocapitalize="off" spellcheck="false" maxlength="8192" placeholder="输入新密钥，留空保存可清除"><button class="text-button" :disabled="!native" @click="showKey = !showKey">{{ showKey ? '隐藏' : '显示' }}</button></div><p class="setting-detail">通过 Android Keystore 加密保存；已保存的密钥不会回传页面，也不包含在 .bset 备份中。</p><button class="button secondary" :disabled="!native" @click="saveKey"><LockKeyhole/>加密保存</button></div></div>
  <div class="section-heading"><h2>连接测试</h2></div><div class="surface"><div class="setting-field"><p class="setting-detail">发送固定测试句“你好，今天”。需配置密钥、开启云端总授权并允许蓝心输入法；不会读取测试框内容。</p><button v-if="!allowed.includes('me.djyx.modularime')" class="text-button" :disabled="!native" @click="allowApp('me.djyx.modularime',true)">允许蓝心应用使用 AI 进行连接测试<ArrowRight/></button><div class="button-row"><button class="button secondary" :disabled="!canTest" @click="send('testAi')">测试连接<ExternalLink/></button><button class="text-button" :disabled="!native" @click="send('cancelAi')">取消请求</button></div></div></div>
</div></div>
</template>
