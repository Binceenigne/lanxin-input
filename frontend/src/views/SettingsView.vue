<script setup lang="ts">
import { computed, ref } from 'vue'
import brand from '../brand.svg'
import { native, prefs, send, state, speechReady, handwritingReady } from '../state'
import { navigate, restartOnboarding, state as workspace, openNativeToolbar, settingsParent } from '../workspace'
import UiIcon from '../components/UiIcon.vue'
import SettingRow from '../components/SettingRow.vue'
import SettingsEntry from '../components/SettingsEntry.vue'
import { entryDemos,entryDetails,entrySteps } from '../settings-help'
import Control from '../components/SettingControl.vue'
import ResourceOverview from '../components/ResourceOverview.vue'
import AiSettings from '../components/AiSettings.vue'
import AssistantSettings from '../components/AssistantSettings.vue'
import {assistantEntries} from '../assistant'
import BackupSettings from '../components/BackupSettings.vue'
import PhraseSettings from '../components/PhraseSettings.vue'
import VocabularyManager from '../components/VocabularyManager.vue'
import VocabularyReport from '../components/VocabularyReport.vue'
import HardwareKeyboardSettings from '../components/HardwareKeyboardSettings.vue'
import SpeechSettings from '../components/SpeechSettings.vue'
import SpeechApiSettings from '../components/SpeechApiSettings.vue'
import TouchpadSettings from '../components/TouchpadSettings.vue'
import StylusSettings from '../components/StylusSettings.vue'
import DemoCatalog from '../components/DemoCatalog.vue'
import AppPicker from '../components/AppPicker.vue'
import BaseModal from '../components/BaseModal.vue'
import beautifulLicense from '../../licenses/beautiful-ui-vue.txt?raw'
import { licenseNotices } from '../../licenses/notices'
import { phosphorNotices } from '../../licenses/phosphor'
import '../settings.css'
const props=withDefaults(defineProps<{page?:string}>(),{page:'root'})
const search=computed({get:()=>workspace.settingsSearch,set:value=>{workspace.settingsSearch=value}}),confirmAction=ref('')
const entries=[
 {id:'appearance',label:'键盘外观',description:'质感、配色、背景、尺寸与反馈',icon:'palette',group:'外观与布局',words:'主题 万象 颜色 键帽 间距'},
 {id:'input-method',label:'输入法状态',description:'查看启用状态与系统选择',icon:'keyboard',group:'日常输入',words:'系统 切换 默认 启用'},
 {id:'models',label:'本地模型',description:'全部词库、语音与中英手写模型',icon:'cpu',group:'日常输入',words:'下载 安装 暂停 本地 全部'},
 {id:'speech',label:'语音识别',description:'本地与千问云语音，按需选择',icon:'mic',group:'日常输入',words:'录音 语音 云端 百炼 实时 千问 活泼 情绪 表情 颜文字'},
 {id:'stylus',label:'手写笔',description:'笔尖书写、防掌触与摩擦反馈',icon:'pen',group:'日常输入',words:'联想 华为 小米 vivo oppo 三星 谷歌 全屏 半屏 手写笔 触觉 压感'},
 {id:'vocabulary',label:'我的词库',description:'自造词、常用片段与外部词库',icon:'text',group:'日常输入',words:'词频 添加 导入 导出 常用语 外部 Rime 整理 拓词'},
 {id:'speech-api',label:'语音独立 API',description:'为云语音单独配置与检测服务',icon:'mic',group:'语音配置',words:'语音 独立 服务 密钥 模型'},
 {id:'vocabulary-report',label:'词汇报告',description:'新增词场景与增量拓展结果',icon:'text',group:'词库报告',words:'报告'},
 {id:'toolbar',label:'工具栏',description:'在真实键盘中添加与排序',icon:'sliders',group:'日常输入',words:'底栏 大小 图标 拖动 长按'},
 {id:'hardware',label:'外设键盘',description:'条形、卡片候选与独立音节显示',icon:'keyboard',group:'日常输入',words:'物理 蓝牙 USB 电脑 外接 候选 数量 字号 行高 圆角 宽度 音节'},
 {id:'enhancement',label:'快捷手势',description:'滑动删除、触摸板与快捷录音',icon:'hand',group:'日常输入',words:'退格 空格 全局手写 光标 选择'},
 {id:'ai',label:'AI 能力',description:'选字、续写与主动处理文字',icon:'sparkles',group:'智能与服务',words:'云端 总开关 智能'},
 {id:'service',label:'大模型服务',description:'连接、模型与 API Key',icon:'globe',group:'智能与服务',words:'Base URL 接口 网络 测试'},
 {id:'authorization',label:'应用授权',description:'决定在哪些应用使用 AI',icon:'app',group:'智能与服务',words:'微信 QQ 权限 默认动作'},
 {id:'demos',label:'功能演示',description:'App 自动播放 AI 与快捷手势',icon:'play',group:'智能与服务',words:'教学 帮助 录音 小蓝 空格 触摸板 退格 上滑 回复 写作 润色 翻译 默认动作 停止'},
 {id:'privacy',label:'隐私与通用',description:'数据边界与重新引导',icon:'shield',group:'关于蓝心',words:'协议 学习 清除 重置'},
 {id:'backup',label:'设置备份',description:'选择分组，导出与恢复 .bset',icon:'download',group:'关于蓝心',words:'备份 还原 导入 导出 数据迁移'},
 {id:'about',label:'关于蓝心',description:'让表达，自然发生',icon:'info',group:'关于蓝心',words:'版本 设计 许可'},
 {id:'completion',label:'输入补全',description:'AI 输入、独立预览与补全长度',icon:'pen',group:'AI 功能',words:'幽灵文本 停顿 内联'},
 {id:'prediction',label:'智能联想',description:'选词上屏后，预测下一句',icon:'text',group:'AI 功能',words:'内联 上屏 等待'},
 {id:'spelling',label:'拼写建议',description:'从拼音与手写找到合适的词',icon:'sparkles',group:'AI 功能',words:'选字 拼音 手写 停顿'},
 {id:'assistant',label:'主动 AI 助手',description:'回复、写作、润色与翻译',icon:'wand',group:'AI 功能',words:'思考 候选 数量 截图 无障碍'},
 {id:'keywords',label:'关键词',description:'唤醒规则与领域用词',icon:'key',group:'AI 功能',words:'小蓝 小兰 整理 七天'}]
const results=computed(()=>entries.filter(e=>`${e.label} ${e.description} ${e.words}`.toLowerCase().includes(search.value.trim().toLowerCase())))
const current=computed(()=>entries.find(e=>e.id===props.page)??assistantEntries.find(e=>e.id===props.page))
const aiPage=computed(()=>({completion:'ghost',prediction:'inline',spelling:'spell',assistant:'assistant',keywords:'keywords',service:'service',authorization:'authorization'} as Record<string,string>)[props.page])
const aiFeatures=computed(()=>entries.filter(e=>e.group==='AI 功能'))
function go(page:string){if(page==='appearance'){navigate('settings','appearance');return}if(page==='toolbar')openNativeToolbar();else navigate('settings',page)}
function aiFeature(feature:string){go(({ghost:'completion',inline:'prediction',spell:'spelling',keywords:'keywords',wake:'keywords',reply:'reply',write:'write',proofread:'proofread',translate:'translate'} as Record<string,string>)[feature]??'assistant')}
function confirm(){send(confirmAction.value);confirmAction.value=''}
</script>
<template>
  <section class="settings-view" :data-settings-page="page"><button v-if="page!=='root'" class="settings-back" @click="go(settingsParent(page))"><UiIcon name="arrow-left" :size="18"/>{{ page==='speech-api'?(workspace.speechApiOrigin==='service'?'大模型服务':'语音识别'):page==='vocabulary-report'?'我的词库':['reply','write','proofread','translate'].includes(page)?'主动 AI 助手':['completion','prediction','spelling','assistant','keywords'].includes(page)?'AI 能力':'全部设置' }}</button>
  <template v-if="page==='root'"><div class="settings-index-layout"><aside class="settings-index-intro"><header class="settings-header"><p class="eyebrow">MAKE IT YOURS</p><h1 class="page-heading">偏好，刚刚好。</h1><p class="page-description">把输入调整成你喜欢的样子。</p></header><div class="settings-search" role="search" aria-label="搜索设置"><UiIcon name="search" :size="19"/><input v-model="search" class="settings-search-query" type="search" aria-label="搜索设置" placeholder="搜索补全、手写、权限…" autocomplete="off"><button v-if="search" class="settings-search-clear" aria-label="清除搜索" @click="search=''"><UiIcon name="x" :size="17"/></button></div></aside><div class="settings-index-content"><section v-if="search.trim()" class="settings-search-results"><div class="settings-results-heading"><h2 class="section-heading">搜索结果</h2><p class="settings-results-count" role="status">找到 {{ results.length }} 项设置</p></div><div v-if="results.length" class="card settings-list"><SettingsEntry v-for="entry in results" :key="entry.id" :label="entry.label" :description="entry.description" :icon="entry.icon" :help="entryDemos[entry.id]" :help-detail="entryDetails[entry.id]" :help-steps="entrySteps[entry.id]" @click="go(entry.id)"/></div><div v-else class="card settings-search-empty"><UiIcon name="search" :size="26"/><h3>没有找到相关设置</h3><p>换一个关键词，或查看全部设置。</p><button class="button secondary" @click="search=''">清除搜索</button></div></section><div v-else class="settings-index-groups"><section v-for="group in ['外观与布局','日常输入','智能与服务','关于蓝心']" :key="group" class="settings-group"><h2 class="section-heading">{{ group }}</h2><div class="card settings-list"><SettingsEntry v-for="entry in entries.filter(e=>e.group===group)" :key="entry.id" :label="entry.label" :description="entry.description" :icon="entry.icon" :help="entryDemos[entry.id]" :help-detail="entryDetails[entry.id]" :help-steps="entrySteps[entry.id]" @click="go(entry.id)"/></div></section></div></div></div></template>
  <template v-else><header class="settings-header"><p class="eyebrow">LANXIN / SETTINGS</p><h1 class="page-heading">{{ current?.label || '开源许可' }}</h1><p class="page-description">{{ current?.description }}</p></header>
    <div v-if="page==='input-method'" class="card settings-list"><div class="setting-row"><div class="row-copy"><span class="setting-label">系统已启用</span><span class="setting-detail">{{ state?.enabled?'蓝心已在系统可用输入法列表中。':'先在 Android 系统中启用蓝心。' }}</span></div><span class="tag">{{ state?.enabled?'已启用':'尚未启用' }}</span></div><div class="setting-row"><div class="row-copy"><span class="setting-label">当前输入法</span><span class="setting-detail">{{ state?.selected?'当前已选择蓝心输入法。':'选择蓝心后，即可在文字输入框中使用。' }}</span></div><span class="tag">{{ state?.selected?'蓝心':'其他输入法' }}</span></div><div class="setting-field button-row"><button class="button secondary" :disabled="!native" @click="send('enable')">{{ state?.enabled?'管理系统输入法':'前往系统启用' }}<UiIcon name="keyboard" :size="17"/></button><button class="button primary" :disabled="!native" @click="send('select')">{{ state?.selected?'切换输入法':'选择蓝心输入法' }}<UiIcon name="arrow-right" :size="17"/></button></div></div>
    <ResourceOverview v-else-if="page==='models'"/>
    <SpeechSettings v-else-if="page==='speech'"/>
    <StylusSettings v-else-if="page==='stylus'"/>
    <SpeechApiSettings v-else-if="page==='speech-api'"/>
    <DemoCatalog v-else-if="page==='demos'"/>
    <template v-else-if="page==='ai'"><div class="notice"><UiIcon name="shield" :size="20"/><p>云端默认关闭。密码、数字、私密和禁止学习字段始终拦截；各项能力还需要当前应用授权。</p></div><div class="card settings-list"><Control name="aiConsent" label="允许云端 AI" detail="先开启总授权，再逐个允许应用。"/></div><div class="card settings-list ai-feature-index"><SettingsEntry v-for="entry in aiFeatures" :key="entry.id" :label="entry.label" :description="entry.description" :icon="entry.icon" :help="entryDemos[entry.id]" @click="go(entry.id)"/></div><div class="card settings-list"><SettingRow label="应用授权" description="查看本机应用与默认场景" icon="app" @click="go('authorization')"/><SettingRow label="大模型服务" description="HTTPS 服务、加密密钥与真实连接测试" icon="globe" @click="go('service')"/></div></template>
    <div v-else-if="page==='assistant'" class="card settings-list assistant-directory"><SettingsEntry v-for="entry in assistantEntries" :key="entry.id" :label="entry.label" :description="entry.description" :icon="entry.icon" :help="entry.id" @click="go(entry.id)"/><SettingRow label="表单辅助（实验）" :description="state?.formAccessibilityReady?'已开启 · 在键盘小蓝中粘贴资料并要求填写':'按需读取可见文本框，由键盘填写；需单独开启无障碍'" icon="scan" @click="send('openFormAccessibility')"/></div>
    <AssistantSettings v-else-if="['reply','write','proofread','translate'].includes(page)" :feature="page"/>
    <div v-else-if="aiPage" class="native-ai-settings" :data-ai-scope="aiPage"><AiSettings :feature="aiPage==='assistant'?'write':aiPage" :navigation-id="state?.navigation?.id" page-scoped @feature="aiFeature"/></div>
    <HardwareKeyboardSettings v-else-if="page==='hardware'"/><BackupSettings v-else-if="page==='backup'"/>
    <template v-else-if="page==='vocabulary-report'"><VocabularyReport/></template>
    <template v-else-if="page==='vocabulary'"><VocabularyManager/><div class="inline-actions"><button class="text-button" @click="go('backup')"><UiIcon name="download" :size="17"/>备份与恢复</button></div></template>
    <template v-else-if="page==='enhancement'"><div class="card settings-list"><Control name="swipeDeletePreedit" help="delete_preedit" label="左滑退格清除拼音" detail="从退格键向左滑，一次清除当前未确认拼音。默认开启。"/><Control name="doubleSwipeDeleteAll" help="delete_all" label="快速双滑清除输入框" detail="高影响操作，默认关闭。只在普通文本字段可用，受宿主可回读范围限制。"/><TouchpadSettings/><Control name="spaceDoubleSwipeSelect" help="space_select" label="双击空格后滑动选择" detail="快速双击空格再滑动，扩展当前选区。"/><Control name="editTouchpad" help="gestures" label="文字编辑触摸板" detail="可选模式；关闭时保留原有扇形与编辑按钮。"/><Control name="spaceHoldVoice" help="space_voice" label="按住空格快捷录音" :disabled="!speechReady" :detail="speechReady?'按住 0.4 秒开始录音，松手完成；上滑后松手取消。':'语音后端尚未就绪，请在语音识别中检测配置，或完成本地模型下载。'"/><Control name="globalHandwriting" help="handwriting" label="拼音键盘全局手写" :disabled="!handwritingReady" :detail="handwritingReady?'在字母区快速滑动进入临时手写。':'中文手写语言包尚未就绪，完成下载后可用。'"/><Control name="flick" help="flick" label="按键上滑副字符" detail="用字母上方副字符输入数字和标点。"/><Control name="longPressHints" label="长按副字符提示"/></div></template>
    <template v-else-if="page==='privacy'"><div class="card settings-list"><Control name="private" label="私密输入" detail="停止本地学习，并阻止云端请求。"/><Control name="learning" label="本地词频学习" detail="只保留聚合计数，不记录输入或按键事件。"/><Control name="clipboardHistory" label="本地剪贴板历史" detail="本机保存最近300条文本，切换输入法不清空；仅在蓝心为当前输入法时采集，私密内容除外。"/><Control name="appTheme" label="应用明暗" kind="choice" :options="[['system','跟随系统'],['light','浅色'],['dark','深色']]"/></div><AppPicker preference="excludedApps"/><div class="card settings-list"><SettingRow label="重新查看引导" description="重新了解启用、资源与 AI 选项" icon="refresh" @click="restartOnboarding"/><SettingRow label="清空剪贴板历史" description="清除本机最近复制的纯文本条目" icon="trash" @click="confirmAction='clearClips'"/><SettingRow label="清除学习记录" description="重置个人词频、纠错习惯和使用计数" icon="trash" @click="confirmAction='resetLearning'"/></div></template>
    <template v-else-if="page==='about'"><div class="about-native card"><img class="about-brand" :src="brand" alt="蓝心兰花标志"><h2>蓝心输入法</h2><p>让表达，自然发生。</p><span class="tag">{{ state?.version || '等待本机版本' }}</span></div><div class="card settings-list"><SettingRow label="开源许可" description="框架、图标、引擎与模型许可" icon="info" @click="go('licenses')"/></div></template>
    <pre v-else-if="page==='licenses'" class="license-notices">{{ licenseNotices }}{{ phosphorNotices }}{{ beautifulLicense }}</pre>
  </template>
  <BaseModal :open="!!confirmAction" :title="confirmAction==='clearClips'?'清空本地剪贴板？':'清除本地学习记录？'" @close="confirmAction=''"><p>此操作删除对应的本机记录。建议先备份需要保留的词库与使用习惯。</p><template #footer><button class="button secondary" @click="confirmAction=''">取消</button><button class="button danger" :disabled="!native" @click="confirm">确认清除</button></template></BaseModal>
  </section>
</template>
