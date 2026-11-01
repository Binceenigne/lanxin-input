<script setup lang="ts">
import {computed} from 'vue'
import UiIcon from './UiIcon.vue'
import {connectionPresentation,type ApiCheck} from '../connection-status'
const props=defineProps<{test?:ApiCheck;label?:string}>()
const result=computed(()=>connectionPresentation(props.test))
</script>
<template><div v-if="test?.status" class="connection-test-status" :data-test-phase="result.phase" :data-test-kind="test.kind" :class="`is-${result.tone}`" role="status" aria-live="polite"><UiIcon :name="result.icon" :size="18"/><div><strong>{{ label?`${label} · `:'' }}{{ result.label }}</strong><p>{{ test.status }}</p></div></div></template>
<style scoped>
.connection-test-status{--result-color:var(--muted);display:flex;align-items:flex-start;gap:10px;min-width:0;padding:12px 14px;border:1px solid var(--line);background:var(--surface);border-color:color-mix(in srgb,var(--result-color) 35%,var(--line));background:color-mix(in srgb,var(--result-color) 7%,var(--surface));border-radius:7px;color:var(--result-color)}.connection-test-status>.ui-icon{flex:none;margin-top:2px}.connection-test-status>div{min-width:0}.connection-test-status strong{font-size:12px;font-weight:600;line-height:1.6}.connection-test-status p{font-size:12px;line-height:1.7;margin-top:3px;overflow-wrap:anywhere;color:var(--text)}.is-success{--result-color:#24704d}.is-error{--result-color:#b13c37}:global([data-theme=dark]) .is-success{--result-color:#83d5ad}:global([data-theme=dark]) .is-error{--result-color:#ffa69b}.is-progress{--result-color:var(--accent)}.is-progress>.ui-icon{animation:connection-spin 1.4s linear infinite}@keyframes connection-spin{to{transform:rotate(360deg)}}@media(prefers-reduced-motion:reduce){.is-progress>.ui-icon{animation:none}}
</style>
