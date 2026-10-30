import { test } from 'node:test'
import assert from 'node:assert/strict'
import { appChoices,localAppIcon,selectApp } from '../src/apps.ts'

const installed=[{packageName:'com.example.beta',label:'Beta'},{packageName:'com.example.alpha',label:'Alpha'}]
test('checking apps preserves alphabetical rows and never invents installed applications',()=>{
  const first=appChoices(installed,'')
  const selected=appChoices(installed,'com.example.beta\ncom.example.removed')
  assert.deepEqual(first.map(app=>app.packageName),['com.example.alpha','com.example.beta'])
  assert.deepEqual(selected.filter(app=>app.available).map(app=>app.packageName),first.map(app=>app.packageName))
  assert.equal(selected[1].selected,true)
  assert.deepEqual(selected[2],{packageName:'com.example.removed',label:'com.example.removed',icon:'',available:false,selected:true})
})
test('one explicit checkbox change preserves other grants and permits revoking missing apps',()=>{
  const prior='com.example.removed\ncom.example.alpha'
  assert.equal(selectApp(prior,'com.example.beta',true,installed),prior+'\ncom.example.beta')
  assert.equal(selectApp(prior,'com.example.removed',false,installed),'com.example.alpha')
  assert.throws(()=>selectApp(prior,'com.example.foreign',true,installed))
  assert.throws(()=>selectApp(prior,'*',true,installed))
  assert.equal(selectApp(prior,'com.example.alpha',true,installed),prior)
})
test('app search uses real labels and stable package identities without changing stored grants',()=>{
  const selected='com.example.beta'
  assert.equal(appChoices(installed,selected,'ALPHA')[0].label,'Alpha')
  assert.equal(appChoices(installed,selected,'example.beta')[0].selected,true)
  assert.deepEqual(appChoices(installed,selected,'absent'),[])
  assert.equal(selected,'com.example.beta')
})
test('icons are restricted to the native local appassets hash namespace',()=>{
  const local='https://appassets.androidplatform.net/app-icons/'+'a'.repeat(64)+'.png'
  assert.equal(localAppIcon(local),local)
  for(const icon of ['https://example.com/icon.png',local+'?remote=1',local.replace('/app-icons/','/assets/'),'data:image/png;base64,AAAA','javascript:alert(1)',undefined])assert.equal(localAppIcon(icon),'')
  assert.equal(appChoices([{...installed[0],icon:'https://example.com/track'}],'')[0].icon,'')
})
