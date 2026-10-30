<script setup lang="ts">
import { computed,watch,onBeforeUnmount } from 'vue'
import { native,prefs,setPref,send } from '../state'
import { hardwareKey,hardwareLayout,hardwareRanges } from '../hardware'
import Control from './SettingControl.vue'
import UiIcon from './UiIcon.vue'
const active=computed(()=>hardwareLayout(prefs.hardwareLayout))
watch(native,value=>{if(value)send('hardwarePreview',{enabled:true})},{immediate:true,flush:'post'})
onBeforeUnmount(()=>{if(native.value)send('hardwarePreview',{enabled:false})})
const key=(field:Parameters<typeof hardwareKey>[1])=>hardwareKey(active.value,field)
const dimensions=[
 {field:'Candidates',label:'候选数量',unit:'个'},
 {field:'FontSize',label:'候选字号',unit:'sp'},
 {field:'RowHeight',label:'候选行高',unit:'dp'},
 {field:'MaxWidth',label:'最大宽度',unit:'dp'},
 {field:'Radius',label:'圆角',unit:'dp'},
] as const
</script>
<template>
 <section class="hardware-settings" aria-label="外设键盘设置">
  <div class="section-heading"><h2>实时预览</h2><button class="text-button" :disabled="!native" @click="send('hardwarePreview',{enabled:true})"><UiIcon name="refresh" :size="14"/>重新显示</button></div>
  <div class="hardware-layouts" role="group" aria-label="外设候选布局">
   <button v-for="layout in ['strip','card'] as const" :key="layout" :class="{selected:active===layout}" :aria-pressed="active===layout" :disabled="!native" @click="setPref('hardwareLayout',layout)">
    <span class="hardware-layout-sketch" :class="layout" aria-hidden="true"><i v-for="n in 5" :key="n"></i></span>
    <span><strong>{{ layout==='strip'?'条形候选':'卡片候选' }}</strong><small>{{ layout==='strip'?'横向排列，轻巧跟随':'音节在上，候选在下' }}</small></span><UiIcon v-if="active===layout" name="check" :size="16"/>
   </button>
  </div>
  <p class="hardware-profile-note">两种布局分别保存参数，配色沿用当前键盘。</p>
  <section class="card settings-list" :aria-label="`${active==='strip'?'条形':'卡片'}候选参数`">
   <Control v-for="item in dimensions" :key="key(item.field)" :name="key(item.field)" :label="item.label" kind="range" :min="hardwareRanges[item.field][0]" :max="hardwareRanges[item.field][1]" :unit="item.unit"/>
  </section>
  <div class="section-heading"><h2>外设音节显示</h2></div>
  <section class="card settings-list">
   <Control :name="key('PreeditLocation')" label="音节位置" kind="choice" :options="[['host','输入框内'],['menu','候选菜单内']]"/>
   <Control :name="key('PreeditSize')" label="菜单音节字号" kind="range" :min="hardwareRanges.PreeditSize[0]" :max="hardwareRanges.PreeditSize[1]" unit="sp" :disabled="prefs[key('PreeditLocation')]==='host'" detail="输入框内的字号沿用当前应用。"/>
   <Control :name="key('MaxLength')" label="菜单音节显示长度" kind="range" :min="hardwareRanges.MaxLength[0]" :max="hardwareRanges.MaxLength[1]" unit="字符" :disabled="prefs[key('PreeditLocation')]==='host'" detail="只影响菜单显示，完整输入仍保留。"/>
  </section>
  <div class="section-heading"><h2>屏幕键盘</h2></div>
  <section class="card settings-list"><Control name="screenPreeditLocation" label="屏幕音节位置" kind="choice" :options="[['menu','键盘菜单内'],['host','输入框内']]" detail="与外设键盘分别保存。"/></section>
 </section>
</template>
