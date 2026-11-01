import { test } from 'node:test'
import assert from 'node:assert/strict'
import { checkedPersonalWord,filterPersonalWords,personalWordDraft } from '../src/lexicon.ts'
const entry=(value={})=>({...personalWordDraft(),word:'蓝心',code:'lanxin',...value})
test('word drafts normalize codes without changing the saved source or edited identity',()=>{
  const draft=entry({id:'word_1',word:' 蓝心 ',code:' LANXIN ',frequency:7})
  assert.deepEqual(checkedPersonalWord(draft,[{...draft,word:'旧字'}]),entry({id:'word_1',frequency:7}))
  assert.equal(draft.word,' 蓝心 ')
  assert.equal(checkedPersonalWord(entry({language:'en',word:'Hello',code:''}),[]).code,'')
})
test('native word boundaries preserve Unicode while rejecting controls and invalid weights',()=>{
  assert.equal(Array.from(checkedPersonalWord(entry({word:'😊'.repeat(100)}),[]).word).length,100)
  assert.equal(checkedPersonalWord(entry({word:'line\nbreak',code:''}),[]).code,'')
  assert.equal(Array.from(checkedPersonalWord(entry({word:'词'.repeat(10000)}),[]).word).length,10000)
  for(const value of [entry({word:'词'.repeat(10001)}),entry({word:'bad\u0000word'}),entry({word:'bad\ud800word'}),entry({code:'拼音'}),entry({frequency:0}),entry({frequency:1.5}),entry({frequency:10000})])assert.throws(()=>checkedPersonalWord(value,[]))
})
test('duplicate detection and capacity allow editing at the limit but reject accidental copies',()=>{
  const saved=entry({id:'saved'})
  assert.throws(()=>checkedPersonalWord(entry({word:'蓝心',code:'LANXIN'}),[saved]))
  assert.equal(checkedPersonalWord({...saved,frequency:9},[saved]).frequency,9)
  const full=Array.from({length:50000},(_,i)=>entry({id:`word_${i}`,word:`词${i}`,code:`word${i}`}))
  assert.throws(()=>checkedPersonalWord(entry(),full))
  assert.equal(checkedPersonalWord({...full[0],frequency:8},full).frequency,8)
})
test('search and language filters preserve saved order and return stable weight ranking',()=>{
  const saved=[entry({id:'one',frequency:2}),entry({id:'two',language:'en',word:'Lanxin',code:'LX',frequency:8})]
  assert.deepEqual(filterPersonalWords(saved,' lanxin ','all').map(word=>word.id),['two','one'])
  assert.deepEqual(filterPersonalWords(saved,'lx','en').map(word=>word.id),['two'])
  assert.deepEqual(filterPersonalWords(saved,'missing','all'),[])
  assert.deepEqual(saved.map(word=>word.id),['one','two'])
})
