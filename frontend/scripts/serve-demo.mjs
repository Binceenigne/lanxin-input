import { createServer } from 'node:http'
import { readFile } from 'node:fs/promises'
import { resolve } from 'node:path'
const getArg = name => { const index=process.argv.indexOf(name); return index>=0 ? process.argv[index+1] : undefined }
const file = resolve(getArg('--file') ?? resolve(import.meta.dirname,'../dist-demo/package/index.html'))
const port = Number(getArg('--port') ?? 4180)
if (!Number.isInteger(port) || port<1024 || port>65535) throw Error('Invalid local port')
createServer(async (request,response) => {
  if (!['/','/index.html'].includes(new URL(request.url,'http://127.0.0.1').pathname)) { response.writeHead(404); response.end(); return }
  try { response.writeHead(200,{'Content-Type':'text/html; charset=utf-8','Cache-Control':'no-store'}); response.end(await readFile(file)) }
  catch { response.writeHead(404); response.end('Build the demo first: npm run build:demo') }
}).listen(port,'127.0.0.1',() => console.log(`Offline Vue demo: http://127.0.0.1:${port}/`))
