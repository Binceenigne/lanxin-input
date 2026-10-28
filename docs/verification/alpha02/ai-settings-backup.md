# AI 设置与选择性备份 · 2026-10-29

本记录仅覆盖设置页、原生桥接与 `.bset` 容器。Android/native 编译、SAF 模拟器读写和 Rime 实际词条迁移由本轮[AI 主控验收记录](../ai/README.md)补充；浏览器夹具不能证明这些原生能力，本轮没有操作手机。

## 设置契约

- 默认服务地址 `https://nl.easyclin.cn/v1`；当前版本模型固定 `deepseek-flash`，设置页只读显示，连接测试使用相同模型。
- `aiConsent` 和应用白名单 `aiApps` 继续作为联网门禁。密钥只通过原有 SecretStore 写入 Keystore 加密存储；页面仅获取“已配置”布尔值。
- `aiInline`、`aiInputMode`、`aiProofread`、`aiWake` 默认 false。`aiWakeWord` 默认“小蓝”，限 1–24 字符；文字唤醒不代表后台麦克风监听。
- `aiDelay` 为 200–2000 ms，默认 500；`aiLength` 为 20–300，默认 60；`aiVariants` 为 1–3，默认 3；`aiThinking` 为 disabled/low/medium/high，默认 low。导出尚未显式保存的设置时也使用该默认值。
- `aiScenarios` 为 JSON 字符串，精确包名映射到 reply/write/proofread/translate。微信和 QQ 默认 reply，其他应用默认 write；改变场景不会自动授予联网权限。
- 应用列表由 PackageManager 查询 MAIN/LAUNCHER 生成，名称、包名可搜索；已有允许名单和来源应用即使没有启动项也可显示。读取失败显示错误，保留手工包名入口。
- IME 可用 `MainActivity` 的 `page="ai"` / `page="backup"` intent extra 直接打开对应页面；可另附 `editorPackage`。重复启动通过 onNewIntent 的 navigation id 重新导航。

## `.bset` 文件

通过系统 CreateDocument/OpenDocument 选择位置。用户选择 settings、phrases、usage、dictionaries 四个分组；没有选择时操作禁用。恢复前明确说明覆盖规则，取消不会发送导入命令。

ZIP 只允许 `manifest.json` 和上述四个分组同名 `.json` 文件，最多五个条目；禁止目录、重复名和任何其他路径。压缩输入与解压总量均限 2 MiB，单个数据条目限 1 MiB，manifest 限 16 KiB。UTF-8 严格解码，清单记录格式版本、各条目字节数与 SHA-256；校验不代表来源签名。

各分组使用明确的键、类型、范围及数量白名单。设置包括键盘、工具、触感和 AI 行为偏好，排除 API 密钥、服务连接配置、云端授权、允许/排除应用、私密/学习/剪贴板权限。图片、音频、剪贴板和引擎模型不进入备份。恢复 settings 后明确关闭 aiConsent 并清空 aiApps；既有密钥仍保留在设备加密存储内，需要重新授权才能联网。

个人词库分组包含英文计数和官方 Rime TSV。Rime 固定为 modular_zh 用户词库，UTF-8 上限 512 KiB；不读取活跃 LevelDB 文件。旧版仅含英文计数的同版本包仍可恢复。中文按 Rime 规则合并，英文计数覆盖。全部文件先验证，再经 Rime 共用串行队列合并，成功后才写其他分组。成功的 Rime 导入同步 appliedLearningReset，避免先前待执行的重置删除导入内容。

这是分阶段校验与恢复，不是跨 Rime 与 SharedPreferences 的完整事务。格式、校验和或词条预验证失败时不会开始写入。若底层存储故障导致部分合并，界面明确提示可能已合并，其他分组不继续恢复；不承诺故障回滚。

## 实际验证

- `npm.cmd --prefix frontend run test`：11 项通过，包括应用默认场景、场景独立保存、无效包名/通配符和离线默认契约。
- `npm.cmd --prefix frontend run build`：vue-tsc 与 Vite 生产构建成功，退出码 0；生成固定本地三文件。
- `npm.cmd --prefix frontend run check:assets`：通过本地资源、CSP、预编译 Vue 和存储边界检查。
- `git diff --check`：本子任务文件无空白错误。
- 浏览器 QA 使用单独的本地模拟桥接，未调用真实 AI、Android 授权或系统文件选择器。在 360 × 800 视口下，文档宽度 345 与可用视口宽度 345 一致，无横向溢出。测试微信允许开关发送精确 aiApps，翻译场景发送对应 aiScenarios JSON；QQ 保持回复，写作应用保持写作。
- 取消所有备份分组后导入/导出禁用；仅选常用语时发送 `exportBundle` 与 `groups:["phrases"]`；取消恢复对话框未发送 importBundle。浏览器 error/warn 记录为空。
- 新增 `PreferenceBundleTest` 8 项 Android instrumentation 用例，覆盖安全字段往返、选择性恢复、Rime TSV 往返、损坏校验和、路径/未知条目、大小界限、非法/秘密设置及畸形 Rime 阻止全部偏好写入。子任务本身未运行 Gradle；整合后的主控已完成 Android 构建、这些测试及真实 SAF 导出/恢复，详见上方主控报告。

下图均为带测试应用名称的浏览器夹具，非 Android 实机证据：

![AI 应用授权与场景浏览器测试](screenshots/ai-settings-browser-qa.png)

![备份分组选取浏览器测试](screenshots/backup-settings-browser-qa.png)
