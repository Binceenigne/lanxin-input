# 应用设置 / 引导重构交接 · 2026-10-28

范围：应用本体 Vue 设置与引导，以及 AgentWeb 原生容器。没有修改 IME、ui、speech、engine、core 或 data；没有操作手机、提交、更换仓库、创建 worktree、重置既有修改或启动 Android Gradle 构建。主控统一维护 STATUS、index 与 design，并执行最终 Android/native 构建和真机验收。

## 已保存实现

| 文件 | 内容 |
| --- | --- |
| `frontend/` | Vue SFC、类型、原生状态适配、设置控件、资源组件、可拖动及可按键排序的工具栏、Vite 配置、锁定依赖、单元测试、资源检查脚本和隔离 QA 服务 |
| `app/src/main/assets/settings/{index.html,app.js,app.css}` | 实际 Vue 生产编译产物；固定三文件供原生白名单加载，无 CDN、在线字体、远程脚本或浏览器持久化 |
| `settings/MainActivity.kt` | 设置快照与动作白名单、媒体导入、Keystore 写入、固定句 AI 测试的授权门禁、系统启用/选择、返回和生命周期管理 |
| `settings/SettingsWebContainer.kt` | AgentWeb 构建器接入、本地 AssetLoader、受来源和主文档限制的 WebMessageListener、安全配置、Insets 与系统栏外观 |
| `settings/ResourcePreparation.kt` | 真实 Rime prepare → SpeechModel.prepare，错误/重试；进程级手写状态和下载任务，所选必需包就绪判断 |
| `app/src/main/res/values/settings_styles.xml` | 仅设置 Activity 使用的 AppCompat 主题；不改变 IME 主题或 Manifest |
| `app/build.gradle.kts`、`settings.gradle.kts` | AgentWeb/主题依赖、仅对应 group 可用的 JitPack 仓库、打包前检查三项前端产物存在；保留 sherpa AAR、Speech 资源检查和 versionCode=2 |

设置能力保留：中文 26/9 与英文布局、原生八套主题与亮暗策略、裸键/描边/填充、行高/宽度/偏移/字号、背景与各颜色、圆角/边框/间距、动画、音效与振动、顶部/底部工具排序和增删、上滑与长按/映射、常用语、AI 服务配置与应用白名单、手写中英文下载、麦克风权限、私密模式/本地学习/剪贴板/排除应用、清空历史与词频重置、测试输入框。语音改用真实随包 ONNX，不再提供系统语音/联网系统服务设置。

应用主题使用 Catppuccin Latte / OneDark；默认系统字体。键盘主题选项仍是原生 preset，深色键盘选项使用原本“极夜”名称，没有将它误标为 OneDark。

## 最终接口约定

- 振动总开关：沿用 **`haptic:Boolean=true`**；策略 **`vibrationPolicy:String=follow_dnd`**，允许 `follow_dnd` / `always`。保留 `vibrationMs=0..40`（0 默认）、`amplitude=1..255`。已按主控最新协调修正，未引入 `vibration` 或 `hapticPolicy` 新键。
- `rowHeight=40..76`，默认 54；`keyboardWidth=65..100`，默认 100；`keyboardOffset=0..100`，默认 50。只在旧 `keyHeight` 已存在且新键不存在时迁移旧值。
- **`bottomMode` 默认 `system`**；已有显式 accessory 选择保留。候选的工具 ID 和名称来自 `Layouts.actions` 快照，因此可展示主控新增的 resize/haptics/toolbar/night。
- `settingsRequiredInk` 在本机保存本次勾选语言；勾选会发起真实 ML Kit 下载。中文词库、随包 SenseVoice 和全部所选语言包缺一不可；完成按钮及原生 `finishOnboarding` 都有检查，且需要已启用并选中甲鱼。
- 资源状态由实际回调驱动，仅展示阶段。Rime 成功后语音失败，重试保留词库成功状态。手写任务及状态由进程级对象持有，Activity 重建不会丢失下载状态；语言选择持久化。没有假百分比或假识别文本。
- 测试框为 textarea，允许中文、换行和 Emoji，不存储测试文字。原生 SharedPreferences listener 可同步 IME 内部改变的外观/触感偏好。
- 主控设备联调发现系统选择器/ADB 切换后 selected 可能不刷新；已增加 `ACTION_INPUT_METHOD_CHANGED` 生命周期广播监听及 `onWindowFocusChanged(true)` 刷新，继续直接读取 Settings.Secure，不使用前端猜测的选择状态。修复后的 APK 仍由主控重建复验。

## AgentWeb 核对与依赖

本轮已阅读 [AgentWeb 官方 README](https://github.com/Justson/AgentWeb)、[v5.1.7 构建器源码](https://github.com/Justson/AgentWeb/blob/v5.1.7-androidx/agentweb-core/src/main/java/com/just/agentweb/AgentWeb.java) 和设置类。官方当前发布坐标为 `com.github.Justson.AgentWeb:agentweb-core:5.1.7-androidx`（坐标无 v 前缀），只引入 core，不引入 filechooser 或 Downloader。另引入 AppCompat 1.7.0 / Material 1.12.0 供 AgentWeb 原生兼容 UI 使用。

实际从官方 JitPack 路径下载并检查过 AAR/POM（只在忽略的 `.dev/` 缓存）：AAR SHA-256 `937258240C1A5A5C56DB55A4AF5708EEF637E05B7866D96A0A3F2A6168F035F4`。`javap` 核对过构建器、closeIndicator、客户端、生命周期等真实符号。AAR metadata 为 minCompileSdk=1、minAGP=1.0.0；官方库自身用 SDK36 编译。本任务未擅自提升项目 SDK/AGP，不能把 metadata 或符号检查当作 Android 编译成功。

前端：Vue **3.5.44**、Vite **8.3.5**、`@vitejs/plugin-vue` **6.0.10**、`@lucide/vue` **1.63.0**、TypeScript **5.9.3**、vue-tsc **3.1.5**。npm 安装发现 `lucide-vue-next@1.0.0` 已由官方弃用，已更换为官方 `@lucide/vue` 并锁定版本/lockfile integrity。

## 本地安全边界

- 仅加载 `https://appassets.androidplatform.net/assets/settings/index.html` 和同目录 app.js/app.css；所有其他请求返回 403。禁用网络 loads、文件/content 访问、混合内容、DOM/数据库存储、多窗口、网页地理/麦克风等权限、下载委托与外部 scheme。
- 通过 AgentWeb builder 接入客户回调，保留其客户端链；ready 之后、首次页面加载之前收紧默认权限，并移除自带 `agentWeb` 兼容 JS bridge。没有直接替换 AgentWeb 的 WebViewClient。
- AndroidX WebMessageListener 仅匹配上述 HTTPS 来源，并再次检查 main frame、当前主页面与负载长度。不支持安全消息 API 的旧 WebView 显示原生说明，不降级为全局 JavascriptInterface。
- 原生对白名单动作、键、枚举、工具 ID、长度和数值范围再次验证，没有任意文件/URL/脚本接口。图片与音效通过 Android OpenDocument 选择，保留大小/格式验证。
- API Key 只经 saveKey 写入现有 SecretStore/Keystore；页面只收到“已配置”布尔值，快照不读取或回传密钥。AI 测试需总授权、允许本应用、非私密且非排除应用；只发送固定测试句，离开 Activity 或取消授权会取消测试。未新增输入、按键、音频或 console 日志。

## 实际执行的前端验证

环境：Windows，Node 22.22.2，npm 10.9.7。项目根目录可复现命令：

```powershell
npm.cmd --prefix frontend ci
npm.cmd --prefix frontend run test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend run check:assets
npm.cmd --prefix frontend run preview -- --port 4175 --strictPort
npm.cmd --prefix frontend run qa
```

本轮实际执行了 `npm install`（锁文件生成/更新）、`test`、`build`、`check:assets`、preview 与 qa。未额外重跑 `npm ci`；它列为干净环境复现步骤。一次在根目录直接运行 npm build 找不到 package.json，随后已在 frontend 正确目录执行并通过；未将该失败标为构建成功。

已通过 3 个单元测试：阶段或 Rime/Speech 未就绪不能完成；每个所选手写语言均须就绪；离线默认值和 haptic/vibrationPolicy、rowHeight、system 底栏契约。`vue-tsc --noEmit` 与 Vite 实际生产构建通过。资源检查通过：固定三文件、CSP connect-src none/script-src self、本地脚本、无 eval、无 localStorage。编译约 129 KB JS / 26 KB CSS，生产资源没有 QA 桥接或 mock 状态。

浏览器实际操作记录（ChatGPT in-app Chromium）：

| 场景 | 结果与证据边界 |
| --- | --- |
| 正常生产资源 390 × 844 预览，浅/深切换 | 页面与图标实际渲染，明确标注“本机服务未连接，设置不会保存”；设置控件禁用，没有伪装就绪 |
| 正常生产资源 1280 × 900 桌面 | 左侧导航与内容布局实际渲染，documentWidth=1265（保留滚动条）≤ viewportWidth=1280，无横向溢出 |
| 347 × 754 窄屏，键盘宽度 65%、水平 100% | 通过 QA 夹具保存了实际 set 命令；DOM document/body scrollWidth 均为 347，无横向溢出 |
| 资源加载、错误、重试 | 继续按钮禁用；错误有具体说明和重试；重试发出 prepare |
| 词库语音就绪后勾选中文手写 | 继续由可用变禁用，requireInk 发出 zh-Hans；手写回调就绪后恢复可用 |
| 完成引导 | 系统启用/选中前按钮禁用；两项完成后可用，发出 finishOnboarding 并回到首页 |
| 多行测试框 | 实际填入“你好，甲鱼。”、换行、“Hello 👋🏽”，读取值含换行，元素为 TEXTAREA |
| 触感 | 始终振动发出 vibrationPolicy=always；关闭总开关发出 haptic=false |
| 工具 | 上移剪贴板、移除表情、添加手写，实际命令依次保存正确顺序；六项时添加禁用 |
| Pointer Events 拖动 | 实测发现移动 keyed DOM 会丢失元素 pointer capture，已改为窗口级 move/up/cancel 监听；复测真实拖动更多/剪贴板，抬手后收到 toolbar=clipboard,menu,emoji,edit,voice,hide 的保存命令 |
| 默认底栏、云端门禁、清空取消 | 最新产物重载后底栏默认为仅系统导航；默认 AI 测试按钮禁用；清空历史打开原生 HTML dialog 后取消，未发出 clearClips |
| 浏览器 console | 上述交互结束时 error/warn 查询为空 |

**QA 夹具只运行在 127.0.0.1:4176，并在页面顶部醒目标注模拟。** 它的资源/系统状态是可控测试输入，不属于生产资产，不能证明 Android 真实部署、下载、加密、输入法启用、手写/语音识别或联网行为。资源真实验收必须由主控的真机测试完成。

## 截图

生产页面的离线浏览器预览（非手机截图，服务未连接的提示保留）：

![Catppuccin Latte 手机宽度首页](app-rebuild/home-latte-mobile.jpg)
![OneDark 手机宽度首页](app-rebuild/home-onedark-mobile.jpg)
![Catppuccin Latte 桌面首页](app-rebuild/home-latte-desktop.jpg)

带有醒目 QA 标签的状态与窄布局检查：

![QA 资源错误与重试](app-rebuild/qa-resource-error.jpg)
![QA 65% 窄键盘设置](app-rebuild/qa-keyboard-narrow.jpg)

## 仍需主控验收 / 文档收口

本任务没有启动 Android Gradle 或操作手机；主控已协调首轮完整构建通过，但后续保存的最终代码仍需主控统一重建。请最终运行 core/static → Android/native assemble + lint → 安装/仪器测试，并记录真实命令及结果。

重点真机项：AgentWeb 本地资源与 origin-bound bridge 可用；Rime 实际部署及 SenseVoice 初始化；选中手写包后的门槛与失败/重试；Activity 重建/返回/系统跳转，以及刚补齐的输入法变化刷新；系统大字体与深浅切换；设置内测试框唤起 IME 后的 Insets；图片/音效导入、Keystore 写入和设置恢复。尚未通过实际网络抓包证明全部 WebView 网络边界，也未测 TalkBack、手机真实触摸拖动、性能帧率或各种 WebView/OEM 版本。浏览器鼠标拖动已测，不替代真机触摸验收。

最终 `test` / `build` / `check:assets` 已通过，最后产物约 **145.34 KB JS / 26.61 KB CSS**（JS 含完整 Vue/Lucide/Feather/AgentWeb 许可注记）。截图和产物的实际 SHA-256 另存 `app-rebuild/evidence.json`。生产预览服务在本机 4175；隔离 QA 页与服务在检查后关闭。

请主控在 `docs/index.md` 链接本交接，在 `docs/design.md` 记录 Vue/AgentWeb 应用外壳、配色与桥接边界，在 `docs/STATUS.md` 明确前端通过与最终 Android/设备结果。其他共享文件无待代改项；本任务已直接保存必要的 Gradle 与独立 SettingsTheme 资源。
