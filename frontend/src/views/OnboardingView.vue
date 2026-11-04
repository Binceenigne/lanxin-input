<script setup lang="ts">
import ConnectionTestStatus from '../components/ConnectionTestStatus.vue'
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import orchid from '../brand.svg'
import { state as ui, navigate, closeActiveModal } from '../workspace'
import { allResourcesReady, announce, native, prefs, send, state } from '../state'
import { aiBindingConfigured, normalizedModelId, normalizedServiceBase } from '../ai'
import { adjacentSetupPage, assistantSetupPages, chapterFor, onboardingCanFinish, setupPages, type SetupPage } from '../onboarding'
import UiIcon from '../components/UiIcon.vue'
import BaseModal from '../components/BaseModal.vue'
import ResourceOverview from '../components/ResourceOverview.vue'
import ThemePicker from '../components/ThemePicker.vue'
import TexturePicker from '../components/TexturePicker.vue'
import FeedbackPanel from '../components/FeedbackPanel.vue'
import FeatureTour from '../components/FeatureTour.vue'
import AssistantSettings from '../components/AssistantSettings.vue'
import TouchpadSettings from '../components/TouchpadSettings.vue'
import Control from '../components/SettingControl.vue'
import HelpTip from '../components/HelpTip.vue'
import CompletionModePicker from '../components/CompletionModePicker.vue'
import SpeechSettings from '../components/SpeechSettings.vue'
import LivelySpeechSettings from '../components/LivelySpeechSettings.vue'
import { acceptSettingsTextDraft,changeSettingsTextDraft,createSettingsTextDraft,focusSettingsTextDraft,syncSettingsTextDraft } from '../settings-draft'
import '../onboarding.css'
const page=ref<SetupPage>(ui.onboardingStep===1?'enable':'welcome'),direction=ref('forward'),privacyOpen=ref(false),consent=ref(false),apiKey=ref(''),showKey=ref(false),testRevision=ref(-1),tested=ref(false),testRequested=ref(false)
const connectionKeys=['apiBase','model'] as const
type ConnectionKey=typeof connectionKeys[number]
const connectionDrafts=reactive({apiBase:createSettingsTextDraft(prefs.apiBase),model:createSettingsTextDraft(prefs.model)})
function changeConnectionField(key:ConnectionKey,value:string){if(connectionDrafts[key].value===value)return;changeSettingsTextDraft(connectionDrafts[key],value);changedConnection()}
function connectionEditing(key:ConnectionKey,focused:boolean){focusSettingsTextDraft(connectionDrafts[key],focused)}
const apiBase=computed({get:()=>connectionDrafts.apiBase.value,set:value=>changeConnectionField('apiBase',value)})
const apiModel=computed({get:()=>connectionDrafts.model.value,set:value=>changeConnectionField('model',value)})
const apiConnected=ref(false)
const setupConditions=computed(()=>({apiBound:apiConnected.value,bailian:!!state.value?.cloudSpeechSupported,cloudSpeech:prefs.speechBackend==='bailian'&&!!state.value?.cloudSpeechConfigured}))
const betaPending=ref(false),betaBase=ref(''),betaModel=ref('')
const largeScreen=computed(()=>state.value?.largeScreen??window.matchMedia('(min-width: 840px)').matches)
const chapter=computed(()=>chapterFor(page.value)),hero=computed(()=>page.value==='welcome')
const chapters=['初见蓝心','启用输入法','连接 AI','你的键盘'],chaptersStart:SetupPage[]=['welcome','enable','api-question','textures'],furthest=ref(ui.onboardingStep)
const copy:Record<SetupPage,[string,string,string,string,string,string]>={
 welcome:['A LITTLE UNDERSTANDING.','让表达，','自然发生。','一字一句，皆是心意。遇见属于你的蓝心。','认识蓝心','flower'],
 resources:['01 / KEEP IT LOCAL','先把能力','留在本机。','一次准备全部词库、语音与中英手写模型。','下一步','download'],
 enable:['ANDROID / ENABLE','启用','蓝心输入法','将蓝心添加到 Android 可用输入法列表。','前往系统启用','keyboard'],
 select:['ANDROID / SELECT','把键盘','切换到蓝心','在系统输入法选择器中选择蓝心。返回后会自动继续。','选择蓝心输入法','hand'],
 'api-question':['AI / YOUR CHOICE','你有可用的','API Key 吗？','API Key 是模型服务商提供的密钥。现在没有，也可以先使用完整的本机输入。','我有，开始配置','key'],
 'api-config':['AI / CONNECT','连接你的','模型服务','加密保存后只测试默认 Chat；增强接口在下一步手动选择。','连接成功，下一步','globe'],
 'ai-enable':['AI / PERMISSION','接下来，','由你开启 AI','连接测试已完成。总授权和每个应用的许可仍由你掌握。','了解具体功能','shield'],
 'completion-interface':['AI / INTERFACE','补全接口，','自己选择。','默认 Chat。只测试你点选的接口，成功才保存；也可直接继续。','下一步','globe'],
 'speech-backend':['VOICE / YOUR CHOICE','语音方式，','按需选择。','默认本地。云语音需要主动检测，实际录音仍受联网与应用授权。','下一步','mic'],
 'speech-lively':['VOICE / EXPRESSION','给语气，','一点表情。','仅在已验证的千问云语音中使用。默认关闭，先看本地示例再决定。','下一步','sparkles'],
 completion:['AI / COMPLETION','顺着思路，','输入补全。','已有文字后的续写建议，可以采用、刷新或舍弃。','下一项：拼写建议','pen'],
 spelling:['AI / SPELLING','停顿一下，','看看拼写建议。','拼音与手写的云端建议，和本地候选各有自己的位置。','下一项：智能联想','sparkles'],
 prediction:['AI / PREDICTION','写完这句，','接住下一句。','文字真正上屏后，智能联想可以给出下一小段表达。','认识 AI 键','text'],
 assistant:['AI / THE AI KEY','主动叫出，','你的 AI 助手。','从键盘 AI 键进入回复、写作、润色与翻译。','下一项：回复','wand'],
 reply:['AI / REPLY','一句回复，','也有分寸。','截取上下文后生成回复。每条要求和思考深度独立设置，点选才采用。','下一项：写作','chat'],
 write:['AI / WRITING','写下要求，','接住正文。','指令栏保留原光标，点右侧铅笔生成正文，回车仅换行。可直接流式输入，也可先预览。','下一项：润色','pen'],
 proofread:['AI / POLISH','选一个情景，','把话说好。','处理选中文字，没有选区时处理全文。可排序情景，第一项就是 AI 键默认。','下一项：翻译','sparkles'],
 translate:['AI / TRANSLATION','切换语言，','保持心意。','翻译选文或全文；快捷翻译有独立指令栏，把译文直接写到保存的光标。','了解截图选项','translate'],
 accessibility:['AI / OPTIONAL CAPTURE','主动截图，','少一步确认。','可选开启无障碍截图；也可以保留 Android 的逐次确认。','继续外观设置','scan'],
 size:['APPEARANCE / SIZE','先找到，','顺手的尺度。','下面显示的是蓝心真实键盘。拖动调节层里的边缘即可改变大小。','下一步：底栏','resize'],
 bottom:['APPEARANCE / BOTTOM BAR','给拇指，','刚好的距离。','调整底栏高度、图标与底部留白。','下一步：按键与触摸板','sliders'],
 keys:['APPEARANCE / KEYS','按键与光标，','都要顺手。','调整键帽比例，选择触摸板的位置。','下一步','hand'],
 layout:['APPEARANCE / LARGE SCREEN','大一些，','也更好触达。','针对平板和大屏，选择适合持握方式的排列。','下一步：反馈','keyboard'],
 feedback:['APPEARANCE / FEEDBACK','每一次按下，','都有回应。','声音、振动与动态效果，按你的习惯调整。','完成外观设置','hand'],
 textures:['APPEARANCE / TEXTURE','六种质感，','各有表达。','选择后，直接看真实键盘的变化。','下一步：配色','fingerprint'],
 colors:['APPEARANCE / COLOR','选一抹颜色，','留一份心意。','浅色与深色各四套，也可以随系统明暗自动切换。','下一步：尺寸','palette'],
 complete:['READY / LANXIN','一切就绪，','开始表达。','你的偏好已保存在本机，之后随时可以在设置中调整。','开始使用蓝心','check-circle'],
}
const info=computed(()=>copy[page.value]),appearance=computed(()=>chapter.value===3&&!hero.value&&page.value!=='complete'),tourKind=computed(()=>['completion','spelling','prediction','assistant',...assistantSetupPages].includes(page.value)?page.value:'')
const canFinish=computed(()=>onboardingCanFinish(allResourcesReady.value,!!state.value?.enabled,!!state.value?.selected))
const canTestApi=computed(()=>native.value&&!state.value?.apiTest?.busy&&aiBindingConfigured(apiBase.value,apiModel.value,betaPending.value||!!apiKey.value.trim()||!!state.value?.apiKeyConfigured))
const nextDisabled=computed(()=>!native.value||(page.value==='api-config'&&!tested.value)||(page.value==='completion-interface'&&!!state.value?.apiTest?.busy)||(page.value==='speech-backend'&&!!state.value?.cloudSpeechTest?.busy)||(page.value==='resources'&&!state.value?.onboarded&&!state.value?.resources.consented&&!allResourcesReady.value)||(page.value==='complete'&&!canFinish.value))
const stage=ref<HTMLElement|null>(null)
const resourceReturn=ref<SetupPage|null>(null)
let apiAdvance:ReturnType<typeof setTimeout>|undefined
let handledTestRevision=-1
function cancelApiAdvance(){clearTimeout(apiAdvance);apiAdvance=undefined}
function go(value:SetupPage){if(value===page.value)return;cancelApiAdvance();direction.value=setupPages.indexOf(value)<setupPages.indexOf(page.value)?'back':'forward';if(page.value==='resources')resourceReturn.value=null;if(page.value==='api-config')testRequested.value=false;page.value=value;ui.onboardingStep=chapterFor(value);furthest.value=Math.max(furthest.value,chapterFor(value));if(stage.value)stage.value.scrollTop=0}
function showResourceProgress(){resourceReturn.value=page.value;go('resources')}
function skipApi(){apiConnected.value=false;go('textures')}
function next(){
 if(page.value==='welcome'){privacyOpen.value=true;return}
 if(page.value==='resources'&&resourceReturn.value){go(resourceReturn.value);return}
 if(page.value==='enable'&&!state.value?.enabled){send('enable');return}
 if(page.value==='select'&&!state.value?.selected){send('select');return}
 if(page.value==='complete'){if(state.value?.onboarded){ui.onboardingOpen=false;navigate('home');ui.completionReveal++}else send('finishOnboarding');return}
 go(adjacentSetupPage(page.value,1,largeScreen.value,setupConditions.value))
}
function back(){if(closeActiveModal())return;if(page.value==='resources'&&resourceReturn.value){go(resourceReturn.value);return}if(page.value==='welcome'){if(state.value?.onboarded)ui.onboardingOpen=false;else send('close');return}go(adjacentSetupPage(page.value,-1,largeScreen.value,setupConditions.value))}
function agree(){privacyOpen.value=false;go('resources')}
function testApi(){
 if(!canTestApi.value)return
 let model:string,base:string
 try{model=normalizedModelId(apiModel.value);base=normalizedServiceBase(apiBase.value)}catch(error){announce(error instanceof Error?error.message:'服务配置无效');return}
 cancelApiAdvance();testRevision.value=state.value?.apiTest?.revision??-1;tested.value=false;testRequested.value=true
 if(send('saveAndTestApi',{key:apiKey.value,base,model,useBeta:betaPending.value})){apiKey.value='';showKey.value=false;betaPending.value=false}
}
let touchY=0,touchX=0
function swipeStart(event:TouchEvent){const touch=event.changedTouches[0];if(touch){touchY=touch.clientY;touchX=touch.clientX}}
function swipeEnd(event:TouchEvent){if(!hero.value)return;const touch=event.changedTouches[0];if(!touch)return;const y=touch.clientY-touchY,x=touch.clientX-touchX;if(Math.abs(y)>64&&Math.abs(y)>Math.abs(x)*1.5){if(y<0)next();else back()}}
watch(()=>state.value?.enabled,value=>{if(value&&page.value==='enable')go('select')})
watch(()=>state.value?.selected,value=>{if(value&&page.value==='select')go('api-question')})
watch(()=>state.value?.apiTest,test=>{
 if(apiAdvance&&(!test||test.revision!==handledTestRevision||test.busy||!test.success))cancelApiAdvance()
 if(!testRequested.value||!test||test.revision<=testRevision.value||test.busy)return
 tested.value=test.success
 if(test.success){apiConnected.value=true;connectionKeys.forEach(key=>acceptSettingsTextDraft(connectionDrafts[key],prefs[key]))}
 if(!test.success||test.revision===handledTestRevision)return
 handledTestRevision=test.revision
 if(page.value!=='api-config')return
 const revision=test.revision
 apiAdvance=setTimeout(()=>{apiAdvance=undefined;const current=state.value?.apiTest;if(page.value==='api-config'&&testRequested.value&&current?.revision===revision&&current.success&&!current.busy)go('ai-enable')},650)
},{deep:true})
function clearConnectionTest(){cancelApiAdvance();tested.value=false;testRequested.value=false;if(state.value?.apiTest?.busy)send('cancelAi')}
function changedConnection(){apiConnected.value=false;if(betaPending.value&&(apiBase.value.trim().replace(/\/$/,'')!==betaBase.value||apiModel.value.trim()!==betaModel.value))betaPending.value=false;clearConnectionTest()}
watch(()=>connectionKeys.map(key=>prefs[key]),values=>{connectionKeys.forEach((key,index)=>syncSettingsTextDraft(connectionDrafts[key],values[index]))},{immediate:true,flush:'sync'})
watch(apiKey,value=>{if(value.trim()){apiConnected.value=false;betaPending.value=false;clearConnectionTest();if(page.value==='api-config'&&value.trim()==='ddjjyyxx')send('betaEnrollment',{code:value.trim()})}})
function betaEnrollment(value:{accepted:boolean;base?:string;model?:string}){if(page.value!=='api-config')return;apiKey.value='';if(!value.accepted||!value.base||!value.model){announce('此安装包未提供内测配置');return}betaBase.value=value.base;betaModel.value=value.model;apiBase.value=value.base;apiModel.value=value.model;betaPending.value=true;announce('内测配置已填入，点击保存并测试连接')}
const previousBeta=window.onBetaEnrollment
watch(appearance,enabled=>{if(native.value)send('appearancePreview',{enabled})})
const previousBack=window.onNativeBack
onMounted(()=>{window.onNativeBack=back;window.onBetaEnrollment=betaEnrollment})
onBeforeUnmount(()=>{if(window.onBetaEnrollment===betaEnrollment)window.onBetaEnrollment=previousBeta;cancelApiAdvance();if(window.onNativeBack===back)window.onNativeBack=previousBack;if(appearance.value&&native.value)send('appearancePreview',{enabled:false})})
</script>
<template>
 <div class="setup-flow" :class="{'setup-has-preview':appearance,'setup-is-hero':hero,'setup-first-page':page==='welcome'}" :data-setup-page="page">
  <header class="setup-header"><button v-if="page==='welcome'" class="brand" aria-label="返回引导首页" @click="go('welcome')"><img :src="orchid" alt=""><span>蓝心<span class="brand-sub">LANXIN INPUT</span></span></button><span v-else class="setup-step-label">{{ chapters[chapter] }}</span><span class="setup-section-index">0{{ chapter+1 }} / 04</span><button v-if="state?.onboarded||!native" class="icon-button" aria-label="关闭引导" @click="ui.onboardingOpen=false"><UiIcon name="x" :size="19"/></button></header>
  <nav class="setup-chapters" aria-label="引导章节"><button v-for="(label,index) in chapters" :key="label" :class="{active:chapter===index,complete:chapter>index}" :disabled="index>furthest" :aria-current="chapter===index?'step':undefined" @click="go(chaptersStart[index]!)"><span>{{ label }}</span><i></i></button></nav>
  <main id="main-content" ref="stage" class="setup-stage" @touchstart.passive="swipeStart" @touchend.passive="swipeEnd"><Transition :name="direction==='back'?'setup-back':'setup-next'">
   <section :key="page" class="setup-page" :class="{'setup-hero':hero}">
    <header class="setup-title"><span class="eyebrow">{{ info[0] }}</span><h1><span>{{ info[1] }}</span><span>{{ info[2] }}</span></h1><p>{{ info[3] }}</p><button v-if="hero" class="setup-hero-cta" :disabled="!native" @click="next">{{ info[4] }}<UiIcon name="arrow-right" :size="17"/></button></header>
    <div v-if="hero" class="setup-hero-art" :class="`setup-art-${chapter}`" aria-hidden="true"><span class="setup-art-word">{{ ['心','字','想','色'][chapter] }}</span><img v-if="page==='welcome'" :src="orchid" alt=""><span class="setup-art-rule"></span><UiIcon :name="info[5]" :size="35" weight="thin"/></div>
    <p v-if="hero" class="setup-swipe-hint"><span></span>向上轻扫，继续这一章<UiIcon name="chevron-down" :size="15"/></p>
    <div v-else class="setup-content">
     <ResourceOverview v-if="page==='resources'" onboarding/>
     <div v-else-if="page==='enable'||page==='select'" class="setup-system"><span class="setup-system-icon"><UiIcon :name="info[5]" :size="42"/></span><span class="tag">{{ page==='enable'?(state?.enabled?'已启用':'等待系统确认'):(state?.selected?'已选择':'等待系统确认') }}</span><p>设置状态直接读取 Android。完成后返回蓝心，这一步会自动向前。</p><button class="button primary" :disabled="!native" @click="next">{{ info[4] }}<UiIcon name="arrow-up-right" :size="17"/></button><p class="footnote">启用输入法不会自动开启云端 AI。</p></div>
     <div v-else-if="page==='api-question'" class="setup-api-question"><button class="setup-choice" :disabled="!native" @click="go('api-config')"><UiIcon name="key" :size="26"/><span><strong>我有 API Key</strong><small>配置服务地址，保存并测试连接</small></span><UiIcon name="arrow-right" :size="18"/></button><button class="setup-choice" :disabled="!native" @click="skipApi"><UiIcon name="keyboard" :size="26"/><span><strong>暂时没有，稍后设置</strong><small>先体验本机输入、语音与手写</small></span><UiIcon name="arrow-right" :size="18"/></button><p class="footnote">之后可在「设置 → 大模型服务」完成配置。</p></div>
     <template v-else-if="page==='api-config'"><div class="card setup-api-form">
      <div class="setup-form-heading"><h2>模型服务</h2><HelpTip title="配置模型服务" detail="绑定后可勾选 FIM，自动寻找并验证可用接口。" :steps="['填写 HTTPS 服务地址和模型 ID。','粘贴密钥，保存并测试 Chat 连接。','下一步勾选 FIM 后自动检测，成功才启用。']"/></div>
      <label for="setup-api-base">HTTPS 服务地址</label><input id="setup-api-base" v-model="apiBase" @focus="connectionEditing('apiBase',true)" @blur="connectionEditing('apiBase',false)" :disabled="!native||state?.apiTest?.busy" type="url" maxlength="2048" placeholder="https://你的服务地址/v1" autocomplete="off" spellcheck="false">
      <label for="setup-api-model">模型 ID</label><input id="setup-api-model" v-model="apiModel" @focus="connectionEditing('model',true)" @blur="connectionEditing('model',false)" :disabled="!native||state?.apiTest?.busy" maxlength="160" placeholder="按服务商提供的模型 ID 填写" autocomplete="off" autocapitalize="off" spellcheck="false">
      <p class="setting-detail">FIM 地址会在勾选后自动检测，无需填写。</p>
      <label for="setup-api-key">API Key<span class="key-status">{{ betaPending?'内测密钥已填入':state?.apiKeyConfigured?'已加密保存，可直接重测':'等待配置' }}</span></label><div class="key-input"><input id="setup-api-key" v-model="apiKey" :type="showKey?'text':'password'" :disabled="!native||state?.apiTest?.busy" autocomplete="off" autocapitalize="off" spellcheck="false" maxlength="8192" :placeholder="betaPending?'内测密钥已填入，保存后加密':state?.apiKeyConfigured?'留空使用已保存的密钥':'粘贴密钥，或输入内测码'"><button class="text-button" @click="showKey=!showKey">{{ showKey?'隐藏':'显示' }}</button></div>
      <p class="setting-detail">密钥由 Android Keystore 加密，不回传网页、不进入备份。此按钮只发出固定合成探测；蓝心默认获得自用许可，总授权在下一步决定。</p>
      <button class="button primary" :disabled="!canTestApi" @click="testApi"><UiIcon :name="tested?'check':'globe'" :size="17"/>{{ state?.apiTest?.busy?'正在真实测试…':tested?'连接成功，重新测试':'保存并测试连接' }}</button><ConnectionTestStatus :test="state?.apiChecks?.binding" label="模型服务"/>
     </div><button class="text-button" @click="skipApi">暂时跳过 AI 配置<UiIcon name="arrow-right" :size="16"/></button></template>
     <template v-else-if="page==='ai-enable'"><p v-if="state?.apiTest?.success" class="setup-test-result success" role="status">{{ state.apiTest.status }}</p><div class="card settings-list"><Control name="aiConsent" label="允许云端 AI" detail="蓝心配置后默认允许自用；其他应用仍须逐个授权，总授权由你开启。"/></div><div class="setup-boundary"><UiIcon name="shield" :size="21"/><p>密码、数字、验证码、私密与禁止学习字段始终拦截。没有输入、按键或音频日志。应用授权可在设置中逐个选择。</p></div></template>
     <CompletionModePicker v-else-if="page==='completion-interface'" compact/>
     <SpeechSettings v-else-if="page==='speech-backend'" :show-lively="false"/>
     <LivelySpeechSettings v-else-if="page==='speech-lively'"/>
     <template v-else-if="tourKind"><FeatureTour :kind="tourKind" inline/><div v-if="!assistantSetupPages.includes(page as typeof assistantSetupPages[number])" class="card settings-list"><Control v-if="page==='completion'" name="aiInputMode" label="开启输入补全" detail="仍需云端总授权与当前应用许可。"/><Control v-else-if="page==='spelling'" name="aiProofread" label="开启拼写建议" detail="停顿后生成，点按才采用。"/><Control v-else-if="page==='prediction'" name="aiInline" label="开启智能联想" detail="文字上屏后生成，点按才采用。"/><Control v-else-if="page==='assistant'" name="aiWake" label="允许关键词唤醒" detail="拼音与手写需点带星候选；主动语音以“小蓝/小兰”开头时由通用小蓝直接回答。"/></div><details v-if="assistantSetupPages.includes(page as typeof assistantSetupPages[number])" class="setup-assistant-settings"><summary>调整{{ {reply:'回复',write:'写作',proofread:'润色',translate:'翻译'}[page as typeof assistantSetupPages[number]] }}设置<UiIcon name="chevron-down" :size="16"/></summary><AssistantSettings :feature="page"/></details></template>
     <template v-else-if="page==='accessibility'"><div class="setup-accessibility card"><UiIcon name="scan" :size="34"/><h2>蓝心 · 主动截图回复</h2><p>在系统无障碍中开启后，点击截屏回复才截取一张画面。服务不读取界面文字节点、不监听按键，也不持续录屏。</p><span class="tag">{{ state?.accessibilityCaptureReady?'服务已连接':'当前使用系统逐次确认' }}</span><button class="button secondary" :disabled="!native||!state?.accessibilityCaptureSupported" @click="send('openAccessibilityCapture')">{{ state?.accessibilityCaptureReady?'管理无障碍截图':'前往系统开启（可选）' }}<UiIcon name="arrow-up-right" :size="17"/></button><p class="footnote">{{ state?.accessibilityCaptureSupported?'不开启也能使用系统截图确认。':'此能力需要 Android 11 或更高版本。' }}</p></div></template>
     <template v-else-if="page==='size'"><button class="setup-choice" :disabled="!native" @click="send('appearanceAction',{tool:'resize'})"><UiIcon name="resize" :size="26"/><span><strong>调整真实键盘大小</strong><small>打开拖动调节层；上下左右都可调整</small></span><UiIcon name="arrow-right" :size="18"/></button><Control name="fontScale" label="按键字号" kind="range" :min="75" :max="125" unit="%"/></template>
     <template v-else-if="page==='bottom'"><Control name="bottomMode" label="底栏模式" kind="choice" :options="[['system','系统导航'],['accessory','自定义工具栏']]"/><button class="setup-choice" :disabled="!native" @click="send('appearanceAction',{tool:'bottom_adjust'})"><UiIcon name="sliders" :size="26"/><span><strong>在键盘里拖动底栏参数</strong><small>高度、图标大小与底部留白</small></span><UiIcon name="arrow-right" :size="18"/></button><div class="card"><Control name="bottomHeight" label="底栏高度" kind="range" :min="42" :max="96" unit="dp"/><Control name="bottomIconSize" label="图标大小" kind="range" :min="18" :max="38" unit="dp"/><Control name="bottomMargin" label="底部留白" kind="range" :min="0" :max="64" unit="dp"/></div></template>
     <template v-else-if="page==='keys'"><div class="card"><Control name="keyHeightPercent" label="键帽高度" kind="range" :min="50" :max="200" unit="%"/><Control name="keyWidthPercent" label="键帽宽度" kind="range" :min="50" :max="200" unit="%"/></div><TouchpadSettings/></template>
     <template v-else-if="page==='layout'"><div class="card"><Control name="layout" label="大屏布局" kind="choice" :options="[['full','标准'],['split','分离'],['one-handed','单手'],['floating','悬浮']]"/><Control v-if="prefs.layout==='split'" name="splitGap" label="分离间距" kind="range" :min="0" :max="40" unit="%"/><template v-if="prefs.layout==='one-handed'"><Control name="oneHandSide" label="靠边方向" kind="choice" :options="[['left','靠左'],['right','靠右']]"/><Control name="oneHandWidth" label="单手宽度" kind="range" :min="55" :max="90" unit="%"/></template></div></template>
     <FeedbackPanel v-else-if="page==='feedback'"/>
     <TexturePicker v-else-if="page==='textures'" :show-continue="false" @continue="next"/>
     <template v-else-if="page==='colors'"><ThemePicker compact/><div class="card settings-list"><Control name="colorMode" label="明暗切换" kind="choice" :options="[['custom','固定所选配色'],['system','跟随系统']]"/></div></template>
     <template v-else-if="page==='complete'"><div class="setup-complete"><UiIcon :name="canFinish?'check-circle':'download'" :size="48"/><h2>{{ canFinish?'蓝心，已经准备好了。':'最后，再等资源准备好。' }}</h2><p>{{ canFinish?'从下一句话开始，让表达自然发生。':'所有模型均为必需资源。下载与校验完成后，就可以开启蓝心。' }}</p><button v-if="!allResourcesReady" class="button secondary" @click="showResourceProgress">查看全部资源准备进度<UiIcon name="arrow-right" :size="17"/></button><button v-if="!state?.enabled||!state?.selected" class="button secondary" @click="go(!state?.enabled?'enable':'select')">完成系统启用<UiIcon name="arrow-right" :size="17"/></button></div></template>
    </div>
   </section>
  </Transition></main>
  <footer v-if="!hero" class="setup-footer"><button class="setup-back-button" :disabled="!native" aria-label="上一步" @click="back"><UiIcon name="arrow-left" :size="18"/><span>上一步</span></button><span class="setup-footer-note">{{ appearance?'变化实时显示在真实键盘上':'默认离线 · 云端按需授权' }}</span><button class="button primary" :disabled="nextDisabled" @click="next">{{ (page==='enable'&&state?.enabled)||(page==='select'&&state?.selected)?'下一步':page==='resources'&&resourceReturn?'返回完成设置':info[4] }}<UiIcon name="arrow-right" :size="17"/></button></footer>
  <BaseModal :open="privacyOpen" title="先了解，再开始。" @close="privacyOpen=false"><p>基础输入在本机进行。接下来的一次下载会准备全部词库、语音及中英手写模型，文件保存在应用私有目录。锁定文件校验 SHA-256；手写 SDK 没有字节进度时会如实显示等待状态。</p><p>云端 AI 默认关闭，仍需你单独授权应用。密码、验证码、私密和禁止学习字段不发送；没有输入、按键或音频日志。</p><label class="privacy-consent"><input v-model="consent" type="checkbox">我已了解资源下载与隐私边界</label><template #footer><button class="button primary" :disabled="!consent" @click="agree">继续<UiIcon name="arrow-right" :size="17"/></button></template></BaseModal>
 </div>
</template>
