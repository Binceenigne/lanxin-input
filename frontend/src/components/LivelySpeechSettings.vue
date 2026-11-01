<script setup lang="ts">
import {computed} from 'vue'
import {native,prefs,setPref,state} from '../state'
import Control from './SettingControl.vue'
const nativeAvailable=computed(()=>prefs.speechBackend==='bailian'&&!!state.value?.cloudSpeechConfigured)
const sample=computed(()=>!prefs.speechLively?'今天真开心':prefs.speechExpressionStyle==='kaomoji'?'今天真开心 (＾▽＾)':'今天真开心😊')
</script>
<template>
 <section class="surface" aria-label="活泼语音"><Control name="speechLively" label="自动补上语气表情" detail="默认关闭。说完后按句意添加 Emoji 或颜文字，逐字保留原文；此开关不会启动录音。"/>
  <template v-if="prefs.speechLively"><div class="setting-field"><span class="setting-label">表情判断方式</span><div class="choice-group" role="group" aria-label="表情判断方式"><button :class="{chosen:prefs.speechExpressionEngine!=='bailian'}" :aria-pressed="prefs.speechExpressionEngine!=='bailian'" :disabled="!native" @click="setPref('speechExpressionEngine','llm')">通用 AI 模型</button><button :class="{chosen:prefs.speechExpressionEngine==='bailian'}" :aria-pressed="prefs.speechExpressionEngine==='bailian'" :disabled="!native||!nativeAvailable" @click="setPref('speechExpressionEngine','bailian')">百炼原生情感</button></div><p v-if="prefs.speechExpressionEngine!=='bailian'" class="setting-detail">支持本地和云端识别。只在语句定稿后，把文字发送给当前 AI 服务；遵守总联网和当前应用授权。断网、未配置或结果改动原词语时保留原文。</p><p v-else class="setting-detail">只使用当前千问云语音实际返回的情感，不调用通用模型。{{ nativeAvailable?'未返回情感的语句保留原文。':'当前不可用；本次保留原文，可手动切换通用 AI 模型。' }}</p></div><Control name="speechExpressionStyle" label="表情风格" kind="choice" :options="[['emoji','Emoji'],['kaomoji','颜文字']]"/></template>
  <div class="setting-field"><span class="setting-label">本地示例 · 非识别结果</span><p class="setting-detail">原句：今天真开心</p><p>{{ sample }}</p></div></section>
</template>
