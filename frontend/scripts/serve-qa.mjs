// Test-only native bridge fixture. This server is not part of the Android assets/build.
// Do not use fixture screenshots as evidence of Android model preparation or device behavior.
import { createServer } from 'node:http'
import { readFile } from 'node:fs/promises'
import { resolve } from 'node:path'
const dir = resolve(import.meta.dirname, '../../app/src/main/assets/settings')
const fixture = String.raw`
const fixtureState = {
  prefs: {}, version: '桥接测试夹具 · 非 Android', onboarded: false,
  enabled: false, selected: false, darkSystem: false, microphoneGranted: false, reduceMotion: false,
  resources: { phase: 'rime', rime: false, speech: false, error: '' },
  ink: { 'zh-Hans': false, 'en-US': false }, inkDownloading: [], inkErrors: {}, requiredInk: [],
  apiKeyConfigured: false, editorPackage: '', backgroundConfigured: false, soundConfigured: false,
  installedApps: [{ packageName: 'com.tencent.mm', label: '测试微信' }, { packageName: 'com.tencent.mobileqq', label: '测试 QQ' }, { packageName: 'com.example.editor', label: '测试写作应用' }, { packageName: 'me.djyx.modularime', label: '蓝心设置测试' }],
  navigation: { id: 0, page: '' }, appsLoading: false, appsError: '', bundleBusy: false
};
let actions = [];
function publishFixture() { window.onNativeState?.(structuredClone(fixtureState)); }
window.Jiayu = { postMessage(payload) {
  const command = JSON.parse(payload);
  actions.push(command.action === 'saveKey' ? { action: command.action, value: '[redacted]' } : command);
  document.querySelector('#qa-log').textContent = JSON.stringify(actions.slice(-3));
  if (command.action === 'set') fixtureState.prefs[command.key] = command.value;
  if (command.action === 'requireInk') { fixtureState.requiredInk = command.languages; fixtureState.inkDownloading = command.languages.filter(lang => !fixtureState.ink[lang]); }
  if (command.action === 'downloadInk') fixtureState.inkDownloading = [...new Set([...fixtureState.inkDownloading, command.language])];
  if (command.action === 'finishOnboarding') {
    if (fixtureState.resources.phase === 'ready' && fixtureState.requiredInk.every(lang => fixtureState.ink[lang]) && fixtureState.enabled && fixtureState.selected) fixtureState.onboarded = true;
  }
  if (command.action === 'saveKey') fixtureState.apiKeyConfigured = !!command.value;
  if (command.action === 'enable') fixtureState.enabled = true;
  if (command.action === 'select') fixtureState.selected = true;
  if (command.action === 'prepare') fixtureState.resources = { phase: 'rime', rime: false, speech: false, error: '' };
  if (command.action === 'resetToolbar') { fixtureState.prefs.toolbar = 'menu,clipboard,emoji,edit,voice,ai_mode'; fixtureState.prefs.bottomActions = 'ime,hide'; }
  publishFixture();
}};
window.addEventListener('load', () => {
  document.querySelectorAll('[data-fixture]').forEach(button => button.addEventListener('click', () => {
    const action = button.dataset.fixture;
    if (action === 'ready') fixtureState.resources = { phase: 'ready', rime: true, speech: true, error: '' };
    if (action === 'error') fixtureState.resources = { phase: 'error', rime: true, speech: false, error: '测试错误：模型初始化未完成', failedStage: 'speech' };
    if (action === 'ink') { fixtureState.ink = { 'zh-Hans': true, 'en-US': true }; fixtureState.inkDownloading = []; }
    if (action === 'home') fixtureState.onboarded = true;
    if (action === 'ai' || action === 'backup') { fixtureState.onboarded = true; fixtureState.navigation = { id: fixtureState.navigation.id + 1, page: action }; }
    publishFixture();
  }));
  publishFixture();
});`
const panel = `<aside style="position:relative;z-index:50;background:#20252b;color:#fff;font:11px system-ui;padding:9px;line-height:1.6"><strong>仅供浏览器 QA · 模拟原生桥接，不能证明设备能力</strong><div style="display:flex;gap:8px;flex-wrap:wrap"><button data-fixture="ready">词库语音就绪</button><button data-fixture="error">资源错误</button><button data-fixture="ink">手写就绪</button><button data-fixture="home">测试首页</button><button data-fixture="ai">测试 AI 设置</button><button data-fixture="backup">测试备份设置</button></div><output id="qa-log" style="display:block;overflow-wrap:anywhere">等待页面连接</output></aside>`
createServer(async (request, response) => {
  try {
    const path = new URL(request.url, 'http://127.0.0.1').pathname
    if (path === '/qa-bridge.js') { response.setHeader('Content-Type', 'application/javascript'); response.end(fixture); return }
    const name = path === '/' ? 'index.html' : path.slice(1)
    if (!['index.html', 'app.js', 'app.css'].includes(name)) { response.writeHead(404); response.end(); return }
    let content = await readFile(resolve(dir, name))
    response.setHeader('Content-Type', name.endsWith('.html') ? 'text/html; charset=utf-8' : name.endsWith('.css') ? 'text/css' : 'application/javascript')
    if (name === 'index.html') content = content.toString().replace('<body>', '<body>' + panel + '<script src="./qa-bridge.js"></script>')
    response.end(content)
  } catch { response.writeHead(500); response.end('QA server failed') }
}).listen(Number(process.env.JIAYU_QA_PORT ?? 4176), '127.0.0.1', () => console.log(`Test fixture only: http://127.0.0.1:${process.env.JIAYU_QA_PORT ?? 4176}/`))
