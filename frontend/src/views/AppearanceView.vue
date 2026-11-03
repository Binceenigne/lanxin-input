<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { native, prefs, send, setPref, state as device } from '../state'
import { closeActiveModal, state } from '../workspace'
import UiIcon from '../components/UiIcon.vue'
import TexturePicker from '../components/TexturePicker.vue'
import ThemePicker from '../components/ThemePicker.vue'
import ThemeEditor from '../components/ThemeEditor.vue'
import FeedbackPanel from '../components/FeedbackPanel.vue'
import Control from '../components/SettingControl.vue'
import ToggleRow from '../components/ToggleRow.vue'
import ColorControl from '../components/ColorControl.vue'
import BackgroundCoverageOptions from '../components/BackgroundCoverageOptions.vue'
import { useSnapPanels } from '../composables/useSnapPanels.js'
const previousBack=window.onNativeBack
const active=ref(state.appearanceTab), editor=ref<'manual'|'ai'|'background-ai'|null>(null),editingTheme=ref('')
const paletteRealtime=ref(false)
const {viewport,select,onScroll}=useSnapPanels(active,6)
const tabs=[{label:'质感',icon:'fingerprint'},{label:'配色',icon:'palette'},{label:'背景',icon:'palette'},{label:'尺寸',icon:'sliders'},{label:'布局',icon:'keyboard'},{label:'反馈',icon:'hand'}]
const layouts=[{id:'full',label:'标准',hint:'熟悉的全宽排列'},{id:'split',label:'分离',hint:'双手持握更轻松'},{id:'one-handed',label:'单手',hint:'靠边，方便触达'},{id:'floating',label:'悬浮',hint:'自由拖动与缩放'}]
watch(active,v=>{state.appearanceTab=v;editor.value=null})
watch(()=>state.appearanceTab,v=>{if(active.value!==v)select(v)})
function appearanceBack(){if(closeActiveModal())return;if(editor.value)editor.value=null;else previousBack?.()}
onMounted(()=>{window.onNativeBack=appearanceBack;if(native.value)send('appearancePreview',{enabled:true})})
onBeforeUnmount(()=>{if(window.onNativeBack===appearanceBack)window.onNativeBack=previousBack;if(native.value)send('appearancePreview',{enabled:false})})
const backgroundText=computed({get:()=>String(prefs.backgroundTextColor)==='auto'?'#FFFFFF':String(prefs.backgroundTextColor),set:v=>setPref('backgroundTextColor',v)})
const backgroundBar=computed({get:()=>String(prefs.backgroundBarColor)==='auto'?String(prefs.backgroundBottomAverage):String(prefs.backgroundBarColor),set:v=>setPref('backgroundBarColor',v)})
const backgroundActive=computed(()=>!!(device.value?.backgroundConfigured&&prefs.backgroundEnabled&&(prefs.backgroundKeyboard||prefs.backgroundToolbar||prefs.backgroundBottomBar)))
const backgroundAiAvailable=computed(()=>!!device.value?.apiKeyConfigured&&prefs.texture!=='jelly')
function nativeTool(tool:string){send('appearanceAction',{tool})}
function openEditor(mode:'manual'|'ai'|'background-ai',id=''){editingTheme.value=id;editor.value=mode}
function editTheme(id:string){openEditor('manual',id)}
</script>
<template>
  <div class="appearance-studio native-appearance">
    <section class="studio-editor" aria-label="外观调节"><header v-show="!editor" class="studio-heading"><h1>调成，你的样子。</h1><label v-if="active===1" class="palette-live-toggle"><input id="palette-live-preview" v-model="paletteRealtime" type="checkbox" :disabled="!native"><span class="palette-live-check" aria-hidden="true"><UiIcon v-if="paletteRealtime" name="check" :size="10"/></span><span>查看实时效果</span></label><span v-else><i></i>{{ native?'实时预览':'连接后预览' }}</span></header>
    <nav v-show="!editor" class="workspace-tabs studio-tabs" aria-label="外观调节分类"><button v-for="(item,i) in tabs" :key="item.label" :class="{active:active===i}" :aria-pressed="active===i" @click="select(i)"><UiIcon :name="item.icon" :size="17"/>{{ item.label }}</button></nav>
    <ThemeEditor v-if="editor" :theme-id="editingTheme||undefined" :ai="editor!=='manual'" :from-background="editor==='background-ai'" @close="editor=null"/>
    <div v-show="!editor" ref="viewport" class="snap-viewport studio-snap" @scroll.passive="onScroll">
      <section class="snap-panel studio-panel" :inert="active!==0" aria-label="键盘质感"><div class="studio-control-content studio-textures"><TexturePicker @continue="select(1)"/></div></section>
      <section class="snap-panel studio-panel studio-palette-panel" :inert="active!==1" aria-label="主题配色"><div class="studio-control-content studio-colors"><p v-if="backgroundActive" class="inline-state">正在使用照片背景。移除背景后可选择配色和跟随系统明暗。</p><ThemePicker compact manage :realtime="paletteRealtime" @edit="editTheme"/><div class="studio-theme-system"><ToggleRow label="跟随系统明暗" description="浅色与深色各保留一套配色" :model-value="prefs.colorMode==='system'" :disabled="!native || backgroundActive" @update:model-value="setPref('colorMode',$event?'system':'custom')"/></div><div class="create-theme-actions"><button class="button secondary" :disabled="!native || backgroundActive" @click="openEditor('manual')"><UiIcon name="plus" :size="17"/>自定义配色</button><button class="button secondary" :disabled="!native || backgroundActive" @click="openEditor('ai')"><UiIcon name="sparkles" :size="17"/>万象生成</button></div></div></section>
      <section class="snap-panel studio-panel" :inert="active!==2" aria-label="背景设置"><div class="studio-control-content"><div class="studio-panel-intro"><h2>把喜欢，放在指尖。</h2><span>相册选择 · 按真实键盘比例裁剪</span></div><div class="background-native-preview"><img v-if="device?.backgroundPreview" :src="device.backgroundPreview" alt="当前键盘背景裁剪预览"><div v-else><UiIcon name="palette" :size="36"/><p>{{ device?.backgroundConfigured?'背景已保存在本机':'选择一张自己的照片' }}</p></div></div><BackgroundCoverageOptions/><div class="inline-actions"><button class="button primary" :disabled="!native" @click="send('importImage')"><UiIcon name="plus" :size="17"/>{{ device?.backgroundConfigured?'重新选择与裁剪':'从相册选择' }}</button><button v-if="device?.backgroundConfigured" class="button secondary" @click="send('removeImage')">移除背景</button></div><template v-if="device?.backgroundConfigured"><Control name="backgroundEnabled" label="使用自定义背景" detail="关闭后恢复预设配色，照片仍留在本机。"/><Control name="imageOpacity" label="背景图片可见度" kind="range" :min="0" :max="100" unit="%"/><Control name="imageScale" label="背景缩放" kind="range" :min="100" :max="200" unit="%"/><div class="setting-field"><p class="setting-label">文字颜色</p><div class="inline-actions"><button class="button secondary" :class="{selected:prefs.backgroundTextColor==='auto'}" @click="setPref('backgroundTextColor','auto')">按背景明暗自动</button><ColorControl v-model="backgroundText" label="自定义文字颜色" :disabled="!native"/></div></div><div class="setting-field"><p class="setting-label">底栏颜色</p><div class="inline-actions"><button class="button secondary" @click="setPref('backgroundBarColor','auto')">取照片底部平均色</button><ColorControl v-model="backgroundBar" label="自定义底栏颜色" :disabled="!native"/></div></div><div v-if="backgroundAiAvailable" class="setting-field"><p class="setting-label">由 AI 设计背景配色</p><p class="setting-detail">仅发送照片平均色和意象，不上传照片。需要云端总授权和蓝心应用授权。</p><button class="button secondary" :disabled="!backgroundActive" @click="openEditor('background-ai')"><UiIcon name="sparkles" :size="17"/>为当前背景设计八色</button><Control name="backgroundPaletteEnabled" label="使用已保存的背景 AI 配色" detail="关闭后使用自动适配的键帽颜色。"/></div></template><p class="background-hint">背景保持清晰。Jelly 显示纯透字面；Material、蓝与 Flat 保留实色键帽；Trigger 为近色柔凸键面；Glass 使用半透明键面。底栏取照片平均色，文字可自动适配明暗。</p></div></section>
      <section class="snap-panel studio-panel" :inert="active!==3" aria-label="键盘尺寸"><div class="studio-control-content"><div class="studio-panel-intro"><h2>找到顺手的尺度</h2><span>拖动真实键盘调整，变化实时生效</span></div><div class="native-size-actions"><button class="button secondary" :disabled="!native" @click="nativeTool('resize')"><UiIcon name="resize" :size="20"/><span>调整键盘大小<small>打开原生拖动调节层</small></span><UiIcon name="arrow-right" :size="17"/></button><button class="button secondary" :disabled="!native" @click="nativeTool('bottom_adjust')"><UiIcon name="sliders" :size="20"/><span>调整底栏与图标<small>高度、图标大小与底部留白</small></span><UiIcon name="arrow-right" :size="17"/></button></div><div class="studio-ranges"><Control name="fontScale" label="按键字号" kind="range" :min="75" :max="125" unit="%"/><Control name="keyHeightPercent" label="键帽高度" kind="range" :min="50" :max="200" unit="%"/><Control name="keyWidthPercent" label="键帽宽度" kind="range" :min="50" :max="200" unit="%"/><Control name="keyGapHorizontalDp" label="键帽左右间距" kind="range" :min="0" :max="8" unit="dp"/><Control name="keyGapVerticalDp" label="键帽上下间距" kind="range" :min="0" :max="8" unit="dp"/></div><p class="background-hint">100% 为默认键帽尺寸，2dp 为原始间距基准。调整间距会移动键位并伸缩键盘范围，键帽大小不变；范围超出屏幕时会裁切，可配合键盘宽度调整。</p><details class="native-size-details"><summary>精细调整底栏参数</summary><Control name="bottomHeight" label="底栏高度" kind="range" :min="42" :max="96" unit="dp"/><Control name="bottomIconSize" label="底栏图标" kind="range" :min="18" :max="38" unit="dp"/><Control name="bottomMargin" label="底部留白" kind="range" :min="0" :max="64" unit="dp"/></details></div></section>
      <section class="snap-panel studio-panel" :inert="active!==4" aria-label="按键布局"><div class="studio-control-content"><div class="studio-panel-intro"><h2>习惯怎样，就怎样</h2><span>按设备与持握方式调整</span></div><div class="layout-options"><button v-for="layout in layouts" :key="layout.id" :class="{selected:prefs.layout===layout.id}" :disabled="!native" :aria-pressed="prefs.layout===layout.id" @click="setPref('layout',layout.id)"><span class="layout-mini" :class="layout.id" aria-hidden="true"><i v-for="n in 12" :key="n"></i></span><strong>{{ layout.label }}</strong><small>{{ layout.hint }}</small><UiIcon v-if="prefs.layout===layout.id" name="check" :size="14"/></button></div><Control name="screenPreeditLocation" label="屏幕键盘音节位置" kind="choice" :options="[['host','输入框上方'],['menu','键盘候选栏']]" detail="只影响屏幕键盘；外设条形与卡片分别独立设置。"/><Control name="mode" label="默认输入布局" kind="choice" :options="[['ZH26','中文 26'],['ZH9','中文九键'],['EN26','英文 26']]"/><Control v-if="prefs.layout==='split'" name="splitGap" label="中间间距" kind="range" :min="0" :max="40" unit="%" detail="间距越大，两侧越靠近拇指"/><template v-if="prefs.layout==='one-handed'"><Control name="oneHandSide" label="靠边方向" kind="choice" :options="[['left','靠左'],['right','靠右']]"/><Control name="oneHandWidth" label="单手键盘宽度" kind="range" :min="55" :max="90" unit="%"/></template><template v-if="prefs.layout==='floating'"><Control name="floatWidth" label="悬浮宽度" kind="range" :min="45" :max="90" unit="%" detail="大屏基准宽度上限 560dp；手机按当前屏宽计算。"/><Control name="floatHeight" label="悬浮高度" kind="range" :min="65" :max="125" unit="%"/><Control name="floatX" label="水平位置" kind="range" :min="0" :max="100" unit="%"/><Control name="floatY" label="垂直位置" kind="range" :min="0" :max="100" unit="%"/></template></div></section>
      <section class="snap-panel studio-panel studio-feedback-panel" :inert="active!==5" aria-label="触摸与音效反馈"><div class="studio-control-content studio-feedback-controls"><FeedbackPanel/></div></section>
    </div></section>

  </div>
</template>
<style scoped>
.palette-live-toggle{position:relative;display:flex;align-items:center;gap:5px;flex:none;min-height:32px;color:var(--accent);font-size:10px;line-height:1.3;white-space:nowrap;cursor:pointer;touch-action:manipulation;-webkit-tap-highlight-color:transparent}
.palette-live-toggle input{position:absolute;inset:0;width:100%;height:100%;margin:0;opacity:0;cursor:inherit}
.palette-live-check{display:grid;place-items:center;flex:none;width:13px;height:13px;border:1px solid var(--muted);background:var(--surface);color:var(--on-accent)}
.palette-live-toggle input:checked+.palette-live-check{border-color:var(--accent);background:var(--accent)}
.palette-live-toggle input:focus-visible+.palette-live-check{outline:2px solid var(--accent);outline-offset:2px}
.palette-live-toggle:has(input:disabled){opacity:.5;cursor:default}
@media(max-width:359px){.palette-live-toggle{font-size:9px;gap:4px}}
@media(max-height:340px){.palette-live-toggle{min-height:22px;font-size:9px}}
</style>
