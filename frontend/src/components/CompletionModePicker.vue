<script setup lang="ts">
import {computed} from 'vue'
import {announce,native,prefs,send,state} from '../state'
import {aiServiceConfigured,completionModeCommand,completionModeOptions,normalizedCompletionMode} from '../ai'
const props=defineProps<{blocked?:boolean}>()
const selected=computed(()=>normalizedCompletionMode(prefs.aiCompletionMode))
function choose(mode:string){
 try{
  const command=completionModeCommand(mode,!!props.blocked||!aiServiceConfigured(prefs.apiBase,prefs.model,!!state.value?.apiKeyConfigured))
  send(command.action,{mode:command.mode})
 }catch(error){announce(error instanceof Error?error.message:'请先保存服务配置。')}
}
</script>
<template>
 <section class="surface completion-mode-picker" aria-label="补全接口">
  <div class="setting-field"><div class="field-heading"><label>补全接口</label><span class="setting-detail">成功后才保存</span></div><p class="setting-detail">默认 Chat。每次点按只检测所选接口，包括再次点按当前接口；失败保留原选择。写作和图像等功能仍用普通 Chat。</p>
   <div class="choice-group" role="group" aria-label="选择并检测补全接口"><button v-for="item in completionModeOptions" :key="item.id" :data-completion-mode="item.id" :class="{chosen:selected===item.id}" :aria-pressed="selected===item.id" :disabled="!native||state?.apiTest?.busy" @click="choose(item.id)"><strong>{{ item.label }}</strong><small>{{ item.hint }}</small></button></div>
   <p v-if="state?.apiTest?.status" class="setting-detail" role="status">{{ state.apiTest.status }}</p><button v-if="state?.apiTest?.busy" class="text-button" @click="send('cancelAi')">取消检测</button>
  </div>
 </section>
</template>
<style scoped>
.completion-mode-picker .choice-group{flex-wrap:wrap}.completion-mode-picker .choice-group button{flex:1 1 110px;display:flex;flex-direction:column;gap:5px;align-items:center;white-space:normal;text-align:center;padding:11px 8px}.completion-mode-picker strong{font-size:12px}.completion-mode-picker small{font-size:10px;font-weight:400;line-height:1.6;color:var(--muted)}
</style>
