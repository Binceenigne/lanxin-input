import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { licenseNotices } from './licenses/notices.ts'
import { phosphorNotices } from './licenses/phosphor.ts'

// Stable filenames are part of the native asset allowlist. No remote/CDN imports.
export default defineConfig({
  plugins: [vue(), {
    name: 'local-development-hmr',
    apply: 'serve',
    transformIndexHtml(html) {
      return html.replace("connect-src 'none'", "connect-src 'self' ws://127.0.0.1:* ws://localhost:*")
    },
  }, {
    name: 'retain-distribution-notices',
    generateBundle(_options, bundle) {
      for (const chunk of Object.values(bundle)) {
        if (chunk.type === 'chunk') chunk.code = `/*!\n${licenseNotices}\n${phosphorNotices}\n*/\n${chunk.code}`
      }
    },
  }],
  base: './',
  build: {
    outDir: '../app/src/main/assets/settings',
    emptyOutDir: true,
    target: 'chrome83',
    cssCodeSplit: false,
    sourcemap: false,
    assetsInlineLimit: Infinity,
    rollupOptions: {
      output: { entryFileNames: 'app.js', assetFileNames: 'app[extname]', codeSplitting: false },
    },
  },
})
