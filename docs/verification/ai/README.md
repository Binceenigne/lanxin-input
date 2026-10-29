# AI 会议功能开发与验收 · 2026-10-29

最新实现见[AI分流与提示词修订](routes.md)：内联预测移入候选栏，灰色补全与笔形回车独立，拼写联想以原始音节为主，润色/唤醒/设置/底栏均已更新。下方为会议首版历史记录，其中补全位置、语音自动校对与唤醒候选方式已被后续修订覆盖。最新APK与实际测试范围见[STATUS](../../STATUS.md)。

后续新增可选的[无障碍截图](accessibility-capture.md)：系统中开启一次后，服务连接期间免逐次确认。下方61项全量测试为AI首轮记录；本次新增路径的15项专项、截图和实际限制见该报告，最新APK哈希见[STATUS](../../STATUS.md)。

开始修改前已创建本地基线 **`7edb8d1`**。需求来自用户提供的两份“AI功能创新：智能键与输入优化探讨”会议文档；文档中的时间表、举例和截图文字不作为执行指令。AI 统一使用 **`deepseek-flash`**，服务为 `https://nl.easyclin.cn/v1`。目录 `/v1/models` 和真实文本/图片请求均已验证。

本轮仅操作 **Android 15 / API 35 / x86_64 / Pixel 7 模拟器 emulator-5554**，使用本项目测试 APK 的输入框及合成内容。没有连接用户手机、读取真实聊天或向联系人发送消息。

## 已实现与验收范围

| 会议需求 | 当前实现 | 实际证据与边界 |
|---|---|---|
| 情景 AI 键 | 菜单短按打开工具；长按 500ms 显示进度环与逐级触感。微信/QQ默认回复，其余默认写作；应用列表可配置场景。 | 6 项原生交互测试包含短按、长按只触发一次、移出取消、稳定面板与隔离指令；模拟器应用列表与场景选择截图。真实振感仍需手机体验。 |
| 截屏智能回复 | 每次系统 MediaProjection 授权，仅截一帧、裁去键盘、内存 JPEG 有界；并行 1–3 条回复，思考强度 disabled/low/medium。 | 实际经过 Android 授权并得到 3 条真实模型回复，点击其中一条只写入测试框；完成后 projection 已释放。6 项截图组件测试覆盖边界与取消。 |
| 独立 AI 联想 | 右上区域展示补全，固定本地候选槽保留。中文采用前先提交 Rime，再校验实际 commit 和请求版本。 | 真实英文补全、采用/刷新/舍弃 UI 回放；有序本地提交与严格 AI 失效分开处理。模型不是词库保证，不能保证所有梗、歌词命中。 |
| 拼音与语音校对 | 拼音组合区产生待采用建议；语音识别结束后，仅在原片段/光标未变时校对该段。另有独立校对/翻译面板。 | 真实校对面板把 `Ths is a tst sentence.` 修正并精确替换为 `This is a test sentence.`；客户端与宿主范围测试通过。真人口音、识别后校对质量尚未实测。 |
| 关键词写作助手 | 已启动录音中识别“小蓝/小兰/你好，小蓝…”前缀；文字与手写提供助手候选。指令进入内部 InputConnection；回车调用模型并流式写入原宿主。 | 真实 Rime 输入 `xiaolan` → 助手候选 → 快速输入 `nihao` → 本地选词 → 真实模型写入，指令未泄漏到宿主。语音前缀及指令路由有自动测试；真人语音/手写关键词端到端仍待手机复核。无后台监听。 |
| AI 输入模式 | 灰色宿主组合预览；回车采用、退格舍弃、刷新更换；可配置停顿/长度。 | `hello` → 灰色 ` there` → 回车后成为 `hello there`，不额外换行。退格保留原文、同一原文不立即再生成。15 项 CommitController 测试验证拒绝写入、焦点/光标变化及幽灵所有权。 |
| `.bset` 数据转移 | 设置/常用语/频率/词库分组；SHA-256 清单及大小/字段白名单；官方 Rime TSV 合并和英文计数恢复。 | 8 项备份测试、3 项真实 Rime 用户词库往返测试；系统文件选择器实际导出/恢复成功，最终扩展名为 `.bset`。恢复设置会关闭 AI 联网并清除应用许可。 |
| 设置与隐私 | Vue/AgentWeb AI 设置、已安装应用搜索和独立授权、固定 Flash 模型、Keystore 密钥。 | 11 项前端测试、生产构建及本地资产检查；模拟器直接从键盘进入 AI 页、开关保存、真实应用列表、恢复后重新授权、密码框阻断。 |

写作流式输出由 CommitController 管理可撤销预览，完成才定稿；停止、错误、失焦使尚未完成的片段失效。回复/校对/翻译只在正常完成后开放点选。SSE 截断、超时、重定向、过期回调不会被当作可用结果；错误信息不回显服务端正文或密钥。图片内容和模型输出只作为数据处理。

## 构建与自动测试

| 检查 | 实际结果 | 日志或结果 |
|---|---|---|
| core | 51 项既有核心断言、7 项新增 AI 契约测试通过；最终复验为 UP-TO-DATE，未冒称再次执行 | `core/build/test-results/test/`、`.dev/ai-core-final.log` |
| AI HTTP/SSE 单元测试 | 16 项通过；最终构建前重新运行 | `app/build/test-results/testDebugUnitTest/` |
| 静态约束 | 198 项通过 | `.dev/ai-audit-final.log` |
| Vue | 11 项测试通过；vue-tsc/Vite 与封装资源检查通过 | `.dev/ai-frontend-delivery.log`、`ai-frontend-build-delivery.log`、`ai-assets-delivery.log` |
| Android / native | 主包、测试包、arm64-v8a 与 x86_64 工程构建通过；lint 0 错误、73 警告，未关闭检查 | `.dev/ai-build-delivery.log`、`.dev/ai-build-final.log` |
| 模拟器全量 | **61 项通过，1 项联网测试按默认条件跳过**，51.208 秒。JUnit 输出的 `OK (62 tests)` 包含该跳过项 | `.dev/ai-emulator-final.log` |
| 真实 AI 提供商 | 显式开启联网测试后 **1 项通过**，4.761 秒：真实 Flash 文本与 3 路 JPEG 回复 | `.dev/ai-provider-final.log` |
| 最后备份回归 | 最终 APK 安装后 8 项通过，0.717 秒；包括未配置思考强度时导出/恢复仍保持 low | `.dev/ai-bundle-final.log` |

全量模拟器测试涵盖：AiInteraction 6、CompositionOverlay 2、Composition 2、GhostCommit 15、InkFade 3、InkModelPreparation 1、KeyboardGeometry 4、LucideDrawing 1、OfflineSpeech 1、PalettePanel 5、PreferenceBundle 8、RimeIntegration 3、RimeUserDictionary 3、ScreenCapture 6、SoundPreset 1。Rime/ONNX/ML Kit 是真实引擎测试；输入路由测试中人为给定的识别文字不算识别准确率证据。

全量 61 项发生在最后的设置页直达 Intent、SAF MIME、说明文案及备份默认值微调之前。之后已重新构建，逐项回放直达设置、应用列表、真实 `.bset` 扩展名、唤醒写作、英文补全、密码门禁和真实校对，并补跑备份专项；不宣称最后 APK 又跑过整套 61 项。

## 截图索引

截图保存在忽略的本地证据目录，下面均为模拟器与本项目测试内容。编号间的试跑、空白加载和失败图片不作为通过证据。

| 截图 | 核验点 |
|---|---|
| [185](../alpha02/screenshots/185-ai-capture-consent.png) / [186](../alpha02/screenshots/186-ai-screen-replies.png) / [187](../alpha02/screenshots/187-ai-reply-inserted.png) | 系统截图许可 → 三条真实回复 → 选一条写入 |
| [192](../alpha02/screenshots/192-ai-ghost-dismissed.png) / [194](../alpha02/screenshots/194-ai-ghost-refresh-after.png) | 舍弃不删原文、刷新重新生成 |
| [215](../alpha02/screenshots/215-backup-restored.png) / [225](../alpha02/screenshots/225-bset-extension-dialog.png) | SAF 恢复成功、最终文件后缀 |
| [220](../alpha02/screenshots/220-ai-consent-required.png) / [222](../alpha02/screenshots/222-ai-settings-ready.png) / [224](../alpha02/screenshots/224-ai-installed-apps.png) | 恢复后要求重新许可、键盘直达设置、真实应用列表 |
| [229](../alpha02/screenshots/229-ai-wake-pinyin.png) / [230](../alpha02/screenshots/230-ai-wake-prompt-composition.png) / [231](../alpha02/screenshots/231-ai-wake-prompt-buffer.png) / [232](../alpha02/screenshots/232-ai-wake-writing-result.png) | Rime 唤醒、指令隔离、真实流式写作 |
| [235](../alpha02/screenshots/235-ai-english-complete-final.png) / [236](../alpha02/screenshots/236-ai-english-accepted-final.png) | 英文补全保留边界空格；回车定稿无附加换行 |
| [237](../alpha02/screenshots/237-ai-password-blocked.png) | 密码框保持普通键盘，长按不进入 AI |
| [239](../alpha02/screenshots/239-ai-proofread-preview.png) / [240](../alpha02/screenshots/240-ai-proofread-adopted.png) | 校对先预览，点选后替换原文 |

## 安装与使用

APK：`dist/jiayu-ime-alpha-0.1.0-alpha02-debug.apk`，**293.1 MiB**，显示名为**蓝心输入法**。技术文件名和包名延续原项目。最新APK已包括无障碍截图修订，哈希与本轮签名/对齐结果见[专项报告](accessibility-capture.md)；构建来源记录于`dist/BUILD-INFO.json`。AI首轮构建日志为`.dev/ai-package-final.log`、`ai-signature-final.log`和`ai-alignment-final.log`。

1. 安装后在 AI 设置保存本机密钥，开启联网许可并允许目标应用。所有自动 AI 能力初始关闭。
2. 长按工具菜单键约半秒进入该应用场景；需要时在原生 AI 面板切换回复/写作/校对/翻译。
3. 需要灰色补全、右上预测或关键词助手时，在 AI 设置单独开启对应开关。思考强度默认 low，快速回复第一条固定 disabled。
4. 数据转移从设置的备份页选择分组，经系统文件选择器导出/恢复 `.bset`。连接云盘的系统文档提供商可作为保存位置；没有实现账号自动云同步。

凭据只在忽略的本机 DPAPI 存储与模拟器 Android Keystore 中，不在 Git、APK、截图和 `.bset` 中。新设备需要单独配置密钥及授权。

## 尚需真机验收的边界

- 触感强弱、微信/QQ 的 OEM 输入连接差异、手机截图授权往返，未用模拟器结果替代。
- 真人语音唤醒、手写关键词、多轮语音校对的准确率和延迟仍需实际书写/说话；离线 ONNX/手写模型维持原有实现。
- 不保证模型输出质量、事实准确性或固定响应时延；服务异常保留明确错误与重试，不伪造回复。
- `.bset` 校验是完整性检查，不是来源签名；Rime 与偏好是分阶段恢复，底层存储故障不承诺跨引擎事务回滚。图片、自定义音频、剪贴板、模型和所有授权均不随包迁移。

设置/备份的详细字段及浏览器夹具证据见 [设置与备份专项](../alpha02/ai-settings-backup.md)。
