<script setup lang="ts">
import { ref,watch } from 'vue'
import { native,send,state } from '../state'
import BaseModal from './BaseModal.vue'
const props=defineProps<{target:{kind:'scene'|'word';id:string;title:string}|null;busy?:boolean}>()
const emit=defineEmits<{close:[]}>()
const request=ref(''),error=ref('')
watch(()=>props.target?`${props.target.kind}:${props.target.id}`:'',()=>{error.value='';request.value=''})
function remove(){
 if(!props.target||props.busy||request.value||!native.value)return
 request.value=`vdelete-${Date.now()}-${Math.random().toString(36).slice(2,8)}`
 send(props.target.kind==='scene'?'removeVocabularyScene':'removeVocabularyTerms',{
  ...(props.target.kind==='scene'?{sceneId:props.target.id}:{words:[props.target.title]}),requestId:request.value})
}
watch(()=>state.value?.lastOperation,op=>{if(op?.id!==request.value||!request.value)return;request.value='';if(op.success)emit('close');else error.value=op.message})
</script>
<template>
 <BaseModal :open="!!target" :title="target?.kind==='scene'?'删除这个场景？':'删除拓展词？'" sheet @close="emit('close')">
  <p class="delete-title">{{ target?.title }}</p>
  <p class="delete-copy">{{ target?.kind==='scene'?'移除场景索引、报告中的对应内容及它的 AI 拓展词。':'从报告和个人词库中移除这个 AI 拓展词，后续整理会跳过它。' }}不会删除高频词、新增词统计、手动词或基础词库。</p>
  <p v-if="busy" class="delete-copy">请先暂停当前整理，再删除拓展结果。</p>
  <p v-else-if="target?.kind==='scene'&&state?.vocabularyReview?.checkpoint?.stage==='paused'&&state.vocabularyReview.checkpoint.scenes.some(scene=>scene.id===target?.id)" class="delete-copy">删除本次尚未完成的场景会结束这份暂停的任务，其他已保存词语保留。</p>
  <p v-if="error" class="settings-error" role="alert">{{ error }}</p>
  <template #footer><div class="delete-actions"><button class="button secondary" @click="emit('close')">保留</button><button class="button danger" :disabled="!native||busy||!!request" @click="remove">{{ request?'正在删除…':'删除' }}</button></div></template>
 </BaseModal>
</template>
<style scoped>
.delete-title{font-size:19px;overflow-wrap:anywhere;line-height:1.6;margin-bottom:12px}.delete-copy{font-size:13px;line-height:1.9;color:var(--muted)}.delete-actions{display:grid;grid-template-columns:1fr 1fr;gap:12px;width:100%}.delete-actions>.button{justify-content:center;min-width:0}
</style>
