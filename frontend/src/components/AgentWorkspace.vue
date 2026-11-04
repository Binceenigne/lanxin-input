<script setup lang="ts">
import {computed,nextTick,ref,watch} from 'vue'
import {native,prefs,send,state} from '../state'
import {navigate} from '../workspace'
import {emptyAgent,agentParts} from '../agent'
import {agentThinkingOptions,agentThinkingValue,type Thinking} from '../assistant'
import orchid from '../brand.svg'
import PromptBar from './beautiful/PromptBar.vue'
import ThinkingState from './beautiful/ThinkingState.vue'
import ToolChips from './beautiful/ToolChips.vue'
import AgentToolCard from './AgentToolCard.vue'
import MarkdownContent from './MarkdownContent.vue'
import InlineSelect from './InlineSelect.vue'
import UiIcon from './UiIcon.vue'
const props=withDefaults(defineProps<{quick?:boolean}>(),{quick:false})
const data=computed(()=>(props.quick?state.value?.quickExpansion:state.value?.agent)??emptyAgent)
const list=ref<HTMLElement|null>(null),composer=ref<InstanceType<typeof PromptBar>|null>(null),thinking=ref<Thinking>('high')
const levels=computed(()=>agentThinkingOptions(state.value?.reasoning)),level=computed(()=>agentThinkingValue(thinking.value,state.value?.reasoning))
const allowed=computed(()=>native.value&&!!state.value?.apiKeyConfigured&&!!prefs.aiConsent&&!prefs.private)
const prompts=computed(()=>props.quick?['围绕前后端联调扩展专业词','整理常见猫咪品种与毛色词语']:['帮我调一下键盘的大小与间距','为我设计一套海边落日配色','解释一下触摸板的两种模式'])
function command(suffix:string,extra:Record<string,unknown>={}){send((props.quick?'quickExpand':'agent')+suffix,extra)}
function submit(prompt:string){if(allowed.value)command('Send',{prompt,thinking:level.value})}
watch(()=>data.value.revision,async()=>{const el=list.value;const near=el?el.scrollHeight-el.scrollTop-el.clientHeight<100:true;await nextTick();if(near&&list.value)list.value.scrollTop=list.value.scrollHeight})
</script>
<template><section class="agent-workspace agent-ui" :class="{'agent-quick':quick}" aria-label="小蓝助手">
 <header class="agent-heading"><div><UiIcon :name="quick?'text':'agent'" :size="18"/><span>{{ quick?'快速方向拓词':'小蓝' }}</span><small>当前会话</small></div><button class="text-button" :disabled="!native" @click="command('New')"><UiIcon name="plus" :size="14"/>新对话</button></header>
 <div ref="list" class="agent-conversation" role="log" aria-label="当前会话">
  <div v-if="!data.turns.length" class="agent-welcome"><img :src="orchid" alt=""><h2>{{ quick?'给词语，一个方向。':'有什么想和小蓝聊的？' }}</h2><p>{{ quick?'输入领域、关键词或具体要求，校验去重后加入个人词库。':'提问、写作，或把蓝心调成你喜欢的样子。' }}</p><div class="agent-starters"><button v-for="prompt in prompts" :key="prompt" @click="composer?.setDraft(prompt)">{{ prompt }}<UiIcon name="arrow-up-left" :size="13"/></button></div></div>
  <article v-for="turn in data.turns" :key="turn.id" class="agent-turn"><p class="agent-user">{{ turn.prompt }}</p><div class="agent-answer"><template v-for="(part,index) in agentParts(turn)" :key="part.id">
   <template v-if="part.type==='text'"><ThinkingState :busy="data.busy&&turn===data.turns.at(-1)&&index===agentParts(turn).length-1&&turn.status!=='tool'" :thinking="part.thinking"/><MarkdownContent v-if="part.text" :text="part.text"/></template>
   <ToolChips v-else :row="part.trace" :has-card="!!part.card" :initial-open="!!part.card&&['theme','model'].includes(part.card.kind)" :receipt="part.card?.kind==='record'?(part.card.summary||part.trace?.summary||'设置已调整'):undefined"><AgentToolCard v-if="part.card&&part.card.kind!=='record'" :card="part.card" embedded/></ToolChips>
  </template><span v-if="turn.status==='stopped'" class="agent-stopped">已停止，可继续提问</span></div></article>
  <p v-if="data.error" class="agent-error" role="alert">{{ data.error }}</p>
 </div>
 <footer class="agent-composer"><div v-if="!allowed" class="agent-configuration"><span>{{ prefs.private?'私密输入中，云端已关闭':state?.apiKeyConfigured?'开启云端 AI 后即可使用':'先连接你的模型服务' }}</span><button class="text-button" @click="navigate('settings',state?.apiKeyConfigured?'ai':'service')">前往设置 →</button></div><PromptBar ref="composer" :busy="data.busy" :disabled="!allowed" :placeholder="quick?'领域、关键词，或这次拓词的要求…':'说说你的想法，或需要我做什么…'" @send="submit" @stop="command('Stop')"/><div class="agent-composer-options"><InlineSelect :model-value="level" :options="levels" label="思考深度" :disabled="data.busy" sheet @update:model-value="thinking=String($event) as Thinking"/><span>{{ state?.prefs?.model||'跟随当前模型' }}</span></div></footer>
</section></template>
<style scoped>
.agent-workspace{--ink:var(--text);--ink-2:var(--text);--ink-3:var(--muted);--hover:var(--soft);--field:var(--bg);--line-strong:var(--accent);display:flex;flex-direction:column;height:100%;min-height:0;max-width:100%;padding:14px 24px 10px}.agent-heading{display:flex;align-items:center;justify-content:space-between;gap:12px;padding-bottom:10px;border-bottom:1px solid var(--line);flex:none}.agent-heading>div{display:flex;gap:8px;align-items:center;font-size:14px;font-weight:550}.agent-heading small{color:var(--muted);font-size:10px;font-weight:400;margin-left:5px}.agent-heading>.text-button{display:flex;align-items:center;gap:5px;flex:none;white-space:nowrap;font-size:11px;min-height:30px}.agent-conversation{flex:1;min-height:0;overflow:auto;overscroll-behavior:contain;scrollbar-gutter:stable;padding:22px 0 16px}.agent-welcome{display:flex;align-items:center;justify-content:center;flex-direction:column;min-height:100%;max-width:540px;margin:auto;text-align:center;padding:8px 0 20px}.agent-welcome img{width:28px;height:42px;object-fit:contain;margin:8px}.agent-welcome h2{font-size:23px;font-family:var(--display-font);font-weight:500;margin:12px 0}.agent-welcome p{color:var(--muted);font-size:12px;line-height:1.8;max-width:340px;margin:0 auto 20px}.agent-starters{display:flex;flex-direction:column;gap:6px;width:100%;max-width:340px}.agent-starters button{display:flex;align-items:center;justify-content:space-between;gap:14px;text-align:left;border:1px solid var(--line);border-radius:7px;background:var(--surface);color:var(--text);padding:10px 12px;font:inherit;font-size:11px;cursor:pointer}.agent-starters button:active{background:var(--soft)}.agent-starters svg{flex:none;color:var(--muted)}.agent-turn{max-width:720px;margin:0 auto 26px}.agent-user{margin:0 0 16px auto;width:fit-content;max-width:88%;padding:9px 13px;background:var(--soft);color:var(--text);white-space:pre-wrap;overflow-wrap:anywhere;font-size:13px;line-height:1.75;border-radius:8px}.agent-answer{padding-inline:2px;min-width:0}.agent-composer{flex:none;max-width:720px;width:100%;align-self:center}.agent-composer-options{display:flex;align-items:center;justify-content:space-between;gap:8px;margin-top:5px;min-width:0}.agent-composer-options :deep(.inline-select-trigger){border:0;background:transparent;min-height:30px;padding:3px 6px;min-width:96px;font-size:10px}.agent-composer-options>span{font-size:9px;color:var(--muted);max-width:50%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.agent-configuration{display:flex;gap:8px;justify-content:space-between;align-items:center;font-size:11px;color:var(--muted);margin:0 0 8px}.agent-configuration .text-button{font-size:11px;white-space:nowrap}.agent-error,.agent-stopped{font-size:12px;color:var(--muted);overflow-wrap:anywhere}.agent-quick{height:min(65vh,620px);padding:0}.agent-quick .agent-heading{padding-bottom:8px}.agent-quick .agent-heading small{display:none}:global([data-texture=lan]) :is(.agent-user,.agent-starters button){border-radius:0}
@media(max-width:600px){.agent-workspace{padding:10px 14px 8px}.agent-quick{padding:0}.agent-welcome h2{font-size:20px}.agent-welcome p{font-size:11px}.agent-heading{gap:8px}.agent-conversation{padding-top:17px}}@media(max-height:450px){.agent-workspace{padding-top:5px}.agent-heading{padding-bottom:5px}.agent-welcome img{display:none}.agent-welcome{justify-content:flex-start}.agent-welcome h2{margin:4px 0 6px;font-size:18px}.agent-welcome p{margin-bottom:10px}.agent-conversation{padding:8px 0}.agent-starters button{padding:6px 10px}}
</style>
