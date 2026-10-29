<script setup lang="ts">
import App from '../src/App.vue'
</script>
<template><App/><aside class="offline-preview-note">Vue 离线预览 · 未连接 Android。原生键盘、下载、权限、密钥保存和 AI 均不可用，不模拟成功。</aside></template>
<style>.offline-preview-note{position:fixed;right:12px;bottom:76px;z-index:8;max-width:min(370px,calc(100vw - 24px));padding:9px 12px;border:1px solid var(--line);background:var(--surface);color:var(--muted);font-size:10px;line-height:1.6;pointer-events:none}@media(min-width:840px){.offline-preview-note{bottom:12px}}</style>
