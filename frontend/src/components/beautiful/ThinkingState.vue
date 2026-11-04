<!-- Adapted from Beautiful UI Vue ThinkingState; MIT. No scripted/example steps. -->
<script setup lang="ts">
import {ref} from 'vue'
withDefaults(defineProps<{busy?:boolean;thinking?:string;rows?:{id:string;name:string;status:string;summary:string}[]}>(),{busy:false,thinking:'',rows:()=>[]})
const open=ref(false)
const names:Record<string,string>={web_search:'搜索网络',add_words:'写入词库',search_settings:'查找设置',set_setting:'调整设置',show_demo:'打开演示',design_theme:'设计配色',configure_model:'模型配置',write_input:'写入输入框',open_settings:'设置入口',read_screen:'读取屏幕'}
</script>
<template><div v-if="busy||thinking||rows.length" class="thinking-state"><button type="button" class="thinking-header" :aria-expanded="open" @click="open=!open"><span :class="{'agent-pulse':busy}">✦</span><span>{{ busy?'正在思考与处理':'思考过程' }}</span><span aria-hidden="true">{{ open?'−':'+' }}</span></button><div v-show="open" class="agent-thought-detail"><p v-if="thinking">{{ thinking }}</p><div v-for="row in rows" :key="row.id" class="agent-trace"><span>{{ row.status==='running'?'·':row.status==='error'?'!':'✓' }}</span><div><strong>{{ names[row.name]??row.name }}</strong><p v-if="row.summary">{{ row.summary }}</p></div></div></div></div></template>
<style scoped>
.thinking-state{width:100%;min-width:0;margin:5px 0 10px;color:var(--muted)}
.thinking-header{display:flex;align-items:center;gap:7px;min-height:28px;padding:3px 0;border:0;background:transparent;color:inherit;font:inherit;font-size:11px;text-align:left;cursor:pointer}
.thinking-header>span:first-child{width:16px;text-align:center}.thinking-header>span:last-child{font-size:13px;opacity:.6;margin-left:5px}
.agent-thought-detail{font-size:12px;line-height:1.8;white-space:pre-wrap;color:var(--muted);max-height:200px;overflow:auto;border-left:1px solid var(--line);padding:2px 0 2px 12px;margin:4px 0 4px 7px;overflow-wrap:anywhere}
.agent-thought-detail>p{margin:0}.agent-trace{display:flex;gap:8px;padding:5px 0}.agent-trace strong{font-weight:500}.agent-trace p{margin:3px 0 0}
.agent-pulse{animation:agent-breathe 1.4s ease-in-out infinite}@keyframes agent-breathe{50%{opacity:.3}}@media(prefers-reduced-motion:reduce){.agent-pulse{animation:none}}
</style>
