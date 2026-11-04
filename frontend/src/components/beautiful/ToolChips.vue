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
const duration=computed(()=>props.row?.durationMs!=null?`${(props.row.durationMs/1000).toFixed(1)}s`:'')
</script>
<template><div v-if="receipt" class="tool-receipt" role="status"><UiIcon name="check" :size="13"/><span>{{ receipt }}</span></div><section v-else class="tool-chips" :data-tool-status="row?.status"><button type="button" class="tool-row__button" :aria-expanded="open" @click="toggle"><span class="tool-row__icon-wrap"><span v-if="row?.status==='running'" class="tool-spinner"/><UiIcon v-else :name="row?.status==='error'?'warning':row?.status==='stopped'?'stop':'check'" :size="13"/></span><span class="tool-row__label">{{ label }}</span><span class="tool-row__chip">{{ row?.status==='running'?'进行中':row?.status==='error'?'未完成':row?.status==='stopped'?'已停止':row?.summary }}</span><time v-if="duration">{{ duration }}</time><UiIcon class="tool-chevron" :class="{open}" name="chevron-down" :size="12"/></button><div class="run-panel" :class="{'run-panel--open':open}"><div class="run-panel__clip"><p v-if="row?.summary&&!hasCard" class="tool-row__detail">{{ row.summary }}</p><slot/></div></div></section></template>
<style scoped>
.tool-receipt{display:flex;align-items:baseline;gap:7px;margin:8px 0;font-size:12px;line-height:1.65;color:var(--muted);overflow-wrap:anywhere}.tool-receipt>svg{flex:none;align-self:flex-start;margin-top:3px;color:var(--accent)}.tool-receipt>span{min-width:0}

.tool-chips{min-width:0;width:100%;margin:10px 0;color:var(--muted);font-size:12px}.tool-row__button{display:flex;align-items:center;gap:7px;max-width:100%;min-width:0;min-height:30px;padding:3px 6px 3px 0;border:0;background:transparent;color:inherit;font:inherit;text-align:left;cursor:pointer}.tool-row__icon-wrap{display:grid;place-items:center;width:16px;height:16px;flex:none;color:var(--accent)}.tool-row__label{flex:none;color:var(--text);font-size:12px}.tool-row__chip{min-width:0;max-width:320px;padding:2px 7px;background:var(--soft);border-radius:4px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:11px}.tool-row__button time{flex:none;font-size:10px;font-variant-numeric:tabular-nums}.tool-chevron{flex:none;transition:transform .16s}.tool-chevron.open{transform:rotate(180deg)}.run-panel{display:grid;grid-template-rows:0fr;transition:grid-template-rows .18s ease}.run-panel--open{grid-template-rows:1fr}.run-panel__clip{min-height:0;overflow:hidden}.tool-row__detail{font-size:12px;line-height:1.8;padding:6px 0 6px 23px;margin:0;overflow-wrap:anywhere}.tool-spinner{width:11px;height:11px;border:1.5px solid var(--line);border-top-color:var(--accent);border-radius:50%;animation:tool-spin 1s linear infinite}.tool-chips[data-tool-status=error] .tool-row__icon-wrap{color:var(--muted)}@keyframes tool-spin{to{transform:rotate(360deg)}}@media(prefers-reduced-motion:reduce){.tool-spinner{animation:none}.run-panel,.tool-chevron{transition:none}}
</style>
