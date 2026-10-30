import {test} from 'node:test'
import assert from 'node:assert/strict'
import {isTextEditingField} from '../src/settings-editor-focus.ts'

test('all settings text fields retain editor ownership, including protected fields',()=>{
 for(const type of ['text','search','email','url','tel','password','number'])assert.equal(isTextEditingField({tagName:'INPUT',type}),true,type)
 assert.equal(isTextEditingField({tagName:'TEXTAREA'}),true)
 assert.equal(isTextEditingField({tagName:'SPAN',isContentEditable:true}),true)
})
test('non-editing controls and disabled fields do not take preview ownership',()=>{
 for(const field of [null,{}, {tagName:'BUTTON'}, {tagName:'INPUT',type:'range'}, {tagName:'INPUT',type:'color'}, {tagName:'INPUT',type:'checkbox'}, {tagName:'TEXTAREA',disabled:true}, {tagName:'INPUT',type:'text',readOnly:true}])assert.equal(isTextEditingField(field),false)
})
