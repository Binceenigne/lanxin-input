<script setup lang="ts">
import {computed,nextTick,ref,watch} from 'vue'
import BaseModal from './BaseModal.vue'
import UiIcon from './UiIcon.vue'
import {sceneDraftError} from '../assistant'
import {native} from '../state'
const props=defineProps<{open:boolean;error?:string}>()
const emit=defineEmits<{close:[];save:[draft:{name:string;instruction:string}]}>()
const step=ref<'name'|'instruction'>('name'),name=ref(''),instruction=ref('')
const editor=ref<HTMLInputElement|HTMLTextAreaElement|null>(null)
const error=computed(()=>sceneDraftError(name.value,instruction.value,step.value))
let focusRevision=0
function size(){const el=editor.value;if(!(el instanceof HTMLTextAreaElement))return;el.style.height='auto';el.style.height=`${Math.min(el.scrollHeight,parseFloat(getComputedStyle(el).lineHeight)*5+24)}px`}
async function focus(){const revision=++focusRevision;await nextTick();await nextTick();if(revision!==focusRevision||!props.open)return;editor.value?.focus({preventScroll:true});size()}
watch(()=>props.open,value=>{if(value){step.value='name';name.value='';instruction.value='';void focus()}else focusRevision++})
function next(){if(!error.value){step.value='instruction';void focus()}}
function back(){step.value='name';void focus()}
function save(){if(!error.value)emit('save',{name:name.value.trim(),instruction:instruction.value.trim()})}
</script>
<template><BaseModal :open="open" :title="step==='name'?'新建情景 · 名称':'新建情景 · 润色要求'" sheet @close="emit('close')"><div class="polish-scene-wizard" data-polish-wizard :data-step="step"><div class="polish-wizard-step"><span>{{ step==='name'?'01':'02' }} / 02</span><span>{{ step==='name'?'先取一个简短名字':'描述你希望怎样润色' }}</span></div><label v-if="step==='name'" class="polish-wizard-input"><span class="sr-only">情景名称</span><input ref="editor" v-model="name" aria-label="情景名称" maxlength="10" placeholder="例如：高情商" autocomplete="off" @keydown.enter.prevent="next"><small>{{ Array.from(name).length }} / 5字</small></label><div v-else class="assistant-text-editor"><textarea ref="editor" v-model="instruction" aria-label="新情景润色要求" rows="3" maxlength="2000" placeholder="例如：保留原意，表达得礼貌、自然、有分寸。" autocomplete="off" @input="size"></textarea><div class="assistant-editor-count">{{ Array.from(instruction).length }} / 1000字</div></div><p v-if="props.error" class="polish-wizard-error" role="alert">{{ props.error }}</p></div><template #footer><button class="button secondary" @click="step==='name'?emit('close'):back()">{{ step==='name'?'取消':'上一步' }}</button><button v-if="step==='name'" class="button primary" :disabled="!native||!!error" @click="next">下一步<UiIcon name="arrow-right" :size="16"/></button><button v-else class="button primary" :disabled="!native||!!error" @click="save">保存情景<UiIcon name="check" :size="16"/></button></template></BaseModal></template>
<style scoped>
.polish-scene-wizard{display:grid;gap:15px;min-width:0}.polish-wizard-step{display:flex;justify-content:space-between;gap:12px;font-size:12px;color:var(--muted)}.polish-wizard-step>span:first-child{color:var(--accent);font-variant-numeric:tabular-nums;white-space:nowrap}.polish-wizard-input{display:flex;align-items:center;gap:12px;border:1.5px solid var(--accent);border-radius:8px;padding:0 12px;min-height:54px;background:var(--surface)}.polish-wizard-input input{min-width:0;flex:1;min-height:50px;border:0;outline:0;background:transparent;color:var(--text);font-size:17px}.polish-wizard-input input:focus-visible{outline:0}.polish-wizard-input small{flex:none;color:var(--muted);font-size:11px}.polish-wizard-error{color:var(--error);font-size:12px;line-height:1.6}@media(orientation:landscape) and (max-height:300px){.polish-scene-wizard{gap:5px}.polish-wizard-step{font-size:10px}.polish-wizard-input{min-height:34px}.polish-wizard-input input{min-height:32px;font-size:14px}}
</style>
