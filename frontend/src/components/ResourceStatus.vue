<script setup lang="ts">
import ResourceOverview from './ResourceOverview.vue'
defineProps<{onboarding?:boolean}>()
</script>
<template><ResourceOverview :onboarding="onboarding"/></template>
