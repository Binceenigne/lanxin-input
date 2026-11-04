<!-- Adapted from Beautiful UI Vue ToolChips (MIT): live call data replaces the scripted demo. -->
<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import type {AgentTrace} from '../../agent'
import {agentToolNames} from '../../agent'
import UiIcon from '../UiIcon.vue'
const props=defineProps<{row?:AgentTrace;hasCard?:boolean;initialOpen?:boolean;receipt?:string}>(),open=ref(!!props.initialOpen)
const touched=ref(false)
watch(()=>props.initialOpen,value=>{if(value&&!touched.value)open.value=true})
function toggle(){touched.value=true;open.value=!open.value}
const label=computed(()=>props.row?agentToolNames[props.row.name]??props.row.name:'操作结果')
const icon=computed(()=>({web_search:'search',read_screen:'scan',read_input:'text',replace_input:'pen',write_input:'pen',move_cursor:'text',read_form:'scan',fill_form_field:'pen',set_setting:'sliders',search_settings:'search',design_theme:'palette',configure_model:'settings',open_settings:'settings'} as Record<string,string>)[props.row?.name??'']??'check')
const summary=computed(()=>props.receipt||props.row?.summary||(props.row?.status==='running'?'正在处理…':props.row?.status==='error'?'未完成':props.row?.status==='stopped'?'已停止':''))
</script>
<template><section class="tool-chips" :data-tool-status="row?.status">
 <button type="button" class="tool-row" :class="{'is-open':open}" :aria-expanded="open" :aria-label="`${label}：${summary}`" @click="toggle">
  <span class="tool-row-icon"><span v-if="row?.status==='running'" class="tool-spinner"/><UiIcon v-else :name="row?.status==='error'?'warning':icon" :size="13"/></span>
  <span class="tool-row-copy"><span class="tool-row-label">{{ label }}</span><span v-if="summary" class="tool-row-summary">{{ summary }}</span></span>
  <UiIcon v-if="hasCard&&!receipt" class="tool-chevron" :class="{open}" name="chevron-down" :size="12"/>
 </button>
 <div v-if="hasCard&&!receipt" class="run-panel" :class="{'run-panel--open':open}"><div class="run-panel__clip"><slot/></div></div>
</section></template>
<style scoped>
.tool-chips{min-width:0;width:100%;margin:7px 0;color:var(--muted);font-size:12px}
.tool-row{display:flex;align-items:center;gap:7px;width:100%;min-width:0;min-height:28px;padding:3px 0;border:0;background:transparent;color:inherit;font:inherit;text-align:left;cursor:pointer}
.tool-row-icon{display:grid;place-items:center;width:16px;height:16px;flex:none;color:var(--muted)}
.tool-row-copy{display:flex;align-items:baseline;gap:7px;flex:1;min-width:0;line-height:1.7}
.tool-row-label{flex:none;font-size:12px;font-weight:500}
.tool-row-summary{min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:11px;opacity:.9}
.is-open .tool-row-copy{align-items:baseline}.is-open .tool-row-summary{white-space:normal;overflow-wrap:anywhere}
.tool-chevron{flex:none;transition:transform .16s}.tool-chevron.open{transform:rotate(180deg)}
.run-panel{display:grid;grid-template-rows:0fr;transition:grid-template-rows .18s ease}.run-panel--open{grid-template-rows:1fr}.run-panel__clip{min-height:0;overflow:hidden}
.tool-spinner{width:11px;height:11px;border:1.5px solid var(--line);border-top-color:var(--accent);border-radius:50%;animation:tool-spin 1s linear infinite}
.tool-chips[data-tool-status=error] .tool-row-icon{color:var(--accent)}
@keyframes tool-spin{to{transform:rotate(360deg)}}@media(prefers-reduced-motion:reduce){.tool-spinner{animation:none}.run-panel,.tool-chevron{transition:none}}
</style>
