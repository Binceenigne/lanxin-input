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
assert(js.includes('Vue 交互演示') && js.includes('原生能力为模拟状态'),'Simulation must be labelled')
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
const readme = `# 甲鱼 Vue 可交互 Demo

双击本目录的 **index.html** 即可打开。页面已包含 Vue、Lucide、CSS 和全部交互代码；无需联网、Node、Android、APK 或开发服务器。

可体验：全部设置页、明暗主题与颜色、滑块、工具拖动/增删/排序、常用语、隐私开关、资源准备/错误/重试、引导完成门槛、模拟系统启用/选择/权限、图片导入/移除、短音效导入/试听、AI 配置与等待/失败/取消状态。

顶部“演示面板”可从头体验引导、直接进入设置、模拟失败或重置演示。设置可在同一浏览器刷新后恢复；浏览器限制 file: 存储时使用本次会话状态。

**这是前端交互演示。** 词库、语音、手写、系统权限、Keystore 和 AI 连接均为明确标注的模拟状态。演示不包含输入法引擎、模型、Android SDK 或任何后端；不会录音、访问系统剪贴板或发送 AI 请求。API 密钥和测试框内容不保存、不上传。导入媒体只保留在当前页面内存，刷新后需重新选择；图片限 8 MB / 1600 万像素，音效限 1 秒 / 2 MB。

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
await writeFile(resolve(output,'manifest.json'),JSON.stringify({artifact:'Jiayu Vue frontend interactive demo',generatedAt:new Date().toISOString(),mode:'offline-demo-only',files},null,2))
console.log(`PASS: single HTML, ${Buffer.byteLength(html)} bytes, offline CSP, labelled simulation, frontend sources only`)
console.log(output)
