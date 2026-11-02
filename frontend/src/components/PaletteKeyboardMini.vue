<script setup lang="ts">
import {computed,useId} from 'vue'
import type {PaletteKeyboard,ThemeDefinition} from '../state'
import {keyboardColorSlots} from '../data/keyboardTheme.js'
import UiIcon from './UiIcon.vue'
const props=defineProps<{theme:ThemeDefinition;model?:PaletteKeyboard;texture:string}>()
const uid=useId(),shadowId=`palette-shadow-${uid}`,edgeId=`palette-edge-${uid}`
const rows=computed(()=>props.model?.rows.map((row,index)=>{
 const total=row.reduce((n,key)=>n+key.weight,0);let x=3
 return row.map(key=>{const pitch=234*key.weight/total,shape={...key,x:x+1,y:23+index*30,w:pitch-2,h:27};x+=pitch;return shape})
})??[])
function role(action:string){return action==='enter'?'enter':action.length===1||action.startsWith('literal:')?'letter':'function'}
function face(action:string){return props.theme.previewFaces?.[role(action)]??{face:props.theme.colors.fill,glyph:props.theme.colors.label,hint:props.theme.colors.muted}}
const radius=computed(()=>props.texture==='lan'?0:props.texture==='flat'?1.5:3.5)
const shadow=computed(()=>['material','trigger','lan'].includes(props.texture)?`url(#${shadowId})`:undefined)
function opacity(action:string){return props.texture==='jelly'?0:props.texture==='glass'?(action==='enter'?.85:props.theme.dark?.44:.59):1}
function icon(name:string){return ({enter:'return',space:'mic',voice:'mic',hide:'chevron-down',clipboard:'copy',edit:'text',emoji:'smiley',ai:'sparkles',ai_mode:'pen',layout:'keyboard',ink:'pen',english_word:'text',apostrophe:'text'} as Record<string,string>)[name]??name}
</script>
<template>
 <svg v-if="model" class="palette-keyboard" :data-texture="texture" :data-native-layout="model.mode" viewBox="0 0 240 154" role="img" aria-label="原生按键布局与八色配色预览">
  <defs>
   <filter :id="shadowId" x="-30%" y="-50%" width="160%" height="200%"><feDropShadow :dx="texture==='trigger'?1:0" :dy="texture==='lan'?.6:1" :stdDeviation="texture==='trigger'?1:.25" :flood-color="theme.previewFaces?.shadow??theme.colors.border" :flood-opacity="texture==='trigger'?.65:1"/><feDropShadow v-if="texture==='trigger'" dx="-1" dy="-1" stdDeviation="1" flood-color="white" flood-opacity=".65"/></filter>
   <linearGradient :id="edgeId" x1="0" y1="0" x2="0" y2="1"><stop stop-color="white" stop-opacity=".75"/><stop offset="1" :stop-color="theme.colors.border" stop-opacity=".3"/></linearGradient>
  </defs>
  <rect width="240" height="146" :fill="theme.colors.canvas"/>
  <rect width="240" height="20" :fill="theme.colors.candidate"/>
  <UiIcon v-for="(tool,i) in model.toolbar" :key="i" :name="icon(tool)" :size="12" :width="12" :height="12" :x="(i+.5)*240/model.toolbar.length-6" y="4" :color="['ai','ai_mode'].includes(tool)?theme.colors.accent2:theme.colors.label"/>
  <g :filter="shadow"><g v-for="(row,i) in rows" :key="i" :data-key-row="i">
   <g v-for="(key,j) in row" :key="j" :data-key-action="key.action" :data-key-weight="key.weight">
    <template v-if="key.action!=='spacer'">
     <rect data-key-face :data-key-role="role(key.action)" :x="key.x" :y="key.y" :width="key.w" :height="key.h" :rx="radius" :fill="face(key.action).face" :fill-opacity="opacity(key.action)" :stroke="texture==='lan'?theme.colors.border:texture==='glass'?`url(#${edgeId})`:'none'" :stroke-width="texture==='lan'?.65:texture==='glass'?.8:0"/>
     <text v-if="key.hint" :x="key.x+key.w/2" :y="key.y+6" :fill="face(key.action).hint" font-size="5" text-anchor="middle">{{ key.hint }}</text>
     <UiIcon v-if="key.icon" :name="icon(key.icon)" :size="key.action==='space'?9:11" :width="key.action==='space'?9:11" :height="key.action==='space'?9:11" :x="key.x+key.w/2-(key.action==='space'?4.5:5.5)" :y="key.y+(key.action==='space'?5:10)" :color="face(key.action).glyph"/>
     <text v-else :x="key.x+key.w/2" :y="key.y+18" :fill="face(key.action).glyph" :font-size="key.label.length>2?7:10" text-anchor="middle">{{ key.label }}</text>
     <path v-if="key.action==='space'" :d="`M${key.x+key.w*.24} ${key.y+19}v3h${key.w*.52}v-3`" fill="none" :stroke="face(key.action).glyph" stroke-width="1.7"/>
    </template>
   </g>
  </g></g>
  <rect x=".4" y=".4" width="239.2" height="145.2" fill="none" :stroke="theme.colors.border" stroke-width=".8"/>
  <g aria-label="完整八色色标"><rect v-for="(slot,i) in keyboardColorSlots" :key="slot.key" :data-color-slot="slot.key" :data-color-value="theme.colors[slot.key]" :x="i*30" y="150" width="30" height="4" :fill="theme.colors[slot.key]"><title>{{slot.label}}</title></rect></g>
 </svg>
 <span v-else class="palette-preview-pending">等待键盘预览</span>
</template>
<style scoped>
.palette-keyboard{display:block;width:100%;height:auto;max-height:64px;font-family:var(--sans);overflow:hidden;pointer-events:none}
.palette-keyboard[data-texture=lan]{font-family:var(--serif)}
.palette-preview-pending{display:grid;place-items:center;min-height:44px;font-size:9px;color:var(--muted)}
@media(max-height:340px){.palette-keyboard{height:40px}}
</style>
