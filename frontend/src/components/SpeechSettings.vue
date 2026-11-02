<script setup lang="ts">
import {computed,reactive,ref,watch} from 'vue'
import {announce,native,prefs,send,speechReady,state} from '../state'
import {acceptSettingsTextDraft,changeSettingsTextDraft,createSettingsTextDraft,focusSettingsTextDraft,syncSettingsTextDraft} from '../settings-draft'
import SpeechApiEntry from './SpeechApiEntry.vue'
import LivelySpeechSettings from './LivelySpeechSettings.vue'
import {speechBackendCommand} from '../speech-settings'
const props=withDefaults(defineProps<{showLively?:boolean}>(),{showLively:true})
const modelDraft=reactive(createSettingsTextDraft(prefs.cloudSpeechModel))
const model=computed({get:()=>modelDraft.value,set:value=>changeSettingsTextDraft(modelDraft,value)})
watch(()=>prefs.cloudSpeechModel,value=>syncSettingsTextDraft(modelDraft,value),{immediate:true})
const requested=ref(false),startedAt=ref(-1)
watch(()=>state.value?.cloudSpeechTest,test=>{if(!requested.value||!test||test.revision<=startedAt.value||test.busy)return;requested.value=false;if(test.success&&prefs.speechBackend==='bailian')acceptSettingsTextDraft(modelDraft,prefs.cloudSpeechModel)})
function choose(backend:'local'|'bailian'){
 if(backend==='bailian'&&!(prefs.speechIndependentApi?state.value?.speechApiKeyConfigured:state.value?.apiKeyConfigured)){announce('请先保存百炼服务地址与密钥，再检测云语音。');return}
 try{
  const command=speechBackendCommand(backend,model.value)
  requested.value=backend==='bailian';startedAt.value=state.value?.cloudSpeechTest?.revision??-1
  send(command.action,{backend:command.backend,...('model' in command?{model:command.model}:{})})
 }catch(error){announce(error instanceof Error?error.message:'云语音模型无效。')}
}
</script>
<template>
 <SpeechApiEntry origin="speech"/>
 <section class="surface speech-backend-settings" aria-label="语音方式"><div class="setting-field"><span class="setting-label">语音方式</span><p class="setting-detail">默认本地。选择云端只做零音频连接检测，不打开麦克风；连接成功才切换。实际云录音仍需总联网与当前应用授权。服务配置失效或云端中断时回到本地，保留此前转写。</p><div class="choice-group" role="group" aria-label="选择语音方式"><button data-speech-backend="local" :class="{chosen:prefs.speechBackend==='local'}" :aria-pressed="prefs.speechBackend==='local'" :disabled="!native" @click="choose('local')">本地（默认）</button><button data-speech-backend="bailian" :class="{chosen:prefs.speechBackend==='bailian'}" :aria-pressed="prefs.speechBackend==='bailian'" :disabled="!native||state?.cloudSpeechTest?.busy" @click="choose('bailian')">千问实时云语音</button></div><p v-if="prefs.speechBackend==='local'" class="setting-detail">{{ speechReady?'本地模型已就绪，识别不上传音频。':'本地模型未就绪；下载完成后可录音。' }}</p><p v-else class="setting-detail">{{ state?.cloudSpeechConfigured?'当前千问云语音已通过实际会话验证。':'云语音配置已变化，将使用本地识别；重新检测成功后可再次启用云端。' }}</p></div>
  <div v-if="!prefs.speechIndependentApi" class="setting-field"><label for="cloud-speech-model">云语音模型</label><input id="cloud-speech-model" v-model="model" maxlength="160" autocomplete="off" autocapitalize="off" spellcheck="false" :disabled="!native||state?.cloudSpeechTest?.busy" @focus="focusSettingsTextDraft(modelDraft,true)" @blur="focusSettingsTextDraft(modelDraft,false)"><p class="setting-detail">使用当前已保存的百炼地址和密钥；非百炼地址会在本地拒绝，不向百炼转发其他服务的密钥。更改模型后重新点选云端，成功才保存。</p><p v-if="state?.cloudSpeechTest?.status" class="setting-detail" role="status">{{ state.cloudSpeechTest.status }}</p><button v-if="state?.cloudSpeechTest?.busy" class="text-button" @click="send('cancelCloudSpeechTest')">取消云语音检测</button></div>
  <p v-if="prefs.speechIndependentApi&&state?.cloudSpeechTest?.status" class="setting-field" role="status">{{ state.cloudSpeechTest.status }}</p>
 </section>
 <LivelySpeechSettings v-if="props.showLively"/>
</template>
