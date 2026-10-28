<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { ArrowRight, ArrowUpRight, ArrowLeft, ChevronRight, Check, ShieldCheck, Keyboard, SlidersHorizontal, Grid2X2, Ellipsis, Sun, Moon, Turtle, BookOpen, Mic, PenLine, Sparkles, Volume2, Palette, Info, RotateCcw, X, LockKeyhole, ExternalLink, Monitor, CircleAlert } from '@lucide/vue'
import Control from './components/SettingControl.vue'
import ResourceStatus from './components/ResourceStatus.vue'
import ToolOrder from './components/ToolOrder.vue'
import { prefs, state, native, connecting, send, setPref, notice, allResourcesReady, previewTheme } from './state'

const page = ref('home'), guideStep = ref(0), reviewGuide = ref(false)
const apiKey = ref(''), showKey = ref(false)
const confirmation = ref<HTMLDialogElement | null>(null)
const confirmTitle = ref(''), confirmBody = ref(''), confirmAction = ref('')
const title = ref<HTMLElement | null>(null)
const systemDark = window.matchMedia('(prefers-color-scheme: dark)')
const browserDark = ref(systemDark.matches)
systemDark.addEventListener('change', event => { browserDark.value = event.matches })
const theme = computed(() => previewTheme.value ?? (prefs.appTheme === 'system' ? (state.value?.darkSystem ?? browserDark.value) ? 'dark' : 'light' : String(prefs.appTheme)))
const showGuide = computed(() => native.value && (!state.value?.onboarded || reviewGuide.value))
const reduceMotion = computed(() => state.value?.reduceMotion || !prefs.animations)
const routes: Record<string, { title: string; description: string; parent?: string }> = {
  keyboard: { title: '顺手，也顺眼。', description: '把每一次触碰，调成你熟悉的样子。' },
  appearance: { title: '你的键盘，你的颜色。', description: '在一套主题里，再加一点自己的偏好。', parent: 'keyboard' },
  feedback: { title: '给指尖一点回应。', description: '声音与触感，各自恰到好处。', parent: 'keyboard' },
  tools: { title: '常用的，就在手边。', description: '将工具排进自己的输入节奏。' },
  more: { title: '更多可能，按需开启。', description: '保持简单，也为不同习惯留出空间。' },
  resources: { title: '离线，也能好好表达。', description: '查看本机资源的真实准备状态。', parent: 'more' },
  privacy: { title: '边界，由你决定。', description: '输入与学习，都留在你的掌控之中。', parent: 'more' },
  ai: { title: '给灵感，留一点余地。', description: '连接自己的服务，按应用授权使用。', parent: 'more' },
  about: { title: '你好，我是蓝心。', description: '一方安静的键盘，接住每一个想法。', parent: 'more' },
}
const nav = [
  { id: 'home', title: '开始', icon: Turtle }, { id: 'keyboard', title: '键盘', icon: Keyboard },
  { id: 'tools', title: '工具', icon: Grid2X2 }, { id: 'more', title: '更多', icon: Ellipsis },
]
const selectedNav = computed(() => ['appearance', 'feedback'].includes(page.value) ? 'keyboard' : ['resources', 'privacy', 'ai', 'about'].includes(page.value) ? 'more' : page.value)
function go(id: string) { page.value = id; window.scrollTo({ top: 0, behavior: 'instant' }); nextTick(() => title.value?.focus({ preventScroll: true })) }
function back() {
  if (showGuide.value && guideStep.value > 0) guideStep.value--
  else if (reviewGuide.value) reviewGuide.value = false
  else if (page.value !== 'home') go(routes[page.value]?.parent ?? 'home')
  else send('close')
}
window.onNativeBack = back
function toggleTheme() {
  const value = theme.value === 'dark' ? 'light' : 'dark'
  if (native.value) setPref('appTheme', value)
  else previewTheme.value = value
}
function beginGuide() { reviewGuide.value = true; guideStep.value = 0; window.scrollTo(0, 0) }
watch(theme, value => { document.documentElement.dataset.theme = value }, { immediate: true })
watch(reduceMotion, value => { document.documentElement.dataset.reduceMotion = String(value) }, { immediate: true })
watch(guideStep, () => window.scrollTo({ top: 0, behavior: 'instant' }))
watch(showGuide, () => window.scrollTo({ top: 0, behavior: 'instant' }))
watch(native, value => { if (value && !state.value?.onboarded) guideStep.value = 0 })
watch(() => state.value?.onboarded, (value, previous) => { if (value && previous === false) { reviewGuide.value = false; page.value = 'home' } })
onMounted(() => { if (window.Jiayu) send('ready') })
function finishGuide() {
  if (allResourcesReady.value && state.value?.enabled && state.value?.selected && send('finishOnboarding')) reviewGuide.value = false
}
function confirm(action: string, heading: string, body: string) {
  confirmAction.value = action; confirmTitle.value = heading; confirmBody.value = body
  confirmation.value?.showModal()
}
function saveKey() { if (send('saveKey', { value: apiKey.value })) apiKey.value = '' }
function addSourceApp() {
  const pkg = state.value?.editorPackage
  if (pkg) setPref('aiApps', [...new Set([...String(prefs.aiApps).split('\n').filter(Boolean), pkg])].join('\n'))
}
const modeName = computed(() => ({ ZH26: '中文 26 键', ZH9: '中文九键', EN26: '英文 26 键', NUMBERS: '数字', SYMBOLS: '符号' })[String(prefs.mode)] ?? '中文 26 键')
const canTestAi = computed(() => native.value && prefs.aiConsent && !prefs.private &&
  String(prefs.aiApps).split('\n').map(v => v.trim()).includes('me.djyx.modularime') &&
  !String(prefs.excludedApps).split('\n').map(v => v.trim()).includes('me.djyx.modularime'))
const themes = computed(() => state.value?.themes ?? [
  { id: 'blue', title: '原色蓝', colors: { canvas: '#066cf7', label: '#ffffff' } },
  { id: 'light', title: '云白', colors: { canvas: '#f5f7fb', label: '#243347' } },
  { id: 'mint', title: '薄荷', colors: { canvas: '#e5f7f0', label: '#183930' } },
  { id: 'lavender', title: '蓝莓', colors: { canvas: '#f3f0ff', label: '#292544' } },
  { id: 'coral', title: '珊瑚', colors: { canvas: '#fff0e8', label: '#3b231d' } },
  { id: 'cream', title: '奶油', colors: { canvas: '#fff8e8', label: '#3c3029' } },
  { id: 'dark', title: '极夜', colors: { canvas: '#171923', label: '#f4f2ff' } },
  { id: 'amber', title: '黑曜', colors: { canvas: '#181b1f', label: '#f9f5eb' } },
])
const selectedTheme = computed(() => themes.value.find(item => item.id === prefs.theme) ?? themes.value[0])
const colorLabels = { canvas: '键盘底色', candidate: '候选栏', label: '主文字', muted: '副字符', accent: '强调色', accent2: '辅助色', fill: '键帽填充', border: '边框' }
const previewStyle = computed(() => ({ '--preview-background': selectedTheme.value.colors.canvas, '--preview-text': selectedTheme.value.colors.label, width: `${prefs.keyboardWidth}%`, marginLeft: `${(100 - Number(prefs.keyboardWidth)) * Number(prefs.keyboardOffset) / 100}%` }))
</script>

<template>
  <div class="app-shell" :class="{ 'in-guide': showGuide }">
    <header class="app-header">
      <button class="brand" aria-label="蓝心输入法首页" @click="showGuide ? undefined : go('home')"><span class="brand-mark"><Turtle/></span><span>蓝心<span class="brand-sub">输入法</span></span><span class="alpha-badge">alpha</span></button>
      <div class="header-actions"><span class="desktop-caption">一个属于你的输入空间</span><button class="icon-button theme-toggle" :aria-label="theme === 'dark' ? '切换浅色外观' : '切换深色外观'" @click="toggleTheme"><Sun v-if="theme === 'dark'"/><Moon v-else/></button><button v-if="reviewGuide" class="icon-button" aria-label="关闭引导" @click="reviewGuide = false"><X/></button></div>
    </header>

    <aside v-if="!showGuide && !connecting" class="sidebar"><nav aria-label="主导航"><button v-for="item of nav" :key="item.id" :aria-current="selectedNav === item.id ? 'page' : undefined" :class="{ active: selectedNav === item.id }" @click="go(item.id)"><component :is="item.icon"/><span>{{ item.title }}</span></button></nav><div class="sidebar-note"><ShieldCheck/><span>默认离线<br>安心落笔</span></div></aside>

    <main id="main" class="main-content">
      <div v-if="!native && !connecting" class="preview-notice"><Monitor/><span>浏览器预览 · 本机服务未连接，设置不会保存</span></div>
      <Transition name="page" mode="out-in">
        <div v-if="connecting" key="connecting" class="connect-skeleton" role="status"><Turtle/><p>正在连接本机设置…</p><span class="activity-line"></span></div>
        <div v-else-if="showGuide" :key="`guide-${guideStep}`" class="guide page-content">
          <div class="guide-step"><span>初次见面</span><span>0{{ guideStep + 1 }} <i>/ 03</i></span></div>
          <template v-if="guideStep === 0">
            <section class="page-intro welcome-intro"><div class="eyebrow">从这里，轻松开始</div><h1 ref="title" tabindex="-1">让每一次输入，<br>都更自在。</h1><p>先准备好你的输入空间。之后，打字、说话，都可以留在本机。</p></section>
            <div class="welcome-art" aria-hidden="true"><span class="art-key one">你</span><span class="art-key two">好</span><span class="art-key three">呀<span class="art-caret"></span></span><span class="art-orbit"><Turtle/></span></div>
            <div class="welcome-principle"><ShieldCheck/><div><h2>安静输入，默认离线</h2><p>云端 AI 默认关闭。随包词库与语音模型将在下一步真实部署。</p></div></div>
          </template>
          <template v-else-if="guideStep === 1"><section class="page-intro"><div class="eyebrow">准备本机能力</div><h1 ref="title" tabindex="-1">准备好，<br>才开始。</h1><p>正在部署中文词库与离线语音。每一步都有真实状态，遇到问题可以重试。</p></section><ResourceStatus onboarding/></template>
          <template v-else>
            <section class="page-intro"><div class="eyebrow">启用，然后试一试</div><h1 ref="title" tabindex="-1">最后一步，<br>交给你的手指。</h1><p>在系统中启用蓝心，并选为当前输入法。完成后，就可以开始了。</p></section>
            <div class="surface enable-list"><div class="setting-row"><span class="number-step" :class="{ complete: state?.enabled }"><Check v-if="state?.enabled"/><template v-else>1</template></span><div class="row-copy"><h3>{{ state?.enabled ? '蓝心已启用' : '启用蓝心输入法' }}</h3><p>系统将展示输入法的标准权限提示</p></div><button class="text-button" @click="send('enable')">{{ state?.enabled ? '查看' : '去设置' }}<ArrowUpRight/></button></div><div class="setting-row"><span class="number-step" :class="{ complete: state?.selected }"><Check v-if="state?.selected"/><template v-else>2</template></span><div class="row-copy"><h3>{{ state?.selected ? '当前正在使用蓝心' : '切换到蓝心' }}</h3><p>设为当前输入法</p></div><button class="text-button" @click="send('select')">选择<ArrowUpRight/></button></div></div>
            <div class="section-heading"><h2>写下第一句话</h2><Keyboard/></div><div class="typing-space"><label class="sr-only" for="guide-test">试用蓝心输入法</label><textarea id="guide-test" rows="3" placeholder="你好，新的输入习惯。" autocomplete="off"></textarea><span class="typing-caption">设置页不会保存测试框内容</span></div>
          </template>
          <div class="guide-footer"><div class="step-dots" :aria-label="`第 ${guideStep + 1} 步，共 3 步`"><span v-for="i of 3" :key="i" :class="{ current: guideStep === i - 1, done: guideStep > i - 1 }"></span></div><div class="guide-buttons"><button v-if="guideStep" class="button secondary" @click="guideStep--"><ArrowLeft/>上一步</button><button class="button primary" :disabled="guideStep === 1 ? !allResourcesReady : guideStep === 2 ? !allResourcesReady || !state?.enabled || !state?.selected : false" @click="guideStep === 2 ? finishGuide() : guideStep++">{{ guideStep === 2 ? '开始使用' : '继续' }}<ArrowRight/></button></div></div>
          <p v-if="guideStep === 1 && !allResourcesReady" class="guide-wait" role="status">等待词库、离线语音与本次勾选的手写语言包全部就绪。</p>
        </div>

        <div v-else :key="page" class="page-content">
          <template v-if="page === 'home'">
            <section class="page-intro home-intro"><div class="eyebrow"><span class="small-line"></span>你的输入空间</div><h1 ref="title" tabindex="-1">把想法，<br>轻轻写下来。</h1><p>顺手的键盘。安静的陪伴。</p></section>
            <div class="home-status"><div class="status-heading"><span class="status-dot" :class="{ online: state?.selected }"></span><span>{{ !native ? '等待连接蓝心应用' : state?.selected ? '蓝心已是当前输入法' : state?.enabled ? '已启用，等待切换' : '还没有启用蓝心' }}</span><button v-if="native && !state?.selected" class="text-button" @click="send(state?.enabled ? 'select' : 'enable')">{{ state?.enabled ? '切换' : '启用' }}<ArrowUpRight/></button></div><div class="status-details"><span><Keyboard/>{{ native ? modeName : '布局由本机设置读取' }}</span><span><ShieldCheck/>{{ !native ? '资源状态待连接' : allResourcesReady ? '本机资源就绪' : '资源待准备' }}</span></div></div>
            <div class="section-heading"><h2>随手试一试</h2><Keyboard/></div>
            <div class="typing-space home-typing"><label class="sr-only" for="home-test">试用输入法</label><textarea id="home-test" rows="3" placeholder="今天，有什么想说的？" autocomplete="off"></textarea><div class="typing-caption"><span>点这里，唤起你的键盘</span><span class="writing-line"></span></div></div>
            <div class="section-heading"><h2>按你的习惯</h2><span>慢慢调成喜欢的样子</span></div>
            <div class="link-list"><button class="link-row" @click="go('keyboard')"><span class="link-icon"><SlidersHorizontal/></span><span class="row-copy"><strong>键盘与外观</strong><small>布局、主题、大小与指尖反馈</small></span><ChevronRight/></button><button class="link-row" @click="go('resources')"><span class="link-icon"><BookOpen/></span><span class="row-copy"><strong>离线资源</strong><small>词库、语音与手写的准备状态</small></span><ChevronRight/></button><button class="link-row" @click="go('privacy')"><span class="link-icon"><ShieldCheck/></span><span class="row-copy"><strong>隐私与学习</strong><small>决定哪些内容可以被记住</small></span><ChevronRight/></button></div>
            <div class="home-footer"><Turtle/><span>蓝心输入法<span v-if="state"> · {{ state.version }}</span></span></div>
          </template>
          <template v-else>
            <section class="page-intro settings-intro"><button v-if="routes[page]?.parent" class="back-button" @click="back"><ArrowLeft/>返回</button><div v-else class="eyebrow">{{ nav.find(item => item.id === page)?.title }}设置</div><h1 ref="title" tabindex="-1">{{ routes[page]?.title }}</h1><p>{{ routes[page]?.description }}</p></section>

            <template v-if="page === 'keyboard'">
              <div class="section-heading"><h2>输入布局</h2></div><div class="surface"><Control name="mode" label="默认输入方式" kind="choice" :options="[['ZH26','中文 26'],['ZH9','中文九键'],['EN26','英文 26']]"/></div>
              <div class="section-heading"><h2>键盘主题</h2><span>外观示意</span></div>
              <div class="keyboard-preview-wrap"><div class="keyboard-preview" :style="previewStyle" role="img" aria-label="键盘外观示意，不提供真实输入"><div v-for="(row, i) of ['QWERTYUIOP','ASDFGHJKL','ZXCVBNM']" :key="row" class="preview-key-row" :class="`row-${i}`"><span v-for="letter of row" :key="letter" :class="String(prefs.keyStyle)">{{ letter }}</span></div><div class="preview-bottom"><span>123</span><span class="preview-space">蓝心</span><span>↵</span></div></div></div>
              <div class="surface"><div class="theme-grid"><button v-for="item of themes" :key="item.id" :disabled="!native" :aria-pressed="prefs.theme === item.id" :class="{ chosen: prefs.theme === item.id }" @click="setPref('theme', item.id)"><span class="theme-sample" :style="{ background: item.colors.canvas, color: item.colors.label }">Aa<Check v-if="prefs.theme === item.id"/></span><span>{{ item.title }}</span></button></div><Control name="colorMode" label="键盘亮暗策略" kind="select" :options="[['custom','使用所选主题'],['system','跟随系统'],['light','始终浅色'],['dark','始终深色']]"/><Control name="keyStyle" label="按键样式" kind="choice" :options="[['bare','裸键'],['outline','描边'],['filled','填充']]"/></div>
              <div class="section-heading"><h2>大小与位置</h2></div><div class="surface"><Control name="rowHeight" label="按键行高" kind="range" :min="40" :max="76" unit="dp"/><Control name="keyFontSize" label="按键字号" kind="range" :min="14" :max="25" unit="dp"/><Control name="keyboardWidth" label="键盘宽度" kind="range" :min="65" :max="100" unit="%"/><Control name="keyboardOffset" label="水平位置" detail="0 为靠左，50 为居中，100 为靠右；全宽时无位移。" kind="range" :min="0" :max="100" unit="%"/></div>
              <div class="section-heading"><h2>更多细节</h2></div><div class="surface"><button class="link-row" @click="go('feedback')"><Volume2 class="row-icon"/><span class="row-copy"><strong>音效与振动</strong><small>独立开关，按习惯选择振动策略</small></span><ChevronRight/></button><button class="link-row" @click="go('appearance')"><Palette class="row-icon"/><span class="row-copy"><strong>背景与自定义颜色</strong><small>图片、颜色、圆角和间距</small></span><ChevronRight/></button><Control name="animations" label="界面动效" detail="同时遵守系统减少动画的设置。"/></div><p class="footnote">设置会自动保存，重新打开键盘生效。默认使用手机系统字体。</p>
            </template>

            <template v-else-if="page === 'appearance'">
              <div class="section-heading"><h2>背景图片</h2></div><div class="surface"><div class="setting-field"><p class="setting-detail">{{ state?.backgroundConfigured ? '已保存自定义背景图片。' : '使用主题底色。' }}图片限 8 MB，导入后缩放保存至应用私有目录。</p><div class="button-row"><button class="button secondary" :disabled="!native" @click="send('importImage')">导入图片<ArrowUpRight/></button><button class="text-button" :disabled="!native || !state?.backgroundConfigured" @click="send('removeImage')">移除图片</button></div></div><Control name="imageOpacity" label="图片不透明度" kind="range" :min="0" :max="100" unit="%"/></div>
              <div class="section-heading"><h2>按键轮廓</h2></div><div class="surface"><Control name="radiusDp" label="圆角" kind="range" :min="0" :max="24" unit="dp"/><Control name="borderDp" label="边框" kind="range" :min="0" :max="3" unit="dp"/><Control name="gapDp" label="视觉间距" kind="range" :min="0" :max="8" unit="dp"/></div>
              <div class="section-heading"><h2>自定义颜色 · {{ selectedTheme.title }}</h2></div><div class="surface"><Control v-for="(label, key) of colorLabels" :key="`${prefs.theme}-${key}`" :name="`color.${prefs.theme}.${key}`" :label="label" kind="text" :placeholder="selectedTheme.colors[key] || '#RRGGBB'" detail="留空恢复预设；支持 #RRGGBB 或 #AARRGGBB。"/></div>
            </template>

            <template v-else-if="page === 'feedback'">
              <div class="section-heading"><h2>触觉</h2></div><div class="surface"><Control name="haptic" label="按键振动"/><Control name="vibrationPolicy" label="振动策略" kind="choice" :options="[['follow_dnd','跟随系统勿扰'],['always','始终振动']]"/><Control name="vibrationMs" label="振动时长" kind="range" detail="0 表示系统默认触感。设备的触觉限制仍由系统决定。" :min="0" :max="40" unit="ms"/><Control name="amplitude" label="振动强度" kind="range" detail="仅支持振幅控制的设备生效。" :min="1" :max="255"/></div>
              <div class="section-heading"><h2>声音</h2></div><div class="surface"><Control name="sound" label="按键音效" detail="默认关闭，静音或勿扰时不播放。"/><Control name="volume" label="音效音量" kind="range" :min="0" :max="100" unit="%"/><div class="setting-field"><p class="setting-detail">{{ state?.soundConfigured ? '已保存自定义音效。' : '使用系统按键音效。' }}导入文件限 1 秒 / 2 MB。</p><div class="button-row"><button class="button secondary" :disabled="!native" @click="send('importAudio')">导入短音效<ArrowUpRight/></button><button class="text-button" :disabled="!native || !state?.soundConfigured" @click="send('removeAudio')">恢复系统音效</button></div></div></div>
            </template>

            <template v-else-if="page === 'tools'">
              <div class="section-heading"><h2>顶部工具栏</h2></div><div class="surface"><ToolOrder name="toolbar" label="顶部工具排序"/></div>
              <div class="section-heading"><h2>底部功能栏</h2></div><div class="surface"><Control name="bottomMode" label="显示方式" kind="choice" :options="[['accessory','独立功能栏'],['system','仅系统导航']]"/><ToolOrder v-if="prefs.bottomMode === 'accessory'" name="bottomActions" label="底部工具排序"/></div><button class="text-button reset-tools" :disabled="!native" @click="send('resetToolbar')"><RotateCcw/>恢复默认工具栏</button>
              <div class="section-heading"><h2>输入动作</h2></div><div class="surface"><Control name="flick" label="上滑输入副字符"/><Control name="longPressHints" label="长按输入副字符"/><Control name="flickDp" label="上滑触发距离" kind="range" :min="12" :max="32" unit="dp"/><Control name="flickMap" label="自定义上滑映射" kind="area" placeholder="q=1&#10;w=2" detail="每行一个字母映射，例如 q=1；未设置的键使用默认副字符。"/></div>
              <div class="section-heading"><h2>常用语</h2></div><div class="surface"><Control name="phrases" label="我的常用语" kind="area" detail="每行一条，保存在本机。"/></div>
            </template>

            <template v-else-if="page === 'more'">
              <div class="section-heading"><h2>能力与边界</h2></div><div class="surface"><button class="link-row" @click="go('resources')"><BookOpen class="row-icon"/><span class="row-copy"><strong>离线资源</strong><small>词库、语音与手写模型</small></span><ChevronRight/></button><button class="link-row" @click="go('privacy')"><ShieldCheck class="row-icon"/><span class="row-copy"><strong>隐私与学习</strong><small>本地学习、剪贴板与应用排除</small></span><ChevronRight/></button><button class="link-row" @click="go('ai')"><Sparkles class="row-icon"/><span class="row-copy"><strong>AI 输入增强</strong><small>默认关闭 · 连接自己的服务</small></span><ChevronRight/></button></div>
              <div class="section-heading"><h2>设置页外观</h2></div><div class="surface"><Control name="appTheme" label="应用主题" kind="select" :options="[['system','跟随系统'],['light','Catppuccin Latte · 浅色'],['dark','OneDark · 深色']]"/></div>
              <div class="section-heading"><h2>关于蓝心</h2></div><div class="surface"><button class="link-row" @click="go('about')"><Info class="row-icon"/><span class="row-copy"><strong>版本与开源许可</strong><small>{{ state?.version ?? '在应用中查看版本' }}</small></span><ChevronRight/></button><button class="link-row" :disabled="!native" @click="beginGuide()"><Turtle class="row-icon"/><span class="row-copy"><strong>重新查看初次引导</strong></span><ChevronRight/></button></div>
            </template>

            <template v-else-if="page === 'resources'">
              <ResourceStatus/>
              <div class="section-heading"><h2>麦克风</h2></div><div class="surface"><div class="setting-row"><Mic class="row-icon"/><div class="row-copy"><h3>{{ state?.microphoneGranted ? '已允许录音' : '语音需要麦克风权限' }}</h3><p>音频在内存中处理，不保存录音</p></div><button class="text-button" :disabled="!native" @click="send('microphone')">授权<ArrowUpRight/></button></div></div>
              <p class="footnote">语音识别使用随包 SenseVoice ONNX，不依赖系统语音服务。实际录音与识别在原生输入法中运行；输入框变化、取消或隐私限制会使旧会话失效。</p>
            </template>

            <template v-else-if="page === 'privacy'">
              <div class="privacy-banner"><ShieldCheck/><p>云端默认关闭。密码、数字、验证码与禁止学习字段会启用额外隐私限制。</p></div>
              <div class="section-heading"><h2>输入隐私</h2></div><div class="surface"><Control name="private" label="私密输入" detail="关闭云端、学习、剪贴板、语音与手写。"/><Control name="learning" label="本地词频学习" detail="Rime 用户词频与英文词条计数仅保存在手机，不上传输入。"/><Control name="clipboardHistory" label="保留剪贴板历史" detail="默认关闭；仅主动打开面板时读取，最多 100 条，加密保存。"/><Control name="excludedApps" label="排除应用包名" kind="area" detail="每行一个精确包名，这些应用中启用隐私限制。" placeholder="com.example.app"/></div>
              <div class="section-heading"><h2>本机数据</h2></div><div class="surface"><button class="link-row" :disabled="!native" @click="confirm('clearClips','清空剪贴板历史？','删除蓝心保存在本机的历史条目，不影响系统当前剪贴板。此操作不可撤销。')"><span class="row-copy"><strong>清空剪贴板历史</strong><small>删除应用保存的历史条目</small></span><ChevronRight/></button><button class="link-row" :disabled="!native" @click="confirm('resetLearning','重置个人词频？','删除英文计数，并在下次中文会话安全重建 Rime 个人词频。原始词库会保留，此操作不可撤销。')"><span class="row-copy"><strong>重置个人词频</strong><small>下次中文会话生效</small></span><ChevronRight/></button></div><p class="footnote">API 密钥与剪贴板通过 Android Keystore 加密；Rime 用户词库保存在应用私有目录。没有后台输入、按键或音频日志。</p>
            </template>

            <template v-else-if="page === 'ai'">
              <div class="privacy-banner"><LockKeyhole/><p>只有开启授权并列入白名单的应用，才会发送光标前最多 80 个字符和当前短语。敏感字段始终拦截。</p></div>
              <div class="section-heading"><h2>先决定使用范围</h2></div><div class="surface"><Control name="aiConsent" label="允许云端 AI 补全" detail="服务商可能留存请求，请确认你所选服务的政策。"/><Control name="aiApps" label="允许的应用包名" kind="area" detail="每行一个精确包名，不支持通配符；留空不允许任何应用。" placeholder="me.djyx.modularime"/><div v-if="state?.editorPackage" class="setting-field"><button class="text-button" :disabled="!native" @click="addSourceApp">允许当前来源应用<ArrowRight/></button><p class="setting-detail source-package">{{ state.editorPackage }}</p></div></div>
              <div class="section-heading"><h2>连接自己的服务</h2><span>Chat Completions SSE</span></div><div class="surface"><Control name="apiBase" label="HTTPS Base URL" kind="text" placeholder="https://example.com/v1" detail="需 HTTPS，不含账号、查询参数或片段。"/><Control name="model" label="模型名称" kind="text" placeholder="填写服务商提供的模型名称"/><div class="setting-field"><div class="field-heading"><label for="api-key">API Key</label><span class="key-status">{{ state?.apiKeyConfigured ? '已加密保存' : '尚未配置' }}</span></div><div class="key-input"><input id="api-key" v-model="apiKey" :type="showKey ? 'text' : 'password'" :disabled="!native" autocomplete="off" autocapitalize="off" spellcheck="false" maxlength="8192" placeholder="输入新密钥，留空保存可清除"><button class="text-button" :disabled="!native" @click="showKey = !showKey">{{ showKey ? '隐藏' : '显示' }}</button></div><p class="setting-detail">仅写入 Android Keystore 加密存储，已保存的密钥不会回传页面。</p><button class="button secondary" :disabled="!native" @click="saveKey"><LockKeyhole/>加密保存</button></div><Control name="aiDelay" label="停顿后请求" kind="range" :min="200" :max="1500" unit="ms"/></div>
              <div class="section-heading"><h2>连接测试</h2></div><div class="surface"><div class="setting-field"><p class="setting-detail">点击后，向所配置服务发送固定测试句“你好，今天”。需先开启云端授权并允许本应用，不会读取测试框内容。</p><div class="button-row"><button class="button secondary" :disabled="!canTestAi" @click="send('testAi')">测试连接<ExternalLink/></button><button class="text-button" :disabled="!native" @click="send('cancelAi')">取消请求</button></div></div></div>
            </template>

            <template v-else-if="page === 'about'">
              <div class="about-mark"><Turtle/></div><div class="about-version">蓝心输入法<span>{{ state?.version ?? '版本信息请在 Android 应用中查看' }}</span></div>
              <div class="section-heading"><h2>开源与资源</h2></div><div class="surface"><div class="license-item"><h3>Vue · Lucide · AgentWeb</h3><p>应用设置与引导界面。Vue 为 MIT，Lucide 为 ISC，AgentWeb 为 Apache 2.0。</p></div><div class="license-item"><h3>Rime · 白霜词库</h3><p>中文拼音与九键。方案、词库版本及许可随资源包保存。</p></div><div class="license-item"><h3>sherpa-onnx · SenseVoice</h3><p>本机语音引擎与随包模型，初始化前校验 SHA-256。许可见安装包内资源声明。</p></div><div class="license-item"><h3>ML Kit Digital Ink</h3><p>可选手写识别。语言包由 Google 模型服务按需下载。</p></div></div><p class="footnote">设置页面为编译后的本地 Vue 资源，由 AgentWeb 承载；键盘本身使用原生 Android View。alpha 阶段的功能与设备兼容性仍在持续验证。</p>
            </template>
          </template>
        </div>
      </Transition>
    </main>
    <nav v-if="!showGuide && !connecting" class="bottom-nav" aria-label="主导航"><button v-for="item of nav" :key="item.id" :aria-current="selectedNav === item.id ? 'page' : undefined" :class="{ active: selectedNav === item.id }" @click="go(item.id)"><component :is="item.icon"/><span>{{ item.title }}</span></button></nav>
    <Transition name="notice"><div v-if="notice" class="notice-toast" role="status"><span>{{ notice }}</span><button class="icon-button" aria-label="关闭提示" @click="notice = ''"><X/></button></div></Transition>
    <dialog ref="confirmation" class="confirmation" aria-labelledby="confirm-title" aria-describedby="confirm-body"><h2 id="confirm-title">{{ confirmTitle }}</h2><p id="confirm-body">{{ confirmBody }}</p><div class="button-row"><button class="button secondary" @click="confirmation?.close()">取消</button><button class="button primary" @click="send(confirmAction); confirmation?.close()">确认</button></div></dialog>
  </div>
</template>
