import { shallowRef } from 'vue'
import type { Asset, PromptKind } from './demo-controller.ts'

export const prompt = shallowRef<PromptKind | null>(null)
let resolvePrompt: ((value: boolean) => void) | null = null
export function ask(kind: PromptKind): Promise<boolean> {
  answer(false)
  prompt.value = kind
  return new Promise(resolve => { resolvePrompt = resolve })
}
export function answer(value: boolean) {
  const resolve = resolvePrompt; resolvePrompt = null; prompt.value = null; resolve?.(value)
}
export function pickAsset(kind: 'image'|'audio'): Promise<Asset | null> {
  return new Promise((resolve, reject) => {
    const input = document.createElement('input')
    input.type = 'file'; input.accept = kind === 'image' ? 'image/*' : 'audio/*'; input.hidden = true
    const clean = () => input.remove()
    input.addEventListener('cancel', () => { clean(); resolve(null) }, {once:true})
    input.addEventListener('change', async () => {
      const file = input.files?.[0]; clean()
      if (!file) { resolve(null); return }
      if (file.size > (kind === 'image' ? 8 : 2) * 1024 * 1024) { reject(Error(kind === 'image' ? '图片限 8 MB' : '音效限 2 MB')); return }
      const url = URL.createObjectURL(file)
      try {
        await new Promise<void>((ok, fail) => {
          if (kind === 'image') {
            const img = new Image()
            img.onload = () => img.naturalWidth * img.naturalHeight <= 16000000 ? ok() : fail(Error('演示图片最多 1600 万像素'))
            img.onerror = () => fail(Error('无法读取这张图片'))
            img.src = url
          } else {
            const media = document.createElement('audio')
            const timeout = setTimeout(() => fail(Error('音效元数据读取超时')), 5000)
            media.onloadedmetadata = () => { clearTimeout(timeout); Number.isFinite(media.duration) && media.duration > 0 && media.duration <= 1.05 ? ok() : fail(Error('音效必须不超过 1 秒')) }
            media.onerror = () => { clearTimeout(timeout); fail(Error('浏览器不支持此音频格式')) }
            media.preload = 'metadata'; media.src = url
          }
        })
        resolve({name:file.name,url})
      } catch (error) { URL.revokeObjectURL(url); reject(error) }
    }, {once:true})
    document.body.append(input); input.click()
  })
}
