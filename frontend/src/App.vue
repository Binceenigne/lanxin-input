<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch, watchEffect } from 'vue'
import orchid from './brand.svg'
import { state as ui, navigate, initRouter, routeScroll, closeActiveModal, closeNativeToolbar, settingsParent } from './workspace'
import { allResourcesReady, connecting, native, notice, prefs, send, setPref, state } from './state'
import { resourceBannerVisible, resourcePresentation } from './resources'
import UiIcon from './components/UiIcon.vue'
import BaseModal from './components/BaseModal.vue'
import ResourceOverview from './components/ResourceOverview.vue'
import HomeView from './views/HomeView.vue'
import AgentWorkspace from './components/AgentWorkspace.vue'
import AppearanceView from './views/AppearanceView.vue'
import OnboardingView from './views/OnboardingView.vue'
import SettingsView from './views/SettingsView.vue'
import { resolveKeyboardColors,textOnColor } from './data/keyboardTheme.js'
import { observeSettingsEditorFocus } from './settings-editor-focus'
import { resolveAppTheme } from './app-theme'
let stopEditorFocus:undefined|(()=>void)
onMounted(()=>{stopEditorFocus=observeSettingsEditorFocus(document,editing=>{if(window.Jiayu)send('settingsEditorFocus',{editing})})})
onBeforeUnmount(()=>stopEditorFocus?.())
const disposeRouter=initRouter()
onBeforeUnmount(disposeRouter)
const downloadOpen=ref(false),systemDark=ref(window.matchMedia('(prefers-color-scheme: dark)').matches)
const theme=computed(()=>resolveAppTheme(prefs,state.value?.themes??[],state.value?.darkSystem??systemDark.value))
const navItems=[{id:'home',name:'首页',en:'HOME',icon:'home'},{id:'agent',name:'小蓝',en:'ASSISTANT',icon:'sparkles'},{id:'settings',name:'设置',en:'SETTINGS',icon:'sliders'}]
const currentNav=computed(()=>navItems.find(n=>n.id===(ui.nav==='appearance'?'settings':ui.nav))??navItems[0])
const resourceStatus=computed(()=>resourcePresentation(state.value?.resources,allResourcesReady.value))
const resourceActive=computed(()=>resourceBannerVisible(state.value?.resources,allResourcesReady.value,ui.onboardingOpen))
const resourceProgress=computed(()=>resourceStatus.value.percent)
const reduced=computed(()=>ui.reducedMotion||window.matchMedia('(prefers-reduced-motion: reduce)').matches)
watchEffect(()=>{
 const t=theme.value,root=document.documentElement
 for(const key of ['bg','surface','soft','text','muted','line','accent','tint','onAccent'] as const)root.style.setProperty('--'+(key==='onAccent'?'on-accent':key),t[key])
 const colors=resolveKeyboardColors(t)
 for(const [key,value] of Object.entries(colors))root.style.setProperty(`--keyboard-${key}`,String(value))
 root.style.setProperty('--keyboard-on-accent',textOnColor(colors.accent));root.style.colorScheme=t.mode;root.dataset.theme=t.mode;root.dataset.reduced=String(reduced.value);root.dataset.reduceMotion=String(reduced.value);root.dataset.texture=String(prefs.texture)
})
let initialized=false
watch(()=>state.value?.onboarded,value=>{
 if(value===undefined)return
 if(!initialized){initialized=true;ui.onboardingOpen=!value}
 else if(value){ui.onboardingOpen=false;navigate('home');ui.completionReveal++}
},{immediate:true})
watch(()=>state.value?.navigation?.id,async()=>{
 const n=state.value?.navigation;if(!n?.page)return
 const map:Record<string,string>={resources:'models',speech:'speech',tools:'toolbar',backup:'backup',ai:'ai',privacy:'privacy',feedback:'keyboard',vocabulary:'vocabulary'}
 if(n.page==='settings'&&n.section){navigate('settings',n.section)}
 else if(n.page==='agent'){navigate('agent')}
 else if(n.page==='appearance'){
  navigate('appearance')
  await nextTick()
  // The native IME entry is explicit. Acknowledge only after the requested
  // appearance surface exists, so an outgoing settings field cannot own it.
  if(state.value?.navigation?.id===n.id&&ui.nav==='appearance'&&document.querySelector('.native-appearance'))send('appearanceRouteReady',{navigationId:n.id})
 }
 else if(n.page==='ai'&&n.feature){const featureMap:Record<string,string>={ghost:'completion',inline:'prediction',spell:'spelling',write:'write',reply:'reply',proofread:'proofread',translate:'translate',wake:'keywords',keywords:'keywords'};navigate('settings',featureMap[n.feature]??'ai')}
 else navigate('settings',map[n.page]??'root')
})
function back(){
 if(closeActiveModal())return
 if(downloadOpen.value){downloadOpen.value=false;return}
 if(ui.nativeToolbarOpen){closeNativeToolbar();return}
 if(ui.onboardingOpen){if(ui.onboardingStep>0)ui.onboardingStep--;else if(state.value?.onboarded)ui.onboardingOpen=false;else send('close');return}
 if(ui.nav==='settings'&&ui.settingPage!=='root'){navigate('settings',settingsParent(ui.settingPage));return}
 if(ui.nav==='appearance'){navigate('settings');return}
 if(ui.nav!=='home'){navigate('home');return}
 send('close')
}
function topBack(){window.onNativeBack?.()}
window.onNativeBack=back
function toggleTheme(){setPref('appTheme',theme.value.mode==='dark'?'light':'dark')}
const introVisible=ref(!reduced.value),entryPhase=ref(reduced.value?'done':'covered')
let introStart:ReturnType<typeof setTimeout>,introEnd:ReturnType<typeof setTimeout>
function intro(){clearTimeout(introStart);clearTimeout(introEnd);if(reduced.value){introVisible.value=false;entryPhase.value='done';return};introVisible.value=true;entryPhase.value='covered';introStart=setTimeout(()=>entryPhase.value='reveal',520);introEnd=setTimeout(()=>{introVisible.value=false;entryPhase.value='done'},1870)}
const media=window.matchMedia('(prefers-color-scheme: dark)')
function onSystem(event:MediaQueryListEvent){systemDark.value=event.matches}
function inputPointer(event:PointerEvent){const value=String(event.pointerType==='mouse');if(document.documentElement.dataset.hover!==value)document.documentElement.dataset.hover=value}
function rememberScroll(element:Element){const pane=element as HTMLElement;const key=pane.dataset.route;if(key)routeScroll.set(key,pane.scrollTop)}
async function restoreScroll(element:Element){await nextTick();const pane=element as HTMLElement;pane.scrollTop=routeScroll.get(pane.dataset.route??'')??0}
onMounted(()=>{media.addEventListener('change',onSystem);window.addEventListener('pointerdown',inputPointer,{passive:true});window.addEventListener('pointermove',inputPointer,{passive:true});document.documentElement.dataset.hover='false';intro();if(window.Jiayu)send('ready')})
onBeforeUnmount(()=>{media.removeEventListener('change',onSystem);window.removeEventListener('pointerdown',inputPointer);window.removeEventListener('pointermove',inputPointer);clearTimeout(introStart);clearTimeout(introEnd)})
watch(()=>ui.completionReveal,intro)
watch(reduced,value=>{if(value){clearTimeout(introStart);clearTimeout(introEnd);introVisible.value=false;entryPhase.value='done'}})
</script>
<template>
  <a href="#main-content" class="skip-link">跳到主内容</a>
  <div class="app-root" :class="{'is-onboarding':ui.onboardingOpen,'has-resource-banner':resourceActive,'app-entry-reveal':entryPhase==='reveal','has-native-preview':ui.nav==='appearance','is-ime-visible':!!state?.imeVisible}">
    <div v-if="resourceActive" class="global-download"><button @click="downloadOpen=true"><UiIcon :name="resourceStatus.kind==='downloading'?'download':resourceStatus.kind==='error'?'warning':'cpu'" :size="14"/><span>{{ resourceStatus.label }}</span><strong v-if="resourceProgress!==null">{{ Math.round(resourceProgress) }}%</strong><span class="download-detail">{{ resourceProgress===null?'查看状态':'查看进度' }}</span><UiIcon name="chevron-right" :size="13"/></button><div v-if="resourceProgress!==null" class="global-progress" role="progressbar" :aria-valuenow="resourceProgress" aria-label="后台资源下载"><span :style="{transform:`scaleX(${resourceProgress/100})`}"></span></div></div>
    <div v-if="connecting" class="native-connect" role="status"><img :src="orchid" alt=""><p>正在连接本机设置…</p></div>
    <OnboardingView v-else-if="ui.onboardingOpen"/>
    <div v-else class="app-shell"><aside class="app-sidebar"><button class="brand" aria-label="蓝心输入法，返回首页" @click="navigate('home')"><img :src="orchid" alt=""><span>蓝心<span class="brand-sub">LANXIN INPUT</span></span></button><div class="sidebar-caption">一字一句，皆是心意。</div><nav class="sidebar-nav" aria-label="主要导航"><button v-for="item in navItems" :key="item.id" :class="{active:(ui.nav==='appearance'?'settings':ui.nav)===item.id}" :aria-current="(ui.nav==='appearance'?'settings':ui.nav)===item.id?'page':undefined" @click="navigate(item.id)"><UiIcon :name="item.icon" :size="21"/><span>{{ item.name }}<small>{{ item.en }}</small></span><UiIcon v-if="(ui.nav==='appearance'?'settings':ui.nav)===item.id" name="arrow-right" :size="15"/></button></nav><div class="sidebar-bottom"><span class="sidebar-flower"><UiIcon name="flower" :size="34" weight="thin"/></span><p>让表达，<br>自然发生。</p><span>蓝心输入法 / {{ state?.version || '本机设置' }}</span></div></aside>
    <div class="app-workspace"><header class="app-topbar"><div class="topbar-leading"><button v-if="state?.imeVisible||ui.nav!=='home'" class="topbar-back" type="button" aria-label="返回上一页" @click="topBack"><UiIcon name="arrow-left" :size="18"/><span>返回</span></button><div class="topbar-location"><span>蓝心</span><span class="topbar-slash">/</span><strong>{{ currentNav.name }}</strong></div></div><div class="topbar-actions"><span v-if="!native" class="prototype-label">浏览器预览 · 未连接本机</span><button class="icon-button" :disabled="!native" :aria-label="theme.mode==='light'?'切换深色模式':'切换浅色模式'" @click="toggleTheme"><UiIcon :name="theme.mode==='light'?'moon':'sun'" :size="19"/></button></div></header><main id="main-content" class="main-content" :class="{'settings-content':ui.nav==='settings'}"><Transition :name="ui.navigationDirection==='back'?'page-back':'page-forward'" @before-leave="rememberScroll" @enter="restoreScroll"><HomeView v-if="ui.nav==='home'" key="home"/><AgentWorkspace v-else-if="ui.nav==='agent'" key="agent"/><AppearanceView v-else-if="ui.nav==='appearance'" key="appearance"/><div v-else :key="`settings-${ui.settingPage}`" class="settings-scroll" :data-route="`settings-${ui.settingPage}`" tabindex="-1"><SettingsView :page="ui.settingPage"/></div></Transition></main></div>
    <nav v-if="!state?.imeVisible" class="bottom-nav" aria-label="主要导航"><button v-for="item in navItems" :key="item.id" :class="{active:(ui.nav==='appearance'?'settings':ui.nav)===item.id}" :aria-current="(ui.nav==='appearance'?'settings':ui.nav)===item.id?'page':undefined" @click="navigate(item.id)"><UiIcon :name="item.icon" :size="22" :weight="(ui.nav==='appearance'?'settings':ui.nav)===item.id?'duotone':'regular'"/><span>{{ item.name }}</span><i aria-hidden="true"></i></button></nav></div>
    <Transition name="toast"><div v-if="notice" class="toast-message" role="status"><UiIcon name="info" :size="19"/>{{ notice }}</div></Transition>
    <BaseModal :open="downloadOpen" title="本机资源准备" @close="downloadOpen=false"><ResourceOverview/><template #footer><button class="button primary" @click="downloadOpen=false">继续设置<UiIcon name="arrow-right" :size="17"/></button></template></BaseModal>
    <div v-if="introVisible" class="launch-veil" aria-hidden="true"><div class="launch-mark"><img :src="orchid" alt=""><span class="launch-mark-copy"><strong>蓝心</strong><small>LANXIN INPUT</small></span></div><span class="launch-caption">让表达，自然发生。</span><span class="launch-line"></span></div>
  </div>
</template>
