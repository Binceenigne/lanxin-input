import { readFile, readdir } from 'node:fs/promises'
import { resolve } from 'node:path'
import { createHash } from 'node:crypto'
import assert from 'node:assert/strict'
const root = resolve(import.meta.dirname,'..')
const html = await readFile(resolve(root,'dist-demo/package/index.html'),'utf8')
const js = html.match(/<script>([\s\S]*?)<\/script>/)?.[1]
assert(js,'One inline compiled script is required')
assert(html.includes(`script-src 'sha256-${createHash('sha256').update(js).digest('base64')}'`),'Inline script CSP hash must match actual bytes')
assert(html.includes("connect-src 'none'"),'All network connections must remain blocked')
assert(!/<(?:script|link)[^>]+(?:src|href)=/i.test(html),'Code and styles must be embedded')
assert(!html.includes('type="module"'),'Double-click demo must not depend on ES module file access')
assert(!/\b(?:fetch|XMLHttpRequest|WebSocket)\s*\(/.test(js),'Demo must not perform network requests')
const names = await readdir(resolve(root,'dist-demo/package/frontend-source'))
assert(!names.includes('node_modules') && !names.includes('app') && !names.includes('core') && !names.includes('.env'))
assert(js.includes('不模拟成功'),'Preview must explicitly disclose unavailable native capabilities')
assert(!js.includes('jiayu-vue-interactive-demo-v1') && !js.includes('正在演示连接等待状态'),'Test-only simulation fixtures must not enter the public preview')
console.log('PASS: self-contained HTML, matching CSP hash, no network client or native files, no simulated native success')
