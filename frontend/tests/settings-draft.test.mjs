import {test} from 'node:test'
import assert from 'node:assert/strict'
import {acceptSettingsTextDraft,changeSettingsTextDraft,createSettingsTextDraft,focusSettingsTextDraft,syncSettingsTextDraft} from '../src/settings-draft.ts'

test('late native provider configuration populates all untouched service drafts',()=>{
 const fields={apiBase:createSettingsTextDraft(''),model:createSettingsTextDraft(''),fimBaseUrl:createSettingsTextDraft('')}
 const incoming={apiBase:'https://provider.invalid/v1',model:'provider/model',fimBaseUrl:'https://fim.provider.invalid/v1'}
 for(const [key,value] of Object.entries(incoming))syncSettingsTextDraft(fields[key],value)
 assert.deepEqual(Object.fromEntries(Object.entries(fields).map(([key,draft])=>[key,draft.value])),incoming)
 for(const draft of Object.values(fields))assert.equal(draft.dirty,false)
})
test('a focused dirty field survives native refresh while other fields still update',()=>{
 const base=createSettingsTextDraft('https://original.invalid/v1'),model=createSettingsTextDraft('original-model')
 focusSettingsTextDraft(base,true);changeSettingsTextDraft(base,'https://my-draft.invalid/v1')
 syncSettingsTextDraft(base,'https://restored.invalid/v1');syncSettingsTextDraft(model,'restored-model')
 assert.equal(base.value,'https://my-draft.invalid/v1');assert.equal(base.nativeValue,'https://restored.invalid/v1');assert.equal(base.dirty,true)
 assert.equal(model.value,'restored-model')
 focusSettingsTextDraft(base,false);syncSettingsTextDraft(base,'https://latest.invalid/v1')
 assert.equal(base.value,'https://my-draft.invalid/v1');assert.equal(base.nativeValue,'https://latest.invalid/v1');assert.equal(base.dirty,true)
 acceptSettingsTextDraft(base,base.value);assert.equal(base.dirty,false)
})
test('focused pristine fields receive native updates and confirmed saves clear dirtiness',()=>{
 const model=createSettingsTextDraft('old-model');focusSettingsTextDraft(model,true)
 syncSettingsTextDraft(model,'native-model');assert.equal(model.value,'native-model')
 changeSettingsTextDraft(model,'typed-model');acceptSettingsTextDraft(model,'typed-model')
 assert.equal(model.dirty,false)
 syncSettingsTextDraft(model,'restored-model');assert.equal(model.value,'restored-model')
})
test('native confirmation of the current edit does not leave a false dirty marker',()=>{
 const fim=createSettingsTextDraft('');focusSettingsTextDraft(fim,true);changeSettingsTextDraft(fim,'https://fim.invalid/v1')
 syncSettingsTextDraft(fim,'https://fim.invalid/v1')
 assert.equal(fim.dirty,false);assert.equal(fim.value,'https://fim.invalid/v1')
})
