<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { native, prefs, setPref, type PrefValue } from '../state'

const props = withDefaults(defineProps<{
  name: string; label: string; detail?: string; kind?: 'toggle' | 'range' | 'choice' | 'text' | 'area' | 'select'
  min?: number; max?: number; maxLength?: number; unit?: string; options?: [string, string][]; placeholder?: string; disabled?: boolean
}>(), { kind: 'toggle', detail: '', unit: '', maxLength: 8192, options: () => [] })
const id = computed(() => `pref-${props.name}`)
const draft = ref<PrefValue>('')
const textDraft = computed({ get: () => String(draft.value), set: value => { draft.value = value } })
watch(() => prefs[props.name], value => { draft.value = value ?? '' }, { immediate: true })
function commit(value: PrefValue = draft.value) { setPref(props.name, value) }
</script>

<template>
  <div v-if="kind === 'toggle'" class="setting-row">
    <label :for="id" class="row-copy"><span class="setting-label">{{ label }}</span><span v-if="detail" :id="`${id}-detail`" class="setting-detail">{{ detail }}</span></label>
    <label class="switch"><input :id="id" type="checkbox" :checked="!!draft" :disabled="!native || disabled" :aria-describedby="detail ? `${id}-detail` : undefined" @change="commit(($event.target as HTMLInputElement).checked)"><span aria-hidden="true"></span></label>
  </div>
  <div v-else class="setting-field">
    <div class="field-heading"><label :id="`${id}-label`" :for="kind === 'choice' ? undefined : id">{{ label }}</label><output v-if="kind === 'range'" :for="id">{{ draft }}<span>{{ unit }}</span></output></div>
    <p v-if="detail" :id="`${id}-detail`" class="setting-detail">{{ detail }}</p>
    <input v-if="kind === 'range'" :id="id" v-model.number="draft" type="range" :min="min" :max="max" :disabled="!native || disabled" :aria-describedby="detail ? `${id}-detail` : undefined" @input="commit()">
    <div v-else-if="kind === 'choice'" class="choice-group" role="group" :aria-labelledby="`${id}-label`">
      <button v-for="[value, text] of options" :key="value" :aria-pressed="draft === value" :class="{ chosen: draft === value }" :disabled="!native || disabled" @click="commit(value)">{{ text }}</button>
    </div>
    <select v-else-if="kind === 'select'" :id="id" v-model="draft" :disabled="!native || disabled" @change="commit()"><option v-for="[value, text] of options" :key="value" :value="value">{{ text }}</option></select>
    <textarea v-else-if="kind === 'area'" :id="id" v-model="textDraft" :disabled="!native || disabled" :placeholder="placeholder" rows="3" :maxlength="maxLength" spellcheck="false" :aria-describedby="detail ? `${id}-detail` : undefined" @change="commit()"></textarea>
    <input v-else :id="id" v-model="textDraft" :disabled="!native || disabled" :placeholder="placeholder" :maxlength="maxLength" spellcheck="false" autocomplete="off" :aria-describedby="detail ? `${id}-detail` : undefined" @change="commit()">
  </div>
</template>
