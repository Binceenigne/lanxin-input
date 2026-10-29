import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { licenseNotices } from './licenses/notices.ts'
import { phosphorNotices } from './licenses/phosphor.ts'

// Same Vue workspace, with no simulated bridge or backend in the public browser preview.
export default defineConfig({
  plugins:[vue(),{
    name:'retain-preview-notices',
    generateBundle(_options,bundle){for(const chunk of Object.values(bundle))if(chunk.type==='chunk')chunk.code=`/*!\n${licenseNotices}\n${phosphorNotices}\n*/\n${chunk.code}`},
  }],
  define:{'process.env.NODE_ENV':'"production"'},
  build:{
    outDir:'dist-demo/bundle',emptyOutDir:true,minify:true,target:'chrome96',sourcemap:false,
    cssCodeSplit:false,assetsInlineLimit:Infinity,
    lib:{entry:'demo/main.ts',name:'LanxinVuePreview',formats:['iife'],fileName:()=> 'demo.js',cssFileName:'demo'},
    rollupOptions:{output:{codeSplitting:false,assetFileNames:'demo[extname]'}},
  },
})
