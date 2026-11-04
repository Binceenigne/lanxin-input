# Beta9 小蓝当前轮预览与表单实验

2026-11-05。基线 `786d99c`（Beta8），分支 `codex/agent-form-transcript`，版本 `1.1.0-beta9` / 10109。按确认的交互实现原生键盘小蓝的三种阅读状态，同时完成此前要求的表单读取／填写实验。没有改动 Rime 解码器、词频、快速输入队列或解码频率。

## 本轮交互

| 状态 | 内容与操作 |
| --- | --- |
| 首次打开 | 直接显示快捷输入栏；无对话时不占用空白回答区。 |
| 收起 | 28dp 单行状态条，显示已回答、思考中、搜索或写入状态，点按恢复。 |
| 边输入边看 | 当前问题一行、最新一轮回答固定高度、快捷输入栏；上一轮问题折叠成一行入口。正文只在区域内部滚动。 |
| 专注阅读 | 全部对话替换按键区，输入栏保留在底部；点输入栏回到按键，完整历史不清除。大屏正文列宽不超过780dp。 |

- 小屏可用高度低于660dp时默认收起，展开直接进入完整阅读，避免回答、输入栏和按键互相挤压。横屏短窗口进一步收紧预览。
- 生成不增加预览高度。向上翻阅即停止自动追尾，显示“查看新内容”；点按再回到底部。Markdown 后台渲染完成也遵守这一状态。
- 正文、工具回执按实际发生顺序交错；工具默认一行图标和结果，点开看细节；思考过程默认折叠。重复的供应商工具调用ID按对话轮次隔离，不合并到前一轮。
- “停止”只在运行时出现，“新对话”放进更多菜单。完成后提供“写入／复制／更多”；已通过工具写入时改为“已写入 · 撤销”，没有有效撤销时不再提供重复写入。
- 关闭、重开、阅读切换保留草稿、选区和两种阅读位置。会话与呈现状态仅在进程内存保存；进程死亡不会恢复历史。只有“新对话”主动清空本轮状态。
- App 保留完整对话，沿用紧凑正文、思考和工具回执。思考入口使用“不思考／轻思考／深度思考／最高思考”，仅显示供应商确实支持的层级；未知模型诚实显示“跟随模型”。

修正了 `AssistantDraft` 持有旧 Editable 的问题：恢复草稿调用 `setText` 后，提交连接仍读取当前可见编辑对象。面板以会话 revision 更新，避免每个流式回调序列化整份历史；没有在普通打字路径创建表单查询或新 AI 客户端。

## 表单能力的真实边界

IME 的 `InputConnection` 面向当前服务的编辑器，不是任意页面 HTML / DOM 的读取权限，见 [InputConnection](https://developer.android.com/reference/android/view/inputmethod/InputConnection) 和 [EditorInfo](https://developer.android.com/reference/android/view/inputmethod/EditorInfo)。Android 的 AutofillService 是另一种独立角色，参见 [Autofill 服务](https://developer.android.com/identity/autofill/autofill-services)；本轮没有接管密码管理器或实现系统自动填充服务。

本轮在设置 → AI助手下增加单独的“表单辅助（实验）”系统授权入口。它与现有截图服务分开，默认关闭，无被动事件采集、按键监听、后台历史记录或自动提交动作。原有按应用 AI 同意、默认关闭联网及输入隐私门禁保留。

键盘 Agent 新增两个工具：

1. `read_form`：按需读取当前宿主应用可访问的可见文本字段标签、边界、是否有值和短期字段ID；不提供HTML源码，不把已有值发给模型。
2. `fill_form_field`：用用户已提供的资料填写一个字段。无障碍只聚焦字段；确认真实输入连接和隐私属性后，文本仍由 `CommitController` 精确写入。已有内容默认拒绝覆盖，需明确替换参数。

树遍历在线程内有界执行：最多512个节点、28层、32个字段；快照只存内存、两分钟过期。每次聚焦前后重查包名、窗口、节点、标签、类型、值、授权与任务代次。密码、数值、验证码、支付／密钥及浏览器地址栏拒绝读取／填写；不提供提交、任意点击或手势工具。页面标签作为不可信资料处理，不作为指令执行。

Chromium 的无障碍树可能异步出现，显式读取空树时最多重试4次、间隔150ms，共用节点预算。部分虚拟字段的 inputType 为0，仅返回元数据，聚焦后必须用真实 EditorInfo 再过隐私检查；未通过就不读取值、不写入。参见 [AccessibilityService](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService)、[AccessibilityNodeInfo](https://developer.android.com/reference/android/view/accessibility/AccessibilityNodeInfo) 及 [Chromium无障碍实现](https://chromium.googlesource.com/chromium/src.git/+/383c31210baee66a3e2a4cb890057f2768082113/content/public/android/java/src/org/chromium/content/browser/accessibility/WebContentsAccessibilityImpl.java)。

这不是任意表单通用自动填写：自绘字段、未暴露的网页节点、非文本控件、下拉框、勾选、日期、支付与自动提交均不在本轮范围内。未认证实体Edge、厂商ROM或真实资料的语义匹配正确率。

## 实际验证

专用本地模拟器 `emulator-5562`，Android15 / API35、x86_64。大屏2160×1350 / 240dpi；小屏窗口另调为1080×1920 / 480dpi（360×640dp）。未操作用户实体手机或其他任务的模拟器。

- Core **268**、App **242** JVM测试，前端 **99** 测试、TypeScript / Vite和本地资产 / CSP检查通过；**335** 静态断言通过。
- 实际 Android 主APK、测试APK及lint编译通过；lint **0错误 / 191警告**。不是语法解析代替编译。
- 最终34项原生测试中 **32通过、2个显式条件未启用**：真实公开搜索网络用例、设置WebView全流程回放。未把跳过算通过。
- 真实 Activity + IME 窗口验证首次打开、流式中固定高度、收起／阅读／回按键、停止自动追尾、草稿及选区恢复、明确写入和严格撤销、关闭重开、更多菜单新对话。
- 另在360×640dp运行同一真实窗口全链路 **1项通过**，验证小屏默认收起、展开阅读和返回按键；完成后恢复大屏配置。见[小屏回放](agent-form-interaction/phone-window.txt)。
- 原生表单与真实离线 Chromium 虚拟字段验证读取、聚焦、真实 InputConnection 写入；密码和数字字段保持空，提交次数为0。陈旧快照、外部修改、已有内容和授权撤销均拒绝覆盖。
- 真实 Agent 工具循环经由固定 mock HTTP供应商返回合成指令，完成读取表单→填写姓名→切换字段→填写邮箱→结束；跨字段未误取消会话。模拟的仅是模型回复和虚构资料，Android无障碍、窗口生命周期、编辑器和 CommitController 是实际执行。
- App四个浏览器视口检查使用实际编译Vue资产和合成原生桥，未出现横向溢出；这与Android完整设置页回放、真实供应商语义验收分开记录。

记录：[Android构建](agent-form-interaction/build-shipping.txt)、[最终原生](agent-form-interaction/native-shipping.txt)、[静态](agent-form-interaction/static-shipping.txt)、[前端](agent-form-interaction/frontend-final.txt)、[资产](agent-form-interaction/frontend-final-build.txt)。

### 失败迭代

初次编译包含一个测试的可空Editable调用错误，修正后实际编译通过。早期窗口夹具遇到APK替换后旧无障碍绑定、未恢复真实编辑器焦点、字段被系统栏遮挡；夹具显式重绑定、在窗口聚焦后建立输入连接并应用系统Insets。

真实Chromium首次读取空树及 inputType=0 的现象导致初始表单测试失败；以有界重试和聚焦后真实编辑器检查修复，未假造字段或取消隐私门禁。恢复草稿后的模型请求未开始，定位到生产代码持有旧Editable，已增加回归。工具写入与撤销状态签名曾相碰，改为明确字段；不同轮重复调用ID新增独立回归。

向上滚动测试曾将长答案替换为一行、导致整份内容可见而误期望新内容入口，改为真实流式追加。最后一次原生跑批中，固定revision夹具由空状态直接替换成对话却未发新版本，修正为真实会话的递增规则后重新完成整批。原始失败保留在证据目录，不计作通过。

## 快输对照

在同一模拟器依次安装Beta8／Beta9，同一测试APK派发真实原生字键DOWN/UP；97字符自然句和长声母串、每键10ms、各三轮，开启完整本地英文／表情检索，实际解码间隔 **0ms**。本次空个人词／拼写偏好库，不冒充大词库压力测试。所有输入精确回读一致，六个原生 `.so` 与Beta8逐文件一致。

| 指标（每类三轮中位数） | Beta8 | Beta9 |
| --- | ---: | ---: |
| 自然句音节控件回显p95 | 7.47ms | 7.36ms |
| 自然句末键候选可用 | 18.49ms | 12.80ms |
| 长声母音节控件回显p95 | 7.85ms | 8.69ms |
| 长声母末键候选可用 | 104.89ms | 113.28ms |
| 自然句原生CPU总时长 | 378.60ms | 383.94ms |
| 长声母原生CPU总时长 | 1216.67ms | 1257.15ms |

自然句基本持平，长声母本批回显增加0.84ms、末键候选增加8.39ms，原生长尾仍在；轮数有限且主机存在共享负载，不能据此宣称零回归或解码加速。本轮没有通过等待整组候选或降频换取视觉稳定。这里测量控件和候选可用时间，不是物理屏幕帧率或实体设备延迟。

[新旧完整记录](agent-form-interaction/performance.json)、[摘要](agent-form-interaction/performance-summary.json)、[原生库一致性](agent-form-interaction/native-libraries.json)。最后恢复安装Beta9。

## 画面

以下为真实 Activity + 原生 IME 窗口，文本为固定合成验收内容，不是实网模型回答。App图另为实际Vue资产的隔离夹具。

![首次打开直接输入](agent-form-interaction/agent-live-empty.png)

![当前轮固定预览](agent-form-interaction/agent-live-preview.png)

![完整阅读](agent-form-interaction/agent-live-focus.png)

![单行收起](agent-form-interaction/agent-live-collapsed.png)

![小屏收起与输入](agent-form-interaction/agent-live-collapsed-phone.png)

![App紧凑时序工具记录，320px隔离夹具](agent-form-interaction/chat-320x640.png)

## 依赖与交付

按指定流程读取 [Beautiful UI远程SKILL](https://tycoding.github.io/beautiful-ui-vue/agent/SKILL.md)、[组件清单](https://tycoding.github.io/beautiful-ui-vue/agent/component-registry.json) 和 ToolChips源码，沿用项目已复制的MIT组件并适配当前配色；未安装Beautiful UI包或新依赖，没有调用 `npm run ui`。

生产源提交 `9662f26`。交付 [Beta9 APK](../../dist/lanxin-ime-beta-1.1.0-beta9-debug.apk)，105283718字节（100.4MiB），SHA-256 `1c9a291af62bbae66cc67d720ccbee9872ad95b132e0ee1eb50135a25f509224`。同Beta8签名、实际已安装包摘要一致；16KB ZIP与六个ELF载荷对齐、固定资源校验和与许可证全部通过。

[完整收据](agent-form-interaction/package-check.json)、[签名](agent-form-interaction/signature.txt)、[ZIP对齐](agent-form-interaction/zipalign.txt)。收据的sourceDirty为true，因为原有宣传与词库对照编辑留在工作区，未混入本轮提交；主程序源码与该提交一致。证据日志只规范换行和行尾空白，不修改结果。本轮未移动main、标签或推送远程。

本轮只对本地模拟器负责；实体手机／平板触控、厂商无障碍、真实服务的表单判断及公开搜索可达性仍需单独实测。优先试：长回答上翻后继续生成、关闭后重新打开、草稿中途切回宿主、写入后宿主被外部修改再尝试撤销，以及不同浏览器的普通文本表单。
