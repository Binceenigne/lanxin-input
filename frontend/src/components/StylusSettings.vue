<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { native, prefs, send, state } from '../state'
import Control from './SettingControl.vue'
const result=computed(()=>state.value?.stylus)
const devices=computed(()=>result.value?.devices??[])
const checking=computed(()=>result.value?.state==='checking')
onMounted(()=>{if(native.value)send('probeStylus')})
</script>
<template>
 <section class="card settings-list">
  <Control name="stylusQuickInk" label="笔尖快捷手写" detail="笔落在中／英26键字母区即可书写；手指仍按原有手势操作。需要对应的本机手写模型。"/>
  <Control name="stylusHaptic" label="笔尖摩擦触感" detail="随移动和笔压提供短促反馈，抬笔即停；遵循触感与勿扰设置。仅使用手写设备开放的触觉接口。"/>
  <Control name="stylusHapticStrength" label="笔触强度" kind="range" :min="0" :max="100" unit="%" :disabled="!prefs.stylusHaptic" detail="设备须支持振幅调节；不支持时使用短脉冲。"/>
 </section>
 <section class="card" aria-live="polite">
  <div class="setting-row"><div class="row-copy"><span class="setting-label">当前连接</span><span class="setting-detail">能力检测不收集笔迹，也不触发振动。</span></div><button class="button secondary" :disabled="!native||checking" @click="send('probeStylus')">{{ checking?'检测中…':'重新检测' }}</button></div>
  <div v-if="checking||result?.state==='error'||!devices.length" class="setting-row"><p class="setting-detail">{{ checking?'正在读取系统开放的手写设备。':result?.state==='error'?'系统暂未返回设备能力，请重新检测。':'尚未检测到系统报告的手写笔。配对后将笔靠近屏幕，再检测。' }}</p></div>
  <div v-for="(device,index) in devices" :key="index" class="setting-row"><div class="row-copy"><span class="setting-label">{{ device.name }}</span><span class="setting-detail">{{ device.pressure?'压感可用':'未报告压感' }} · {{ device.haptic?'开放输入设备触觉':'未开放笔端触觉，仍可书写' }}</span></div></div>
  <div class="setting-row"><p class="setting-detail">全屏／半屏手写均可用笔书写，支持防掌触。厂商专有笔功能取决于系统接口；不会用机身振动冒充笔尖反馈。</p></div>
 </section>
</template>
