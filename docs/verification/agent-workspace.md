# 小蓝通用助手与双端 Agent

基线：`9340a52`（Beta4 文档），生产基线 `f064c04`；开发分支 `codex/agent-workspace`。交付版本 `1.1.0-beta5 / 10105`，生产源 `86196cd704bf0270cf5688a4491a677d74e9e501`。本文区分实现、固定夹具和真实服务验证，不将浏览器桥接画面作为 Android 设备能力证明。

## 本轮实现

1. **语音小蓝**：保留既有唤醒识别与语音等待页，改走通用助手提示和共享 Chat 工具协议。写作保持书写者人称、只给正文；解释与交流直接回答。可按需搜索，沿用高思考和宽输出预算，通过 CommitController 实时输入；停止保留已写正文。文本关键词规则不变。
2. **快速关键词扩词**：词库页独立入口，输入要求后做单领域拓词；可搜索资料。与已校验的基础、外部、个人词库及完整片段去重，沿用真实读音校验和个人词库来源。未就绪或未知读音不会伪造。原周期整理与报告保留。
3. **App Agent**：第二屏为小蓝，与首页和设置共用框架。提供网络搜索、设置搜索与受限调整/记录撤回、演示模态、写词、万象主题及主模型/语音模型独立配置卡片。主题可只保存或保存并应用，并支持继续对话微调。密钥在私密表单交给原生加密与真实连接测试，不进入模型消息、轨迹或会话。
4. **原生键盘 Agent**：全部工具页独立“小蓝”入口，可绑定工具栏。使用现有顶部本地指令编辑器，保留原宿主光标；正文、真实服务返回的思考与工具轨迹在原生面板显示。工具仅搜索、当前框写入、设置入口和屏幕读取。截图沿用系统审批/无障碍通道并先收至工具栏，顶部指令栏也隐藏；返回后核对原位置才发送或写入。无交互式业务卡片。
5. **会话与边界**：App、键盘与快速拓词分开保留进程内会话；不写会话数据库、备份或日志。导航不清记录；新对话清空并退役旧回调。离开前台会停止进行中的请求，已产生的设置/词库/配色不因清空对话而回滚。语音每次独立一轮。请求历史有长度界限，界面仍保留当前会话。
6. **页面与组件**：外观移入设置独立一栏，原有外观预览和隐藏约束保留。按用户指定顺序读取 Beautiful UI Vue 的 SKILL 和 registry，逐项读 usage/props/dependencies 后经 sourceUrl 复制 PromptBar、ThinkingState、ApprovalCard。按 suggestedFileName 放到 `frontend/src/components/beautiful/`；保留 Vue 3/scoped styles/无障碍与减弱动画，移除上游示例数据和演示计时器，接真实 props/events 与动态配色。无新增依赖、未安装组件包、未使用 `npm run ui`。MIT 许可和原始源码摘要见 `frontend/licenses/beautiful-ui-*`。

## 工程边界

- 不改变 Rime 解码器、队列调度、候选快路径或 CommitController 的失效语义；Agent 不逐键触发。
- 仍需总联网与当前应用授权，敏感字段和私密模式拒绝；模型没有任意 HTTP、shell、密钥读出或权限开关工具。
- 搜索使用真实公开 RSS 结果，固定 HTTPS 搜索站点、超时/体积上限，返回真实来源；没有可用来源时明确失败。公开源在不同网络中可能不可达。
- Chat 工具调用需供应商实际支持；不以普通 Chat 连通测试代替工具能力保证。屏幕图像也需要当前模型支持，失败不伪装为读屏成功。
- 配色走原有严格八色校验；设置只暴露有类型/范围的安全清单，互斥设置仍由原生校验。词表扫描和写入在独立 worker，不共用输入解码队列。

## 验证记录

执行顺序为静态／Core／App JVM／前端检查，再实际构建主包、测试包及双 ABI 任务，最后模拟器、真实供应商固定场景和新旧性能对照。命令由 `tools/dev.ps1` 设置本地工具环境；原始记录在本机 `D:/CodexRuntime/lanxin-agent-20261104`，可随仓库检查的去尾空格副本见 [agent-workspace](agent-workspace/)。

| 检查 | 最终结果与范围 |
| --- | --- |
| `python tools/audit_project.py` | 320 条静态断言通过；[日志](agent-workspace/static-shipping.txt) |
| `python tools/gradle.py --offline :core:test :app:testDebugUnitTest --console=plain` | Core 236、App 238，0 失败／错误／跳过；[计数](agent-workspace/checks.json)。最终构建复用仍有效的测试结果 |
| 前端 `npm test`、`npm run build`、`npm run check:assets` | 94 项通过；Vue TypeScript、Vite 与 CSP／资产检查通过；[测试](agent-workspace/frontend-shipping.txt)、[构建](agent-workspace/frontend-shipping-build.txt)、[资产](agent-workspace/assets-shipping.txt) |
| `python tools/gradle.py --offline :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --console=plain` | 实际主／测试 APK 与双 ABI 原生任务通过；本轮未改 C++，复用编译产物。Lint 0 错误／178 警告；[构建](agent-workspace/build-shipping.txt) |
| Android 15 API 35 x86_64 模拟器原生专项 | 89 项中 88 通过、1 个旧供应商条件用例未启用、0 失败。包含 Agent 会话／工具／面板、语音唤醒、截图、AI 撤销与键距背景；[日志](agent-workspace/native-shipping.txt) |
| 真实供应商 Agent 测试 | 显式启用 1 项、4 个合成请求全部通过；[日志](agent-workspace/provider-shipping.txt)、[不含正文／密钥的元数据](agent-workspace/agent-provider-results.json) |
| 编译后 Vue 浏览器桥接检查 | 360×740、320×540、740×360；配置卡片、输入栏、快速扩词、设置／外观导航、会话保留与新对话。无横向溢出，输入栏在可见区，控制台错误 0。使用显式合成桥接，不能作为 Android MainActivity 或实体手机证据 |
| 原生面板布局 | 320／640dp 的真实 AgentPanel 绘制、展开与操作通过；下方图像由原生 View 使用固定合成文字绘制，不是实体设备聊天截图 |

原生专项实际验证了真实 Chat／SSE 解析、多工具回传、下一轮上下文、迟到回调退役、敏感字段不发请求、调整记录及撤回防覆盖、已校验词库去重与持久写词。工具页入口、原生指令不写宿主、受控宿主写入恰好一次、切换面板退役旧写作草稿、截图收起与恢复、语音首段在 EOF 之前写入和停止后的所有权也已覆盖。HTTP 流和截图生命周期的部分用例使用本地协议夹具，不将其称为真实模型语义或系统授权验收。

真实请求使用本机私密配置中的 `deepseek-v4.1-flash`，仅发送固定测试内容：第一人称雨天短文、幂等性解释、创作受挫的单轮交流、查询 Android 手写笔压力接口。耗时分别 2277／1343／1888／10430ms；四例均未检测到助手套话开头结尾，写作例验证保留“我”。检索例完成 8 次真实工具调用，回答包含 HTTPS 来源。一次测试不能保证开放问题永远没有套话，也不能代表其他模型的工具或图片能力。检索结果在 App 合并成一个去重来源卡，模型若继续搜索仍会显示真实轨迹，受轮数与工具数上限保护。

![320dp 原生面板固定合成内容](agent-workspace/agent-native-320.png)

### 性能对照与异常保留

使用真实触屏事件、真实已校验 Rime 词库、512 条固定学习词、96 个字母加中途标记键，共 97 键一轮；请求间隔 10ms、解码 cadence 0。每份记录含长串声母和自然拼音各 3 轮。这个极端夹具测量控件处理与候选回调，不能换算为物理刷新率或日常准确率。

早期 Beta4 的 6 轮与两份 Beta5 的 12 轮中，控件回显 p95 组中位数分别 5.59–5.82ms／6.09–6.11ms，请求到回显分别 6.96–6.99ms／6.87–6.96ms。最终包的一次复测却升至 15.66–16.85ms／16.63–18.92ms；没有丢弃这组异常或直接用早期数字声称最终包无退化。

为排除测试 APK 与顺序影响，安装原 Beta4 测试包，交替执行 **Beta4 → Beta5 → Beta5 → Beta4**，使用最终生产包且两版各 12 轮，再恢复 Beta5。同一较慢环境的结果如下，均为各轮 p95 的中位数，单位 ms：

| 指标 | Beta4 长串声母 | Beta5 长串声母 | Beta4 自然拼音 | Beta5 自然拼音 |
| --- | ---: | ---: | ---: | ---: |
| 控件回显 | 16.482 | 16.590 | 16.594 | 17.580 |
| 请求到控件回显 | 17.133 | 17.596 | 18.753 | 20.287 |
| 原生候选回调 | 188.506 | 182.966 | 39.619 | 42.843 |
| 单批原生 CPU | 96.720 | 96.404 | 10.083 | 10.192 |

两版原生 CPU 与控件耗时均随环境一起变慢，且两 ABI 原生库字节一致；这支持“存在公共环境波动”，不足以把所有绝对增长确定归因于某个宿主进程。本轮没有发现新增的数量级回显退化；自然拼音仍有约 1ms 控件差异、1.5ms 请求差异，不能保证真机无差异。对照中的最大请求到回显为旧版 284.55ms／新版 269.51ms，长串候选回调仍明显慢于即时回显，不宣称解决所有长尾。

Agent 按需初始化且不逐键请求，没有改解码器、队列频率或词频排序。未用降频掩盖回归。完整摘要包含早期、最终异常与交替记录，见 [performance-reconciled.json](agent-workspace/performance-reconciled.json)；原始日志和四份交替 JSON 同目录保留。

复现参数：

```powershell
. .\tools\dev.ps1
& .dev/android-sdk/platform-tools/adb.exe -s emulator-5556 shell am instrument -w -r `
  -e class me.djyx.modularime.BurstInputPerformanceTest `
  -e benchmarkBurst true -e burstRoute screen -e burstTouch true `
  -e burstRounds 3 -e burstLength 96 -e burstPace 10 `
  -e burstLearnedWords 512 -e burstCadence 0 `
  me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner
```

### 失败与修正

- 首轮协议夹具揭示响应仅在 Body 设置 Content-Type 时流式判定错误，已补充响应体类型检查；[首轮失败](agent-workspace/native-session-first.txt)，最终整批通过。
- 语音通用助手复用既有宽输出预算；旧断言仍按固定写作预算比较，已校正并检查真实 SSE 在结束前写入，未以假流式代替。
- 目录需显式登记外观分组，工具栏白名单需保留 Agent；截图时额外隐藏顶部问题栏。切换面板退役旧指令，避免 Agent 完成后留下旧写作入口；真实搜索卡做 URL 去重合并。
- 首轮 Ctrl+Z 失败在原 Beta4 加原测试包中同样出现，窗口状态为 SystemUI ANR 占焦。重启模拟器、等待测试编辑器真实获得窗口焦点后原 Beta4 恢复，当前整批通过；[旧包失败](agent-workspace/ctrlz-beta4-original-test.txt)、[焦点](agent-workspace/window-anr-summary.txt)、[旧包恢复](agent-workspace/ctrlz-beta4-recovered.txt)。
- Windows QEMU 启动 Android 设置 WebView 时发生宿主访问冲突。本轮使用原生测试 Activity 和独立浏览器的编译资产验证；没有将后者算为完整 Android App 通过。

## 需要重点实测

1. **入口与会话**：App 第二屏和键盘全部工具进入小蓝；分别来回导航、再次打开、停止和新对话，检查历史保留与新对话清空。上下工具栏均可绑定“小蓝”，全工具页不重复。
2. **语音通用助手**：分别说“小蓝，帮我写一篇……，语气……”“解释一下……”“我最近……”；确认直接得到正文／回答，写文章没有助手开头结尾，语音页显示思考／写入，停止不会继续追加。
3. **原宿主光标与截图**：在真实聊天 App 的中间位置输入指令，再要求写入；权限弹窗和无障碍两条截图通道检查先收键盘、恢复后原位置不变。手动改选区、切换应用或停止时，旧结果不能写到新位置。使用支持图片的模型另测读屏语义。
4. **业务卡片**：调整一项安全设置后撤回，再手动更改后尝试旧撤回；主题连续微调、只保存和保存并应用；分别填写主模型／语音独立配置并查看真实连接结果，确认密钥不出现在聊天或工具轨迹。
5. **快速扩词**：词库 → 快速关键词扩词，给一个专业方向；检查实际新增／重复／待补读音数量及切换输入法、重启后的个人词条。周期整理仍可使用。
6. **小屏与大屏**：横竖屏、系统大字体、原生键盘多轮长回答、展开轨迹和五行指令；检查底部输入与新对话／停止均可见。App 的模型、主题卡片在真实 WebView 中仍需重点浏览。
7. **性能和隐私**：连续长拼音输入、选择前半个音节、快速退格和联想点按；Agent 启用前后比较跟手。关闭网络、未授权应用、密码／私密字段时不应联网或写入；搜索网络不可用时显示真实失败。

本轮依用户要求只做本地测试，未新增实体手机／平板、真实麦克风识别准确率、物理笔触感或各家模型全面验收。现有系统截图权限与无障碍受 ROM 限制，真实模型图片读屏还需单独实测。

## 交付收据

本地包：[lanxin-ime-beta-1.1.0-beta5-debug.apk](../../dist/lanxin-ime-beta-1.1.0-beta5-debug.apk)，104478617 字节，SHA-256 `0d0b297981fff465b1e0de875f30c370a90a98bd85065e286413c40691cb97a9`。与 Beta4 同签，v2 签名、16KB ZIP 对齐及安装后摘要一致；双 ABI 原生库与 Beta4 相同。[机器收据](agent-workspace/artifact-final.json)、[签名](agent-workspace/signature-final.txt)、[对齐](agent-workspace/alignment-summary.txt)。

主程序与 `86196cd` 一致；构建时工作树含既有宣传文档、视频等其他任务编辑，故收据 `sourceDirty=true`，这些不进入本轮生产提交。旧 Beta4 保留；main 与 Beta1 标签未移动，本轮未推送远程。APK、私密内测资源、模型、SDK 与签名私钥不提交仓库。
