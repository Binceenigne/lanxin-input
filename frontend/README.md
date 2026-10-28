# 甲鱼设置与引导

Vue 单文件组件编写，Vite 编译后直接输出到 `app/src/main/assets/settings/`。Android 只加载这三个已编译文件，不需要运行 Node 服务。IME 始终由原生 Android View 承载。

当前锁定 Vue 3.5.44、Vite 8.3.5、Vue 插件 6.0.10、`@lucide/vue` 1.63.0、TypeScript 5.9.3、vue-tsc 3.1.5。`lucide-vue-next` 已被官方标为弃用，因此使用同一官方仓库的新包名 `@lucide/vue`。不要手写图标路径。

在项目根目录执行（本轮使用 Windows Node 22.22.2 / npm 10.9.7）：

```powershell
npm.cmd --prefix frontend ci
npm.cmd --prefix frontend run test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend run check:assets
npm.cmd --prefix frontend run preview -- --port 4175 --strictPort
```

Node 至少需要 22.12。Android 构建使用仓库内编译产物；修改 Vue 后必须重跑 `build`。`check:assets` 检查三文件约定、CSP、本地脚本、无 eval 和存储边界。

## 界面

系统字体；Catppuccin Latte 浅色、OneDark 深色。设置页主题由 `appTheme` 控制，键盘主题保留原生八套 preset。主导航为开始、键盘、工具、更多。小屏底栏与大屏侧栏共享状态；页面切换、主题与控件有短过渡，遵守系统减少动画与 `animations` 偏好。工具排序支持 Pointer Events 把手及独立上移/下移按钮。

所有设置由 native snapshot 读取；在本地浏览器中显示明确的预览提示，禁用需要原生持久化的控件。没有浏览器 localStorage、在线字体、CDN、遥测或示例引擎输出。测试文字仅保留在当前 textarea，支持多行。

## 桥接边界

`window.Jiayu.postMessage(JSON.stringify({action,...}))` 由 AndroidX WebMessageListener 注入。原生同时限制来源和主文档。回传为 `window.onNativeState(state)` / `window.onNativeNotice(message)`，系统返回键调用 `window.onNativeBack()`。

允许动作仅为 `ready`、`set`、`prepare`、`requireInk`、`downloadInk`、`finishOnboarding`、`enable`、`select`、`microphone`、`saveKey`、`testAi`、`cancelAi`、`importImage`、`importAudio`、`removeImage`、`removeAudio`、`resetToolbar`、`clearClips`、`resetLearning`、`close`。`set` 的键、枚举、数值范围、颜色和工具 ID 在原生再次验证。桥接没有任意 URL、文件路径、JavaScript 执行或读取密钥动作。

引导完成需要 Rime 和 SenseVoice 的真实准备成功、本次所选手写语言包全部下载完成、系统启用并选中甲鱼；前端与原生均校验。可选语言选择持久化为 `settingsRequiredInk`。资源接口只提供阶段，因此显示阶段活动状态，不估算百分比。

## 隔离 QA

```powershell
npm.cmd --prefix frontend run qa
```

`http://127.0.0.1:4176/` 是测试服务：在编译后的页面外注入模拟桥接和醒目的 QA 标签，可控制错误/就绪并观察命令。它不会接触 Android、不连接模型服务，也不会被 Vite 或 APK 打包。它只用于验证 UI 与桥接契约，不可作为模型部署、加密、语音识别或设备测试证据。

实际记录和截图见 `docs/APP-REBUILD-HANDOFF.md`。Android/native 完整构建、安装、仪器测试由主控统一执行，避免并发 Gradle。
