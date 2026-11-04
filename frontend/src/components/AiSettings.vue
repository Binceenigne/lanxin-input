<script setup lang="ts">
import { computed, nextTick, onMounted, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ArrowRight, ExternalLink, LockKeyhole, Plus, RotateCcw, Trash2 } from '@lucide/vue'
import Control from './SettingControl.vue'
import FeatureHelp from './FeatureHelp.vue'
import AppPicker from './AppPicker.vue'
import InlineSelect from './InlineSelect.vue'
import { announce, native, prefs, send, setPref, state } from '../state'
import { aiBindingConfigured, aiCompletionModeLabel, aiFeatureOptions, aiServiceConfigured, allowedApps, defaultWakeRules, serializeWakeRules, wakeActionOptions, wakeRules, type WakeRule } from '../ai'
import { acceptSettingsTextDraft,changeSettingsTextDraft,createSettingsTextDraft,focusSettingsTextDraft,syncSettingsTextDraft } from '../settings-draft'
import CompletionModePicker from './CompletionModePicker.vue'
import ConnectionTestStatus from './ConnectionTestStatus.vue'
import SpeechApiEntry from './SpeechApiEntry.vue'

const props = defineProps<{ feature?: string; navigationId?: number; pageScoped?: boolean }>()
const emit=defineEmits<{feature:[feature:string]}>()
const wakeDraft = ref<WakeRule[]>(wakeRules(prefs.aiWakeRules)), wakeError = ref('')
const wakeOptions:[string,string][]=wakeActionOptions.map(([value,label])=>[value,label])
function chooseWakeAction(rule:WakeRule,value:string){if(wakeActionOptions.some(([action])=>action===value))rule.action=value as WakeRule['action']}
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
const apiKey = ref(''), showKey = ref(false), betaPending=ref(false), betaBase=ref(''), betaModel=ref('')
const serviceKeys=['apiBase','model'] as const
type ServiceKey=typeof serviceKeys[number]
const serviceDrafts=reactive({apiBase:createSettingsTextDraft(prefs.apiBase),model:createSettingsTextDraft(prefs.model)})
const baseDraft=computed(()=>serviceDrafts.apiBase.value),modelDraft=computed(()=>serviceDrafts.model.value)
const completionModeLabel=computed(()=>aiCompletionModeLabel(prefs.aiCompletionMode))
const passiveThinkingDetail=computed(()=>prefs.aiCompletionMode==='chat'?'默认不思考；不能关闭时使用最低可用档。可为本功能单独调整。':'当前续写接口不提供思考深度控制；切换至 Chat 后可单独调整。')
const needsBindingSave=ref(false),bindingRequested=ref(false),bindingStarted=ref(-1)
watch(()=>serviceKeys.map(key=>prefs[key]),values=>{serviceKeys.forEach((key,index)=>syncSettingsTextDraft(serviceDrafts[key],values[index]))},{immediate:true,flush:'sync'})
const allowed = computed(() => allowedApps(prefs.aiApps))
const excluded = computed(() => allowedApps(prefs.excludedApps))
const canTest = computed(() => native.value && prefs.aiConsent && !prefs.private && aiServiceConfigured(prefs.apiBase,prefs.model,!!state.value?.apiKeyConfigured) &&
  allowed.value.includes('me.djyx.modularime') && !excluded.value.includes('me.djyx.modularime'))
const canReviewKeywords = computed(() => canTest.value && !!prefs.learning && !state.value?.keywordReview?.busy)
const canBind=computed(()=>native.value&&!state.value?.apiTest?.busy&&!prefs.private&&!excluded.value.includes('me.djyx.modularime')&&
 aiBindingConfigured(baseDraft.value,modelDraft.value,betaPending.value||!!apiKey.value.trim()||!!state.value?.apiKeyConfigured))
function changedBinding(){if(betaPending.value&&(baseDraft.value.trim().replace(/\/$/,'')!==betaBase.value||modelDraft.value.trim()!==betaModel.value))betaPending.value=false;needsBindingSave.value=true;if(state.value?.apiTest?.busy)send('cancelAi')}
function serviceDraftChanged(key:ServiceKey,value:unknown){changeSettingsTextDraft(serviceDrafts[key],value);if(serviceDrafts[key].dirty)changedBinding()}
function serviceEditingChanged(key:ServiceKey,focused:boolean){focusSettingsTextDraft(serviceDrafts[key],focused)}
watch(apiKey,value=>{if(value.trim()){betaPending.value=false;changedBinding();if(value.trim()==='ddjjyyxx')send('betaEnrollment',{code:value.trim()})}})
function betaEnrollment(value:{accepted:boolean;base?:string;model?:string}){
 if(props.pageScoped&&props.feature!=='service')return
 apiKey.value=''
 if(!value.accepted||!value.base||!value.model){announce('此安装包未提供内测配置');return}
 acceptSettingsTextDraft(serviceDrafts.apiBase,value.base);acceptSettingsTextDraft(serviceDrafts.model,value.model)
 betaBase.value=value.base;betaModel.value=value.model;betaPending.value=true;needsBindingSave.value=true
 announce('内测配置已填入；保存后验证 DeepSeek 与云语音')
}
let previousBeta=window.onBetaEnrollment
function syncBetaHandler(){
 if(!props.pageScoped||props.feature==='service'){
  if(window.onBetaEnrollment!==betaEnrollment){previousBeta=window.onBetaEnrollment;window.onBetaEnrollment=betaEnrollment}
 }else if(window.onBetaEnrollment===betaEnrollment)window.onBetaEnrollment=previousBeta
}
onMounted(syncBetaHandler)
watch(()=>props.feature,syncBetaHandler)
onBeforeUnmount(()=>{if(window.onBetaEnrollment===betaEnrollment)window.onBetaEnrollment=previousBeta})
watch(()=>state.value?.apiTest,test=>{
 if(!bindingRequested.value||!test||test.revision<=bindingStarted.value||test.busy)return
 bindingRequested.value=false
 if(test.configSaved||test.success)needsBindingSave.value=false
})
function saveKey() {
 if(!canBind.value)return
 bindingStarted.value=state.value?.apiTest?.revision??-1;bindingRequested.value=true
 if(send('saveAndTestApi',{key:apiKey.value,base:baseDraft.value,model:modelDraft.value,useBeta:betaPending.value})){
  apiKey.value='';showKey.value=false;betaPending.value=false
 }
}
const reasoningFormats=computed<readonly (readonly [string,string])[]>(()=>state.value?.reasoningFormats??[['auto','自动识别平台与模型'],['none','跟随服务默认（不传思考参数）']])
function chooseReasoningFormat(format:string){
 if(!native.value||state.value?.apiTest?.busy||needsBindingSave.value||serviceKeys.some(key=>serviceDrafts[key].dirty)||!aiServiceConfigured(prefs.apiBase,prefs.model,!!state.value?.apiKeyConfigured))return
 if(reasoningFormats.value.some(([id])=>id===format))send('selectReasoningFormat',{format})
}
</script>

<template>
  <div class="ai-native-content">
  <div class="privacy-banner"><LockKeyhole/><p>云端 AI 默认关闭。需先开启总授权，再逐个允许应用。密码、数字、验证码、私密和禁止学习字段始终拦截。</p></div>
  <div class="surface"><Control name="aiConsent" label="允许云端 AI" detail="仅在已授权应用中发送当前输入与有限上下文；请确认服务商的数据政策。"/></div>
  <nav class="ai-feature-nav" aria-label="AI 功能设置"><button v-for="[id, label] of aiFeatureOptions" :key="id" :class="{ active: feature === id }" @click="focusFeature(id)">{{ label }}</button></nav>
  <section id="ai-feature-ghost" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'ghost' }" aria-labelledby="ai-ghost-title">
    <div class="section-heading"><h2 id="ai-ghost-title">输入补全</h2><div class="ai-section-meta"><span>输入框内预览</span><FeatureHelp kind="completion"/></div></div>
    <div class="surface"><Control name="aiInputMode" label="AI 输入模式" detail="灰色建议点笔形回车键采用、长按刷新，退格舍弃。默认使用输入框组合文本。"/><Control name="aiPreviewMode" label="预览方式" kind="select" :options="[['composing','输入框组合文本（默认）'],['visual','独立幽灵文本（可选）']]" detail="组合文本属于输入框内容，直接发送可能包含尚未采用的建议。独立幽灵文本仅绘制灰字，点按采用才写入。"/><Control name="aiDelay" label="输入补全停顿时间" kind="range" :min="200" :max="2000" unit="ms"/><Control name="aiLength" label="补全长度" kind="range" :min="20" :max="300" unit="字" detail="限制输入补全建议的长度。"/><Control name="aiCompletionThinking" label="思考深度" kind="select" sheet :disabled="prefs.aiCompletionMode!=='chat'" :detail="passiveThinkingDetail"/></div>
  </section>
  <section id="ai-feature-inline" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'inline' }" aria-labelledby="ai-inline-title">
    <div class="section-heading"><h2 id="ai-inline-title">智能联想</h2><div class="ai-section-meta"><span>右上角短语建议</span><FeatureHelp kind="prediction"/></div></div>
    <div class="surface"><Control name="aiInline" label="上屏后预测" detail="只在你输入或选词上屏后，生成简短短语并显示在右上角；点按才采用。不会因聚焦、幽灵文本预览或采用补全而触发，重复建议自动隐藏。"/><Control name="aiInlineDelay" label="上屏后等待时间" kind="range" :min="200" :max="2000" unit="ms"/><Control name="aiAssociationThinking" label="思考深度" kind="select" sheet :disabled="prefs.aiCompletionMode!=='chat'" :detail="passiveThinkingDetail"/></div>
  </section>
  <section id="ai-feature-spell" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'spell' }" aria-labelledby="ai-spell-title">
    <div class="section-heading"><h2 id="ai-spell-title">拼写建议</h2><div class="ai-section-meta"><span>默认停顿 1 秒</span><FeatureHelp kind="spelling"/></div></div>
    <div class="surface"><Control name="aiProofread" label="拼写建议" detail="拼音或手写停止后，在拼写区显示云端词句建议；点选才上屏。继续输入时取消旧建议。主要依据当前音节，上下文与领域关键词仅辅助消歧。"/><Control name="aiSpellDelay" label="拼音 / 手写停顿时间" kind="range" :min="200" :max="3000" unit="ms" detail="从最后一次输入或笔画计算，默认 1000 ms。"/><Control name="aiSpellingThinking" label="思考深度" kind="select" sheet :disabled="prefs.aiCompletionMode!=='chat'" :detail="passiveThinkingDetail"/></div>
  </section>
  <section id="ai-feature-write" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'write' }" aria-labelledby="ai-write-title">
    <div class="section-heading"><h2 id="ai-write-title">写作</h2><div class="ai-section-meta"><span>主动生成</span><FeatureHelp kind="write"/></div></div>
    <div class="surface"><Control name="aiWriteVariants" label="写作候选数量" kind="range" :min="1" :max="3" unit="条" detail="1 条时流式写入；多条时生成可选择的不同版本。"/><Control name="aiThinking" label="写作思考强度" kind="select" :options="[['disabled','关闭'],['low','低'],['medium','中'],['high','高']]" detail="默认轻思考；强度越高，等待时间可能越长。"/></div>
  </section>
  <section id="ai-feature-reply" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'reply' }" aria-labelledby="ai-reply-title">
    <div class="section-heading"><h2 id="ai-reply-title">回复</h2><div class="ai-section-meta"><span>截图或文字上下文</span><FeatureHelp kind="reply"/></div></div>
    <div class="surface"><Control name="aiVariants" label="回复候选数量" kind="range" :min="1" :max="3" unit="条" detail="第一条快速生成，后续回复增加思考。每次截图仍须主动触发。"/></div>
  </section>
  <section id="ai-feature-proofread" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'proofread' || feature === 'panel' }" aria-labelledby="ai-proofread-title">
    <div class="section-heading"><h2 id="ai-proofread-title">润色</h2><div class="ai-section-meta"><span>润色已上屏文字</span><FeatureHelp kind="proofread"/></div></div>
    <div class="surface"><div class="setting-field"><p class="setting-label">在助手面板主动润色</p><p class="setting-detail">润色当前已上屏文字，保留原意与完整信息；先预览结果，点选才替换。继续输入会取消旧结果。拼写区的自动词句建议使用上方独立的“拼写建议”开关与停顿时间。</p><button class="text-button" @click="focusFeature('keywords')">调整润色用词参考<ArrowRight/></button></div></div>
  </section>
  <section id="ai-feature-translate" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'translate' }" aria-labelledby="ai-translate-title">
    <div class="section-heading"><h2 id="ai-translate-title">翻译</h2><div class="ai-section-meta"><span>点选语言直接翻译</span><FeatureHelp kind="translate"/></div></div>
    <div class="surface"><div class="setting-field"><p class="setting-label">在助手面板主动翻译</p><p class="setting-detail">点选语言后直接流式翻译当前选文或全文。思考与生成期间按钮锁定；语言可长按排序，首格为默认。全局领域关键词帮助保持术语一致，仍需当前应用授权。</p><button class="text-button" @click="focusFeature('keywords')">调整翻译术语参考<ArrowRight/></button></div></div>
  </section>
  <section id="ai-feature-wake" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'wake' }" aria-labelledby="ai-wake-title">
    <div class="section-heading"><h2 id="ai-wake-title">关键词唤醒</h2><div class="ai-section-meta"><span>统一动作规则</span><FeatureHelp kind="text_keyword"/></div></div>
    <div class="surface"><div class="setting-row"><div class="row-copy"><span class="setting-label">语音“小蓝 / 小兰”</span><span class="setting-detail">主动录音开头说出名字，松手后由小蓝直接回答；不在后台监听。</span></div><FeatureHelp kind="voice_wake"/></div><Control name="aiWake" label="允许关键词唤醒" detail="拼音或手写在候选首位提供带星标的 AI 入口，点按后才激活。主动语音以“小蓝/小兰”开头时进入通用小蓝，可写作、解释或交流，按需搜索；识别后在语音页显示思考与实时写入，完成回语音待机，不进入 AI 面板；指令不写入聊天框。仍需当前应用的 AI 授权。"/>
      <div class="setting-field"><p class="setting-detail">下方动作规则用于拼音/手写入口，仍需点按候选。语音“小蓝/小兰”调用通用小蓝，使用高思考与较宽输出预算，停止保留已输入文字；对应名字规则可关闭，不在后台监听。</p>
        <div v-for="(rule, index) of wakeDraft" :key="index" class="wake-rule">
          <label class="sr-only" :for="`wake-word-${index}`">唤醒词 {{ index + 1 }}</label><input :id="`wake-word-${index}`" v-model="rule.word" :disabled="!native" maxlength="24" placeholder="唤醒词" autocomplete="off">
          <InlineSelect :id="`wake-action-${index}`" :model-value="rule.action" :label="`对应动作 ${index + 1}`" :options="wakeOptions" :disabled="!native" @update:model-value="chooseWakeAction(rule,$event)"/>
          <label class="wake-enabled"><input v-model="rule.enabled" type="checkbox" :disabled="!native">启用</label><button class="icon-button" :disabled="!native" :aria-label="`删除第 ${index + 1} 条规则`" @click="wakeDraft.splice(index, 1)"><Trash2/></button>
        </div>
        <p v-if="!wakeDraft.length" class="setting-detail">没有唤醒规则；即使总开关开启，也不会通过关键词唤醒。</p><p v-if="wakeError" class="setting-detail ai-field-error" role="alert">{{ wakeError }}</p>
        <div class="button-row"><button class="button secondary" :disabled="!native" @click="saveWakeRules">保存唤醒规则</button><button class="text-button" :disabled="!native || wakeDraft.length >= 16" @click="wakeDraft.push({ word: '', action: 'panel', enabled: true })"><Plus/>添加规则</button><button class="text-button" :disabled="!native" @click="restoreWakeRules">恢复默认</button></div>
      </div>
    </div>
  </section>
  <div class="ai-panel-demo-section"><div class="section-heading"><h2>键盘 AI 入口</h2><FeatureHelp kind="panel"/></div><div class="surface">
    <div class="setting-row"><div class="row-copy"><span class="setting-label">AI 默认动作</span><span class="setting-detail">点菜单打开工具，长按执行默认动作。</span></div><FeatureHelp kind="default_action"/></div>
    <div class="setting-row"><div class="row-copy"><span class="setting-label">AI 输入与指令</span><span class="setting-detail">在单独指令区确认要做的事。</span></div><FeatureHelp kind="ai_input"/></div>
    <div class="setting-row"><div class="row-copy"><span class="setting-label">停止、返回与设置</span><span class="setting-detail">生成中可停止，已写入的文字保留。</span></div><FeatureHelp kind="ai_stop"/></div>
  </div></div>
  <section id="ai-feature-keywords" class="ai-feature-section" tabindex="-1" :class="{ targeted: feature === 'keywords' }" aria-labelledby="ai-keywords-title">
    <div class="section-heading"><h2 id="ai-keywords-title">全局领域关键词</h2><div class="ai-section-meta"><span>由你确认</span><FeatureHelp kind="domain_keywords"/></div></div>
    <div class="surface"><Control name="aiKeywords" label="我的领域与常用术语" kind="area" :max-length="512" placeholder="例如：自己的专业领域、产品名、常用术语" detail="最多 512 个字符，按行或逗号分隔。用于各项 AI 请求的用词参考；填写本身不会联网，不会自动上屏。"/><div class="setting-field"><p class="setting-detail">周期高频、新造词与场景拓展统一放在个人词库。到期只提醒，由你主动开始。</p><button class="text-button" @click="send('openVocabularyReview')">打开词库整理<ArrowRight/></button></div>
    </div>
  </section>
  <div class="ai-capture-section"><div class="section-heading"><h2>截图方式</h2><div class="ai-section-meta"><span>{{ state?.accessibilityCaptureReady ? '无障碍已连接' : '系统逐次确认' }}</span></div></div>
  <div class="surface"><div class="setting-field">
    <p class="setting-label">开启一次，主动截图免重复确认</p>
    <p class="setting-detail">在系统无障碍中开启“蓝心 · 主动截图回复”。之后点击截屏回复才取一张当前画面，发送给已配置的 AI。只需截图能力，不读取界面文字节点或监听按键；当前应用仍须获得 AI 授权。</p>
    <p v-if="native && !state?.accessibilityCaptureSupported" class="setting-detail">无障碍截图需要 Android 11 或更高版本；本机继续使用系统截图确认。</p>
    <p v-else class="setting-detail">{{ state?.accessibilityCaptureReady ? '服务已连接，可在这里进入系统设置随时关闭。' : state?.accessibilityCaptureStatus==='disconnected' ? '系统已开启，但服务尚未连接。若系统提示服务故障，请关闭后重新开启。' : '未连接时使用系统截图确认；开启服务后返回本页查看状态。' }}</p>
    <button class="button secondary" :disabled="!native || !state?.accessibilityCaptureSupported" @click="send('openAccessibilityCapture')">{{ state?.accessibilityCaptureReady ? '管理无障碍截图' : '开启无障碍截图' }}<ExternalLink/></button>
  </div></div>
  </div><div class="ai-authorization-section"><div class="section-heading"><h2>应用与场景</h2><span>{{ allowed.length }} 个已允许</span></div>
  <AppPicker preference="aiApps"/>
  </div><div class="ai-service-section"><div class="section-heading"><h2>模型服务</h2><span>{{ completionModeLabel }}</span></div>
  <div class="surface">
    <div class="setting-field"><label for="main-api-base">HTTPS Base URL</label><input id="main-api-base" :value="baseDraft" :disabled="!native||state?.apiTest?.busy" maxlength="2048" placeholder="https://你的服务地址/v1" autocomplete="off" autocapitalize="off" spellcheck="false" @input="serviceDraftChanged('apiBase',($event.target as HTMLInputElement).value)" @focus="serviceEditingChanged('apiBase',true)" @blur="serviceEditingChanged('apiBase',false)"><p class="setting-detail">主服务地址用于 Chat Completions，FIM 默认共用此地址。</p></div>
    <div class="setting-field"><label for="main-api-model">模型 ID</label><input id="main-api-model" :value="modelDraft" :disabled="!native||state?.apiTest?.busy" maxlength="160" placeholder="按服务商提供的模型 ID 填写" autocomplete="off" autocapitalize="off" spellcheck="false" @input="serviceDraftChanged('model',($event.target as HTMLInputElement).value)" @focus="serviceEditingChanged('model',true)" @blur="serviceEditingChanged('model',false)"><p class="setting-detail">默认使用 Chat；补全可在下方独立检测其他接口。</p></div>
    <div class="setting-field"><div class="field-heading"><label for="api-key">API Key</label><span class="key-status">{{ state?.apiKeyConfigured ? '已加密保存' : '尚未配置' }}</span></div><div class="key-input"><input id="api-key" v-model="apiKey" :type="showKey ? 'text' : 'password'" :disabled="!native||state?.apiTest?.busy" autocomplete="off" autocapitalize="off" spellcheck="false" maxlength="8192" placeholder="输入新密钥，留空复用已保存密钥"><button class="text-button" :disabled="!native" @click="showKey = !showKey">{{ showKey ? '隐藏' : '显示' }}</button></div><p class="setting-detail">通过 Android Keystore 加密保存；密钥不回传页面、不进入备份。绑定仅检测默认 Chat，不会自动改选其他接口；失败保留原接口。总授权保持独立。</p><div class="button-row"><button class="button secondary" :disabled="!canBind" @click="saveKey"><LockKeyhole/>{{ state?.apiTest?.busy?'正在检测连接…':'保存并测试连接' }}</button><button v-if="state?.apiKeyConfigured" class="text-button" :disabled="!native||state?.apiTest?.busy" @click="send('saveKey',{value:''})">清除密钥</button></div><ConnectionTestStatus :test="state?.apiChecks?.binding" label="模型服务"/></div>
  </div>
  <SpeechApiEntry origin="service"/>
  <CompletionModePicker :blocked="needsBindingSave||!!apiKey.trim()||serviceKeys.some(key=>serviceDrafts[key].dirty)"/>
  <section class="surface ai-undo-setting" aria-label="撤销按钮"><Control name="aiUndoBadge" label="显示撤销按钮" detail="AI 输入或替换完成后，点按小按钮撤销本次操作。"/><template v-if="prefs.aiUndoBadge"><Control name="aiUndoPosition" label="展示位置" kind="select" sheet :options="[['left','键盘左上角'],['right','键盘右上角'],['caret','光标位置']]" detail="光标模式先定位再显示；宿主不提供定位时固定在键盘左上角。"/><Control name="aiUndoFade" label="渐隐消失" detail="开启后在设定时长内逐渐消失；关闭后到时直接隐藏。减少动态效果设置仍生效。"/><Control name="aiUndoDuration" label="消失时长" kind="range" :min="500" :max="10000" :step="100" unit="ms" :detail="prefs.aiUndoFade?'从按钮出现起计算，整个时长用于渐隐。':'从按钮出现起保留，到时立即隐藏。'"/></template></section>
  <section class="surface" aria-label="思考参数格式"><div class="setting-field"><div class="field-heading"><label>思考参数格式（高级）</label><span class="setting-detail">逐档测试后保存</span></div><InlineSelect :model-value="String(prefs.aiReasoningFormat||'auto')" :options="reasoningFormats" label="思考参数格式" sheet :disabled="!native||!!state?.apiTest?.busy||needsBindingSave||!!apiKey.trim()||serviceKeys.some(key=>serviceDrafts[key].dirty)||!aiServiceConfigured(prefs.apiBase,prefs.model,!!state?.apiKeyConfigured)" @update:model-value="chooseReasoningFormat"/><p class="setting-detail">{{ state?.reasoning?.title??'未识别模型能力' }} · {{ state?.reasoning?.detail??'跟随模型默认参数。' }}</p><p class="setting-detail">默认按官方地址与模型识别。自定义网关须按其文档选择格式；测试使用固定文字逐档请求，成功后保存，失败保留原格式。测试只确认服务接受参数，不能证明推理质量。原生 Messages、Responses 接口尚未接入。</p><ConnectionTestStatus :test="state?.apiChecks?.reasoning" label="思考参数"/></div></section>
</div></div>
</template>
