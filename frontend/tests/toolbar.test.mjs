import { test } from 'node:test'
import assert from 'node:assert/strict'
import { defaultToolbar, normalizeToolbar, validToolbar, normalizeToolbarForImport } from '../src/toolbar.ts'

test('agent entry survives toolbar snapshots and backup normalization',()=>{
  assert.deepEqual(normalizeToolbar('menu,agent,ai,hide'),['menu','agent','ai','hide'])
  assert.equal(validToolbar('menu,agent,hide'),true)
  assert.equal(normalizeToolbarForImport('menu,agent,hide'),'menu,agent,hide')
})

test('toolbar migration matches fixed ends, empty middle, and customized AI contract', () => {
  assert.deepEqual(defaultToolbar, ['menu','clipboard','emoji','edit','voice','hide'])
  assert.deepEqual(normalizeToolbar(undefined), defaultToolbar)
  assert.deepEqual(normalizeToolbar('menu,clipboard,emoji,edit,voice,ai_mode'), defaultToolbar)
  assert.deepEqual(normalizeToolbar(''), ['menu','hide'])
  assert.deepEqual(normalizeToolbar('ai_mode,menu,voice'), ['menu','ai_mode','voice','hide'])
  assert.deepEqual(normalizeToolbar('hide,voice,menu,voice,unknown,ai,edit,emoji,clipboard,ink,hide'), ['menu','voice','ai','edit','emoji','clipboard','hide'])
})
test('writes protect both ends and enforce five unique middle actions', () => {
  for (const value of ['menu,hide','menu,clipboard,emoji,edit,voice,ai_mode,hide']) assert.equal(validToolbar(value), true)
  for (const value of ['', 'menu', 'hide,menu', 'clipboard,menu,hide', 'menu,hide,voice', 'menu,menu,hide', 'menu,unknown,hide', 'menu,clipboard,emoji,edit,voice,ai,ai_mode,hide']) assert.equal(validToolbar(value), false, value)
})
test('backup migration accepts old ordering but rejects malformed and excessive lists', () => {
  assert.equal(normalizeToolbarForImport('ai_mode,menu,voice'), 'menu,ai_mode,voice,hide')
  assert.equal(normalizeToolbarForImport('menu,clipboard,emoji,edit,voice,ai_mode'), defaultToolbar.join(','))
  assert.equal(normalizeToolbarForImport('menu,clipboard,emoji,edit,voice,ai_mode,hide'), 'menu,clipboard,emoji,edit,voice,ai_mode,hide')
  for (const value of ['menu,menu','menu,unknown','clipboard,emoji,edit,voice,ai,ai_mode,ink','menu,clipboard,emoji,edit,voice,ai,ai_mode,hide']) assert.throws(() => normalizeToolbarForImport(value))
})
