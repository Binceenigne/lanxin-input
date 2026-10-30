<script setup lang="ts">
import { computed, ref } from 'vue'
import BaseModal from './BaseModal.vue'
import FeatureTour from './FeatureTour.vue'
import UiIcon from './UiIcon.vue'
import { demoDefinition, demoFeature } from '../demos'
import '../feature-help.css'
const props=withDefaults(defineProps<{kind?:string;label?:string;detail?:string}>(),{kind:'completion',label:'',detail:''})
const tour=ref<InstanceType<typeof FeatureTour>|null>(null)
const open=ref(false),feature=computed(()=>demoFeature(props.kind)),title=computed(()=>demoDefinition(feature.value).title)
</script>
<template>
 <span class="feature-help" :data-demo-help="feature">
  <button type="button" class="feature-help-trigger help-tip-trigger" :aria-label="label||`了解${title}`" :title="label||`了解${title}`" aria-haspopup="dialog" :aria-expanded="open" @click.stop="open=true"><span class="help-tip-glyph" aria-hidden="true">?</span></button>
  <BaseModal :open="open" :title="`${title}怎么用`" @close="open=false">
   <FeatureTour v-if="open" ref="tour" :kind="feature"/>
   <template #footer><div class="demo-modal-actions"><button class="button secondary" data-demo-play :disabled="!tour?.canPlay" @click="tour?.toggle()"><UiIcon :name="tour?.playing?'stop':'play'" :size="17"/>{{ tour?.actionLabel||'观看演示' }}</button><button class="button primary" @click="open=false">明白了<UiIcon name="check" :size="17"/></button></div></template>
  </BaseModal>
 </span>
</template>
