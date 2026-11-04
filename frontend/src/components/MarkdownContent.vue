<script setup lang="ts">
import {computed,defineComponent,h} from 'vue'
import {inlineMarkdown,markdownBlocks} from '../markdown'
import {send} from '../state'
const props=defineProps<{text:string}>(),blocks=computed(()=>markdownBlocks(props.text))
const Inline=defineComponent({props:{text:{type:String,default:''}},setup:p=>()=>inlineMarkdown(p.text).map(n=>n.type==='text'?n.text:n.type==='link'?h('a',{href:n.url,rel:'noopener noreferrer',onClick:(e:Event)=>{e.preventDefault();send('openAgentUrl',{url:n.url})}},n.text):h(n.type==='strong'?'strong':n.type==='em'?'em':n.type==='del'?'del':'code',n.text))})
</script>
<template><div class="markdown-content"><template v-for="(b,i) in blocks" :key="i">
 <component :is="'h'+b.level" v-if="b.type==='heading'"><Inline :text="b.text"/></component>
 <blockquote v-else-if="b.type==='quote'"><Inline :text="b.text"/></blockquote>
 <pre v-else-if="b.type==='code'"><small v-if="b.language">{{ b.language }}</small><code>{{ b.text }}</code></pre>
 <component :is="b.type" v-else-if="b.type==='ul'||b.type==='ol'"><li v-for="(item,j) in b.items" :key="j"><Inline :text="item"/></li></component>
 <div v-else-if="b.type==='table'" class="markdown-table"><table><tbody><tr v-for="(row,j) in b.rows" :key="j"><component :is="j===0?'th':'td'" v-for="(cell,k) in row" :key="k"><Inline :text="cell"/></component></tr></tbody></table></div>
 <hr v-else-if="b.type==='hr'"><p v-else><Inline :text="b.text"/></p>
 </template></div></template>
<style scoped>
.markdown-content{font-size:14px;line-height:1.85;color:var(--text);overflow-wrap:anywhere;min-width:0}.markdown-content :is(p,ul,ol,blockquote,pre,.markdown-table){margin:0 0 12px}.markdown-content :is(h1,h2,h3,h4,h5,h6){font-weight:600;line-height:1.5;margin:18px 0 9px;font-size:1.08em}.markdown-content h1{font-size:1.4em}.markdown-content h2{font-size:1.2em}.markdown-content p{white-space:pre-wrap}.markdown-content :is(ul,ol){padding-left:22px}.markdown-content blockquote{border-left:2px solid var(--accent);padding-left:12px;color:var(--muted)}.markdown-content pre{position:relative;overflow:auto;padding:12px 14px;background:var(--soft);border:1px solid var(--line);border-radius:6px;white-space:pre;max-width:100%;font:12px/1.75 ui-monospace,monospace}.markdown-content pre small{display:block;color:var(--muted);margin-bottom:6px}.markdown-content :deep(code){font: .88em/1.6 ui-monospace,monospace;background:var(--soft);padding:1px 4px;border-radius:3px}.markdown-content pre code{padding:0}.markdown-content :deep(a){color:var(--accent);text-decoration:underline;text-underline-offset:3px}.markdown-table{overflow-x:auto}.markdown-content table{border-collapse:collapse;font-size:12px;min-width:60%}.markdown-content :is(th,td){border:1px solid var(--line);padding:7px 10px;text-align:left}.markdown-content th{background:var(--soft)}.markdown-content hr{border:0;border-top:1px solid var(--line);margin:16px 0}.markdown-content>:first-child{margin-top:0}.markdown-content>:last-child{margin-bottom:0}
</style>
