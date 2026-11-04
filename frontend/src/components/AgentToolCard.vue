<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import type {AgentCard} from '../agent'
import {presentedAgentDemos} from '../agent'
import {native,prefs,send,state,setPref} from '../state'
import {navigate} from '../workspace'
import ApprovalCard from './beautiful/ApprovalCard.vue'
import PaletteSchemeMini from './PaletteSchemeMini.vue'
import ConnectionTestStatus from './ConnectionTestStatus.vue'
import FeatureTour from './FeatureTour.vue'
import BaseModal from './BaseModal.vue'
import UiIcon from './UiIcon.vue'
const props=defineProps<{card:AgentCard;embedded?:boolean}>()
const base=ref(String(props.card.base??'')),model=ref(String(props.card.model??'')),key=ref(''),saved=ref(false),undone=ref(false),demo=ref(false)
const tour=ref<InstanceType<typeof FeatureTour>|null>(null)
const request=ref(''),pending=ref(''),operationError=ref('')
watch(()=>state.value?.lastOperation,result=>{if(!result||result.id!==request.value)return;const action=pending.value;pending.value='';if(result.success){if(action==='save')saved.value=true;else undone.value=true}else operationError.value=result.message})
if(props.card.kind==='demo'&&!presentedAgentDemos.has(props.card.id)){presentedAgentDemos.add(props.card.id);demo.value=true}
const speech=computed(()=>props.card.business==='speech')
const check=computed(()=>speech.value?state.value?.cloudSpeechTest:state.value?.apiTest)
const words=computed(()=>Array.isArray(props.card.words)?props.card.words as string[]:[])
const items=computed(()=>Array.isArray(props.card.items)?props.card.items as {key:string;label:string;page:string;value:string|number|boolean}[]:[])
const sources=computed(()=>Array.isArray(props.card.items)?(props.card.items as {url:string;title:string;snippet:string}[]).filter(s=>/^https:\/\//.test(s.url)):[])
const palette=computed(()=>({id:'agent-preview',title:String(props.card.name??props.card.title??'新配色'),dark:!!props.card.dark,colors:props.card.colors as Record<string,string>}))
function bind(){
 if(speech.value&&!prefs.speechIndependentApi)setPref('speechIndependentApi',true)
 const ok=send(speech.value?'saveAndTestSpeechApi':'saveAndTestApi',{base:base.value.trim(),model:model.value.trim(),key:key.value.trim()});if(ok)key.value=''
}
function save(apply:boolean){request.value=`agent-theme-${Date.now()}`;pending.value='save';operationError.value='';if(!send('saveAgentTheme',{name:props.card.name,dark:props.card.dark,colors:props.card.colors,apply,requestId:request.value}))pending.value=''}
function undo(){request.value=`agent-undo-${Date.now()}`;pending.value='undo';operationError.value='';if(!send('agentUndoSetting',{id:props.card.undoId,requestId:request.value}))pending.value=''}
</script>
<template><ApprovalCard :embedded="embedded" :kind="card.kind" :title="card.title??'操作记录'" :summary="card.kind==='record'?undefined:card.summary">
 <div v-if="card.kind==='settings'" class="agent-card-scroll"><button v-for="item in items" :key="item.key" class="agent-setting-item" @click="navigate('settings',item.page)"><span>{{ item.label }}<small>{{ item.value }}</small></span><UiIcon name="chevron-right" :size="14"/></button></div>
 <div v-if="card.kind==='record'" class="agent-record" role="group" aria-label="设置修改前后"><s :aria-label="'之前：'+card.before">{{ card.before }}</s><UiIcon name="arrow-right" :size="13"/><strong :aria-label="'现在：'+card.after">{{ card.after }}</strong></div>
 <div v-if="card.kind==='search'" class="agent-card-scroll"><button v-for="source in sources" :key="source.url" class="agent-setting-item" @click="send('openAgentUrl',{url:source.url})"><span>{{ source.title }}<small>{{ source.snippet }}</small></span><UiIcon name="arrow-right" :size="14"/></button></div>
 <template v-if="card.kind==='words'"><div v-if="words.length" class="agent-word-grid"><span v-for="word in words" :key="word">{{ word }}</span></div><p v-if="Array.isArray(card.pending)&&card.pending.length" class="setting-detail">待补读音的词请到个人词库中编辑。</p></template>
 <template v-if="card.kind==='theme'"><PaletteSchemeMini :theme="palette" :texture="String(prefs.texture)"/><div class="agent-color-slots"><span v-for="(color,slot) in palette.colors" :key="slot"><i :style="{background:color}"></i>{{ slot }}</span></div></template>
 <form v-if="card.kind==='model'" class="agent-model-form" @submit.prevent="bind">
  <label>服务地址<input v-model="base" type="url" placeholder="https://…/v1" autocomplete="off" :disabled="check?.busy"></label>
  <label>模型 ID<input v-model="model" placeholder="填写模型 ID" autocomplete="off" :disabled="check?.busy"></label>
  <label>API Key<input v-model="key" type="password" maxlength="8192" placeholder="仅在此填写，不会发给小蓝" autocomplete="off" :disabled="check?.busy"></label>
  <button class="button primary small" :disabled="!native||!base.trim()||!model.trim()||check?.busy">{{ check?.busy?'正在真实检测…':'保存并检测连接' }}</button>
  <ConnectionTestStatus :test="check" :label="speech?'语音服务':'主模型服务'"/>
 </form>
 <p v-if="operationError" role="alert" class="setting-detail">{{ operationError }}</p>
 <template #actions>
  <button v-if="card.kind==='record'&&card.undoId" class="text-button" :disabled="undone||!!pending" @click="undo">{{ undone?'已撤回':'撤回调整' }}</button>
  <button v-if="card.kind==='record'&&card.page" class="text-button" @click="navigate('settings',String(card.page))">查看设置</button>
  <template v-if="card.kind==='theme'"><button class="text-button" :disabled="!native||saved||!!pending" @click="save(false)">{{ saved?'已保存':'存入配色库' }}</button><button class="text-button" :disabled="!native||saved||!!pending" @click="save(true)">应用并保存</button></template>
  <button v-if="card.kind==='demo'" class="text-button" @click="demo=true"><UiIcon name="play" :size="15"/>查看用法与演示</button>
  <button v-if="card.kind==='words'" class="text-button" @click="navigate('settings','vocabulary')">查看个人词库</button>
 </template>
 </ApprovalCard>
 <BaseModal :open="demo" title="功能怎么用" @close="demo=false"><FeatureTour v-if="demo" ref="tour" :kind="String(card.feature)"/><template #footer><button class="button secondary" :disabled="!tour?.canPlay" @click="tour?.toggle()">{{ tour?.actionLabel??'观看演示' }}</button><button class="button primary" @click="demo=false">明白了 ✓</button></template></BaseModal>
</template>
<style scoped>
.agent-model-form{display:grid;gap:8px}.agent-model-form label{display:grid;gap:5px;font-size:11px;color:var(--muted)}.agent-model-form input{width:100%;min-width:0;padding:7px 9px;border:1px solid var(--line);color:var(--text);background:var(--bg);font-size:13px}.agent-model-form .button{justify-self:start}.agent-word-grid{display:flex;gap:6px;flex-wrap:wrap;max-height:128px;overflow:auto}.agent-word-grid span{padding:3px 6px;background:var(--soft);color:var(--text);font-size:11px}.agent-color-slots{display:flex;flex-wrap:wrap;gap:6px;margin-top:6px;font-size:9px;color:var(--muted)}.agent-color-slots span{display:flex;align-items:center;gap:4px}.agent-color-slots i{width:12px;height:12px;border:1px solid var(--line)}.agent-setting-item{display:flex;align-items:center;justify-content:space-between;gap:10px;min-height:34px;width:100%;border:0;border-bottom:1px solid var(--line);padding:7px 0;text-align:start;background:transparent;color:var(--text);font:inherit;font-size:12px}.agent-setting-item>span{min-width:0;overflow-wrap:anywhere}.agent-setting-item>svg{flex:none}.agent-setting-item small{display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;color:var(--muted);font-size:10px;line-height:1.6}.agent-card-scroll{max-height:220px;overflow-y:auto;overscroll-behavior:contain;touch-action:pan-y}.agent-record{display:flex;align-items:center;gap:9px;flex-wrap:wrap;line-height:1.6;font-size:12px}.agent-record s{color:var(--muted);text-decoration-color:var(--line)}.agent-record strong{color:var(--accent);font-weight:550}.agent-record svg{color:var(--muted);flex:none}.agent-card-scroll .agent-setting-item:last-child{border-bottom:0}
</style>
