<script setup>
import UiIcon from "./UiIcon.vue";
defineProps({
  label: String,
  description: String,
  value: [String, Number],
  icon: String,
});
defineEmits(["click"]);
</script>
<template>
  <button type="button" class="setting-row" @click="$emit('click')">
    <span v-if="icon" class="row-icon"><UiIcon :name="icon" :size="22" /></span
    ><span class="row-text"
      ><span class="row-label">{{ label }}</span
      ><span v-if="description" class="row-description">{{
        description
      }}</span></span
    ><span v-if="value !== undefined" class="row-value">{{ value }}</span
    ><UiIcon name="chevron-right" :size="17" />
  </button>
</template>
