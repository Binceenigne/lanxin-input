import { createApp } from 'vue'
import DemoShell from './DemoShell.vue'
import { announce } from '../src/state.ts'
import { createDemoController } from './controller.ts'
import { ask, pickAsset } from './host.ts'
import '../src/style.css'

let storage: Storage | undefined
try { storage = window.localStorage } catch { /* file: storage can be disabled by a browser policy. */ }
const dark = window.matchMedia('(prefers-color-scheme: dark)')
const controller = createDemoController({storage,notify:announce,prompt:ask,pickAsset,systemDark:dark.matches})
window.Jiayu = { postMessage(payload) {
  if (payload.length > 20000) { announce('演示操作内容过长'); return }
  try { void controller.dispatch(JSON.parse(payload)) } catch { announce('演示操作格式无效') }
} }
dark.addEventListener('change', event => controller.systemDark(event.matches))
window.onNativeState?.(controller.snapshot().state)
createApp(DemoShell, {controller}).mount('#app')
