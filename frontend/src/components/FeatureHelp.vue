<script setup lang="ts">
import { computed, ref } from 'vue'
import BaseModal from './BaseModal.vue'
import FeatureTour from './FeatureTour.vue'
import UiIcon from './UiIcon.vue'
import '../feature-help.css'
const props=withDefaults(defineProps<{kind?:string;label?:string}>(),{kind:'completion',label:''})
const open=ref(false),title=computed(()=>({completion:'输入补全',spelling:'拼写建议',prediction:'智能联想',assistant:'AI 键与主动助手',gestures:'光标与选择'} as Record<string,string>)[props.kind]??'功能说明')
</script>
<template><span class="feature-help"><button type="button" class="feature-help-trigger help-tip-trigger" :aria-label="label||`了解${title}`" :title="label||`了解${title}`" aria-haspopup="dialog" :aria-expanded="open" @click.stop="open=true"><span class="help-tip-glyph" aria-hidden="true">?</span></button><BaseModal :open="open" :title="`${title}，怎么用？`" @close="open=false"><FeatureTour v-if="open" :kind="kind"/><template #footer><button class="button primary" @click="open=false">明白了<UiIcon name="check" :size="17"/></button></template></BaseModal></span></template>
