<script setup lang="ts">
import { ref } from 'vue'
import BaseModal from './BaseModal.vue'
import UiIcon from './UiIcon.vue'
withDefaults(defineProps<{title:string;detail:string;steps?:string[]}>(),{steps:()=>[]})
const open=ref(false)
</script>
<template><span class="help-tip"><button type="button" class="help-tip-trigger" :aria-label="`了解${title}`" :aria-expanded="open" aria-haspopup="dialog" @click.stop.prevent="open=true"><span class="help-tip-glyph" aria-hidden="true">?</span></button><BaseModal :open="open" :title="`${title}怎么用`" @close="open=false"><div class="feature-tour"><p class="tour-intro">{{ detail.split('。')[0] }}。</p><ol v-if="steps.length" class="tour-steps"><li v-for="(line,index) in steps" :key="line"><span>{{ String(index+1).padStart(2,'0') }}</span><p>{{ line }}</p></li></ol></div><template #footer><button class="button primary" @click="open=false">明白了<UiIcon name="check" :size="17"/></button></template></BaseModal></span></template>
