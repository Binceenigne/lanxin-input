> 历史设计基线；本次已实现范围以 ../STATUS.md 为准。

# 模块化 Android 中文输入法 · 完整设计文档

> **文档状态：待审阅 / 尚未开始开发**  
> 版本：`Design v0.3`｜日期：2026-10-28  
> 产品名称：暂未命名；本文使用 **Modular IME（项目代号）**  
> 范围：手机优先，兼容平板与横屏；中文优先，英文、手写、语音和 AI 可拓展。  
> 设计依据：用户提供的八张输入法参考截图（含顶部双透明区补充图）；Android 官方 IME API、Rime / 雾凇拼音、ML Kit、Sherpa-ONNX 等公开资料。  
> **本稿是产品和技术设计，不代表已实现。批准设计后才进入编码。**

## 0. 执行摘要、已确认决策与 v0.3 变更

### 0.1 版本与范围

**状态：Design v0.3，待审阅；尚未开始 Android 应用开发。** 2026-10-28。产品代号 `Modular IME`。以用户给出的 8 张输入法截图为结构基线，默认使用蓝底白字、无键帽、紧凑横向候选；Material 3 色彩只用于可配置主题角色，不强制改变截图结构。

目标：**中文优先、离线可靠、日常可用、细粒度可定制、模型可插拔**。输入法无任何 API Key 或联网权限时，26 键中文、中文九键、26 键英文与本地候选必须正常使用。手写/语音可通过独立 Provider 切换，不影响键盘主链路。

### 0.2 已经确认，不再反复询问的决策

| 编号 | 主题 | 统一决定 |
| --- | --- | --- |
| C01 | 字母键 | **仅标准 QWERTY 26 键**；中文 9 键与中/英 26 键；删去所有“24 键”开发要求 |
| C02 | 语音 | 沿用 `SpeechRecognizer` → `sherpa-onnx` 离线 → 云端 STT 的可切换方案；**不是 TTS** |
| C03 | AI 位置 | 候选栏上方左右**两块独立半透明悬浮区域**：左侧显示拼音预编辑，右侧显示 AI 联想/补全；两者均不占据传统候选栏槽位 |
| C04 | AI 反馈 | 支持 SSE/WebSocket/兼容 API 的流式输出，**按文本片段/字素渐进呈现**，不等待整段生成 |
| C05 | 手写 | 优先评估**随 APK 内置的轻量 ONNX** 方案；ML Kit 作为可选高质量替换后端和性能对照 |
| C06 | 视觉 | **蓝底白字、按键无边框作为初始默认**；可切换 Material 3 配色角色、8 套规划主题（含深色/动态色）、键位描边/填充、背景图、圆角和主次强调色 |
| C07 | 快捷输入 | **键帽上滑输入上标数字/符号**；与长按、横向滑动光标、空格手势做冲突仲裁 |
| C08 | 触感 | 按键声、系统/自定义触觉、强度、类别和独立开关，尊重系统静音/DND/触感设置 |
| C09 | 下栏 | 系统下栏、可自定义 IME 扩展下栏并行；不承诺跨 ROM 改写真正系统导航区 |
| C10 | 词库 | **librime 引擎固定；拼音方案可选**：雾凇、白霜、万象 Lite/标准、朙月；九键独立验证可运行的 T9 插件/方案 |

### 0.3 历史：v0.1 → v0.2 差异摘要

- 删除 24 键变体及其所有决策项，统一为 `zh-26 / zh-9 / en-26 / symbols / handwriting`。
- 新增中文方案和 Android 九键基线的逐项对比，改为先验证成熟 T9 方案与插件，性能不足才开发自有适配层。
- AI 候选从“候选栏内的第二分区”改为 **独立半透明/透明浮层**；新增窗口兼容回退、流式字素动画、过期结果丢弃与点击上屏规则。
- 手写改为 `ONNX-first` 的可插拔架构，落地候选 `ochwpro`（笔画 Transformer）并注明**预训练权重获取、CASIA 数据授权与实际准确率待验证**。
- 新增详细的上滑副字符手势、长按优先级、动画/音效/震动事件矩阵。
- 外观从 5 套扩至 8 套，新增 Material 3 颜色角色映射、动态色和“仅视觉预览”的离线主题实验室。

### 0.4 v0.3 视觉重构（新增强制要求）

这次修订针对用户反馈“Demo 太像卡片键盘、没有遵循截图中顶部预编辑与补全位置”，**不修改已选的 Kotlin + librime + AI 可插拔技术栈**，而是修订视觉布局、承载层与示例交互：

1. **三段从上到下固定：** `[透明预编辑/AI 双区] → [本地候选/工具栏共用一排] → [裸键区与底部动作]`。顶层两区左右分列，不再设计一整条带星标和“插入”按钮的大型卡片。
2. **透明左区**显示 `ffxd` 等尚未上屏的拼音；高度建议 32–40dp，宽度 20–28%；即使 AI 关闭仍可显示。
3. **透明右区**显示 LLM 预测/补全；高度相同，建议宽度 30–40%；流式字符增量出现，末尾可有低对比光标，完成后可点按采用。不能因为右区变宽或文字增多挤占左区。
4. **本地候选区高度固定（初版 42dp）**，按 `候选1 / 候选2 / 候选3 / ›` 横排。当没有拼音预编辑时，用同一个顶部槽位显示 6 个工具图标。**候选条与工具栏默认不是两个同时堆叠的横条。**
5. **字母区无键帽为默认**：蓝色一体背景、白色轻量字母、数字和符号浅色上标；`分词/退格/符/123/逗号/空格/句号/中英/完成` 参照原图对齐。只有按下时短暂出现压入反馈。不要在键位下面增加装饰卡片。
6. **功能总菜单按第 3 张截图为 4 列网格**，满屏或大面板展开，工具栏保持同一套视觉语言；底部提供完成/恢复默认。剪贴板、Emoji、文字编辑、语音也使用蓝色面板背景。
7. **Material 3 应用于主题色彩和触觉规范，不是强制“每个键一张 Material 卡片”**。主题示例 Demo 首先保障截图蓝色版本的精确布局，额外主题只能替换令牌，不可自作主张改变控件层次。
8. **键盘图片背景可选**，需分开管理图片 Alpha、候选栏背景、按键文字对比度；有背景图时仍保留无边框按键结构。

**实现验证：** 自动截图应分别检查「输入态（两块透明区 + 横向候选）」「待机工具栏态」「全屏工具菜单」「九键」，并验证 AI 文本流式更新前后的普通候选栏 `bounds` 完全相同。

### 0.5 技术选型与风险门槛

| 范畴 | 方案 | 需先验证的点 |
| --- | --- | --- |
| IME 服务 | Kotlin `InputMethodService` | 编辑器生命周期、手势导航 Insets、返回键、OEM |
| 输入渲染 | `View/Canvas`（高频触摸）＋ Compose（设置/主题编辑器） | 60/90/120Hz 输入动效、触摸面积和 TalkBack |
| 中文 | `librime` JNI + **可切换 Rime 输入方案** | Android 端编译、Rime Lua/插件、T9 真实可用性 |
| 本地学习 | Rime userdb + Room 轻量加权 | 不重复提升、选词后反悔、模型切换保留数据 |
| 手写 | `StrokeRecognizer` + ONNX Runtime Mobile（候选）/ ML Kit（可选） | 内置模型**权重与许可证**、准确度、CPU/内存、语言约束 |
| 语音 | Android 系统 STT / sherpa-onnx / 自定义云 STT | 离线包是否就绪、无 GMS/国内 ROM、隐私 |
| AI 浮层 | 可锚定 IME 的悬浮候选实现 + 安全回退为 IME 顶部预留区域 | **能否真正越过 IME 窗口边界必须做 ROM 实测**，默认不要求悬浮窗权限 |
| AI 引擎 | `PredictionProvider` + OpenAI-compatible HTTP streaming；可接本地推理 | 首片延迟、网络取消、流式字素拼接、过期会话废弃 |

**发布策略：** 若直接携带 GPL 资源/复制 GPL 客户端代码，需履行对应开源分发义务；若考虑闭源版本，须预先审计词库、插件、数据和代码的独立许可。参考项目不是默认可任意混用的素材池。

## 1. 用户截图解构与交互原则

图集见 `assets/ref-01.jpg` 至 `assets/ref-07.jpg` 及新增 `assets/ref-08.png`（已裁掉无关的大面积空白，并对剪贴板示例文本做隐私遮蔽）。**采用结构和按钮功能做参考，不复制特定厂商商标、图标素材或受保护的资源。**

| 参考编号 | 截图主要内容 | 我们要保留的交互 | 设计改进 |
| --- | --- | --- | --- |
| REF-01 | 键盘位置/高度调节，拖动圆形方向控制，透明蓝色区域 | 调整键盘高度、左右边距、整体偏移 | 改成直观的拖拽框/滑杆，支持数值回退和重置 |
| REF-02 | 蓝底白字 QWERTY、顶部工具栏、候选区、空格/中英/完成、下栏左地球右收起 | “普通键盘”作为默认状态，较少装饰和明确工具入口 | **默认裸键、无独立键帽/无卡片感**；描边和键帽作为自定义选项，保持截图数字上标和底部控件的相对位置 |
| REF-03 | 工具栏定制与四列网格功能总菜单 | 拖拽排序、增删按钮、恢复默认、更多工具 | 使用可重排 Toolbar + 分类抽屉；工具不全部占据首屏 |
| REF-04 | Emoji 分类标签、搜索、可滚动表情网格 | 搜索、近期、分类、删除/返回 | 标签和 Emoji 面板支持自定义色彩；区分 Unicode Emoji 与动图 |
| REF-05 | 多条剪贴板、设置、容量计数、列表 | 历史、置顶、删除、粘贴 | 默认不保存敏感剪贴板；历史容量可调；显示来源权限提示 |
| REF-06 | “文字编辑”面板：方向轮、选择、全选、复制、粘贴、剪切、退格 | 文本编辑操作集中在一个面板 | 优化大屏单手可达性与长按连续移动 |
| REF-07 | 语音面板、波形、语音模式选择、完成提示 | 按住/点击录音、波形、语音结果 | 显示识别服务、本地/云端、实时转写、确认/撤销 |

| REF-08 | **新补充截图**：左上方灰色半透明区域显示拼音，右上方半透明区域显示 AI 联想；其下传统候选未受影响；蓝底白字裸键、背景自定义图像 | **最高优先级布局约束**：左右透明双区与独立候选层 | 不使用大卡片，不将 AI 作为传统候选之一；透明浮层与候选布局在流式更新时独立 |

### 1.1 三项交互原则

- **默认简洁、按需展开：** 常态屏只显示候选栏、精简工具栏、键盘与可选扩展下栏。功能总菜单、手写、剪贴板、编辑盘均为可返回的独立面板。
- **始终有回退路径：** 在任何功能面板，一次返回到上一个输入面板；再次返回收起键盘；不允许陷入无法恢复的模式。
- **输入不中断：** 切换颜色、工具面板、语音服务或 AI 状态时，不能丢弃待上屏拼音；在需要清空组合输入时必须明确提示。

## 2. 信息架构、界面和模式状态机

### 2.1 产品分区

**独立设置界面（Compose）：** 首次启用向导、输入方案/词库管理、主题实验室、键位与手势配置、上下工具栏、下栏配置、个性化、模型下载/语音/手写、AI 提供商与隐私控制。

**键盘 IME（低延迟自绘 View）：** 参照 REF-08，输入态的 `PreeditGhost` 和 `AICompletionGhost` 共同使用**顶部独立透明承载区**，但两者在几何布局上分离；普通候选栏一行、键盘按键区一体化。

```text
┌─────────────────────────────────────────┐
│ 宿主 App 的输入内容 / 输入框              │   ← 属于宿主，不属于 IME
└─────────────────────────────────────────┘

┌──────────────┐       ┌──────────────────┐
│ ffxd│        │       │ ✦ 反方向的路…▏ ↗│   ← 两个独立的半透明浮块
└──────────────┘       └──────────────────┘
┏━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━┓
┃ 反方向的  反方向的钟  反方向  反向    › ┃   ← 本地候选，仅本地引擎控制
┣━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━┫
┃ ₁  ₂  ₃  ₄  ₅  ₆  ₇  ₈  ₉  ₀           ┃
┃ Q  W  E  R  T  Y  U  I  O  P          ┃
┃  A  S  D  F  G  H  J  K  L            ┃
┃ 分词  Z X C V B N M            退格   ┃
┃ 符 123  ，      空格    。 中/英 完成  ┃
┣━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━┫
┃  ◎                                 ﹀  ┃   ← 系统/自定义下栏适配
┗━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━┛
```

**空闲态：** 传统候选行的同一高度位置展示 `▦  ✂  ☺  ✎  🎙  ▾` 六个工具按钮；只在开始输入拼音后切成候选词。无需同时显示候选词行与工具图标行。**顶部透明区只在有相关内容时显示对应子块，不通过增删 AI 卡片改变键盘位置。**

- `PreeditGhost`：只读展示预编辑拼音，不替代编辑器的 composing-text 状态；左区独立于 AI 状态，可选点击扩展拼音编辑。
- `AICompletionGhost`：右区异步呈现联想/补全，以句子为单位提供采用动作；流式更新只重绘右区，不能触碰 Rime 候选的 ViewModel。
- `RimeCandidateStrip`：独立 42dp 基准，支持横滑/翻页；只随真实本地输入法结果发生变化。
- `Toolbar`：空闲时占用同一条顶部槽位，默认 6 槽；打开功能面板时呈现参考图的蓝色全屏/局部功能面板。
- `KeyboardBody`：字母主键默认 `bare`，键背景/边框透明，仅保留按下时的反馈样式。
- `BottomAccessory`：允许自定义左/右按钮；Android 系统实际下栏仍归 OS 控制。

### 2.2 模式与状态

`KeyboardMode = Zh26 | Zh9 | En26 | Symbols | HandwritingInline | HandwritingExpanded | HandwritingFullscreen`。各模式有独立键位与工具布局；统一使用 `InputSession` 与 `CommitController`；屏幕旋转、编辑器焦点变更时取消异步推理任务。工具菜单/Emoji/剪贴板/文字编辑/语音为 `AccessoryPanel`，关闭后回到最近一次键盘模式。

**AI 浮条状态独立于键盘面板：** `HIDDEN → WAITING → STREAMING → READY → DISMISSED/STALE/ERROR`。输入法关闭、私密字段、模型关闭或编辑器切换时无条件回到 `HIDDEN`；即使 AI 请求卡住，普通键位和本地候选也不受阻塞。

### 2.3 界面边界

普通 IME 无权读取宿主应用任意聊天历史或直接绘制接管其他应用完整屏幕。浮条可以尝试绑定 IME 的附属窗口，但**不得以能在所有 Android 版本/OEM 将点击透传的真全局悬浮窗作为承诺**；默认兼容方案是具有透明背景的 IME 顶部独立层，避免索取 `SYSTEM_ALERT_WINDOW`。具体见第 9 节。

## 3. 输入模式、方案库、九键与上滑副字符

### 3.1 V1 只实现这五种布局

| 模式 ID | 主要布局 | 能力 | 状态 |
| --- | --- | --- | --- |
| `zh-26` | 中文标准 QWERTY **26 键** | 拼音、简拼、分词、候选、英文混输、常用标点 | 必须 |
| `zh-9` | 中文 T9 九宫格 | 2–9 字母映射、音节分歧选择、长句候选、用户词频 | 必须 |
| `en-26` | 英文标准 QWERTY **26 键** | Shift、大小写、字典、联想、拼写建议/纠错 | 必须 |
| `symbols` | 数字/符号与应用定制键位 | 电话、邮箱、网址、整数/小数与符号输入 | 必须 |
| `handwriting` | 行内/半屏/全屏 | 笔迹 + 中文/英文识别；候选、清除、撤销 | 必须 |

> **已取消 24 键。** 早期文档里的“24 键”是误写，不保留变体，也不额外询问。

### 3.2 中文引擎与方案层：为什么不能只选一个“拼写库”

需区分：**librime 是解码引擎**；**雾凇/白霜/万象/朙月是词典与 Rime Schema**；**Xime/墨奇/Trime 是 Android 前端或产品**；**T9 需要兼容数字键预编辑与候选编码的插件/逻辑**。仅换词典不自动获得九宫格或英文智能纠错。

| 方案/项目 | 中文26 | 中文9 | 英文/纠错 | 本次用途 | 关注点 |
| --- | --- | --- | --- | --- | --- |
| [雾凇拼音 rime-ice](https://github.com/iDvel/rime-ice) | 成熟 | 官方 T9 配置主要面向 iOS 前端；Android 需适配 | 混输词库 `melt_eng`，不是独立专业英文纠错 | 候选基线 A | GPL-3.0-only 资源 |
| [万象拼音 rime-wanxiang](https://github.com/amzxyz/rime-wanxiang) | 成熟 | 公开 `wanxiang_t9i.schema.yaml`；依赖适配前端/插件 | 英文混输、词频与上下文配置 | **候选基线 B / 首选九键研究方向** | 仓库 CC-BY-4.0，内部插件/依赖另核对；某方案偏 iOS |
| [白霜拼音 rime-frost](https://github.com/gaboolic/rime-frost) | 成熟 | 作者明确在墨奇 Android 中支持 9/26，按具体包适配 | 英文混输、重新统计词频 | **候选基线 C / 日常中文词频对照** | GPL-3.0；作者自述评测须独立复现 |
| [朙月拼音 rime-luna-pinyin](https://github.com/rime/rime-luna-pinyin) | 基础可用 | 无通用内置 Android 九键前端 | 需补独立英文模块 | 轻量回退与测试基线 | 词库基础、功能相对简单 |
| [Xime Android](https://github.com/ximeiorg/Xime) | 已实现 | **已实现 T9**，源码可参考 | 本地 AI 预测、英文/手写/语音等 | **重点参照 T9 Android 生命周期/交互** | GPLv3，整套 fork 体量较大 |
| [墨奇 Android](https://github.com/gaboolic/moqi-im-android) | 已实现 | **已实现 T9**，含拼音选择区 | 上滑副字符、离线语音 | **重点参照 9/26 布局与上滑机制** | 前后端/第三方包分离、许可证逐项审计 |
| [Fcitx5 Android](https://github.com/fcitx5-android/fcitx5-android) | 已实现 | 官方仍将通用 T9 列为改进需求；另有物理 T9 社区派生 | 原生英文拼写检查 | 对照英文策略和 Android IME 实现 | 不应描述为官方完整触屏九键解决方案 |

**V1 决策（可由评审调整具体词库）：** 固定 `librime + JNI`；选择白霜与万象 Lite 作**双方案 PoC**，以汉字命中率/包大小/长句延迟/九键冲突/许可综合评选主方案；雾凇保留为可选安装包，朙月为最小回退。**先复用经过验证的 T9 Schema + 插件路径，性能或兼容性不达标时才启动自研 `T9Decoder`。** 不混合多个大词库并在每个键上重复查询。

### 3.3 九键的完整输入环路

- `2=abc / 3=def / 4=ghi / 5=jkl / 6=mno / 7=pqrs / 8=tuv / 9=wxyz`；数字 1 预留分词/符号，0 空格/确认。
- 解码器必须为数字串提供合法拼音路径、拼音 chips（可选读音锁定）、字词候选及滚动分页。按字母对应数字串查询无法替代分词消歧。
- 接口：`T9Session { digitSequence, syllablePaths, lockedSyllables, candidates, revision }`；Rime 返回数字串时不允许直接将数字串误上屏。
- 性能预算：本地普通 T9 候选 P95 ≤120ms 为设计目标（真机量测后调整）；长句、退格与持续选词另测。
- 词频学习要能跨 `zh-26 / zh-9` 合理共享*已提交词条*，但不能直接复用不同方案的原始编码权重。

### 3.4 26 键上滑输入数字/符号（V1 必须）

**示意副字符：** `Q¹ W² E³ R⁴ T⁵ Y⁶ U⁷ I⁸ O⁹ P⁰`（键帽显示“1..0”，不是实际输入上标数字），`A~ S! D@ F/ G% H" J' K* L?`，`Z( X) C- V_ B: N; M\`。**映射完全可自定义**，中文/英文/邮箱/URL 可选择不同映射表；默认手势**向上滑**提交键位上方的小字。

| 手势 | 触发 | 执行 | 优先级 |
| --- | --- | --- | --- |
| 点击 | 位移低于阈值，短时间抬起 | 输入主键 | 基础 |
| 向上快速滑出键位 | `dy < -max(14dp, 高度比例阈值)`，超过方向角判定 | 提交 `hintAction` 的数字/标点 | **优先于长按** |
| 长按不移动 | 默认阈值约 360–450ms（可调） | 弹出候选符号/键位映射 | 低于已确认的上滑 |
| 空格左右滑 | 横向移动阈值 | 光标逐字移动 | 空格键专属 |
| 退格向左滑 | 横向移动阈值 | 删除词/短语（可关闭） | 退格专属 |
| 工具栏拖拽 | 长按工具图标 | 排序（仅编辑态） | 不与打字键共用命中区 |

**冲突仲裁：** Pointer DOWN 缓存按键 ID、坐标和手势策略；一旦判定上滑便取消长按定时器；在 `ACTION_UP` 提交一次，不允许先输入字母后再追加副字符；滑出到系统手势区不产生失控上屏。九键 2–9 不重复绑定 26 键的上滑数字规则。

**反馈：** 方向阈值跨过时副字符以小型气泡放大，抬起后一帧收束；用户可关闭气泡、关闭动画及重设灵敏度。上滑输入数字时，宿主应收到实际 ASCII 数字 `0..9`，而非 “¹..⁰”。

### 3.5 英文纠错、词频与输入框行为

- 英文模式独立本地词典，大小写处理、词尾插空格、候选联想与拼写建议由 `EnglishEngine` 实现；雾凇/万象混输英文词典不能取代它。
- 默认“建议纠错而不擅自改写已提交内容”；在设置中可打开谨慎自动纠错，词表包含用户自建词、专业缩写白名单。
- 回车遵守 `EditorInfo.imeOptions`，数字/邮箱/URL 输入框切换各自布局；密码/OTP/敏感字段永远不学习、不显示 AI 浮条。
- 上滑标点/中英标点策略：先解析当前布局对应的 `secondaryAction`，再根据语言模式进行全角/半角映射。

## 4. 工具栏、功能抽屉和独立面板

### 4.1 可定制工具栏

**默认 6 槽（参考截图的视觉节奏）：** `功能菜单` → `剪贴板` → `Emoji` → `文字编辑` → `语音` → `收起`。用户可通过拖拽调整，也可替换为输入模式、手写、AI、语言切换、快捷短语、设置等。

- 容量：按可用宽度计算，手机默认 5–6 个图标可见；剩余归入 `更多`，平板显示更多。
- 编辑态：长按进入排序；点击图标可配置短按/长按动作；最少保留一个“更多”或“返回键盘”可靠入口。
- 自定义按钮：`id`、`icon`、`label`、`action`、`enabledWhen`、`position`、`longPressAction`；后期可做图标包和多套工具栏配置。
- 约束：不开放任意代码执行，不提供读全部输入流的第三方扩展 API。

| 工具 | 动作 ID（建议） | 首版 | 主要行为 |
| --- | --- | --- | --- |
| 功能总菜单 | `tool.openDrawer` | 必须 | 网格化功能列表，可自定义排序 |
| 剪贴板 | `tool.clipboard` | 必须 | 粘贴、删除、置顶、清空、容量设置 |
| Emoji | `tool.emoji` | 必须 | Emoji 分类、最近、搜索 |
| 文字编辑 | `tool.edit` | 必须 | 移动光标、选择、全选、复制、剪切、粘贴、撤销建议 |
| 语音 | `tool.voice` | 必须 | 打开 STT 面板、录制和确认 |
| 手写 | `tool.handwriting` | 必须 | 键盘手写/半屏/全屏切换 |
| 语言/布局 | `tool.language` | 必须 | 中九键/中全键/英文/数字/手写切换 |
| 常用语/短语 | `tool.phrases` | 必须 | 用户宏与短语收藏 |
| 键盘收起 | `tool.hideIme` | 必须 | 仅隐藏 IME，不丢失已上屏文字 |
| AI 助手 | `tool.ai` | 必须（按需配置） | 补全/润色/改写/翻译/自定义模板 |
| 设置 | `tool.settings` | 必须 | 安全地打开独立设置页 |
| 主题 | `tool.theme` | 必须 | 快速切换主题、动态色 |
| 键盘调节 | `tool.resize` | 必须 | 键盘高度、左右留白、位置调整 |
| 符号 | `tool.symbols` | 必须 | 标点、数学、特殊符号面板 |

### 4.2 剪贴板

- 启用默认提醒：仅用户主动使用该功能或明确同意后保存历史；不默认将私密剪贴板持久化。
- 上限可设置：`不保存/50/100/300` 条（参考图显示 300/300，但不把 300 强制作为默认容量）。
- 长按：置顶、复制回剪贴板、删除、设为快捷短语。
- 剪贴板属于输入法进程可以在符合系统规则时访问的能力，**不应承诺能在后台无限监听任何 App 的复制动作**。
- 遇到密码、一次性验证码、URI/密钥等敏感内容默认不入历史；用户可手动清除与一键清除；文本截断预览。
- V1 文本剪贴板优先；图片/GIF/富媒体的发送依赖宿主支持 `commitContent` 和 MIME 类型，后续渐进增强。

### 4.3 Emoji 与文字编辑盘

**Emoji：** 最近、笑脸、人物、动物、食品、活动、旅行、物品、符号、旗帜；顶部搜索；分类横向滑动；长按显示肤色变体。V1 使用系统 Unicode Emoji，**不承诺所有 App 都支持 GIF/表情包富媒体**。

**文字编辑盘：** 中央方向十字、中心“选取/开始选择”；侧边“全选 / 复制 / 粘贴 / 剪切 / 退格 / 回车 / 撤销（宿主支持时）”。长按方向键连续移动；选择模式下左右操作延展选区。若 `InputConnection` 不支持某项操作，灰置并提示，不凭空模拟剪贴板权限。

### 4.4 工具总菜单（与 REF-03 对应）

用 4 列可滚动网格呈现：输入方式、主题、词库、常用语、手写、语音、文字编辑、剪贴板、Emoji、繁简、语言切换、文字翻译、AI、私密模式、音效振动、键盘高度、透明度、反馈、设置等。底部有 `编辑`、`恢复默认`、`完成`。用户配置为单一可信动作注册表，不出现不能执行的装饰按钮。

## 5. 底部输入法下栏：系统边界与三种模式

### 5.1 概念澄清

参考截图中最底层的“地球图标 / 向下箭头 / 手势区域”一般由 Android 系统/OEM 的输入法导航机制管理，不等同于普通键盘布局中的“最后一行”。**我们不能声称能够在所有 Android 手机上替换这条系统栏、删除系统规定的导航控件，或任意拦截系统手势。**

Android API 36 增加了 `onCustomImeSwitcherButtonRequestedVisible()` 等针对特定系统栏隐藏情形的回调。只有在平台允许、IME 成功请求相应窗口行为且遵守系统要求时，才可在 IME 内提供系统要求的输入法切换按钮。厂商 ROM 和导航模式需逐个测试。[InputMethodService 官方 API](https://developer.android.com/reference/android/inputmethodservice/InputMethodService)。

### 5.2 三个模式

| 模式 | 说明 | 兼容策略 | 默认 |
| --- | --- | --- | --- |
| A. **系统原生** `SYSTEM` | 不附加额外应用下栏，遵循系统输入法切换器和导航按钮 | 所有已支持系统 | **默认** |
| B. **应用扩展栏** `ACCESSORY` | 在系统导航栏**上方**额外画一条可定制小工具栏 | 系统手势/三键导航均需 Insets 适配 | 可选 |
| C. **系统协商增强** `NEGOTIATED` | 在 Android 16+ 的适配机型中测试 IME 导航相关能力 | 若不满足平台条件自动回退至 A/B；必须保留规定的切换入口 | **实验性，不承诺所有设备支持** |

### 5.3 扩展下栏细节

- 高度建议：`28–48dp`，用户可调但不能遮挡系统手势热区。
- 分为 `leftActions[]`、`centerActions[]`、`rightActions[]`，每区默认 0–2 个按钮，总量过多时折叠成 `更多`。
- 可设置“左：切换输入法；右：收起键盘”，也可改成手写、剪贴板、光标左/右、语音、AI、模式切换、功能菜单。
- 注意区分：`切换本 App 的语言/布局` 与 `切换系统输入法` 是两个动作，后者要通过系统提供的 IME API/选择器实现。
- 不对系统手势区进行触摸劫持。WindowInsets、状态/导航栏颜色、边到边渲染和横屏布局分别处理。
- 三键导航情况下可调色的只是允许被应用/IME 设置的颜色与外观参数，**不能保证能控制系统图标的造型、位置和显示规则**。

**扩展栏配置草案：**

```yaml
bottomBar:
  mode: accessory   # system | accessory | negotiated
  heightDp: 36
  leftActions: [switch_system_ime, open_symbols]
  centerActions: []
  rightActions: [hide_ime, open_more]
  overflow: automatic
  followTheme: true
```

## 6. 手写输入：ONNX 优先，可替换为 ML Kit

### 6.1 明确结论与现实限制

**可以把轻量 ONNX 模型直接打包进 APK。** 但必须同时具备：(a) 模型结构、(b) **已训练且允许再分发的权重**、(c) 字符标签映射、(d) 必要的预处理与推理库，(e) 经过 Android 真机验证的输出质量；仅有 `.onnx` 推理框架不能识别手写。

已找到具体基线：[Xime 的 ochwpro](https://github.com/ximeiorg/ochwpro)，基于**笔画轨迹**（而不是 OCR 截图），Transformer Encoder，约 **172 万参数**、**7356 类单字标签**、可导出 INT8 ONNX；作者报告在 CASIA-OLHWDB 测试集上 Top-1 **90.46%**，这是作者数据集指标，**不代表真实用户、英文或连续多字场景的准确率**。项目代码标 MIT，但**必须另查可下载预训练权重的来源、权利和版本；CASIA 的数据集许可明确将免费用法限于学术研究，商业用数据库需单独获许**。任何模型权重即使由 MIT 源码导出，也不自动获得无限制分发权。

### 6.2 后端选择与交付条件

| 后端 | 输入形式 | 是否首装离线 | 优点 | 实际限制与决策 |
| --- | --- | --- | --- | --- |
| **ONNX `StrokeTransformer`**（优先 PoC） | 笔画点 `(x,y,dx,dy,penDown)` → 单字 logits | 若模型合法内置，则是 | 很轻、端侧、适合手指/笔；可做 Top-K 字候选 | 权重合法获取、延迟、精度、平板触摸、字符覆盖都需验证 |
| **ML Kit Digital Ink**（对照/可选） | 笔画向量序列 + 识别语言代码 | **不是首装离线**，按语言下载模型后离线 | 官方支持多语言、书写顺序和连续书写 | Google 闭源 SDK；模型下载对无 GMS 的设备需验证 |
| **PaddleOCR/RapidOCR 等图像 OCR**（兜底研究） | 把笔迹**渲染成图像**再识别 | 可打包对应 OCR 模型 | 多字符/图像文本领域可用 | 与实时笔画识别任务不同；手写精度、连笔/叠写需要专项评测，不直接承诺日用 |

**推荐 V1 门槛：** `ONNX Recognizer` 通过版权、可用权重、真实手机准确率和耗时验收后，随 App 提供轻量基础手写包；ML Kit 作为用户可下载的替代模型。若 ONNX 权重或精度不过关，**不能伪称已完成内置模型**，而应调整交付范围或另寻允许分发的模型。

### 6.3 笔迹引擎、连续书写与语言预测限制

```text
MotionEvent / Stylus → StrokeCollector → 归一化采样
  → Segmenter（单字 / 多字分割）→ ONNX 推理 → Logits Top-K
  → ScriptConstraint(语言模式) → ContextReranker(上下文、个人词频)
  → HandwritingCandidateStrip → 用户确认 → CommitController
```

- **语言预言限制可以做。** `zh-26 / zh-9 / 中文手写` 默认 `Han + 常见中文标点 + 数字`；`en-26 / English handwriting` 选择 Latin/ASCII/符号模型；自动模式容许中英混写，但以当前语言与输入框 `inputType` 为先验。`AUTO / ZH / EN / MIXED` 可设置。
- **注意 ONNX 单字中文模型不等于英文手写识别。** 如果模型只含 7356 个汉字类别，推理输出里没有英文标签，**不能仅靠语言过滤生成英文**。英文手写必须有支持 Latin 的第二模型、多语种模型或 ML Kit 的 Latin 模型。
- 约束只能在模型有覆盖的标签集合上做 `logit masking / 候选重排`；当被限制后无有效候选，允许用户切换语言或一键显示原始 Top-K。不能利用上下文“凭空制造”一个识别器没有的候选。
- `zh/en` 手写中的多字连续输入需要分割器和语言模型；参考 ochwpro DP 叠写分割只提供研究思路，V1 首先保证单字与多笔逐字输入，多字/叠写作为独立质量门槛。
- 识别触发：停笔约 `350–600ms` 的可配置防抖；正在写下一笔立即取消旧结果；最多前 5–10 候选；支持撤销上笔、清屏、重新识别。

### 6.4 三种手写面板

| 模式 | 输入区域 | 状态设计 | OS 边界 |
| --- | --- | --- | --- |
| 键盘手写 `INLINE` | 字母区域替换笔迹板，顶部候选栏与工具栏保留 | 点击切换/快捷手势，写完确认后继续写 | 直接可实现 |
| 半屏 `EXPANDED` | IME 高度升到窗口可用空间的 40–60% | 书写/撤销/清空/语言预言切换 | 宿主可能调整输入框，需 Insets 测试 |
| 全屏 `FULLSCREEN` | IME 全屏编辑/提取模式，明确进入全屏画板 | 候选、编辑上下文、返回键 | **不承诺在宿主 App 的任意画面上直接截获手写** |

默认笔迹仅保存在内存，会话结束清零；`自定义笔迹采样/模型微调数据` 必须另获用户主动授权，默认关闭。

## 7. 语音输入：STT / ASR 架构与实现顺序

**概念：** 语音输入是 **ASR/STT（Speech-to-Text，语音识别）**；TTS（Text-to-Speech）是把文字朗读出来，可以后作为“朗读已选文字”工具，不是语音键盘的主要引擎。

### 7.1 服务方案比较

| 方案 | 使用方式 | 优点 | 代价/限制 | 角色 |
| --- | --- | --- | --- | --- |
| Android `SpeechRecognizer` | 使用设备系统提供的识别服务；API 31+ 可检测是否存在 On-device 实现 | 最少集成成本、APK 小 | 可用性/语言/联网由设备和服务决定；不能保证跨所有国产 ROM | V1 默认“系统识别” |
| **Sherpa-ONNX** | 集成/按需下载中英流式 ASR 模型（可加 VAD、标点模块） | 开源框架、可离线流式、Android 示例成熟 | 模型体积/机型差异/音频处理成本；**逐个核查模型许可证** | V1 可选离线包 |
| whisper.cpp | 本地多语言转写，Android 示例 | 开源、通用转写方案 | 较重的 CPU/内存负担，低端设备未必适合长期实时听写 | 替代型实验后端 |
| 云端 STT | HTTP 批量上传录音或 WebSocket 逐帧流式传输 | 可接国内/海外专业语音接口、易改善热词 | 需要网络、费用和明确语音上传授权 | V1 可选云端服务 |

参考：[Android SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer)；[Sherpa-ONNX](https://github.com/k2-fsa/sherpa-onnx)；[whisper.cpp Android](https://github.com/ggml-org/whisper.cpp/tree/master/examples/whisper.android)。

**注意：** “OpenAI-compatible Chat Completion API”不能自动等同“兼容语音识别 API”。独立设计 `SpeechProvider`，分别适配 Android、本地模型、批量上传、流式 WebSocket；云服务需支持它实际公开的协议，不能假设所有平台都有 `/v1/audio/transcriptions` 或 Realtime。

### 7.2 语音面板交互（对应 REF-07）

```text
[设置]           普通话 / 中英混说           [返回]

              · · · · ▁ ▂ ▅ ▂ · · ·   （波形）
          正在聆听 / 正在转写 / 暂停

            “明天上午我们开个会”
           [重录]  [取消]  [插入]

[本地识别 / 系统识别 / 云端服务]      [更多]
```

- 默认点击开始/结束；可切换按住说话。状态：`Idle → Permission → Recording → Recognizing → Preview → Commit/Cancel`。
- 显示识别提供商、是否联网、语言、模型下载状态及麦克风权限提示。
- 实时识别服务输出临时文字，**只在用户点击插入后上屏**（可选“自动插入确认片段”，默认关闭）。
- 允许停止、撤销、超时、断网降级、麦克风被占用时友好错误处理。
- `RECORD_AUDIO` 权限仅用户启用语音时申请；录音缓冲默认不落盘，必要的临时文件会话结束立即删除。

## 8. Material 3 扁平彩色设计系统

### 8.1 设计方向与视觉约束

**Material 3 Inspired，而非生硬复制系统组件。** 采用 Material Color Roles 的 `primary/secondary/tertiary` 加上 `surfaceContainer` 色阶，并映射到键盘专属 Token。视觉目标：大色块、低阴影/无厚阴影、清晰触摸面积、统一圆角、轻微按键态强调；允许鲜明的撞色（暖橙×青蓝、薄荷×洋红、群青×橙）。

**键位不是小卡片堆叠。** 默认键帽为“平面描边/轻填充”，可开 `flat / outline / filled`；避免强拟物、强玻璃与悬浮阴影，保证键位之间的干净分割。功能键、回车和当前语种 chip 可使用 Primary/Secondary 的高对比填充。

### 8.2 色彩与几何设计令牌

| Token | 作用 | 默认原则 |
| --- | --- | --- |
| `keyboard.canvas` | 输入法整体底色 | 对应 Material `surface` |
| `keyboard.plate` | 字母键下面的中间层/分区背景 | `surfaceContainer` |
| `key.fill` | 普通按键颜色 | `surfaceContainerLowest` 或手动值 |
| `key.functionalFill` | Shift/删除/切换等功能键背景 | `secondaryContainer` |
| `key.label / hint` | 主字/上滑副字符 | `onSurface / onSurfaceVariant` |
| `key.border / pressed` | 按键描边及点击态 | `outlineVariant / primaryContainer` |
| `candidate.background / text` | 普通候选栏 | `surface / onSurface` |
| `ai.rail.background / text` | **独立 AI 透明浮条** | `transparent / onSurface`，可选 tint 和模糊但不依赖透明度表达可用性 |
| `toolbar.background / icon` | 可定制工具栏底色/图标 | `surfaceContainer / onSurface` |
| `accent.primary / secondary / tertiary` | 关键 CTA、AI 标记、操作焦点 | 分别映射 Material Primary/Secondary/Tertiary |
| `bottomAccessory.background` | IME 可选扩展下栏 | 允许继承配色，不触及 OS 系统栏 |
| `geometry.radius / borderDp / gapX / gapY` | 圆角、边框、水平/竖直间距 | 全可调；实时预览 |
| `gesture.hintOpacity / bubbleScale` | 上滑角标及弹出比例 | 暗示可上滑而不挤占主字 |

**范围提案：** 圆角 `0–24dp`、描边 `0–3dp`、键间距 `0–12dp`、候选栏高度 `32–64dp`、键盘高度 `0.8–1.3×`；提供数值输入与重置；文本/图标对比度低时告警并一键自动修复。按键点击区与绘制区可以分离，不能因 gap 过大导致触摸盲区。

### 8.3 八个内置基础配色方案

| 主题 | Keyboard Canvas | Plate | Key Fill | Key Border | Accent 1 | Accent 2 | Label |
| --- | --- | --- | --- | --- | --- | --- | --- |
| **湖蓝·活力（建议默认）** | `#EAF6FE` | `#D3ECF9` | `#FFFFFF` | `#B1D8E8` | `#1868C9` | `#F07853` | `#1A3442` |
| **薄荷·霓虹** | `#E5F7F0` | `#CBEBDF` | `#FFFFFF` | `#A6D2BF` | `#06765E` | `#8757C5` | `#183930` |
| **蓝莓·薰衣草** | `#F3F0FF` | `#E6E1FF` | `#FFFFFF` | `#C8C2EE` | `#6556C5` | `#DC607E` | `#292544` |
| **珊瑚·杏橙** | `#FFF0E8` | `#FFDACB` | `#FFFFFF` | `#F1B7A4` | `#D85232` | `#7B56B8` | `#3B231D` |
| **奶油·日光** | `#FFF8E8` | `#F8E6C8` | `#FFFEFA` | `#DBC4A1` | `#AF5A35` | `#5B5ED6` | `#3C3029` |
| **极夜·云母** | `#171923` | `#232636` | `#303548` | `#454A60` | `#B8A6FF` | `#64D9C5` | `#F4F2FF` |
| **琥珀·黑曜** | `#181B1F` | `#26282D` | `#35363B` | `#4F5056` | `#FFCB72` | `#72C8E0` | `#F9F5EB` |
| **群青·原色** | `#086DF9` | `#0863DC` | `#2180F5` | `#4A9EFF` | `#FFFFFF` | `#C5ECFF` | `#FFFFFF` |

用户可以选择 **浅色/深色/跟随系统/Android 12+ 动态色/自定义**；动态取色以系统提供的色彩角色为基准，不覆盖用户明确设定的独立 HEX。深浅色可以分别编辑并预览。

### 8.4 动效与触觉/音效

| 交互 | 动画提案 | 音效与触觉事件 |
| --- | --- | --- |
| 字母按下 | `70–100ms` 颜色压入 + `0.97x` 轻缩放；立即出主反馈 | `KEY_TAP`：轻振/轻响 |
| 字母松开 | `90–140ms` 弹性回位，不做大幅位移 | 无额外重复振动 |
| 上滑数字/标点 | 小字泡从键帽升至顶部，阈值跨过时弹出，抬起收缩 | `FLICK_CONFIRM`：独立短促反馈 |
| 选中候选 | 背景微扩散 `120–160ms`，其余候选不跳位 | `CANDIDATE_COMMIT`：中等轻振 |
| AI 流式建议 | 出现淡入 `110–160ms`；实际片段到达即显示 | **不按 token 连续振动/发声**，只在完整建议准备好时可选提示 |
| 面板切换 | 位移 6–12dp + 透明度过渡 `150–200ms` | 可选 `PANEL_SWITCH` |
| 九键拼音 chip | 小型焦点轮廓 100ms；局部选择切换 | `T9_SELECT` |

动效应遵守系统 `Animator duration scale=0` 和用户“减少动态效果”；目标 `60Hz` 保底、`90/120Hz` 设备尽量匹配，避免逐按键触发昂贵的对象分配与全屏重绘。**手势输入优先级、键盘滚动稳定性永远高于美观。**

- 触觉通过 `View.performHapticFeedback` / 条件支持的 `VibrationEffect`，适配 `hasAmplitudeControl` 与不同系统版本；提供：`关闭 / 系统默认 / 轻 / 中 / 强 / 自定义`，并可在支持设备上配置强度；不可将“自定义强度”伪装为所有设备均可精确控制。
- 音效：`SoundPool` 加载短音样本，默认**无音效或尊重系统设置**；自定义资源/音量/音效类别可设；支持按键、删除、空格、候选、工具、上滑分别开关。用户可导入短 WAV/OGG（大小/时长限制、沙盒私有存储、禁止可执行资源）。
- 性能：短音预加载、非主线程 IO，振动请求去重/节流；静音、勿扰、蓝牙音频与音频焦点/系统限制另行验证。

### 8.5 主题导出草案（应用配置，非 Rime 原生配置）

```json
{
  "schemaVersion": 2,
  "id": "lagoon-orange",
  "baseStyle": "material3-flat",
  "paletteMode": "follow-system",
  "colors": {
    "keyboard.canvas": "#EAF6FE",
    "keyboard.plate": "#D3ECF9",
    "key.fill": "#FFFFFF",
    "key.border": "#B1D8E8",
    "key.label": "#1A3442",
    "accent.primary": "#1868C9",
    "accent.secondary": "#F07853",
    "ai.rail.background": "#00000000"
  },
  "geometry": {"keyRadiusDp": 12, "borderDp": 1, "keyGapDp": 5},
  "gestures": {"flickUpEnabled": true, "flickMinDp": 14},
  "feedback": {"hapticMode": "system", "soundEnabled": false}
}
```

主题 JSON 导入前必须做 Schema 验证/键名白名单/安全色值与数值范围校验；提供版本迁移和恢复默认。

## 9. AI 浮动预测栏、流式补全与持续学习

### 9.1 左拼音 / 右 AI 双透明浮区（**v0.3 修订后规范**）

根据 REF-08，取消 v0.2 的全宽 `AICompletionGhost` 与大型 `插入` 卡片。改为 `GhostOverlayHost` 的两个**并列但互不依赖的子 View**：

- `PreeditGhost`：靠左定位，宽度可配置，默认约 23%，展示拼音预编辑字符串及末尾光标。例如 `ffxd│`。默认灰黑透明染色，支持跟随主题修改 Alpha 与文字颜色。没有拼音时可以隐藏，但不会影响右边 AI 的宽度。
- `AICompletionGhost`：靠右定位，默认约 34%，紧凑显示 `✦ 模型补全▏ ↗`；逐 token/字素更新，不出现单独的联想大卡片；点击区有足够触摸面积，只有稳定结果才执行上屏。即使流式生成较长文字，也只在右边**裁切/横向滚动/进入展开预览**，绝不推挤拼音区。
- `RimeCandidateStrip`：紧贴透明浮层下方，独立且固定 42dp；AI 请求开始、流式生成、完成、取消四种状态下，它的高度、内边距、候选顺序及横向滚动位置都不变化。除非 Rime 本身给出新结果。
- `Toolbar`：和普通候选栏共用同一槽位，未输入拼音显示六个工具图标，输入拼音后切换为普通候选。允许设置例外，但默认参考图严格采用这个行为。
- `KeyboardBody`：统一蓝色背景承载无边框字母；上标为低对比白色、主字母高对比白色。键位上滑副字符、按下微弹性反馈和可选背景图均不改变候选区。

```text
   ┌────────────────┐       ┌──────────────────┐
   │ ffxd│          │       │ ✦ 反方向的路…▏ ↗│  透明浮块叠于宿主区域上缘
   └────────────────┘       └──────────────────┘
┌─────────────────────────────────────────┐
│ 反方向的   反方向的钟  反方向   ›       │  ← 42dp 本地候选
├─────────────────────────────────────────┤
│ Q W E R T Y U I O P                     │
│  A S D F G H J K L                      │
│ 分词 Z X C V B N M ⌫                   │
│ 符 123 ， [          ] 。 中/英 完成   │
├─────────────────────────────────────────┤
│ ◎                                    ﹀  │
└─────────────────────────────────────────┘
```

**Android 几何约束：** `EXTERNAL_ANCHOR` 是实验能力，只有在特定 ROM 的 IME token 附属窗口验证成功时才启用；可靠的 `IME_TOP_GHOST_HOST` 是输入法窗口顶部 32–43dp 的透明承载层，做出视觉上位于键盘外的效果，但它本质上仍属于系统授予的 IME 窗口。默认不请求 `SYSTEM_ALERT_WINDOW`，不挡宿主应用的实际光标和触控，也不对 OS 导航做越权修改。横屏/极低高度时允许缩短两个浮块或仅保留一个可点开的 AI 标记，候选栏依然保持自己的固定高度。

该版原型对应 `KEYBOARD-DEMO.html`，包含截图蓝裸键、独立双区、普通候选、工具菜单、九键、Emoji、剪贴板、文字编辑及语音/手写交互草图。**仅是网页模拟，不调用 JNI、真实 ASR、ONNX 或云端模型。**

### 9.2 流式协议与 Typewriter 的真实实现

AI 流式支持 OpenAI-compatible `chat.completions` 的 `stream=true` SSE（按模型提供商协议适配），后续可选 Responses 风格事件、WebSocket、本地推理 token stream；不是所有模型都支持 streaming，需能力检测。

1. 触发：默认完成词/短语或停顿 `280–450ms` 后，仅在用户主动允许的 App + 输入类型上发起；手动触发无防抖。
2. 请求带 `editorSessionId / revision / promptVersion`，抽取有限的光标前上下文（默认不超过 80 个字符）；主键/光标变化时立刻取消请求并清空过期浮条。
3. 片段增量到达先 UTF-8 增量解码，再按 **Unicode 字素簇**完整显示，不能将半个汉字或组合 emoji 渲染成替代字符。
4. UI 最多每帧更新一次（60Hz/120Hz），过快片段合并后渲染；**不为了“打字机特效”人为让已经到达的文字排队变慢**。可选 20–40ms 的轻微逐字平滑动画仅用于视觉插值，并设置“即时显示/平滑流式/关闭动画”三档。
5. 模型先产出有效片段即显示，不必等整句；尾部用温和光标 `▏` 标识流式；收包完成后移除并显示“插入”按钮。允许边流式边点击**当前稳定片段**插入，默认只允许完成后点击，避免误提交半句。
6. 流式结果只进入候选建议，**绝不自动写入宿主输入框**；当 Rime 正在预编辑拼音时，点击 AI 建议须先明确提交/取消组合态，避免拼音丢失。
7. 避免竞态：当用户点击插入时，校验当前 `sessionId/revision` 与焦点包名一致，随后通过唯一 `CommitController` 上屏；断网/模型 429/超时则静默消失或小状态提示，不影响本地候选。

**延迟与预算（设计目标，非已测结果）：** 本地 Rime 候选 P95 ≤80ms；AI 建议有意义的“首段可见时间”作为优先指标：若使用本地模型，目标 ≤150ms；联网模型在良好网络环境下以 P50 ≤600ms、P95 ≤1800ms 为调优目标，但实际取决于模型、首包和网络，不承诺全球网络可达。超过可配置等待阈值（建议 `1.2–2.0s`）不占据空白显示，用户继续正常打字；超过硬超时取消并记录匿名耗时指标。

### 9.3 候选来源严格分离

| 区域 | 候选来源 | 是否随 AI 流插入改变顺序 | 提交方式 |
| --- | --- | --- | --- |
| `RimeCandidateStrip` | Rime/选定词库 + 本地词频/本地排序 | **否** | 点击、数字快捷键、空格 |
| `AICompletionGhost`（右上悬浮块） | LLM 或专用补全模型返回的短语/句子 | 只更新右侧半透明小区域，不移动主候选/左侧拼音块 | 明确点击/手动快捷动作 |
| `SpellingHint` | 英文字典、本地编辑距离/拼写规则 | 可作为英文主候选但在稳定周期内不跳位 | 明确选择或按可配置自动纠错 |

### 9.4 AI 自学习不等于在线修改大模型权重

保留三层：`Rime userdb` 的本地已上屏词频；`PersonalRanker` 的近期/衰减/拒绝记忆；`AIProvider` 的语境增强。自学习只针对用户明确确认的输入，以及用户显式删除/忘词等反馈；默认不永久保存整个键入历史或原始上下文；可以限制作用域为某 App，需用户选择开启。

```
base Rime score + α·log1p(user_count) + β·recency + γ·context − δ·reject
```

- `Rime User Dictionary` 和个人排序器之间做好去重，避免同一上屏事件导致权重翻倍；模型升级/导入词库时保留权重和用户屏蔽词。
- **提示词与云端模型不是词库**：用户可自定义云模型负责候选补全，而本地候选/纠错仍由确定性组件负责；模型提供商不能读取剪贴板历史、原始按键流或其他 App 的完整聊天记录。
- 未来真本地微调须单独评估训练数据许可、功耗、反馈可靠性与隐私，不列为 V1 常驻功能。

### 9.5 隐私与上下文

敏感字段、密码/OTP、`IME_FLAG_NO_PERSONALIZED_LEARNING`、私密模式 **关闭 AI 浮条/联网及本地学习**；用户还可设置禁止启用的 App 清单。云端预测默认关闭，首次启用说明会发送哪些光标前文本、流量和预计调用成本。API 密钥通过 Keystore 加密方案保护，不记录或分享；默认不自动上传完整输入文本到任何模型。

## 10. 应用架构、模块边界与接口合同

### 10.1 整体链路

```mermaid
flowchart TB
  SYS[InputMethodService / InputConnection] --> S[EditorSession + PrivacyGuard]
  UI[KeyboardCanvas + CandidateStrip + Toolbar + BottomAccessory] <--> S
  AIUI[AiGlanceRail / FloatingRailHost] <--> S
  S --> CO[CommitController]
  S --> ENG[EngineRouter]
  ENG --> R[RimeAdapter / librime JNI]
  ENG --> T[T9Adapter: schema/plugin + fallback decoder]
  ENG --> E[EnglishEngine + SpellCheck]
  S --> PROV[ProviderRegistry]
  PROV --> H[Handwriting: ONNX / ML Kit]
  PROV --> ASR[Speech: System / Sherpa / Cloud]
  PROV --> LLM[AI: SSE stream / Local]
  S --> MEM[UserDB + PersonalRanker + Room]
  S --> TKN[ThemeEngine + Gestures + FeedbackEngine]
  CO --> SYS
```

职责：`InputMethodService` 不写复杂业务；`CommitController` 统一合成与提交；`RimeAdapter` 屏蔽 Rime C++ API；`FloatingRailHost` 只解决承载/显示/收起，不拥有 prompt；`AICompletionCoordinator` 拥有请求取消/流式合并与会话版本；`GestureArbiter` 解决上滑/长按/空格/退格冲突；`HapticAudioFeedback` 只处理声音与振动；所有 Provider 保留 `cancel()` 和功能探测。

### 10.2 目录与 Gradle 模块提案

```text
modular-ime/
├── app/                           # Compose 设置、向导、主题编辑器
├── ime-service/                   # InputMethodService, WindowInsets, bottom bar
├── ime-ui/                        # KeyboardCanvas, RimeCandidateStrip, AiGlanceRail
├── input-core/                    # EditorSession, GestureArbiter, CommitController
├── engine-rime/                   # librime JNI, schema install, userdb backup
├── engine-t9/                     # 已验证 T9 插件封装/回退 Trie 解码
├── engine-english/                # 词典、拼写纠错和英语语言规则
├── handwriting/                   # StrokeCollector, Segmenter, ONNX/MLKit adapters
├── speech/                        # Android, Sherpa, Cloud ASR providers
├── ai/                            # Provider, streaming parser, revision gate, privacy
├── personalization/              # 词频、近期、拒绝词、导出与重置
├── feedback/                     # soundpool + haptic engine + presets
├── theme/                        # M3 role mapping, tokens, 8 preset themes
├── features/                     # 剪贴板、Emoji、编辑面板、快捷语
├── data/                         # Room/DataStore/Keystore
├── packs/                        # 词库与模型清单（发布前验许可）
├── benchmark/                    # 26/T9/手写/AI 流式性能与输入准确率
└── docs/index.md + docs/design.md + docs/licensing.md
```

为了首版编译与调试效率，不强制每个目录都建立独立 Gradle module；只有 JNI/引擎、Provider、IME/UI 等重依赖部分独立，其他以 package 分包即可。持续维护 `docs/index.md`（页面/组件/动作）和 `docs/design.md`（交互与色彩系统）。

### 10.3 Provider 接口草案（技术设计，不是已运行代码）

```kotlin
interface CompletionProvider {
    fun streamCompletion(request: CompletionRequest): Flow<CompletionEvent>
    suspend fun cancel(sessionId: Long, revision: Long)
}
sealed interface CompletionEvent {
    data class Delta(val text: String) : CompletionEvent
    data class Done(val usage: Usage?) : CompletionEvent
    data class Failed(val reason: PredictionFailure) : CompletionEvent
}
interface HandwritingRecognizer {
    suspend fun recognize(strokes: List<InkStroke>, mode: ScriptMode): List<InkCandidate>
    suspend fun modelStatus(): ModelStatus
    fun cancel()
}
interface SpeechRecognizerAdapter {
    fun recognize(audio: Flow<ShortArray>, language: String): Flow<SpeechEvent>
    fun stop()
}
```

事件都必须通过 `sessionId / revision / editorPackage` 门禁，不匹配即丢弃。UTF-8 增量解码、字素合并和候选更新属于本地确定性流程，不能交给模型任意输出系统操作。

### 10.4 窗口、输入与泄漏边界

- 浮条承载 `OverlayHost` 的使用必须通过专项真机 Spike：验证 `PopupWindow`/IME 附属弹窗对不同 API、手势与全屏 Activity 的触摸行为；**禁止强制申请 `SYSTEM_ALERT_WINDOW` 以满足“漂亮的悬浮感”**。
- 所有 AI/ASR/手写本地结果在用户确认前都是预览，不擅自替换宿主现有内容。
- 手写一笔数据/音频帧不写入业务日志；退出对应模式及时关闭资源。API Token/密钥不得通过调试配置导出。

## 11. 设置中心、设计实验室与动作系统

### 11.1 设置导航（独立 Compose Activity）

```text
设置
├─ 输入方式
│  ├─ 默认布局：中文 26 / 中文 9 / 英文 26 / 手写
│  ├─ Rime 输入方案：雾凇 / 白霜 / 万象 / 朙月 / 自导入
│  ├─ 英文纠错、中文联想、词频、分词、简繁、中英标点
│  └─ 上滑数字/符号映射、九键拼音消歧、长按键位
├─ 外观与触感
│  ├─ 8 套主题 / 动态色 / 深浅色 / 高对比度
│  ├─ 主题实验室：背景色、中间板、按键、边框、强调色1/2/3
│  ├─ 透明度、键帽形态、圆角、边框、间距、高度
│  ├─ 动画强度、减少动态效果
│  ├─ 按键振动与音效：按键/候选/上滑/删除/工具
│  ├─ 顶部工具栏编辑、功能菜单排序
│  └─ IME 底部扩展栏：系统/自定义、左中右动作
├─ 手写
│  ├─ 键盘手写 / 半屏 / 全屏 / 笔迹样式与识别停顿
│  ├─ ONNX 基础模型 / ML Kit 可下载包 / 后端诊断
│  └─ 语言约束 Auto/中文/英文/混输
├─ 语音
│  ├─ 系统识别 / Sherpa 离线 / 云端 STT
│  └─ 中英混说、录音状态、权限与模型管理
├─ AI 智能输入
│  ├─ 云端 AI 授权与按 App 开关
│  ├─ 流式预览、首段超时/等待、触发停顿
│  ├─ 浮条样式与位置（允许时悬浮/兼容回退）
│  ├─ OpenAI-compatible 模型提供商/任务绑定
│  └─ 个人词频与本地学习数据查看/清除
├─ 效率工具：剪贴板、Emoji、文本编辑、常用语
└─ 隐私与关于：许可清单、数据清除、导入导出、反馈
```

### 11.2 工具与底栏动作统一

`ActionRegistry` 至少覆盖：`openDrawer / openClipboard / openEmoji / openTextEditor / openHandwriting / openSpeech / openAi / switchLayout / switchSystemIme / hideIme / openSettings / switchTheme / openPhrase / openSymbols / cursorLeft / cursorRight / undo` 等。支持按钮可见条件、点击/长按动作、图标、排序、默认/按布局配置；**保证至少一个可到达“收起键盘”“恢复默认”的路径**。

### 11.3 原型审阅说明

提供的 `KEYBOARD-DEMO.html` 是**纯前端交互式设计样稿，不是实际 Android IME**。它以 REF-02、REF-03、REF-08 的**键盘分区和真实比例关系**为优先，支持 5 套首发示范配色（产品规划仍为 8 套）、中文 26/九键/英文 26 的布局演示、无边框/描边/填充键帽、输入与候选点击、半透明双浮区、AI 字素渐进、工具网格和手势触摸。该 HTML 不提供真实拼音解码、T9 或 STT/ONNX 手写识别，所有候选与补全都是模拟数据；真实 IME 的系统下栏和 ROM 兼容只能通过后续 APK 验证。

## 12. 权限、隐私、数据安全

### 12.1 必须的能力

| 能力 | Android 技术 | 启用策略 |
| --- | --- | --- |
| 系统输入法 | `InputMethodService` 服务 + `BIND_INPUT_METHOD` 保护权限声明 | 用户必须亲自到系统设置中启用；无法绕过系统确认 |
| 上屏与编辑 | `InputConnection`、`EditorInfo` | 活跃输入会话内使用，不尝试读取其他应用后台 UI |
| 麦克风 | `RECORD_AUDIO` | 用户首次启动语音时请求；拒绝后其他功能正常 |
| 云端 API | `INTERNET` + HTTPS/TLS | 云端功能单独启用并展示传输对象 |
| 剪贴板 | `ClipboardManager` | 遵守 Android 当前默认 IME 与焦点限制，用户可关闭历史 |
| 振动 | 相关系统震动 API | 可关闭；根据系统权限及系统触觉策略适配 |
| 手写模型 | ML Kit 动态下载/自有模型管理 | 首次使用提示下载大小及失败兜底 |

- 默认不开启后台监听、无障碍监控、读取其他应用 UI、悬浮窗常驻等危险能力。
- 尊重密码/支付/OTP、 `TYPE_TEXT_VARIATION_PASSWORD` 及同类输入类型、`IME_FLAG_NO_PERSONALIZED_LEARNING`。
- 密码场景不显示历史剪贴板明文、不联网、不记忆输入；也不向模型发送上下文。
- 历史词条、Clipboard、Prompt 上下文分别设计“清空/导出/禁用”，不能把“清除缓存”冒充清除个人数据。
- API Key 使用加密存储，不进入崩溃日志或分享的配置文件；设置页密码视觉遮挡，连接测试仅发非隐私测试样例。
- 对外明确展示“AI 云端可能发送的上下文类型”并允许逐 App 禁用；所有默认云端输入增强均关闭。
- 禁止记录每个按键的原始全量事件流；性能 telemetry 仅聚合匿名耗时，无输入内容。

### 12.2 用户可见的隐私模式

- **标准模式：** 本地词频学习启用；云端 AI 默认关闭。
- **私密输入：** 关闭词频学习、剪贴板历史、AI 联想/网络请求及语音上传，敏感内容绝不持久化。
- **按 App 排除：** 用户在隐私设置中选择 App 后，那个 App 默认不能触发 AI 和历史学习。

## 13. 性能、兼容性与无障碍验收预算

以下都是**未实测的工程目标**，不是对任何开源方案的承诺；需以至少 3 台不同 OEM 真机校准。

| 项目 | V1 验收目标 | 测量方式 |
| --- | --- | --- |
| 点击反馈 | 当前帧反馈：60Hz 16.7ms 内尽量可见；120Hz 8.3ms 内尽量响应 | FrameMetrics / Perfetto / 高速摄影 |
| 26 键本地候选 | 典型拼音 P95 ≤80ms | 1000 条离线拼音回放 |
| 中文九键候选 | P95 ≤120ms，长串不爆炸枚举 | 按编码长度、消歧复杂度分组 |
| AI 首段可见延迟 | 良好网络 P50 ≤600ms，P95 ≤1800ms 的调优目标；超时退回不阻塞 | 模拟 3G/4G/Wi-Fi/无网/429 |
| AI 流式更新 | 至多每帧一次，UTF-8/中文/Emoji 不能乱码、候选不可跳位 | SSE 切块极端测试 |
| ONNX 单字手写 | 目标中端手机 P95 ≤150ms（**PoC 先确认**）；准确度另外验收 | 1000+ 真笔迹，按语言与字频细分 |
| 输入动画 | 关闭动效仍可用；动画阶段不漏键/重复上屏 | 60/90/120Hz，高频连击测试 |
| 振动/音效 | 不造成连续大量音频资源泄漏和按键延迟 | 静音/DND/震动关闭/不同厂商设备 |
| 空闲资源 | 基础 IME 不常驻大型模型，语音/手写按需加载或预热 | Android Studio Profiler |
| 兼容性 | Android 9–16（若 minSdk 待定为 28）；手势/三键、GMS/无 GMS | Pixel、OPPO/vivo、小米等真机 |

**手写质量需单独设门槛：** 对 200 个常用字、100 个生僻字、50 组形近字、不同书写方向/手指/手写笔分别测 Top-1/Top-5，不能把作者 CASIA 结果当作上线真实准确率；英文识别测试必须使用覆盖 Latin 的模型。支持点按、不使用上滑也能输入数字符号，TalkBack 读出主字与副字符，48dp 等效触摸目标，高对比度与减少动态效果。

## 14. 实施里程碑、依赖审计与风险

### 14.1 先做可行性验证，而非直接启动大型界面开发

| 阶段 | 验证目标 | 交付与退出条件 |
| --- | --- | --- |
| **PoC-A** | Rime + 26 键/九键解码 PoC | 在 Android 真机验证白霜与万象 Lite 的九键长句/候选/用户词典；选出 V1 主方案 |
| **PoC-B** | ONNX 手写模型包 | 验证 `ochwpro` 权重合法可用与 INT8 推理/字符覆盖；无权重则研究其他许可清晰的模型，不承诺强行打包 |
| **PoC-C** | 独立 AI 浮条 | 在至少 Pixel/国产 ROM 验证 IME 锚定弹窗，否则采用可靠的 `RESERVED_RAIL` 回退 |
| **M0** | 原生 IME 基座 | 中文 26/英文 26、候选/词频/基本工具栏、系统下栏适配 |
| **M1** | 九键与手势 | 中文 T9、上滑副字符、手势冲突仲裁、拼写与本地学习 |
| **M2** | 多面板与颜色 | Emoji/剪贴板/编辑、8 色主题、深浅色、圆角描边、音效/振动、工具栏与下栏编辑 |
| **M3** | 手写与语音 | 可用 ONNX/ML Kit 手写后端、三种手写布局；系统/离线/云端 STT |
| **M4** | AI 流式补全 | 透明 AI 浮条、OpenAI-compatible、按 App 隐私控制、流式取消与点击上屏 |
| **M5** | 稳定性/收尾 | 设备矩阵、离线与弱网、无障碍、性能、词典迁移、许可证/SBOM |

### 14.2 优先级风险

| 风险 | 级别 | 回避措施 |
| --- | --- | --- |
| 中文九键缺少可复用的 Android 插件组合 | 高 | 首先以 Xime/墨奇的代码与方案做兼容性对照验证，固定回退方案 |
| ONNX 模型**权重许可/下载缺失** | 极高 | PoC-B 确定合法权重获取；CASIA 商业用另行授权；未验证不随 APK 分发 |
| 真正外置透明 AI 预测条被 OEM 限制 | 高 | 不请求悬浮窗权限，可靠顶栏独立层自动回退 |
| 云端流式建议延迟超标/旧结果错插入 | 极高 | 延迟监测、取消、session/revision 校验、用户确认才上屏 |
| 音效/触感过量导致输入卡顿 | 中 | 异步预加载、去重、关闭选项、遵循系统模式 |
| 开源许可证冲突 | 高 | **librime BSD-3**、**雾凇 GPL-3**、**白霜 GPL-3**、**Xime GPLv3**、**万象仓库 CC-BY-4.0** 分别处理；依赖额外许可证逐项核对 |
| 手写与键盘悬浮模式对系统输入框遮挡 | 中高 | Android Insets 和全屏模式矩阵测试 |

### 14.3 依赖与法律边界

- [librime](https://github.com/rime/librime)：BSD-3-Clause；必须审查编译依赖/插件的独立许可。
- [rime-ice](https://github.com/iDvel/rime-ice)：GPL-3.0-only；[rime-frost](https://github.com/gaboolic/rime-frost)：GPL-3.0；[rime-wanxiang](https://github.com/amzxyz/rime-wanxiang)：仓库 CC-BY-4.0 及更细组件/词典声明，以实际版本为准；[Xime](https://github.com/ximeiorg/Xime)：GPLv3。
- [ochwpro](https://github.com/ximeiorg/ochwpro)：代码标 MIT，但不要用这点替代对**权重和 CASIA 训练集衍生结果再分发**的许可审查。[CASIA 学术数据许可](https://nlpr.ia.ac.cn/databases/handwriting/Application_form.html)明确数据商业使用须另议。
- [ML Kit](https://developers.google.com/ml-kit/vision/digital-ink-recognition/android)：Google SDK，非开源；模型按需下载；[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)：框架与所选 ASR 模型分别核对许可。
- 禁止打包参考截图中的品牌图标或私有资源；主题、音效、Emoji 图标需使用独立可用授权素材。发布前生成 SPDX/SBOM、NOTICE 与第三方许可证列表。

## 15. v0.2 验收清单

### 15.1 基础输入

- [ ] Android 系统能够启用 IME，任何输入框都可退回系统键盘，热启动不丢失 InputConnection 状态。
- [ ] **中文26 / 中文9 / 英文26** 均真正可打字，**不存在24键**布局；数字/符号、中文标点、邮箱/网址模式正确。
- [ ] 九键存在音节拼写选项和数字预编辑消歧，不把原始 T9 数字误提交到中文宿主输入框。
- [ ] 候选能空格上屏、分页、退格删除组合文本；主候选不会因 AI 出结果变动位置。
- [ ] 切换白霜/万象/雾凇等方案时，用户词典可保存、恢复并有许可证说明。
- [ ] 英文大小写、拼写建议、个人专业词保护与是否自动更正开关均正常。

### 15.2 手势、外观、工具

- [ ] 26 键主字母、向上滑副字符、长按菜单互不重复上屏；可按语言和 App 选择副字符映射。
- [ ] 一次上滑只提交一个数字/符号；空间/退格横向手势不被上滑误抢。
- [ ] 8 套主题完整可用；动态色、浅/深色、三重点色、中板背景、圆角、边框/键间距独立配置。
- [ ] Material 3 视觉扁平清晰；文字对比度/高对比/无动画系统模式均可用。
- [ ] 振动（轻中强/关闭）和音效（类型/音量/关闭）配置可保存，静音与系统偏好被尊重。
- [ ] 工具栏、Emoji、剪贴板、编辑盘、语音、手写、下栏左右动作均可返回和重排；系统下栏切换与收起正常。

### 15.3 AI 独立透明浮条

- [ ] **AI 浮条位于普通 Rime 候选栏上方**，视觉与候选区分离，出现/消失时不会把键盘挤到无法输入。
- [ ] 若 OEM 不允许真 IME 子窗锚定，自动回退到 IME 顶部独立透明行，**不要求 SYSTEM_ALERT_WINDOW**。
- [ ] SSE 不规则分块、拆分 UTF-8、Emoji/组合字符能够正常逐步呈现；不卡主线程，字符不乱码。
- [ ] 新按键/光标移动/焦点切换后立即取消旧请求，不出现旧建议错插入新 App。
- [ ] 未授权云端、无 API Key、断网、超时、HTTP 429 均不影响本地输入。
- [ ] AI 不自动写入输入框，用户手动选择后才提交；长输入先保护 Rime 组合态。

### 15.4 手写与语音

- [ ] ONNX 权重、字符索引、推理运行库及数据许可经核验才可打包；真机确认无 GMS 可用。
- [ ] 中文/英文模型语言能力真实覆盖，不用只包含汉字的模型假装可以输入英文；Auto/中文/英文/混合策略正确。
- [ ] 键盘、半屏、全屏手写均可撤销最后一笔、清空、选候选、返回键盘；ML Kit 失败可明确降级。
- [ ] 系统 STT、本地 Sherpa、云端 STT 的 Provider 接口/授权流程独立，拒绝麦克风不会导致 IME 不可用。

### 15.5 安全、授权与升级

- [ ] 密码/OTP/`IME_FLAG_NO_PERSONALIZED_LEARNING` 不上云、不学习、不展示敏感历史。
- [ ] API Key 不进日志、导出文件；可手动清空个人词频与剪贴板；模型包移除后基础键盘正常。
- [ ] 发布包含依赖许可证与模型权重来源；所有验收目标标记真实测量值而非凭估计通过。

## 16. 审阅决策与版本记录

### 16.1 已决项（不需要再次确认）

- `D-01`：24 键为错误输入，**已删除**，全键统一 **26 键**。
- `D-02`：语音使用已选 `SpeechRecognizer / Sherpa / 云 STT` 三 Provider 方案；TTS 不在本次语音输入链路。
- `D-03`：AI 候选须**在普通候选栏之上独立半透明/透明区域展示**，并可流式字素渐进。
- `D-04`：主题偏 Material 3、扁平简洁、有更多彩色组合；必须支持上滑副字符、手感与音效设置。

### 16.2 为后续工程验证保留的技术决策

| ID | 内容 | 本稿建议 | 验证节点 |
| --- | --- | --- | --- |
| P01 | 默认中文方案 | 白霜 / 万象 Lite 分别做 T9+26 键 PoC，按准确率/延迟选一个，不强绑定雾凇 | PoC-A |
| P02 | T9 开发方式 | 先移植成熟 Rime T9 插件与 Schema，失败再自建 | PoC-A |
| P03 | 手写首装模型 | 有合法可用权重且性能合格则 ONNX 内置；ML Kit 备用 | PoC-B |
| P04 | AI 顶部外置方式 | 子窗悬浮能用则用；任何失败自动 `RESERVED_RAIL` | PoC-C |
| P05 | 云端 AI 自动提示 | 用户显式开启，默认关闭，支持按 App 禁用 | V1 |
| P06 | 输入法底部下栏 | `SYSTEM` 默认；`ACCESSORY` 可选；实验 `NEGOTIATED` 不保证跨设备 | V1 |
| P07 | 正式授权与分发 | 默认按可能需 GPL-compatible 的开源发行设计；最终组件定版后审计 | 发布前 |

### 16.3 审阅记录

- 当前版本：`v0.2`（2026-10-28）
- 产品负责人结论：`[ ] 同意进入 PoC` `[ ] 修改后再审` `[ ] 暂缓`
- 必须修改：
- 可延后：
- 签审日期：

## 17. 开源项目与官方技术参考（2026-10-28 核对）

1. [Android InputMethodService 官方 API](https://developer.android.com/reference/android/inputmethodservice/InputMethodService) — IME 窗口、候选视图、生命周期、Insets。
2. [Android WindowManager LayoutParams](https://developer.android.com/reference/android/view/WindowManager.LayoutParams) — 输入法窗口/附属窗口类型与权限边界。
3. [Android 边到边布局和系统手势 Insets](https://developer.android.com/develop/ui/views/layout/edge-to-edge) — 不触碰系统手势区域。
4. [Material 3 Compose 颜色角色](https://developer.android.google.cn/develop/ui/compose/designsystems/material3?hl=en) — Primary/Secondary/Tertiary 与容器色阶。
5. [Android Haptics API](https://developer.android.com/develop/ui/views/haptics/haptics-apis) — 系统触感模式和设备振幅支持。
6. [librime](https://github.com/rime/librime) — C++ 输入引擎（BSD-3-Clause）。
7. [雾凇拼音](https://github.com/iDvel/rime-ice) 与 [T9 Schema](https://github.com/iDvel/rime-ice/blob/main/t9.schema.yaml) — Android 前端适配需验证。
8. [白霜拼音](https://github.com/gaboolic/rime-frost) 与 [墨奇 Android](https://github.com/gaboolic/moqi-im-android) — 白霜词频与 9/26 键布局、上滑副字符。
9. [万象拼音](https://github.com/amzxyz/rime-wanxiang)、[万象 T9 Schema](https://github.com/amzxyz/rime-wanxiang/blob/wanxiang/wanxiang_t9i.schema.yaml) 与 [九键设计说明](https://github.com/amzxyz/rime-wanxiang/wiki/%E4%B8%87%E8%B1%A1%E6%8B%BC%E9%9F%B3%EF%BC%9A%E9%87%8D%E6%96%B0%E5%AE%9A%E4%B9%89-Rime-%E4%B9%9D%E5%AE%AB%E6%A0%BC%EF%BC%88%E4%B9%9D%E9%94%AE%EF%BC%89%E8%BE%93%E5%85%A5%E4%BD%93%E9%AA%8C/646e2aa03350310fa39fbd9098ee01bba4175a04)。
10. [Xime Android 输入法](https://github.com/ximeiorg/Xime) — Kotlin/Compose/Rime/T9/本地 AI/手写与自定义参考（GPLv3）。
11. [ochwpro](https://github.com/ximeiorg/ochwpro) — Transformer 笔迹模型，ONNX INT8 导出与叠写 DP 参考（源码 MIT）；**[CASIA OLHWDB 数据授权](https://nlpr.ia.ac.cn/databases/handwriting/Application_form.html)** 对商业用途有独立限制。
12. [ML Kit Digital Ink Android](https://developers.google.com/ml-kit/vision/digital-ink-recognition/android) — 笔迹识别、模型按需下载、离线运行。
13. [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 与 [Android SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer) — 本地/系统语音识别。
14. [朙月拼音](https://github.com/rime/rime-luna-pinyin) — 轻量 Rime 基线。
15. [Fcitx5 Android](https://github.com/fcitx5-android/fcitx5-android) 与 [键盘/T9 改进需求](https://github.com/fcitx5-android/fcitx5-android/issues/377) — 英文拼写、Android IME 参考。

**说明：** 表中项目“有九键源码/功能”不等于其中任意插件都能在我们当前 JNI 编译组合中直接运行；项目 README/作者基准指标不等于我们的验收结论。开发前需要指定真实 commit、许可证和资源清单。

---

### 审阅结论（待填写）

- 审阅状态：`[ ] 同意开发` `[ ] 修改后开发` `[ ] 暂缓`
- 待修订章节：
- 审阅意见：

**文档结束。**
