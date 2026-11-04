<!-- Adapted from Beautiful UI Vue ThinkingState; MIT. No scripted/example steps. -->
<script setup lang="ts">
import {ref} from 'vue'
withDefaults(defineProps<{busy?:boolean;thinking?:string;rows?:{id:string;name:string;status:string;summary:string}[]}>(),{busy:false,thinking:'',rows:()=>[]})
const open=ref(false)
const names:Record<string,string>={web_search:'搜索网络',add_words:'写入词库',search_settings:'查找设置',set_setting:'调整设置',show_demo:'打开演示',design_theme:'设计配色',configure_model:'模型配置',write_input:'写入输入框',open_settings:'设置入口',read_screen:'读取屏幕'}
</script>
<template><div v-if="busy||thinking||rows.length" class="thinking-state"><button type="button" class="thinking-header" :aria-expanded="open" @click="open=!open"><span :class="{'agent-pulse':busy}">✦</span><span>{{ busy?'正在思考与处理':'思考与工具记录' }}</span><span aria-hidden="true">{{ open?'−':'+' }}</span></button><div v-show="open" class="agent-thought-detail"><p v-if="thinking">{{ thinking }}</p><div v-for="row in rows" :key="row.id" class="agent-trace"><span>{{ row.status==='running'?'·':row.status==='error'?'!':'✓' }}</span><div><strong>{{ names[row.name]??row.name }}</strong><p v-if="row.summary">{{ row.summary }}</p></div></div></div></div></template>
<style scoped>
.thinking-state {
  display: flex;
  width: 100%;
  max-width: 380px;
  flex-direction: column;
}

.thinking-header-wrap {
  display: flex;
}

.thinking-header {
  display: flex;
  width: fit-content;
  align-items: center;
  gap: 8px;
  margin-left: -6px;
  margin-right: -6px;
  padding: 4px 6px;
  border-radius: 7px;
  background: transparent;
  cursor: pointer;
  transition: background-color 100ms ease;
}

.thinking-header:hover {
  background: var(--hover-2);
}

.thinking-star {
  flex-shrink: 0;
  transition: fill 300ms ease;
}

.thinking-label {
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
}

.thinking-label--shimmer {
  color: transparent;
  background-image: linear-gradient(
    90deg,
    var(--ink-3) 35%,
    var(--ink) 50%,
    var(--ink-3) 65%
  );
  background-size: 200% 100%;
  background-clip: text;
  -webkit-background-clip: text;
  animation: shimmer-text 1.4s linear infinite;
}

.thinking-label--done {
  color: var(--ink-2);
  animation: fade-in 350ms ease-out both;
}

.thinking-chevron {
  flex-shrink: 0;
  transition: transform 300ms cubic-bezier(0.23, 1, 0.32, 1);
}

.thinking-chevron--open {
  transform: rotate(180deg);
}

.thinking-panel {
  display: grid;
  grid-template-rows: 0fr;
  opacity: 0;
  transition: grid-template-rows 400ms cubic-bezier(0.23, 1, 0.32, 1),
    opacity 400ms cubic-bezier(0.23, 1, 0.32, 1);
}

.thinking-panel--open {
  grid-template-rows: 1fr;
  opacity: 1;
}

.thinking-body {
  overflow: hidden;
}

.thinking-timeline {
  position: relative;
  margin-top: 4px;
  margin-left: 5px;
  padding-left: 16px;
}

.thinking-timeline-line {
  position: absolute;
  left: 3px;
  width: 1px;
  background: var(--line);
  top: -8px;
  height: 0;
}

.thinking-timeline-line--visible {
  transition: height 500ms cubic-bezier(0.23, 1, 0.32, 1);
}

.thinking-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin: 0;
  padding: 4px 0;
  list-style: none;
}

.thinking-row {
  display: flex;
  align-items: center;
  gap: 8px;
  text-decoration: none;
}

.thinking-row--link {
  color: var(--ink-2);
  transition: color 100ms ease;
}

.thinking-row--link:hover {
  color: var(--ink);
}

.thinking-row--button {
  width: 100%;
  padding: 0;
  background: transparent;
  border: 0;
  font: inherit;
  text-align: left;
  cursor: pointer;
  border-radius: 5px;
}

.thinking-row--button:hover {
  background: var(--hover);
}

.thinking-row-icon {
  display: flex;
  width: 12px;
  height: 12px;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
}

.thinking-spinner {
  display: block;
  width: 12px;
  height: 12px;
  border-radius: 999px;
  border: 1.5px solid var(--line-strong);
  border-top-color: var(--ink-2);
  animation: spin 700ms linear infinite;
}

.thinking-dot {
  display: flex;
  width: 14px;
  height: 14px;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  border-radius: 999px;
  color: #fff;
}

.thinking-dot--accent {
  background: #2f6fec;
}

.thinking-dot--orange {
  background: #e56d24;
}

.thinking-dot--green {
  background: #1f7a5f;
}

.thinking-row-text {
  font-size: 12px;
  color: var(--ink-2);
  line-height: 1.4;
}

.thinking-row-text--mono {
  font-family: var(--font-mono);
  font-size: 11.5px;
}

.thinking-row-meta {
  margin-left: auto;
  font-size: 12px;
  color: var(--ink-3);
  white-space: nowrap;
}

.thinking-row-meta--mono {
  font-family: var(--font-mono);
  font-size: 10.5px;
}

.thinking-diff {
  flex-shrink: 0;
  font-family: var(--font-mono);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.thinking-diff--add {
  color: var(--green);
}

.thinking-diff--del {
  color: var(--red);
}

@keyframes shimmer-text {
  0% {
    background-position: 150%;
  }
  100% {
    background-position: -50%;
  }
}

@keyframes fade-up {
  from {
    opacity: 0;
    transform: translateY(6px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@keyframes fade-in {
  from {
    opacity: 0;
  }
  to {
    opacity: 1;
  }
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (prefers-reduced-motion: reduce) {
  .thinking-label--shimmer,
  .thinking-spinner {
    animation-duration: 0.01ms !important;
    animation-iteration-count: 1 !important;
  }

  .thinking-panel,
  .thinking-panel--open {
    transition-duration: 0.01ms !important;
  }

  .thinking-timeline-line--visible {
    transition-duration: 0.01ms !important;
  }
}
</style>

<style scoped>
.thinking-state{width:100%;min-height:0;max-width:none;margin-bottom:12px}.thinking-header{display:flex;gap:8px;align-items:center;color:var(--muted);padding:6px 0;width:100%;border:0;background:none;font:inherit;font-size:12px;cursor:pointer}.thinking-header span:last-child{margin-left:auto}.agent-thought-detail{font-size:12px;line-height:1.7;white-space:pre-wrap;color:var(--muted);max-height:240px;overflow:auto}.agent-trace{display:flex;gap:8px;padding:8px 0;border-top:1px solid var(--line)}.agent-trace p{margin:4px 0 0}.agent-pulse{animation:agent-breathe 1.4s ease-in-out infinite}@keyframes agent-breathe{50%{opacity:.3}}@media(prefers-reduced-motion:reduce){.agent-pulse{animation:none}}
</style>
