import {test} from 'node:test'
import assert from 'node:assert/strict'
import {inlineMarkdown,markdownBlocks} from '../src/markdown.ts'
import {agentParts} from '../src/agent.ts'
test('markdown renders headings, lists, code and tables without treating HTML as markup',()=>{
 const blocks=markdownBlocks('# 标题\n\n- 甲\n- 乙\n\n```js\n<script>alert(1)</script>\n```\n\n| 名称 | 值 |\n|---|---|\n|A|B|')
 assert.deepEqual(blocks.map(x=>x.type),['heading','ul','code','table'])
 assert.equal(blocks[2].text,'<script>alert(1)</script>')
 assert.equal(markdownBlocks('<img src=x onerror=alert(1)>')[0].type,'p')
})
test('inline text excludes executable URLs and preserves incomplete streaming markup',()=>{
 assert.deepEqual(inlineMarkdown('**粗体** 与 `代码`').map(x=>x.type),['strong','text','code'])
 assert.ok(inlineMarkdown('[运行](javascript:alert(1))').every(x=>x.type!=='link'))
 assert.ok(inlineMarkdown('[运行](https://user:password@example.com)').every(x=>x.type!=='link'))
 assert.equal(inlineMarkdown('尚未完成的 **内容').map(x=>x.text).join(''),'尚未完成的 **内容')
})
test('agent parts keep actual text tool text order instead of collecting all tools at the end',()=>{
 const parts=[{id:'a',type:'text',text:'先查资料'},{id:'b',type:'tool',trace:{id:'b',name:'web_search',status:'done',summary:'已完成'}},{id:'c',type:'text',text:'根据资料回答'}]
 assert.deepEqual(agentParts({id:'x',prompt:'问题',text:'根据资料回答',thinking:'',status:'done',traces:[],cards:[],parts}),parts)
})
