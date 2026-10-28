# alpha02 主控构建与实机记录

最新AI会议功能、构建产物和验收证据见[AI交付报告](../ai/README.md)。下方保留此前各轮键盘修复结果；当前APK哈希以[STATUS](../../STATUS.md)首条为准。

## SVG模式图标与编辑布局恢复 · 2026-10-29

用户要求不调整文字编辑布局：已恢复左侧操作/中央方向盘/右侧删除回车；只改变输入方式的图标与状态样式。新增`tools/generate_mode_icons.py`，同一组路径输出5份SVG及Android VectorDrawable；原生缩放/主题着色，不增加WebView或SVG运行时。数字、半/全角标单独排版。

- [178 输入方式实际截图](screenshots/178-mode-svg-refined.png)：九宫格、全键盘、EN、半/全屏书写，当前26键拼音强调色。
- [179 原文字编辑布局](screenshots/179-editor-original-layout.png)：左侧全选/复制/粘贴/剪切，中央选择与方向盘，右侧删除/回车。
- 181静态断言、完整Android主包/测试包/双ABI native及lint通过（0错误/65警告）；23项模拟器测试通过，17.318秒。core:test为UP-TO-DATE，没有冒称重跑51项。日志`.dev/mode-style-{core,static,build,emulator}.log`。
- APK资源SHA、v2签名和16KB ZIP对齐通过；293.1 MiB；SHA-256 `b26b99560c2016eb20e63a09d0f9f2ae4e61f0a24d26512b42d1a21ae3b71e3f`。未操作手机。

## 面板布局与语音待机修订 · 2026-10-29

本批只使用本地Android15模拟器。51项core实际重跑、170静态断言通过；主包/测试包及双ABI native构建通过，lint 0错误/66警告。最终23项Android测试全部通过（17.199秒），包含语音结束不导航、需显式开始、录音中切语言先停止且选择后不启动、方形模式按钮及局部表情查询不写宿主。日志`.dev/panel-core.log`、`panel-static.log`、`panel-build.log`、`panel-emulator-final.log`。

| 截图 | 检查内容 |
|---|---|
| [162](screenshots/162-voice-idle-after-silence.png) | 实际录音静默结束后保留页面，按钮恢复开始录音 |
| [163](screenshots/163-voice-language-list.png) / [165](screenshots/165-voice-manual-stop-idle.png) | 内嵌语言列表；English模式手动结束后待机 |
| [166](screenshots/166-phrase-tab-cards.png) / [173](screenshots/173-phrase-card-confirmed.png) | 常用语Tab、轻底色卡片、点击后宿主得到“你好” |
| [167](screenshots/167-emoji-single-search.png) / [168](screenshots/168-editor-toolbar.png) | 仅搜索栏；文字编辑动作复用顶部栏 |
| [174](screenshots/174-mode-grouped-final.png) | 两排四列方块目标，拼音/英文与手写分行 |
| [175](screenshots/175-ink-before-association.png) / [176](screenshots/176-ink-association-after-choice.png) / [177](screenshots/177-ink-continuous-association.png) | 真实ML Kit笔画识别、点“十”、继续联想“分”上屏 |

首次UI回放停在麦克风授权页，模拟器授权后继续；UIAutomator未包含IME窗口，错误的文本断言被放弃，改为截图核验，未将其算通过。171–172为IME重新绑定后操作过早的截图，不是成功证据；173–174重做确认。截图不证明每一帧无闪烁；代码消除了手写定稿到异步联想之间的工具栏切换。候选触感调用已统一，真实振感需要手机验证。

当前APK 293.1 MiB；资源SHA校验、v2签名、16KB ZIP对齐通过；SHA-256 `154a49073a72262ee86726e6aa7d6a2c4dad3f6871bd6eeec49efd03b18513b8`。下方双栏/搜索粘贴说明及旧哈希是历史记录。本轮仍限离线语音，没有更换模型或添加云服务。

2026-10-28，vivo V2509A / Android 16，1216×2640、560dpi。已切换 Android TLS 无线 ADB，配对码不写入项目文件。Vue/AgentWeb 首轮实现见 [交接文档](../../APP-REBUILD-HANDOFF.md)；用户已接手应用会话继续调优，主控后续只修改原生输入法、识别、图标及测试。

## 蓝心修复批次 · 2026-10-29

名称仅改显示名，图标、包名与文件技术标识保留。最新修复包含：拖动中实时调节且不替换触控View；子页Lucide返回图标；四种原创合成键音；连续联想等待期间保留候选；已下载手写/ONNX后台预热；渐变平滑静音波形；随键盘及auto/zh/en语音语言；64条增量Rime候选及全局索引提交；四列跨格列表；V语境收窄及原文提交；真实词典读音差异波浪线；麦克风占用提示；双栏剪贴板/常用语；按语言分组输入方式；表情关键词搜索。

验证：51项core、169项静态检查、完整Android主包/测试包/双ABI与lint通过。Android15虚拟机21项测试通过，新增拖动未松手即变化、Rime第65候选提交、真实CLDR中文/英文搜索且不写宿主、四音色MediaPlayer解码；语音真实官方音频auto中文→en英文→auto中文，手写预热后真实十笔画识别。日志`.dev/oct29-delivery-build.log`、`oct29-delivery-emulator.log`、`oct29-static.log`。首次编译错误和Lint自定义TextView错误均已修正，没有关检查或加基线。

截图151显示shi首64项，152向下加载到真实引擎全部86项；154显示剪贴板/常用语双栏。155–156发现旧常用语弹窗不主动唤起软键盘，改为独立`PhraseEditorActivity`输入页后复验。常用语固定存在右栏，长按编辑/删除。

最终常用语链路：[159 保存后右栏](screenshots/159-lanxin-phrase-saved.png)、[160 点击后上屏](screenshots/160-lanxin-phrase-inserted.png)。最后修正编辑页IME Insets后重新完整构建/lint并手动验证这条链路；上述21项全量测试发生于该Insets调整之前，不冒称最后又重跑全量。

交付APK为293.1 MiB，资源SHA、v2签名、16KB ZIP对齐通过。SHA-256：`f0a6e0da6717a11dd5d433561de7173ff5622b71318483cd6f95a65327cb4063`，元数据见`dist/BUILD-INFO.json`。APK技术文件名沿用jiayu，显示名为蓝心输入法。

边界：表情搜索英文直接输入，中文关键词显式粘贴，目前未做面板内中文拼音输入。SenseVoice沿用原多语模型，不声称引入了更强模型或提升混合识别准确率。官方手写仍动态下载，预热不能保证SDK内部首次推理零延迟。用户已确认本轮先完成离线语音，云语音接入不纳入本轮范围。普通应用不能保证通话中最高麦克风优先级，遵循[Android音频共享规则](https://developer.android.com/media/platform/sharing-audio-input)，实现占用检测和重试提示。OEM通话、长期热量/内存、真实混合语音准确率尚待真机。

## 本地模拟器验收 · 2026-10-28

用户手机不可用后停止真机操作，建立Android 15 / API35 Google APIs x86_64、Pixel 7、1080×2400 / 420dpi虚拟机。官方Emulator 37.2.12、WHPX加速、SwiftShader、3GB内存，运行时保存在`D:/CodexRuntime/jiayu-emulator`，不进入Git。只向`emulator-5554`安装和输入，未登录个人账号。

- 最新构建`.dev/emulator-final-build.log`通过：Android主包、测试包、双ABI native、lint 0错误/54警告；core沿用已运行的49项，本次Gradle显示UP-TO-DATE。`.dev/emulator-final-static.log`167项通过。
- `.dev/emulator-tests.log`：**17项全量通过，24.805秒**。包含CompositionOverlay 2、Composition 2、InkFade 3、InkModelPreparation 1、KeyboardGeometry 3、LucideDrawing 1、OfflineSpeech 1、PalettePanel 2、RimeIntegration 2。
- 真实Rime部分选词与caret、T9/ü、真实SenseVoice中英官方音频、官方ML Kit中文模型下载及“十”向量笔画识别均运行。生命周期受控结果测试仅验证写入语义；不是识别准确率证据。模拟器没有重复真人麦克风录音。
- UI回放发现中间caret后字母仍高亮，修正为高亮截止caret，并补充跨度断言；重建后全量17项再次通过。测试完成会结束目标进程，测试脚本已加入模拟器IME重新绑定及测试宿主冷启动。
- 首次全量15通过、2失败：代理导致官方手写模型下载中断；PalettePanelTest误取新增拼写区ScrollView。改为模拟器直接联网、按包含“常用”的实际符号侧栏定位后全部通过。未绕过SHA检查。失败日志保留在`.dev/emulator-tests-first.log`；模型直连成功记录`.dev/emulator-ink-direct.log`。曾误用依赖Kotlin CLI的test_core.py，随后改用已有Gradle核心测试入口，未把该失败算通过。
- 最新APK 293.2 MiB，资源SHA、v2签名和16KB ZIP对齐通过。SHA-256：`f966ab17dd8e219b6fc55a2e73b0391dc7644a1737b93df2c32f047bc1967351`。详见`dist/BUILD-INFO.json`。

| 截图 | 实际结果 |
|---|---|
| [141](screenshots/141-emulator-active-prefix-final.png) | 展开后点hao，当前ni'hao高亮，后续zhongguo白色，候选切到“你好” |
| [142](screenshots/142-emulator-next-syllable-final.png) | 选择“你好”后前缀下划线，自动继续zhong'guo，首选“中国” |
| [135](screenshots/135-emulator-pinyin-associations.png) | 拼音完整上屏后本地续词、固定圆形关闭按钮（高亮细调前，联想实现相同） |
| [146](screenshots/146-emulator-ink-recognized.png) | ADB两笔实际交给ML Kit，首选为加号，第二候选为“十”；不隐藏模型误识 |
| [147](screenshots/147-emulator-ink-associations.png) | 点“十”替换预览并定稿，随后显示“分、年、几年”等真实词库续词 |
| [148](screenshots/148-emulator-ink-close.png) | 点圆形×关闭联想，宿主“你好中国十”保留，恢复手写工具栏 |

137–139是仪器测试结束后IME尚未重新绑定的空键盘截图；143是过早连续操作，均不作为通过证据。模拟器目前保持后台运行，后续可独立于手机继续回归。

## 音节、联想与英文状态更新 · 2026-10-28

- 49项core检查、167项静态检查通过；完整Android/arm64-v8a/x86_64构建及lint通过（0错误、54警告）。日志`.dev/current-core.log`、`current-static.log`、`current-final-build.log`。
- 无线真机`.dev/current-device.log`共12项通过：真实Rime nihao/九键/ü/原文回车、部分候选与caret推进，原生两区宽度/超长/触控，Shift与单词状态，660ms笔迹、连续退格与编辑选区。展开高度细调后`current-final-device.log`5项几何专项通过。
- 真机回放：105–108/115–116，nihaozhongguo点“你好”后确认前缀下划线、剩余拼音着色、候选继续“中国”；完整上屏后离线续词出现且圆形×可关闭。110–111，英文单词模式hel候选选择hello、点句号/上滑逗号、关闭单词并开启Shift，宿主得到`hello.,H`。101与112为Shift及单词模式的不同状态。106–107是高度微调前截图，116是最终按内容收缩的展开区。后续117–119已因手机进入锁屏而弃用；点音节编辑只完成原生API和映射检查，UI操作待模拟器补测。
- 右侧AI碰撞和长文本由受控UI测试验证，没有为截图调用联网模型；不能作为在线AI服务可用性证明。手写点候选后的联想已接通，尚未获得这一轮用户实写反馈。手机随后不可用，停止操作并转本地模拟器。
- 验收过程中发现原有私密输入开启，先确认它阻止词典/联想，再仅为自有测试框暂时关闭；手机离开验收页后自动停止，未能恢复。已告知用户该设置需恢复。
- 最新APK 293.2 MiB，全部包内字典、联想和ONNX资源SHA通过，v2签名、16KB ZIP对齐通过。SHA-256：`6eff97b20b9c1f1b2937c92ca156a53aaf7506fc5efd670e70901f48fe210771`。

## 上一轮已执行 · 2026-10-28

- `core:test --rerun-tasks`：46项 PortableChecks 通过，包括近期热度上升/24小时衰减、聚合统计持久化、关闭学习、损坏数据及有界存储。后续手写改动未修改core，再次任务为UP-TO-DATE。
- 静态断言157项通过；`:app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` 通过，arm64-v8a / x86_64原生构建已纳入，lint 0错误/50警告。
- `.dev/alpha02-palette-device-tests.log`：5项通过（单层表情/固定操作、符号滚动/锁定、三项键盘触控与导航几何）。
- `.dev/alpha02-ink-lifecycle-device-tests.log`：5项通过（50ms渐出/书写暂停/1秒结束、下一字新笔画、连续三字逐字退格与点候选对照、组合修订、编辑选择范围）。生命周期测试用受控识别结果验证写入，不代替ML Kit模型准确率。
- 用户在已安装修复版中连续手写“甲鱼好”后连按退格，明确反馈“每次都能删除，已正常”。之前真实语音用户确认说话时出现文字；没有为这轮排序/手写修复重复录音。
- 前一批 `.dev/alpha02-tools-device-tests.log`：10通过+1条件跳过，含真实Rime nv/lv/nve/lve与ü显示、九键、ONNX中英音频、原文回车、图标、组合、触控、笔迹；手写下载专项曾独立通过。不是同一批13项全量重跑。
- 安装均为 `adb install -r`，保留已有模型与数据。APK内词库/索引/模型SHA验证、v2签名、16KB ZIP对齐通过。最新APK SHA-256：`53a3831f8f431a1e60adc96ee8e70f328cdcfb399e2e015d3cd790d2f950a369`。
- 早期测试遇到OEM后台冻结/Activity启动超时；改为前台入口后完成。保留失败日志。常用算法加入热度后，旧的纯次数驱逐期望曾失败，已按新算法更新并重跑46项通过。

## 新增实机证据

| 截图 | 结果 |
|---|---|
| 40–41 | 裸键手写底行与常规字母键，A/L侧边缩小，系统正体 |
| 42–44 | 编辑选择固定锚点，方向键扩展/回缩选区 |
| 45–50 | 符号成对插入定位、Emoji上屏后保留面板与字素删除；旧双层表情栏已被本轮单层替代 |
| 51–52 | nü→女与原文nv保留；Q/A/M上滑映射1、~、反斜杠 |
| 60–67 | 讯飞参考：符号分类独立滚动、固定锁/返回、锁变删除、重开复位；不是甲鱼功能证据 |
| 75–76 | Emoji与颜文字混合常用，连续选择😂后重进升至首位 |
| 78 | 同一级横向滚到“颜·开心”，点选上屏且分类位置保留 |
| 79–81 | 符号侧栏滚动不切内容；邮箱分类锁定连续输入@@，删除一次后重开常用，@首位且未锁定 |
| 83 | 手写修复版已打开且官方中文模型就绪；连续手写/退格由用户实际操作确认 |

含私人通知遮挡的截图已删除；74发生用户同步操作，不作为测试通过证据。所有操作限定在自有验收输入框，没有点击微信发送。

## 早期实机截图与观察

| 截图 | 结果 |
|---|---|
| 01–07 | Vue 引导真实 Rime/SenseVoice 就绪，系统启用/选中后进入首页；当时手写包已下载 |
| 10 | 独立 Lucide VectorDrawable：删除叉号、收起箭头正常 |
| 18–19 | xiaolian 的汉字、原文和😊在首屏候选；回车提交原始字母 |
| 20–21 | smile 检索😊，点选后追加 Emoji，结束拼音组合 |
| 26–27 | 真麦克风+随包ONNX；用户确认说话时出现文字、静默后返回。存在同音误识，用户期间编辑了结果，不据此声称整句准确 |
| 28 | 官方图标工具菜单；发现长标签换行，源码已加入单行自适应字号 |
| 29 | 历史：测试安装清理后的手写缺失状态；后续官方包重新部署且用户实写已完成 |

原图仅在本地 screenshots/，Git 忽略。误截其他应用及通知遮挡图不作为证据。

## 实现与边界

IME 保留透明预编辑/AI、固定本地候选槽、原生键区和独立导航留位。所有宿主写入经 CommitController，原文回车在同一 Rime 串行队列中取字母并清空。源码包含编辑、Emoji/颜文字、剪贴板、符号、工具排序、尺寸调节、半/全屏手写框架及始终/跟随勿扰触感策略。

Lucide 0.468.0 官方 SVG 保存在 assets/icons/，逐个生成系统 VectorDrawable，不运行手工图标绘制或路径拼接。菜单 layout-grid、剪贴板 clipboard-list、编辑 text-cursor-input、麦克风 mic、删除 delete。字母使用系统 sans-serif NORMAL，textSkewX=0、无假粗体，字号受键宽约束。

SCOWL 英文48,212词；CLDR Emoji4,178项英文/中文/拼音别名。😊对明确别名优先，移除仅变体选择符不同的重复展示。

SenseVoice 是非流式模型：录音与推理分线程，周期重识别有界音频以修订组合文本；最长30秒，有声后静默阈值1.8秒、初始无声等待8秒。不能宣传为原生流式ASR。不保存/打印输入或音频，退出/换编辑器使旧回调失效。

ML Kit 手写包由官方 SDK 下载，缺失即展示缺失；当前字预览/替换、下一字定稿与全屏原生覆盖区已实现。此次退格修复清除定稿/删除字的识别几何、撤销数据与延迟任务，残留笔迹仅用于显示；用户已实写确认连续退格正常。

仍需扩大验收：全屏/横屏与多App长期回放、软换行视觉行的上下选区、调节保存矩阵、勿扰策略矩阵、大字体/TalkBack。常用语弹窗和剪贴板长按操作已实现但本轮未逐项实机验收；隐藏AI已做触控区域回归，未在微信实际点击发送。参考在线业务、商店和翻译未实现，不能称全部功能已复刻。

## 排序与隐私

`PaletteUsage`：`ln(1+累计次数)+2×近期热度`，热度每次加1、上限6，6小时半衰期；保存半小时时间桶及汇总值，无按键事件历史、宿主文字或应用名。隐私/敏感字段和关闭学习不更新。点击期间不重排，重进常用再更新。同分稳定，无历史时使用未伪造次数的默认内容。
