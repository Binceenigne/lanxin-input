<script setup lang="ts">
import {computed} from 'vue'
import {announce,native,prefs,send,state} from '../state'
import {aiServiceConfigured,completionModeCommand,completionModeOptions,normalizedCompletionMode} from '../ai'
import UiIcon from './UiIcon.vue'
import ConnectionTestStatus from './ConnectionTestStatus.vue'
const props=defineProps<{blocked?:boolean;compact?:boolean}>()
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
  <div class="setting-field"><div class="field-heading"><label>补全接口</label><span class="setting-detail">验证成功后启用</span></div><p class="setting-detail">默认 Chat。勾选 FIM 后自动寻找可用地址；未通过则保留原接口。</p>
   <div v-if="compact" class="completion-checks" role="group" aria-label="选择并检测补全接口">
    <button v-for="item in completionModeOptions.filter(item=>item.id!=='chat')" :key="item.id" type="button" role="checkbox" :data-completion-mode="item.id" :aria-checked="selected===item.id" :disabled="!native||state?.apiTest?.busy" @click="choose(selected===item.id?'chat':item.id)"><span class="completion-checkbox" aria-hidden="true"><UiIcon v-if="selected===item.id" name="check" :size="14"/></span><span><strong>{{ item.id==='fim'?'启用 FIM 补全':item.label }}</strong><small>{{ item.id==='fim'?'自动检测服务地址，无需填写':item.hint }}</small></span></button>
   </div>
   <div v-else class="choice-group" role="group" aria-label="选择并检测补全接口"><button v-for="item in completionModeOptions" :key="item.id" :data-completion-mode="item.id" :class="{chosen:selected===item.id}" :aria-pressed="selected===item.id" :disabled="!native||state?.apiTest?.busy" @click="choose(item.id)"><strong>{{ item.label }}</strong><small>{{ item.hint }}</small></button></div>
   <ConnectionTestStatus :test="state?.apiChecks?.completion" label="补全接口"/><button v-if="state?.apiTest?.busy&&state.apiTest.kind==='completion'" class="text-button" @click="send('cancelAi')">取消检测</button>
  </div>
 </section>
</template>
<style scoped>
.completion-mode-picker .choice-group{flex-wrap:wrap}.completion-mode-picker .choice-group button{flex:1 1 110px;display:flex;flex-direction:column;gap:5px;align-items:center;white-space:normal;text-align:center;padding:11px 8px}.completion-mode-picker strong{font-size:12px}.completion-mode-picker small{font-size:10px;font-weight:400;line-height:1.6;color:var(--muted)}
.completion-checks{display:grid;margin-top:6px}.completion-checks>button{display:flex;align-items:center;gap:12px;width:100%;min-width:0;min-height:62px;padding:13px 0;text-align:left}.completion-checks>button+button{border-top:1px solid var(--line)}.completion-checks>button>span:last-child{display:grid;gap:4px;min-width:0}.completion-checkbox{display:grid;place-items:center;flex:0 0 20px;width:20px;height:20px;border:1px solid var(--line);border-radius:4px;color:var(--on-accent)}.completion-checks>button[aria-checked=true] .completion-checkbox{background:var(--accent);border-color:var(--accent)}
</style>
