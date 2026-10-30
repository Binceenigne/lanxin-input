<script setup lang="ts">
import UiIcon from './UiIcon.vue'
import SettingRow from './SettingRow.vue'
import FeatureHelp from './FeatureHelp.vue'
import HelpTip from './HelpTip.vue'
defineProps<{label:string;description?:string;icon?:string;help?:string;helpDetail?:string;helpSteps?:string[]}>()
defineEmits<{click:[]}>()
</script>
<template>
 <div v-if="help||helpDetail" class="settings-feature-link">
  <SettingRow :label="label" :description="description" :icon="icon" @click="$emit('click')"/>
  <FeatureHelp v-if="help" :kind="help" :label="`了解${label}`"/>
  <HelpTip v-else :title="label" :detail="helpDetail||''" :steps="helpSteps"/>
  <button type="button" class="settings-entry-arrow" :aria-label="`打开${label}`" @click="$emit('click')"><UiIcon name="chevron-right" :size="17"/></button>
 </div>
 <SettingRow v-else :label="label" :description="description" :icon="icon" @click="$emit('click')"/>
</template>
