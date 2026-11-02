<script setup lang="ts">
import {native,prefs,setPref} from '../state'
import UiIcon from './UiIcon.vue'
const areas=[['backgroundKeyboard','键盘背景'],['backgroundToolbar','上工具栏'],['backgroundBottomBar','下工具栏']] as const
</script>
<template>
 <fieldset class="background-coverage"><legend>背景覆盖范围</legend><div class="coverage-options">
  <label v-for="[key,label] in areas" :key="key" :class="{checked:!!prefs[key]}"><input :id="`pref-${key}`" type="checkbox" :checked="!!prefs[key]" :disabled="!native" @change="setPref(key,($event.target as HTMLInputElement).checked)"><span class="coverage-check" aria-hidden="true"><UiIcon v-if="prefs[key]" name="check" :size="12"/></span><span>{{label}}</span></label>
 </div><p>照片按所选区域整体居中填充，下次上传也使用这个裁剪比例。系统导航栏保留系统显示。</p></fieldset>
</template>
<style scoped>
.background-coverage{min-width:0;margin:18px 0;border:0;padding:0}.background-coverage legend{font-size:12px;color:var(--text);margin-bottom:10px}.coverage-options{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:7px}.coverage-options label{position:relative;display:flex;align-items:center;justify-content:center;gap:6px;min-height:42px;min-width:0;padding:6px;border:1px solid var(--line);color:var(--muted);font-size:11px;touch-action:manipulation}.coverage-options label.checked{border-color:var(--accent);color:var(--accent)}.coverage-options input{position:absolute;inset:0;opacity:0;width:100%;height:100%;margin:0}.coverage-check{display:grid;place-items:center;width:14px;height:14px;flex:none;border:1px solid var(--muted);background:var(--surface);color:var(--on-accent)}.checked .coverage-check{background:var(--accent);border-color:var(--accent)}label:focus-within{outline:2px solid var(--accent);outline-offset:2px}.background-coverage p{font-size:10px;line-height:1.7;color:var(--muted);margin:9px 0 0}@media(max-width:359px){.coverage-options{gap:5px}.coverage-options label{font-size:10px;gap:4px;padding-inline:3px}}
</style>
