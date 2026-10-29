<script setup lang="ts">
import { computed } from 'vue'
import { native, prefs, setPref } from '../state'
import { textures } from '../data/textures.js'
import UiIcon from './UiIcon.vue'
import '../texture-picker.css'
const emit = defineEmits(['continue'])
const selected = computed(()=>textures.find(t=>t.id===prefs.texture)??textures[0])
</script>
<template>
  <div class="texture-picker"><div class="texture-picker-grid" role="group" aria-label="键盘质感">
    <button v-for="texture in textures" :key="texture.id" type="button" class="texture-choice" :class="[`texture-choice-${texture.id}`,{selected:selected.id===texture.id}]" :disabled="!native" :aria-pressed="selected.id===texture.id" :aria-label="`${texture.name}，${texture.subtitle}`" @click="setPref('texture',texture.id)">
      <span class="texture-choice-copy"><strong>{{ texture.name }}<UiIcon v-if="selected.id===texture.id" name="check" :size="11"/></strong><small>{{ texture.subtitle }}</small></span>
      <span class="texture-mini" :class="`texture-mini-${texture.id}`" aria-hidden="true"><span v-for="row in ['QWE','ASD']" :key="row" class="texture-mini-row"><span v-for="letter in row" :key="letter" class="texture-mini-key">{{ letter }}</span></span><span class="texture-mini-bottom"><span class="texture-mini-space">蓝心</span><span class="texture-mini-return"><UiIcon name="return" :size="8"/></span></span></span>
    </button>
  </div><div class="texture-picker-footer"><p class="texture-current" aria-live="polite"><span>{{ selected.name }}<span> · {{ native?'已应用':'待连接本机' }}</span></span><small>{{ selected.description }}</small></p><button class="button secondary texture-continue" @click="emit('continue')">继续选择配色<UiIcon name="arrow-right" :size="16"/></button></div></div>
</template>
