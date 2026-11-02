<script setup lang="ts">
import {computed,useId} from 'vue'
import type {ThemeDefinition} from '../state'
import {functionKeyFill,textOnColor} from '../data/keyboardTheme.js'
import UiIcon from './UiIcon.vue'
const props=defineProps<{theme:ThemeDefinition;texture:string}>()
const shadowId=`palette-scheme-${useId()}`
const radius=computed(()=>props.texture==='lan'?0:props.texture==='flat'?2:4)
const shadow=computed(()=>['material','trigger'].includes(props.texture)?`url(#${shadowId})`:undefined)
const functionFace=computed(()=>functionKeyFill(props.theme.colors,props.texture,props.theme.previewFaces?.function.face))
const keys=Array.from({length:6},(_,i)=>({x:14+(i%3)*72,y:14+Math.floor(i/3)*47}))
</script>
<template>
 <svg class="palette-scheme" :data-texture="texture" viewBox="0 0 240 154" role="img" aria-label="配色示意：六键、空格与回车">
  <defs><filter :id="shadowId" x="-20%" y="-30%" width="140%" height="170%"><feDropShadow dx="1" dy="1.5" :stdDeviation="texture==='trigger'?2:1" :flood-color="theme.colors.label" flood-opacity=".18"/><feDropShadow v-if="texture==='trigger'" dx="-1.5" dy="-1.5" stdDeviation="2" flood-color="white" flood-opacity=".7"/></filter></defs>
  <rect width="240" height="154" :fill="theme.colors.canvas" data-color-slot="canvas" :data-color-value="theme.colors.canvas"/>
  <rect x="7" y="7" width="226" height="140" :fill="theme.colors.candidate" data-color-slot="candidate" :data-color-value="theme.colors.candidate"/>
  <g :filter="shadow">
   <g v-for="(key,i) in keys" :key="i" data-scheme-key>
    <rect :x="key.x" :y="key.y" width="64" height="38" :rx="radius" :fill="i===0?theme.colors.accent2:theme.colors.fill" :stroke="texture==='flat'?'none':theme.colors.border" stroke-width="1.2" :data-color-slot="i===0?'accent2':i===1?'fill':undefined" :data-color-value="i===0?theme.colors.accent2:i===1?theme.colors.fill:undefined"/>
    <path :d="`M${key.x+18} ${key.y+22}h28`" :stroke="i===0?textOnColor(theme.colors.accent2):theme.colors.label" stroke-width="1.8" stroke-linecap="round" :data-color-slot="i===1?'label':undefined" :data-color-value="i===1?theme.colors.label:undefined" :data-color-paint="i===1?'stroke':undefined"/>
   </g>
   <rect x="14" y="108" width="136" height="33" :rx="radius" :fill="functionFace" :stroke="texture==='flat'?'none':theme.colors.border" stroke-width="1.2" data-function-face :data-function-color="functionFace"/>
   <path d="M42 126h80" :stroke="textOnColor(functionFace)" stroke-width="2" stroke-linecap="round"/>
   <rect x="158" y="108" width="64" height="33" :rx="radius" :fill="theme.colors.accent" :stroke="texture==='flat'?'none':theme.colors.border" stroke-width="1.2" data-color-slot="accent" :data-color-value="theme.colors.accent"/>
   <UiIcon name="return" :size="22" :width="22" :height="22" x="179" y="113" :color="textOnColor(theme.colors.accent)"/>
  </g>
  <path d="M182 21h16" :stroke="theme.colors.muted" stroke-width="1.3" stroke-linecap="round" data-color-slot="muted" :data-color-value="theme.colors.muted" data-color-paint="stroke"/>
  <rect x=".75" y=".75" width="238.5" height="152.5" fill="none" :stroke="theme.colors.border" stroke-width="1.5" data-color-slot="border" :data-color-value="theme.colors.border" data-color-paint="stroke"/>
 </svg>
</template>
<style scoped>
.palette-scheme{display:block;width:100%;height:auto;max-height:64px;overflow:hidden;pointer-events:none}
@media(max-height:340px){.palette-scheme{height:40px}}
</style>
