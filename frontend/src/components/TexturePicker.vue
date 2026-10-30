<script setup lang="ts">
import { computed } from 'vue'
import { native, prefs, setPref } from '../state'
import { textures } from '../data/textures.js'
import UiIcon from './UiIcon.vue'
import '../texture-picker.css'
const emit = defineEmits(['continue'])
withDefaults(defineProps<{showContinue?:boolean}>(),{showContinue:true})
const selected = computed(()=>textures.find(t=>t.id===prefs.texture)??textures[0])
</script>
<template>
  <div class="texture-picker"><div class="texture-picker-grid" role="group" aria-label="键盘质感">
    <button v-for="texture in textures" :key="texture.id" type="button" class="texture-choice" :class="[`texture-choice-${texture.id}`,{selected:selected.id===texture.id}]" :disabled="!native" :aria-pressed="selected.id===texture.id" :aria-label="`${texture.name}，${texture.subtitle}`" @click="setPref('texture',texture.id)">
      <span class="texture-choice-copy"><strong class="texture-choice-title">{{ texture.name }}</strong><small>{{ texture.subtitle }}</small></span>
      <span class="texture-mini-viewport" aria-hidden="true"><span class="texture-mini" :class="`texture-mini-${texture.id}`"><span v-for="row in 2" :key="row" class="texture-mini-row"><span v-for="key in 3" :key="key" class="texture-mini-key"><i class="texture-mini-mark"></i></span></span><span class="texture-mini-bottom"><span class="texture-mini-space"><i class="texture-mini-mark"></i></span><span class="texture-mini-return"><UiIcon name="return" :size="7"/></span></span></span></span>
    </button>
  </div><div v-if="showContinue" class="texture-picker-footer"><button class="button secondary texture-continue" @click="emit('continue')">继续选择配色<UiIcon name="arrow-right" :size="16"/></button></div></div>
</template>
