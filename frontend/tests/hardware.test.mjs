import {test} from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {hardwareDefaults,hardwareKey,hardwareLayout,hardwareRanges} from '../src/hardware.ts'

test('external layouts have independent candidate and syllable preferences',()=>{
 const fields=['Candidates','FontSize','PreeditSize','RowHeight','MaxWidth','Radius','MaxLength','PreeditLocation']
 const strip=fields.map(field=>hardwareKey('strip',field)),card=fields.map(field=>hardwareKey('card',field))
 assert.equal(new Set([...strip,...card]).size,16)
 assert.equal(hardwareDefaults.hardwareStripCandidates,7)
 assert.equal(hardwareDefaults.hardwareCardCandidates,5)
 assert.equal(hardwareDefaults.hardwareStripPreeditLocation,'host')
 assert.equal(hardwareDefaults.hardwareCardPreeditLocation,'menu')
 assert.equal(hardwareDefaults.screenPreeditLocation,'menu')
 assert.equal(hardwareDefaults.hardwareStripMaxLength,60)
 assert.equal(hardwareDefaults.hardwareCardMaxLength,40)
})

test('external setting defaults stay within the agreed native ranges',()=>{
 for(const layout of ['strip','card'])for(const [field,[min,max]] of Object.entries(hardwareRanges)){
  const value=hardwareDefaults[hardwareKey(layout,field)]
  assert(value>=min&&value<=max,`${layout}/${field}`)
 }
 assert.deepEqual(hardwareRanges.Candidates,[1,9])
 assert.deepEqual(hardwareRanges.MaxLength,[8,120])
 assert.equal(hardwareLayout('card'),'card')
 assert.equal(hardwareLayout('unknown'),'strip')
})

test('peripheral settings cannot write the screen keyboard syllable preference',()=>{
 const component=readFileSync(new URL('../src/components/HardwareKeyboardSettings.vue',import.meta.url),'utf8')
 assert.doesNotMatch(component,/\bname=["']screenPreeditLocation["']/)
 assert.match(component,/:name="key\('PreeditLocation'\)"/)
})
