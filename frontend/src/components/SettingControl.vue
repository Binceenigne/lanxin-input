<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { announce, native, prefs, setPref, type PrefValue } from '../state'
import { normalizedModelId } from '../ai'
import FeatureHelp from './FeatureHelp.vue'
import InlineSelect from './InlineSelect.vue'
import BaseModal from './BaseModal.vue'
import { bottomTouchpadConflict } from '../touchpad'

const props = withDefaults(defineProps<{
  name: string; label: string; detail?: string; kind?: 'toggle' | 'range' | 'choice' | 'text' | 'area' | 'select'
  min?: number; max?: number; maxLength?: number; unit?: string; options?: [string, string][]; placeholder?: string; disabled?: boolean; help?: string
}>(), { kind: 'toggle', detail: '', unit: '', maxLength: 8192, options: () => [] })
const id = computed(() => `pref-${props.name}`)
const draft = ref<PrefValue>('')
const pendingValue=ref<PrefValue|null>(null)
const textDraft = computed({ get: () => String(draft.value), set: value => { draft.value = value } })
watch(() => prefs[props.name], value => { draft.value = value ?? '' }, { immediate: true })
function commit(value: PrefValue = draft.value) {
 if(props.name==='model'){try{value=String(value).trim()?normalizedModelId(value):''}catch(error){announce(error instanceof Error?error.message:'模型 ID 无效');return}}
 if(props.name==='bottomMode'&&prefs.spaceTouchpad&&prefs.touchpadLocation==='bottom'&&bottomTouchpadConflict(prefs.bottomActions)){pendingValue.value=value;return}
 setPref(props.name,value)
}
function confirmMode(){if(pendingValue.value===null)return;setPref(props.name,pendingValue.value,true);pendingValue.value=null}
</script>

<template>
  <div v-if="kind === 'toggle'" class="setting-row">
    <label :for="id" class="row-copy"><span class="setting-label">{{ label }}</span><span v-if="detail" :id="`${id}-detail`" class="setting-detail">{{ detail }}</span></label>
    <FeatureHelp v-if="help" :kind="help" :label="`了解${label}`"/>
    <label class="switch"><input :id="id" type="checkbox" :checked="!!draft" :disabled="!native || disabled" :aria-describedby="detail ? `${id}-detail` : undefined" @change="commit(($event.target as HTMLInputElement).checked)"><span aria-hidden="true"></span></label>
  </div>
  <div v-else class="setting-field">
    <div class="field-heading"><label :id="`${id}-label`" :for="kind === 'choice' ? undefined : id">{{ label }}</label><output v-if="kind === 'range'" :for="id">{{ draft }}<span>{{ unit }}</span></output></div>
    <p v-if="detail" :id="`${id}-detail`" class="setting-detail">{{ detail }}</p>
    <input v-if="kind === 'range'" :id="id" v-model.number="draft" type="range" :min="min" :max="max" :disabled="!native || disabled" :aria-describedby="detail ? `${id}-detail` : undefined" @input="commit()">
    <div v-else-if="kind === 'choice'" class="choice-group" role="group" :aria-labelledby="`${id}-label`">
      <button v-for="[value, text] of options" :key="value" :aria-pressed="draft === value" :class="{ chosen: draft === value }" :disabled="!native || disabled" @click="commit(value)">{{ text }}</button>
    </div>
    <InlineSelect v-else-if="kind === 'select'" :id="id" v-model="draft" :label="label" :options="options" :disabled="!native || disabled" @change="commit()"/>
    <textarea v-else-if="kind === 'area'" :id="id" v-model="textDraft" :disabled="!native || disabled" :placeholder="placeholder" rows="3" :maxlength="maxLength" spellcheck="false" :aria-describedby="detail ? `${id}-detail` : undefined" @change="commit()"></textarea>
    <input v-else :id="id" v-model="textDraft" :disabled="!native || disabled" :placeholder="placeholder" :maxlength="maxLength" spellcheck="false" autocomplete="off" :aria-describedby="detail ? `${id}-detail` : undefined" @change="commit()">
  </div>
  <BaseModal :open="pendingValue!==null" title="保存底栏模式并关闭触摸板？" @close="pendingValue=null"><p>当前中间工具与底栏触摸板占用同一区域。继续会保存所选模式并关闭光标触摸板，完整保留工具排列。</p><template #footer><button class="button secondary" @click="pendingValue=null">取消</button><button class="button primary" :disabled="!native" @click="confirmMode">关闭触摸板并保存</button></template></BaseModal>
</template>
