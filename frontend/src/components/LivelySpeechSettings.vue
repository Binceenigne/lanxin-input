<script setup lang="ts">
import {computed} from 'vue'
import {prefs,state} from '../state'
import Control from './SettingControl.vue'
const available=computed(()=>prefs.speechBackend==='bailian'&&!!state.value?.cloudSpeechConfigured)
const sample=computed(()=>!prefs.speechLively?'今天真开心':prefs.speechExpressionStyle==='kaomoji'?'今天真开心 (＾▽＾)':'今天真开心😊')
</script>
<template>
 <section v-if="available" class="surface" aria-label="活泼语音"><Control name="speechLively" label="自动补上语气表情" detail="默认关闭。千问实时语音固定返回情绪信息；此开关只决定是否据此补表情，不开启录音。"/><Control v-if="prefs.speechLively" name="speechExpressionStyle" label="表情风格" kind="choice" :options="[['emoji','Emoji'],['kaomoji','颜文字']]"/><div class="setting-field"><span class="setting-label">本地示例 · 非识别结果</span><p class="setting-detail">原句：今天真开心</p><p>{{ sample }}</p><p class="setting-detail">仅在已验证的千问云语音中生效；本地语音保留原文。</p></div></section>
</template>
