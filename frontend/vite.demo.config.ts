import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { licenseNotices } from './licenses/notices.ts'

// Separate entry/output: demo bridges and storage must never enter Android settings assets.
export default defineConfig({
  plugins: [{
    name:'explicit-demo-copy', enforce:'pre',
    transform(code,id) {
      const path = id.split('?')[0].replaceAll('\\','/')
      if (!path.endsWith('/src/App.vue') && !path.endsWith('/src/components/ResourceStatus.vue')) return
      const replacements = [
        ['已加密保存','演示已配置'],
        ['加密保存','保存演示配置'],
        ['仅写入 Android Keystore 加密存储，已保存的密钥不会回传页面。','演示只保留“已配置”状态，不存储密钥内容，也不发送请求。'],
        ['Rime · 白霜词库已部署并打开方案','演示状态 · 中文词库就绪'],
        ['SenseVoice ONNX · 已校验并初始化','演示状态 · 离线语音就绪'],
        ['正在执行实际准备步骤，请稍候。当前接口不提供百分比进度。','正在模拟准备步骤，用于体验界面与门槛。'],
        ['通过 ML Kit 经 Wi-Fi 下载语言包','演示下载 · 不会连接模型服务'],
        ['语言包已下载，可在本机识别','演示语言包已就绪'],
        ['查看本机资源的真实准备状态。','体验资源准备、失败与重试的演示状态。'],
        ['正在部署中文词库与离线语音。每一步都有真实状态，遇到问题可以重试。','正在模拟准备中文词库与离线语音。你可以体验各阶段、错误与重试。'],
        ['云端 AI 默认关闭。随包词库与语音模型将在下一步真实部署。','云端 AI 默认关闭。下一步可体验资源准备、错误和重试，不含真实模型。'],
        ['点击后，向所配置服务发送固定测试句“你好，今天”。需先开启云端授权并允许本应用，不会读取测试框内容。','只演示等待、完成、失败与取消，不发送测试句或其他内容。需先开启演示授权并允许本应用。'],
        ['音频在内存中处理，不保存录音','演示不请求录音权限，也不会开启麦克风'],
        ['语音识别使用随包 SenseVoice ONNX，不依赖系统语音服务。实际录音与识别在原生输入法中运行；输入框变化、取消或隐私限制会使旧会话失效。','此文件只演示资源与授权界面，不包含语音识别、录音或手写引擎。真实能力需要在 Android 应用中使用。'],
        ['已保存自定义背景图片。','本次演示已载入背景图片。'],
        ['API 密钥与剪贴板通过 Android Keystore 加密；Rime 用户词库保存在应用私有目录。没有后台输入、按键或音频日志。','演示不保存 API 密钥、不读取系统剪贴板、不录音，也不记录测试框内容。原生存储与引擎只在 Android 应用中提供。'],
        ['设置页面为编译后的本地 Vue 资源，由 AgentWeb 承载；键盘本身使用原生 Android View。alpha 阶段的功能与设备兼容性仍在持续验证。','这是可离线打开的 Vue 前端演示。原生引擎、模型、AgentWeb 与 Android 工程不在本文件中，所展示的原生状态均为模拟。'],
        ['图片限 8 MB，导入后缩放保存至应用私有目录。','演示图片限 8 MB / 1600 万像素，仅保留在本次浏览器会话。'],
        ['词库和语音均随安装包提供，准备过程无需联网。手写下载会连接 Google 模型服务；勾选的语言包全部就绪后，才能完成本次引导。','演示只模拟准备、下载与失败重试，不含词库或模型。勾选的语言包全部进入演示就绪状态后，才能继续。'],
      ]
      for (const [before,after] of replacements) code = code.replaceAll(before,after)
      return code
    },
  },vue(),{
    name:'retain-demo-notices',
    generateBundle(_options,bundle) { for (const chunk of Object.values(bundle)) if (chunk.type === 'chunk') chunk.code = `/*!\n${licenseNotices}\n*/\n${chunk.code}` },
  }],
  define:{'process.env.NODE_ENV':'"production"'},
  build:{
    outDir:'dist-demo/bundle', emptyOutDir:true, minify:true, target:'chrome96', sourcemap:false,
    cssCodeSplit:false,
    lib:{entry:'demo/main.ts',name:'JiayuVueDemo',formats:['iife'],fileName:() => 'demo.js',cssFileName:'demo'},
    rollupOptions:{output:{codeSplitting:false,assetFileNames:'demo[extname]'}},
  },
})
