<script setup lang="ts">
import { computed, ref } from 'vue'
import { demoCatalog, demoDefinition, type DemoId, type DemoGroup } from '../demos'
import BaseModal from './BaseModal.vue'
import FeatureTour from './FeatureTour.vue'
import UiIcon from './UiIcon.vue'
import '../feature-help.css'
const selected=ref<DemoId|null>(null),tour=ref<InstanceType<typeof FeatureTour>|null>(null)
const groups:DemoGroup[]=['输入与建议','主动 AI','快捷手势']
const title=computed(()=>selected.value?demoDefinition(selected.value).title:'功能演示')
function items(group:DemoGroup){return demoCatalog.filter(item=>item.id!=='all'&&item.group===group)}
</script>
<template>
 <div class="demo-catalog">
  <div class="demo-catalog-intro card"><div><span class="eyebrow">WATCH IT WORK</span><h2>让 App 操作一遍。</h2><p>预设演示，不联网、不录音、不截图。只在本 App 测试框内操作，可以随时停止。</p></div><button class="button primary" data-demo-entry="all" @click="selected='all'"><UiIcon name="play" :size="18"/>播放全部功能</button></div>
  <section v-for="group in groups" :key="group" class="demo-catalog-group"><h2 class="section-heading">{{ group }}</h2><div class="card settings-list"><button v-for="item in items(group)" :key="item.id" class="setting-row demo-catalog-row" :data-demo-entry="item.id" @click="selected=item.id"><span class="row-icon"><UiIcon :name="item.icon" :size="21"/></span><span class="row-text"><span class="row-label">{{ item.title }}</span><span class="row-description">{{ item.controls.join(' · ') }}</span></span><UiIcon name="play" :size="17"/></button></div></section>
  <BaseModal :open="selected!==null" :title="`${title}怎么用`" @close="selected=null"><FeatureTour v-if="selected" ref="tour" :kind="selected"/><template #footer><div class="demo-modal-actions"><button class="button secondary" data-demo-play :disabled="!tour?.canPlay" @click="tour?.toggle()"><UiIcon :name="tour?.playing?'stop':'play'" :size="17"/>{{ tour?.actionLabel||'观看演示' }}</button><button class="button primary" @click="selected=null">明白了<UiIcon name="check" :size="17"/></button></div></template></BaseModal>
 </div>
</template>
