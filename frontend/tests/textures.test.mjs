import {test} from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {textures,getTexture} from '../src/data/textures.js'

test('the six selectable textures match the native IDs and keep distinct descriptions',()=>{
  const source=readFileSync(new URL('../../core/src/main/kotlin/me/djyx/modularime/core/KeyboardAppearance.kt',import.meta.url),'utf8')
  const native=[...source.matchAll(/[A-Z]+\("([a-z]+)",\d+f\)/g)].map(match=>match[1])
  assert.deepEqual(textures.map(texture=>texture.id),native)
  assert.equal(new Set(textures.map(texture=>texture.id)).size,6)
  assert.match(getTexture('trigger').description,/内凹/)
  assert.match(getTexture('flat').description,/没有边框和阴影/)
  for(const texture of textures)assert.ok(texture.name&&texture.subtitle&&texture.accentHint)
})
