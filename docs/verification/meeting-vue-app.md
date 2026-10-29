# 会议 Vue 工作区与原生桥接

## 输入依据与范围

实施前已读 `AGENTS.md`、`docs/STATUS.md`，以及 `.dev/meeting-inputs/` 的会议文字转录、我的笔记和章节小结。提供的 `lanxin-input` 源码只作为界面参考，没有执行其中的服务脚本。设计 v0.3 不作为功能完成证明。

本批保留提供 Demo 的三导航、插画、首页双页、六个外观分区、设置搜索、引导与帮助交互；原型中的计时下载、假系统权限、假 AI 成功和 HTML 键盘不进入 App。浏览器包也不注入模拟连接，显示原生能力不可用。

| 会议 / Demo 入口 | 实际连接 |
| --- | --- |
| 首页 / 外观 / 设置 | 同一 Vue 工作区与原生 snapshot；未连接浏览器保持能力禁用 |
| 四步引导 | 真实系统启用/选中、明确资源下载许可、可选 AI 和配色；只有词库是结束引导的模型门槛 |
| 置顶下载条 / 本地模型 | ResourcePreparation 的真实 tasks、字节、校验状态、失败、暂停与 waiting_wifi；Google 手写不虚构百分比 |
| Jelly / Material / Glass / Lan | `texture` 原生绘制，颜色与几何独立 |
| 四浅四深 / 跟随系统 | `theme`、`themeLight`、`themeDark`、`colorMode`；同一明暗组只选一个，包含自定义项 |
| 手动八色 / 万象主题 | 独立编辑页、实时原生临时预览、命名保存；真实 Flash 严格 JSON，不用硬编码意象猜色 |
| 照片背景 | SAF 选择、原生拖动/缩放裁剪、EXIF方向、真实背景宽高优先；自动明暗字色和底部均色均可覆盖 |
| 背景 AI 配色 | 仅发送主动意象和平均色/底部平均色，不上传照片，保留显式云与应用授权 |
| 尺寸 | 打开原生 resize / bottom_adjust，字体和键帽宽高百分比；边角由质感固定 |
| 布局 | 标准、分离、单手、悬浮参数；没有独立数字行开关 |
| 反馈 | 原生 Feedback 的四种合成音色、音量、振动、勿扰策略与本机短音频 |
| 个人词库 | 单一 `personalWords`、300条严格校验、真实 native 候选集成、SAF TSV，不是演示候选 |
| AI / 授权 / 常用语 / 备份 | 复用现有真实能力；按分功能独立页面呈现，保留密码/数字/私密/禁止学习门禁和 `.bset` 校验 |

## 桥接合同与保存语义

设置页面仍仅来自固定 Android appassets 来源，CSP 禁止页面网络请求。原生只接受列入白名单的动作，没有任意路径、URL、脚本执行或读取密钥接口。

新增外观动作：`appearancePreview`、`appearanceAction`（resize/bottom_adjust/toolbar）、`previewTheme`、`cancelThemePreview`、`saveTheme`、`generateTheme`、`cancelThemeGeneration`、`previewFeedback`。跨到服务的工具请求使用显式本包广播；IME 仍由原生 View 实现。

临时 `settingsAppearancePreview`、`settingsThemePreview` 与测量宽高只用于当前界面，不进入备份。命名保存先持久化正式主题，再清临时覆盖；离开、暂停、销毁或取消不会把临时色写成永久主题。旧始终浅/深模式保存自定义色时转为固定主题，避免保存后实际未应用。

主题与词语保存带有界 `requestId`，snapshot `lastOperation` 回传成功或失败。编辑器只在原生成功后关闭；校验拒绝、24套主题或300词上限时保留草稿，显示明确错误，等待期间禁用重复提交。

主题生成仅使用已加密保存的 Key 与已配置 HTTPS 服务；全局云授权、蓝心应用授权、私密/排除门禁均再次校验。只发送当前意象，背景模式再附两种本机平均色。解析必须是一个完整、无尾文 JSON：名称、布尔 dark、恰好八个六位十六进制色值；响应过大、截断结束、tool_calls、额外字段、Markdown 等均拒绝。关闭客户端时只在后台 daemon 线程释放 TLS 连接池。

个人词库格式为 `[{id,word,code,language,frequency}]`，最多300条；word最多100码点，中文必须填写最多200字符的 ASCII 编码，language为zh/en，frequency为1..9999整数。TSV四列为language/code/word/frequency，最多250KB；格式错误或合并超限时整批拒绝，不静默截断。数据只保存在一个 SharedPreferences 字段，备份归 dictionaries 组。实例按原始保存值缓存词条和规范化编码；不保存查询串或按键，外部恢复/清除会自然使缓存失效。

## 本子任务实际执行的检查

- 前端19项 Node 测试通过，包含词库就绪可继续与可选引擎独立不可用门槛；历史模拟控制器测试只在 fixtures 运行。
- `vue-tsc --noEmit`、Vue/Vite 正式生产构建和 `check:assets` 通过。输出严格只有 index.html、app.css、app.js；无 localStorage、远程脚本/字体、Web网络客户端或伪引擎输出。
- `build:demo` 与 `check-demo.mjs` 通过。单 HTML 包含脚本/CSS/插画和准确 CSP 哈希，原生能力全部不可用，无模拟成功控制器。
- 浏览器实际回放1280×720、400×800、400×380：三导航、外观Tab、配色分组、设置搜索到独立灰色补全页。压缩视口仍可滚动；静态键盘 DOM 不存在。浏览器检查不作为 Android IME、下载、音频硬件或真实AI的验证。

本子任务没有运行 Gradle、ADB、手机或真实 provider 请求。主控统一运行 Android/native 编译、lint、仪器和 opt-in provider 验收，并记录最终结果。

新增 `ThemeGenerationClientTest` 七项覆盖严格 JSON 边界；新增 `ThemeProviderTest` 仅在 `themeProvider=true` 参数下使用已有 SecretStore Key 与合成“深海”意象，日志仅颜色数和耗时；新增 `PersonalLexiconTest` 覆盖300条反复suggest、外部删除/恢复/清空的缓存失效及私密/禁止学习门禁。测试源码存在不等于已运行，执行结果以主控最终记录为准。

## 真实设置工作区回放入口

`SettingsWorkspaceReplayTest#realWorkspacePreviewsAndNativeSaveAcknowledgements` 只有在 `meetingReplay=true` 时执行。它用 ActivityScenario 打开真实 MainActivity、真实 WebView 三资源与 WebMessageListener，不注入模拟 bridge、状态或候选。未启用并选择本包 IME 时明确失败；通过 Service 实际写入的预览宽高、原生 EditText 与真实 IME Insets 证明预览，不以 HTML 键盘替代。

一个真实 UI 用例包含：首页三导航和 app.css/app.js、四质感、分离/单手/悬浮、压缩视口六Tab无横向溢出、八色临时预览、无效八色拒绝保持旧预览、24套上限导致真实保存失败并保留八色草稿、收到真实成功ack后关闭与正式选中、离开外观释放临时标志、独立灰色补全设置子页。DOM操作只使用 hash、公开控件事件与真实 Jiayu.postMessage；不调用私有Vue状态或伪造原生状态。

测试使用 `.home-dashboard`、`.studio-tabs button`、`.texture-choice-{jelly,material,glass,lan}`、`.layout-options button > strong`、`.create-theme-actions button:first-child`、`.studio-subpage`、`.color-slot input:not([type=color])`、`.theme-choice.selected` 和 `[data-settings-page=completion]`。本测试备份恢复触及的 app prefs，禁用学习/云端/剪贴板采集，不改密钥、词库、模型文件或系统剪贴板，也不发起下载、AI和录音动作。

截图由 UiAutomation 保存到应用私有目录 `files/meeting-replay/`：`01-home.png`、`02-jelly.png`、`03-material.png`、`04-glass.png`、`05-lan.png`、`06-split.png`、`07-onehand.png`、`08-floating.png`、`09-custom8color-editor.png`、`10-custom8color-rejected.png`、`11-custom8color-saved.png`、`12-lowcontrast-editor.png`、`13-settings-completion.png`。全黑主题另验证八个原始 HEX 未被改写、App主文字对比度至少4.5、可继续打开并退出编辑器。`summary.json` 只含完成状态、截图列表、界面/键盘尺寸、对比度和验证布尔，不含输入、密钥、个人词条或截图外文本。此入口由主控单独编译运行并目检，新增源码本身不代表回放已通过。

真实截图目检发现：原本 `overflow:hidden` 的外壳仍可被 `scrollIntoView` 或输入焦点程序滚动，导致手机顶栏文字裁切、大屏侧栏品牌上移。外壳现改为不可程序滚动的 `overflow:clip`，只有命名内容窗格保留滚动；自定义编辑窗格明确占据剩余 flex 高度。回放在每张外观截图前核对顶栏、标题、六Tab及可见桌面品牌均完整留在视口，并断言所有外壳 `scrollTop=0`；另显式覆盖八色 `scrollIntoView`、名称输入聚焦与末项 HEX 输入聚焦。新增断言的手机/大屏设备结果由主控重跑记录。

后续手机强断言回放已由主控通过；大屏强断言暴露紧凑顶栏仍使用桌面44px按钮而顶栏只有38px。现紧凑轨道与顶栏均为38px，动作区和按钮统一32px，保留全部六Tab及可见性断言。截图不再依赖固定260ms等待：先确认连接/开场遮罩不可见，再等待真实 `WebView.postVisualStateCallback` 与 Android 绘制帧后调用 UiAutomation，避免 DOM 已切首页但像素仍停留连接页。此轮设备复测仍由主控执行。
