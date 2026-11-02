<script setup lang="ts">
import {computed,reactive,ref,watch} from 'vue'
import {announce,native,prefs,send,state} from '../state'
import {normalizedServiceBase,normalizedModelId} from '../ai'
import {acceptSettingsTextDraft,changeSettingsTextDraft,createSettingsTextDraft,focusSettingsTextDraft,syncSettingsTextDraft} from '../settings-draft'
import ConnectionTestStatus from './ConnectionTestStatus.vue'
const drafts=reactive({base:createSettingsTextDraft(prefs.speechApiBase),model:createSettingsTextDraft(prefs.speechApiModel)})
const base=computed({get:()=>drafts.base.value,set:v=>changeSettingsTextDraft(drafts.base,v)})
const model=computed({get:()=>drafts.model.value,set:v=>changeSettingsTextDraft(drafts.model,v)})
const key=ref(''),showKey=ref(false),requested=ref(false),revision=ref(-1)
watch(()=>[prefs.speechApiBase,prefs.speechApiModel],v=>{syncSettingsTextDraft(drafts.base,v[0]);syncSettingsTextDraft(drafts.model,v[1])},{immediate:true})
watch(()=>state.value?.cloudSpeechTest,test=>{if(!requested.value||!test||test.busy||test.revision<=revision.value)return;requested.value=false;if(test.success){acceptSettingsTextDraft(drafts.base,prefs.speechApiBase);acceptSettingsTextDraft(drafts.model,prefs.speechApiModel)}})
const allowed=computed(()=>native.value&&prefs.speechIndependentApi&&!state.value?.cloudSpeechTest?.busy&&!prefs.private&&!!base.value.trim()&&(!!key.value.trim()||!!state.value?.speechApiKeyConfigured))
function save(){
 if(!allowed.value)return
 try{
  const address=normalizedServiceBase(base.value),id=model.value.trim()?normalizedModelId(model.value):''
  requested.value=true;revision.value=state.value?.cloudSpeechTest?.revision??-1
  if(send('saveAndTestSpeechApi',{base:address,model:id,key:key.value})){key.value='';showKey.value=false}
 }catch(e){announce(e instanceof Error?e.message:'请检查语音配置')}
}
</script>
<template><div class="speech-api-page"><section class="surface"><div class="setting-field"><label for="speech-api-base">语音服务地址</label><input id="speech-api-base" v-model="base" :disabled="!native||state?.cloudSpeechTest?.busy" maxlength="2048" placeholder="百炼 HTTPS Base URL" autocomplete="off" autocapitalize="off" spellcheck="false" @focus="focusSettingsTextDraft(drafts.base,true)" @blur="focusSettingsTextDraft(drafts.base,false)"><p class="setting-detail">自动寻找同一服务的实时语音接口；当前支持百炼千问 ASR Realtime，不向其他平台转发密钥。</p></div><div class="setting-field"><label for="speech-api-model">语音模型 ID <span class="setting-detail">可留空</span></label><input id="speech-api-model" v-model="model" :disabled="!native||state?.cloudSpeechTest?.busy" maxlength="160" placeholder="留空自动探测" autocomplete="off" autocapitalize="off" spellcheck="false" @focus="focusSettingsTextDraft(drafts.model,true)" @blur="focusSettingsTextDraft(drafts.model,false)"></div><div class="setting-field"><div class="field-heading"><label for="speech-api-key">语音 API Key</label><span class="key-status">{{ state?.speechApiKeyConfigured?'已加密保存':'尚未配置' }}</span></div><div class="key-input"><input id="speech-api-key" v-model="key" :type="showKey?'text':'password'" :disabled="!native||state?.cloudSpeechTest?.busy" maxlength="8192" placeholder="输入新密钥，留空复用已保存密钥" autocomplete="off" autocapitalize="off" spellcheck="false"><button class="text-button" :disabled="!native" @click="showKey=!showKey">{{ showKey?'隐藏':'显示' }}</button></div><p class="setting-detail">与主模型独立加密保存，不回传页面、不进入备份。检测不录音；成功后启用云语音，实际录音仍需总联网与应用授权。</p><div class="button-row"><button class="button primary" :disabled="!allowed" @click="save">{{ state?.cloudSpeechTest?.busy?'正在探测与验证…':'保存并检测' }}</button><button v-if="state?.cloudSpeechTest?.busy" class="text-button" @click="send('cancelCloudSpeechTest')">取消</button><button v-else-if="state?.speechApiKeyConfigured" class="text-button" :disabled="!native" @click="send('clearSpeechApiKey')">清除密钥</button></div></div></section><ConnectionTestStatus :test="state?.cloudSpeechTest" label="语音服务"/></div></template>
<style scoped>.speech-api-page{display:grid;gap:16px}.speech-api-page input{min-width:0;width:100%}.speech-api-page .key-input{display:flex;gap:8px}.speech-api-page .key-input input{flex:1;width:0}.speech-api-page .key-input button{flex:none}.speech-api-page .button-row{flex-wrap:wrap}</style>
