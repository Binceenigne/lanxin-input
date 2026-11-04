<script setup lang="ts">
import { computed,ref,useId } from 'vue'
import { announce,native,prefs,send,setPref,state } from '../state'
import { allowedApps,scenarioFor,scenarioOptions,withScenario } from '../ai'
import { appChoices,selectApp } from '../apps'
import UiIcon from './UiIcon.vue'
import InlineSelect from './InlineSelect.vue'

const props=defineProps<{preference:'aiApps'|'excludedApps'|'hardwareLocalApps'|'hardwarePassthroughApps'}>()
const id=useId(),query=ref(''),onlySelected=ref(false),failedIcons=ref(new Set<string>())
const authorization=computed(()=>props.preference==='aiApps')
const routing=computed(()=>props.preference.startsWith('hardware'))
const title=computed(()=>routing.value?(props.preference==='hardwareLocalApps'?'使用本机输入法的终端':'按键直接透传的应用'):authorization.value?'允许使用 AI 的应用':'不学习与不联网的应用')
const description=computed(()=>routing.value?(props.preference==='hardwareLocalApps'?'仅接管有输入连接的终端，隐私与联网限制照常生效。':'此应用的外设按键交由应用或远程电脑处理，不显示本机候选。'):authorization.value?'逐个勾选需要使用 AI 的应用。总授权与敏感字段保护仍然生效。':'勾选后停止该应用内的本地学习，并阻止云端请求。')
const installed=computed(()=>state.value?.installedApps??[])
const selected=computed(()=>allowedApps(prefs[props.preference]))
const excluded=computed(()=>allowedApps(prefs.excludedApps))
const choices=computed(()=>appChoices(installed.value,prefs[props.preference],query.value).filter(app=>!onlySelected.value||app.selected))
function toggle(packageName:string,enabled:boolean){
  try {setPref(props.preference,selectApp(prefs[props.preference],packageName,enabled,installed.value))}
  catch(error){announce(error instanceof Error?error.message:'无法更新应用选择')}
}
function scenario(packageName:string,value:string){
  try {setPref('aiScenarios',withScenario(prefs.aiScenarios,packageName,value))}
  catch(error){announce(error instanceof Error?error.message:'无法保存应用场景')}
}
</script>

<template>
  <section class="app-picker" :data-app-preference="preference" :aria-labelledby="`${id}-title`">
    <header class="app-picker-head">
      <div><h2 :id="`${id}-title`">{{ title }}</h2><p>{{ description }}</p></div>
      <span class="app-picker-count">已选 {{ selected.length }} 个</span>
    </header>
    <div class="app-picker-tools">
      <label class="app-picker-search"><UiIcon name="search" :size="18"/><input v-model="query" type="search" placeholder="搜索应用名称" :aria-label="authorization?'搜索 AI 授权应用':'搜索隐私排除应用'" autocomplete="off"><button v-if="query" type="button" aria-label="清除应用搜索" @click="query=''"><UiIcon name="x" :size="16"/></button></label>
      <button class="button secondary small app-picker-refresh" type="button" :disabled="!native||state?.appsLoading" @click="send('refreshApps')"><UiIcon name="refresh" :size="16"/>{{ state?.appsLoading?'读取中…':'刷新' }}</button>
    </div>
    <div class="app-picker-filter"><label><input v-model="onlySelected" type="checkbox">仅看已选</label><span>应用列表只在本机使用</span></div>
    <p v-if="state?.appsError" class="app-picker-status error" role="status">{{ state.appsError }}</p>
    <p v-if="authorization&&!prefs.aiConsent" class="app-picker-status">AI 总授权尚未开启。勾选应用不会自动开启云端 AI。</p>
    <div class="card app-picker-list" role="group" tabindex="0" :aria-label="title" :aria-busy="!!state?.appsLoading">
      <article v-for="app in choices" :key="app.packageName" class="app-picker-row" :class="{checked:app.selected,unavailable:!app.available}">
        <label class="app-picker-choice" :for="`${id}-${app.packageName}`">
          <span class="app-picker-icon" aria-hidden="true"><img v-if="app.icon&&!failedIcons.has(app.icon)" :src="app.icon" alt="" loading="lazy" decoding="async" @error="failedIcons.add(app.icon)"><UiIcon v-else name="app" :size="23"/></span>
          <span class="app-picker-copy"><strong>{{ app.label }}</strong><small>{{ app.packageName }}</small><span v-if="!app.available" class="app-picker-note">不在当前应用列表中，可取消选择</span><span v-else-if="authorization&&excluded.includes(app.packageName)" class="app-picker-note">已被隐私设置排除，AI 不会请求</span></span>
          <input :id="`${id}-${app.packageName}`" type="checkbox" :checked="app.selected" :disabled="!native||!app.available&&!app.selected" @change="toggle(app.packageName,($event.target as HTMLInputElement).checked)">
        </label>
        <div v-if="authorization&&app.selected&&app.available" class="app-picker-scenario"><span>默认场景</span><InlineSelect :id="`${id}-scenario-${app.packageName}`" :model-value="scenarioFor(prefs.aiScenarios,app.packageName)" :options="scenarioOptions" label="默认场景" :disabled="!native" @update:model-value="scenario(app.packageName,String($event))"/></div>
      </article>
      <div v-if="!choices.length" class="app-picker-empty" role="status"><UiIcon :name="query?'search':'app'" :size="25"/><strong>{{ state?.appsLoading?'正在读取本机应用…':query?'没有匹配的应用':onlySelected?'还没有选择应用':native?'暂未读取到应用':'请在 Android 应用中选择本机应用' }}</strong><p>{{ query?'换一个名称试试。':onlySelected?'关闭“仅看已选”可查看全部应用。':native?'刷新列表后再试。':'浏览器预览不会读取或模拟已安装应用。' }}</p><button v-if="query" type="button" class="button secondary small" @click="query=''">清除搜索</button></div>
    </div>
    <p v-if="authorization" class="app-picker-foot">微信、QQ 默认使用回复场景，其他应用默认使用写作。取消勾选可随时撤销授权。</p>
  </section>
</template>

<style scoped>
.app-picker{min-width:0;margin:18px 0}.app-picker-head{display:flex;align-items:flex-start;justify-content:space-between;gap:16px;margin-bottom:14px}.app-picker-head h2{font-size:16px;line-height:1.5;font-weight:600}.app-picker-head p{max-width:58ch;color:var(--muted);font-size:12px;line-height:1.7;margin-top:5px}.app-picker-count{flex:none;color:var(--muted);font-size:12px;white-space:nowrap;padding-top:3px;font-variant-numeric:tabular-nums}.app-picker-tools{display:grid;grid-template-columns:minmax(0,1fr) auto;gap:10px}.app-picker-search{min-width:0;display:flex;align-items:center;gap:9px;padding:0 12px;min-height:44px;background:var(--surface);border:1px solid var(--line);color:var(--muted)}.app-picker-search:focus-within{border-color:var(--accent)}.app-picker-search input{width:100%;min-width:0;min-height:42px;border:0;background:transparent;box-shadow:none!important;outline:0;color:var(--text);font:inherit;font-size:13px;padding:8px 0}.app-picker-search button{display:grid;place-items:center;flex:none;min-width:32px;min-height:36px;border:0;background:transparent;color:var(--muted)}.app-picker-refresh{min-height:44px;display:flex;align-items:center;justify-content:center;gap:6px;white-space:nowrap}.app-picker-filter{display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:8px;margin:10px 0;color:var(--muted);font-size:11px}.app-picker-filter label{display:flex;align-items:center;gap:7px;min-height:34px;cursor:pointer}.app-picker input[type=checkbox]{accent-color:var(--accent);width:19px;height:19px;flex:none;margin:0;cursor:pointer}.app-picker-status{font-size:12px;color:var(--muted);line-height:1.7;padding:10px 0}.app-picker-status.error{color:var(--danger,var(--text))}.app-picker-list{padding:0;overflow:hidden}.app-picker-row+.app-picker-row{border-top:1px solid var(--line)}.app-picker-choice{display:grid;grid-template-columns:40px minmax(0,1fr) 22px;gap:12px;align-items:center;min-height:72px;padding:12px 16px;cursor:pointer}.app-picker-choice:has(input:focus-visible){outline:2px solid var(--accent);outline-offset:-3px}.app-picker-icon{width:40px;height:40px;display:grid;place-items:center;overflow:hidden;border-radius:10px;background:var(--soft);color:var(--muted)}.app-picker-icon img{width:100%;height:100%;object-fit:contain}.app-picker-copy{display:flex;flex-direction:column;gap:4px;min-width:0}.app-picker-copy strong{font-size:14px;font-weight:550;line-height:1.45;overflow-wrap:anywhere}.app-picker-copy small{font-size:10px;line-height:1.5;color:var(--muted);overflow-wrap:anywhere}.app-picker-note{font-size:11px;color:var(--muted);line-height:1.6}.app-picker-row.checked .app-picker-copy strong{color:var(--accent)}.app-picker-scenario{display:flex;justify-content:space-between;align-items:center;gap:12px;margin:0 16px 13px;color:var(--muted);font-size:12px}.app-picker-scenario :deep(.inline-select){min-width:110px;max-width:65%}.app-picker-empty{display:flex;flex-direction:column;align-items:center;gap:10px;min-height:170px;padding:28px 18px;text-align:center;color:var(--muted)}.app-picker-empty strong{font-size:13px;font-weight:500;line-height:1.6}.app-picker-empty p,.app-picker-foot{font-size:11px;line-height:1.7;color:var(--muted)}.app-picker-foot{margin-top:12px}.app-picker button:disabled,.app-picker input:disabled{cursor:default}@media(max-width:400px){.app-picker-head{gap:10px}.app-picker-count{font-size:11px}.app-picker-choice{padding:12px;gap:9px}.app-picker-scenario{margin-left:12px;margin-right:12px}.app-picker-filter>span{font-size:10px}}
</style>

<style scoped>
.app-picker-list{max-height:min(520px,55dvh);overflow-y:auto;overscroll-behavior:contain;scrollbar-gutter:stable;touch-action:pan-y}
.app-picker-list:focus-visible{outline:2px solid var(--accent);outline-offset:2px}
.app-picker input[type=checkbox]{appearance:none;-webkit-appearance:none;display:grid;place-content:center;border:1.5px solid var(--muted);border-radius:3px;background:var(--surface);color:var(--surface);transition:background-color .12s,border-color .12s}
.app-picker input[type=checkbox]::after{content:'';width:8px;height:4px;border-left:2px solid currentColor;border-bottom:2px solid currentColor;transform:translateY(-1px) rotate(-45deg) scale(0)}
.app-picker input[type=checkbox]:checked{background:var(--accent);border-color:var(--accent)}
.app-picker input[type=checkbox]:checked::after{transform:translateY(-1px) rotate(-45deg) scale(1)}
.app-picker input[type=checkbox]:focus-visible{outline:2px solid var(--accent);outline-offset:3px}
.app-picker input[type=checkbox]:disabled{opacity:.45}
.app-picker-search input::-webkit-search-cancel-button{display:none}
</style>
