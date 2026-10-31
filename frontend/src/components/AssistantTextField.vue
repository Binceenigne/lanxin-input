<script setup lang="ts">
import {nextTick,onBeforeUnmount,ref,watch} from 'vue'
import BaseModal from './BaseModal.vue'
import UiIcon from './UiIcon.vue'
import {native} from '../state'
const props=withDefaults(defineProps<{modelValue:string;label:string;prefix?:string;suffix?:string;max?:number}>(),{max:1000})
const emit=defineEmits<{'update:modelValue':[value:string]}>()
const open=ref(false),draft=ref(''),editor=ref<HTMLTextAreaElement|null>(null)
function size(){const el=editor.value;if(!el)return;el.style.height='auto';el.style.height=`${Math.min(el.scrollHeight,Math.max(64,parseFloat(getComputedStyle(el).lineHeight)*5+24))}px`}
function show(){draft.value=props.modelValue;open.value=true}
function save(){const value=draft.value.trim();if(!value||Array.from(value).length>props.max)return;emit('update:modelValue',value);open.value=false}
watch(open,async value=>{if(value){await nextTick();await nextTick();editor.value?.focus({preventScroll:true});size()}})
onBeforeUnmount(()=>editor.value?.blur())
</script>
<template><div class="assistant-text-field"><span v-if="prefix" class="assistant-template-word">{{ prefix }}</span><button type="button" class="assistant-text-trigger" :disabled="!native" :aria-label="`编辑${label}`" @click="show"><span>{{ modelValue||'点按填写' }}</span><UiIcon name="pen" :size="15"/></button><span v-if="suffix" class="assistant-template-word">{{ suffix }}</span><BaseModal :open="open" :title="label" sheet @close="open=false"><div class="assistant-text-editor"><textarea ref="editor" v-model="draft" rows="2" :maxlength="max*2" :aria-label="label" autocomplete="off" @input="size"></textarea><div class="assistant-editor-count">{{ Array.from(draft).length }} / {{ max }}</div></div><template #footer><button class="button secondary" @click="open=false">取消</button><button class="button primary" :disabled="!draft.trim()||Array.from(draft).length>max" @click="save">保存<UiIcon name="check" :size="16"/></button></template></BaseModal></div></template>
