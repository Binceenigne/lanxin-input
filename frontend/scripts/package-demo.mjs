import { readFile, writeFile, mkdir, cp, rm, readdir, stat } from 'node:fs/promises'
import { resolve, relative, sep } from 'node:path'
import { createHash } from 'node:crypto'
import assert from 'node:assert/strict'

const root = resolve(import.meta.dirname,'..')
const workRoot = resolve(root,'dist-demo')
const output = resolve(workRoot,'package')
assert(output.startsWith(workRoot + sep), 'Package cleanup must remain inside frontend/dist-demo')
await rm(output,{recursive:true,force:true})
await mkdir(output,{recursive:true})
const js = (await readFile(resolve(workRoot,'bundle/demo.js'),'utf8')).replace(/<\/script/gi,'<\\/script')
const css = (await readFile(resolve(workRoot,'bundle/demo.css'),'utf8')).replace(/<\/style/gi,'<\\/style')
const hash = createHash('sha256').update(js).digest('base64')
const policy = `default-src 'none'; script-src 'sha256-${hash}'; style-src 'unsafe-inline'; img-src data: blob:; media-src data: blob:; connect-src 'none'; font-src 'none'; object-src 'none'; frame-src 'none'; base-uri 'none'; form-action 'none'`
let html = await readFile(resolve(root,'demo/index.html'),'utf8')
html = html.replace(/(<meta http-equiv="Content-Security-Policy" content=")[^"]*(">)/,(_all,before,after) => `${before}${policy}${after}`)
html = html.replace('</head>',`<style>${css}</style>\n  </head>`)
html = html.replace('<script type="module" src="./main.ts"></script>',() => `<script>${js}</script>`)
await writeFile(resolve(output,'index.html'),html)
assert(!/<(?:script|link)[^>]+(?:src|href)=/i.test(html),'Demo must have no external code or stylesheet dependencies')
assert(html.includes("connect-src 'none'"),'Demo must not connect to a network service')
assert(!html.includes('src="./main.ts"'),'Demo must contain compiled JavaScript')
assert(js.includes('Vue 离线预览') && js.includes('不模拟成功'),'Unavailable native capabilities must be labelled')
assert(!js.includes('jiayu-vue-interactive-demo-v1'),'Test-only simulation fixtures must not enter the public preview')
assert(js.includes('Yuxi (Evan) You') && js.includes('Lucide Icons and Contributors'),'Third-party notices must be retained')

const source = resolve(output,'frontend-source')
await mkdir(source,{recursive:true})
for (const entry of ['src','demo','scripts','tests','licenses','index.html','package.json','package-lock.json','tsconfig.json','vite.config.ts','vite.demo.config.ts','.gitignore']) {
  await cp(resolve(root,entry),resolve(source,entry),{recursive:true})
}
const pkg = JSON.parse(await readFile(resolve(source,'package.json'),'utf8'))
pkg.scripts.dev = 'vite --config vite.demo.config.ts --host 127.0.0.1'
pkg.scripts.build = 'npm run build:demo'
pkg.scripts.preview = 'npm run serve:demo'
pkg.scripts.qa = 'npm run serve:demo'
pkg.scripts['check:assets'] = 'node scripts/check-demo.mjs'
await writeFile(resolve(source,'package.json'),JSON.stringify(pkg,null,2)+'\n')
const readme = `# 蓝心 Vue 离线预览

双击本目录的 **index.html** 即可打开。页面已包含 Vue、Lucide、Phosphor、CSS 与界面导航；无需联网、Node、Android、APK 或开发服务器。

可浏览：与 Android 应用相同的首页、外观六个分区、四种质感与八套配色卡、设置搜索、AI 分功能页、个人词库、工具栏、隐私和备份界面。

**此预览未连接 Android。** 所有需要原生持久化、权限、下载、真实键盘、语音、手写和云端 AI 的动作都保持不可用，不伪造下载进度、识别或连接成功。真实功能请安装本项目构建的 APK。预览不会注入模拟 Jiayu 桥接、读取本机应用、录音、保存密钥或发起网络请求。

外观页使用 Android 真实输入法预览，浏览器中没有 HTML 键盘替代品。开发用模拟控制器只保留在 tests/fixtures/，不由本预览入口加载，也不进入 Android 资源。

## Vue 源码

完整前端源码位于 frontend-source/，不含 node_modules、缓存、密钥或本地设置。Node 22.12+：

\`\`\`powershell
cd frontend-source
npm.cmd ci
npm.cmd run dev
# 打开 Vite 打印地址后加 /demo/，如 http://127.0.0.1:5173/demo/
npm.cmd test
npm.cmd run build:demo
npm.cmd run serve:demo
\`\`\`

build:demo 会生成 dist-demo/package/index.html 和独立源码包。原 Android 页面入口 src/main.ts 与演示入口 demo/main.ts 分离；此次打包仅包含 Vue 前端，未将原生键盘改为 Web。
`
await writeFile(resolve(output,'README.md'),readme)
await writeFile(resolve(source,'README.md'),readme)
await cp(resolve(root,'licenses'),resolve(output,'licenses'),{recursive:true})
const files = []
async function inventory(path) {
  for (const name of await readdir(path)) {
    const file = resolve(path,name), info = await stat(file)
    if (info.isDirectory()) await inventory(file)
    else files.push({file:relative(output,file).split(sep).join('/'),bytes:info.size,sha256:createHash('sha256').update(await readFile(file)).digest('hex')})
  }
}
await inventory(output)
await writeFile(resolve(output,'manifest.json'),JSON.stringify({artifact:'Lanxin Vue offline workspace preview',generatedAt:new Date().toISOString(),mode:'offline-native-unavailable',files},null,2))
console.log(`PASS: single HTML, ${Buffer.byteLength(html)} bytes, offline CSP, no simulated native success, frontend sources only`)
console.log(output)
