<script setup lang="ts">
import { ref } from 'vue'
import BaseModal from './BaseModal.vue'
import UiIcon from './UiIcon.vue'
defineProps<{title:string;detail:string}>()
const open=ref(false)
</script>
<template><span class="help-tip"><button type="button" class="help-tip-trigger" :aria-label="`了解${title}`" :aria-expanded="open" aria-haspopup="dialog" @click.stop.prevent="open=true"><span class="help-tip-glyph" aria-hidden="true">?</span></button><BaseModal :open="open" :title="title" @close="open=false"><p class="help-tip-detail">{{ detail }}</p><template #footer><button class="button primary" @click="open=false">明白了<UiIcon name="check" :size="17"/></button></template></BaseModal></span></template>
