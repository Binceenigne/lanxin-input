import { readdir, readFile } from 'node:fs/promises'
import { resolve } from 'node:path'
import assert from 'node:assert/strict'

const dir = resolve(import.meta.dirname, '../../app/src/main/assets/settings')
const files = (await readdir(dir)).sort()
assert.deepEqual(files, ['app.css', 'app.js', 'index.html'], 'Native allowlist expects exactly three local assets')
const html = await readFile(resolve(dir, 'index.html'), 'utf8')
assert(html.includes("connect-src 'none'"), 'Web fetches must stay disabled')
assert(html.includes("script-src 'self'"), 'Scripts must be local')
assert(!/https?:\/\//.test(html), 'HTML must not load remote resources')
assert(!/unsafe-eval/.test(html), 'Vue must be precompiled')
assert(html.includes('./app.js') && html.includes('./app.css'))
const js = await readFile(resolve(dir, 'app.js'), 'utf8')
assert(!js.includes('localStorage'), 'Preferences must go through native storage')
assert(!js.includes('sampleCandidates'), 'No synthetic engine output')
assert(js.includes('Yuxi (Evan) You') && js.includes('Lucide Icons and Contributors') && js.includes('Apache License'), 'Distribution must retain third-party license notices')
console.log('PASS: fixed local assets, CSP, precompiled Vue and native storage boundary')
