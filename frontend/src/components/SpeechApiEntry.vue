<script setup lang="ts">
import {ref} from 'vue'
import {prefs,state} from '../state'
import {openSpeechApi} from '../workspace'
import Control from './SettingControl.vue'
import SettingRow from './SettingRow.vue'
import BaseModal from './BaseModal.vue'
import SpeechApiSettings from './SpeechApiSettings.vue'
const props=defineProps<{origin:'speech'|'service'}>()
const configuring=ref(false)
function configure(){if(state.value?.onboarded)openSpeechApi(props.origin);else configuring.value=true}
</script>
<template><section class="surface" aria-label="独立语音服务"><Control name="speechIndependentApi" label="语音使用独立 API" detail="为语音单独保存地址、模型和密钥。关闭时共用主服务；切换来源后需重新检测。" :disabled="!!state?.cloudSpeechTest?.busy"/><SettingRow v-if="prefs.speechIndependentApi" label="配置语音独立 API" :description="state?.speechApiKeyConfigured?'已保存密钥 · 点击配置或检测':'填写服务地址与密钥，自动探测语音接口'" icon="mic" @click="configure"/></section><BaseModal :open="configuring" title="语音独立 API" @close="configuring=false"><SpeechApiSettings v-if="configuring"/><template #footer><button class="button secondary" @click="configuring=false">返回引导</button></template></BaseModal></template>
