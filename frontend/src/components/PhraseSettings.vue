<script setup lang="ts">
import { Plus, Pencil } from '@lucide/vue'
import { native, state, send } from '../state'
function edit(index?: number) { send('editPhrase', { index, revision: state.value?.phraseRevision }) }
</script>
<template>
  <div class="surface">
    <div class="setting-field"><p class="setting-detail">每条最多 1 万字，可保留换行。键盘面板按近期热度与使用频率排序，长按可置顶、编辑或删除；这里保留原编辑顺序。</p>
      <div class="phrase-items"><button v-for="(text,index) in state?.phrasePreviews ?? []" :key="index" class="text-button phrase-item" :disabled="!native" @click="edit(index)"><span>{{ text }}</span><Pencil aria-hidden="true"/></button></div>
      <button class="text-button" :disabled="!native" @click="edit()"><Plus aria-hidden="true"/>添加常用语</button>
    </div>
  </div>
</template>
<style scoped>
.phrase-items{display:grid;gap:8px;margin-block:12px}.phrase-item{width:100%;justify-content:space-between;text-align:left;padding:12px;border-radius:8px;background:var(--surface-soft,rgba(120,120,128,.06))}.phrase-item span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;min-width:0}.phrase-item svg{flex-shrink:0}
</style>
