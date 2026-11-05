# 组件与页面索引

应用／时段词频实验：`experiments/contextual-word-learning/model.py`为独立合成原型，`schema.sql`描述默认拒绝写入的稀疏事实与多标签关系；`test_model.py`验证时间边界、授权、交集与迁移，`benchmark.py`仅测桌面合成数据。没有生产挂载点，实际接入步骤与独立声明见[exp方案](experiments/contextual-word-learning.md)。

候选组织实现：`rime_candidate_organization.h`／`PatchedSyllabifier.cmake`以真实字典、消费范围和编辑元数据组织整词／前缀，保留懒续载；`rime_jni.cpp`／`RimeEngine`传递兼容的绝对地址。`ModularImeService.extendCandidatePool`共用横条／展开／外设池和进行中的请求，`EnglishEngine.exact`只查完整单词。`CandidateOrganizationRegressionTest`、`CandidateOrganizationTest`和`verify_candidate_organization.py`验证真实点选、学习与固定语料对照，见[Beta10记录](verification/candidate-organization-fix.md)。

候选组织研究：`CandidateOrganizationAuditTest`只在显式开启的测试APK读取固定180组语料，记录真实触屏、像素与原生候选消费范围；`candidate_organization_report.py`生成可筛选图册和逐项数据。该研究阶段没有修改生产排序／纠错／解码调度，见[讯飞与蓝心对照、统计、反例与后续方案](verification/candidate-organization.md)；后续实现见上方Beta10记录。

小蓝三态阅读：`AgentPanel.Presentation` 保存进程内草稿、选区和双阅读位置；`AgentPanel` 原生呈现单行／当前轮／完整历史，`ModularImeService` 挂载快捷栏、当前轮明确写入和严格撤销。`AssistantDraft` 动态读取可见Editable，`AgentThinking` 与前端对应工具只映射实际支持层级；App沿用 `ToolChips` 紧凑时序回执。

表单实验：独立 `FormAccessibilityService` 由用户系统授权，`FormFieldRules` 保护敏感字段，键盘 `read_form/fill_form_field` 以短期快照聚焦后交给CommitController；`AgentFormWindowTest` 验证实际原生／Chromium窗口与完整工具循环，`AgentPresentationTest` 验证三态与阅读状态。见[Beta9完整记录](verification/agent-form-interaction.md)。

大屏与外设：`HardwareCandidates.handlesEditor/showIdle`集中输入路由与空闲策略；`ModularImeService`区分窗口／编辑器生命周期和手动屏幕覆盖，销毁后清理延迟回调；`HardwareCandidateMenu`提供独立单词模式及屏幕入口。`SplitKeyboard`保留九键／数字完整左右盘，`SplitPanelRow`统一符号／表情／手写控件留白；`InkCanvas`处理中间起笔；`FloatingKeyboardViews`／`KeyboardRoot`实时拖拽和缩放，`floatXFine/floatYFine`持久化精度。`HardwareKeyboardSettings`复用`AppPicker`配置终端与透传；`LargeScreenPresentationTest`、`PeripheralLifecycleWindowTest`与可选真实`TermuxCompatibilityTest`验证几何、窗口和提交。见[Beta8验收](verification/large-screen-peripheral.md)。

中文英文候选：`EnglishEngine.exact`供`ModularImeService.lookupSupplementalCandidates`查完整单词，中文不使用未知原文／英文前缀补充；`suggest`保留英文单词模式的前缀、纠错与原文出口。`LookupIndexTest`、`CandidateOrganizationTest`覆盖真实匹配与兼容，`MeetingInteractionTest`用实际Rime／英文词表验证拼音过滤、英文点选及原拼音回车。见[原文修复](verification/candidate-literal.md)及[后续补充预算](verification/candidate-organization-fix.md)。

候选即时回显：`ModularImeService.startSupplementalMenu`复用PendingPreedit投影并行查询；`applyFrame`立即发布原生结果，已有补充则一起合并；`deliverSupplementalMenuWhenIdle`只为迟到重排等待输入停顿。`KeyboardRoot.onCandidateInteraction`在DOWN时保护点选／滑动目标。`changed`及取消路径废弃旧任务；相同结果不换绑定，分页保留原前缀。见[原生回归与新旧候选可用延迟](verification/candidate-responsive.md)。

候选显示历史：固定补充末尾的[后排方案](verification/candidate-tail.md)和等待全组合并的[一次显示方案](verification/candidate-atomic.md)已撤回；保留两轮证据，不作为当前设计。

候选显示回归：`KeyboardRoot.CandidateLabel`分离纠错绘制与操作撤销；`transitionCandidates`保留已隐藏词的占位；`AiInteractionTest`增加逐像素及剩余文字坐标断言。见[候选闪动修复](verification/candidate-flicker.md)。

小蓝与候选学习：`AgentSession`保存正文／工具的有序片段；`AgentWorkspace`／`AgentToolCard`显示紧凑记录，`AgentPanel`／`MarkdownText`提供原生快捷栏与Markdown。`AgentEditRules`、`AgentTools`通过CommitController校验精确写入与光标操作；`PublicWebSearch`提供受限来源回退，`VocabularyDomainSupport`按领域判断周期拓词资格。见[Beta7验收](verification/agent-controls.md)。

拼写排序：SHA校验的`PatchedSyllabifier.cmake`／`rime_bounded_correction.h`比较真实字面路径与纠错；`CorrectionMetadata`保留实际消费范围，`CandidateWeights`保留原生确认身份。`SpellingChoiceHistory`／`AiWordMemory`保存本地有界的拼写指纹选词统计；`ModularImeService`只在完整、已验证的明确采纳后记录，支持时间衰减和旧备份迁移。`PinyinLiteralRankingRegressionTest`、`PersonalCandidateIdentityTest`与`MeetingInteractionTest`验证真实词图、前缀、范围、学习及拒收，数据见[完整回归](verification/agent-controls.md)。

浏览器续接与首键：`ExtractedTextRules`／`EditorTextProtocol`统一Android窗口规则与内部来源；`CommitController`区分原生待回读、确认和重连凭据，`ModularImeService`分别处理原生epoch与严格AI版本。`KeyboardRoot`复用相同绑定的触控目标，真实状态改变仍刷新。`BrowserHostActivity`仅在测试APK使用真实离线Chromium；候选、冷窗口和快输对照见[Beta6底层修复验收](verification/browser-first-key.md)。

收紧键距背景：`KeyboardRoot.spacingBackdropBounds/dispatchDraw`补齐原键盘范围的两侧，`keyboardBackdropBox/backgroundMeasurements`统一照片视口与下次裁切比例；`SpacingBackdropTest`覆盖白底上的纯色／照片像素和范围外透明，见[本轮记录](verification/gap-backdrop.md)。

键位间距：`core/KeySpacingGeometry`从基准单元计算可伸缩键距；`TypingRow`保留键帽尺寸并移动／扩展触控格，`KeyboardRoot`调整键盘body范围和行间位置，候选与工具栏不扩张。默认2dp旧包像素对照、独立轴、缩放／分体与真实点按见[本轮验证](verification/key-spacing.md)。

冷启动与手写笔：`ModularImeService`用主线程拥有的启动令牌放行已有有序队列；`InkCanvas`按指针工具类型和ID收集笔迹、拒绝掌触与取消笔画，`GlobalInkArea`支持中／英26键笔尖直接进入快捷手写。`StylusFriction`与`StylusHaptics`对系统开放的当前笔设备执行器提供有界短脉冲，设备检测仅在手写笔设置页主动执行。`KeyView`按屏幕位移判定按键手势；确定性旧包失败、冷进程窗口与真实模型、120轮快输数据见[本轮记录](verification/cold-start-stylus.md)及[机器摘要](verification/cold-start-stylus/checks.json)。


Beta `1.1.0-beta1` / code10101：比较main `53310d4`的[详细更新记录](../CHANGELOG.md)与[版本构建核验](verification/beta-1.1.0.md)。本次版本整理沿用已有功能验收，新增版本号／签名／安装收据，不把历史阶段的用例数量累加为全量回归。


有界拼音纠错由 `rime_bounded_correction.h` 和受SHA校验的 `PatchedSyllabifier.cmake` 接入真实Rime词图。`SpellingCorrection`／`CorrectionMetadata` 携带实际轨迹，`PreeditMapping`／`CompositionOverlay` 绘制分类提示，`SelectedPhrase` 保留跨音节分字后的规范拼写；`CorrectionHabits` 聚合已确认类别，`CandidateWeights` 防止高频修正抢走精确词。`PinyinCorrectionRegressionTest` 验证真实消费与保护边界，`correction_regression_cases.py` 提供独立20组／1229条回归，`correction_fix_compare.py` 校验两个解码路径与确认语义。见[数据、快输对照、UI冷启动限制及交付收据](verification/pinyin-correction-fix.md)。

纠错研究由`tools/correction_cases.py`固定963条语料，`PinyinCorrectionAuditTest`在专用宿主真实点按，`PinyinDecoderAuditTest`隔离测量真实JNI逐键／批量路径；收集、OCR、人工覆盖和分层比较见`tools/correction_audit_*.py`。所有记录仅限显式启用的固定合成语料，不进入生产输入日志。见[纠错对照报告](verification/pinyin-correction-audit.md)与[复现协议](verification/pinyin-correction-audit/PROTOCOL.md)。

撤销反馈配置由Core `AiNoticePreferences` 统一提供开关、位置、渐隐及时长范围，原生MainActivity／PreferenceBundle与前端模型服务页同步。`AiNoticePlacement` 支持左右角与光标坐标，`AiEditNotice` 区分定位等待和实际展示：`wantsCursor` 只在需要时由IME订阅，回退锁定后退订，显示计时不包含等待。`AiNoticeOptionsTest` 验证首个PopupWindow位置、迟到坐标、两种消失方式与寿命，`AiEditUndoTest` 保留宿主安全回归。见[撤销选项验证](verification/undo-options.md)。

本轮外观与语音：`BackgroundCoverage` 计算联合视口与居中填充，`KeyboardRoot`／`KeyboardImageDrawable` 分发连续照片切片，`BackgroundCropDialog` 共享同一覆盖比例，`BackgroundCoverageOptions.vue` 管理三个覆盖区域。`AiNoticePlacement` 与 `AiEditNotice` 优先宿主光标、失效靠左，IME仅在小撤销可见时追加坐标订阅。配色示意 `functionKeyFill` 优先读取原生功能键元数据。

独立语音由 `SpeechApiPreferences` 隔离来源，`CloudSpeechDiscovery` 进行有界同源目录探测，既有 `CloudSpeechProbe` 实际验证无音频会话，`ModularImeService` 用对应指纹与Key执行识别。`SpeechApiEntry.vue` 的语音／模型双入口进入 `SpeechApiSettings.vue`，引导使用内嵌模态层；`BetaEnrollment` 与原生绑定流程不把Key回传页面。见[外观与独立语音验收](verification/appearance-voice.md)。

配色卡默认由 `PaletteSchemeMini.vue` 展示六键／空格／回车八色示意。`AppearanceView.vue` 的页面内复选框把 `realtime` 传入 `ThemePicker.vue`，仅勾选后才挂载既有 `PaletteKeyboardMini.vue`；引导页不传此选项，保持默认示意。真实IME及原生元数据机制不变。见[配色预览模式验收](verification/palette-preview-modes.md)，其中浏览器检查与未完成的设备回放分开记录。

候选稳定性由ModularImeService的联想等待／有效状态与KeyboardRoot的候选过渡绑定共同控制。固定候选视图保留真实未选词，立即退役已选词和全部旧命中；空闲显示ACK不能覆盖独立联想，有序原生正文提交保持写入并清除失效联想。真实词库／Rime集成复现和点击回归见[候选稳定性验收](verification/candidate-strip-stability.md)。

四列配色卡由 `ThemePicker.vue` 与 `PaletteKeyboardMini.vue` 展示。原生 `settings/PaletteKeyboardPreview` 提供Layouts键位/宽度及键面配色，MainActivity按签名缓存后发布，SVG只作缩略图；真实IME继续使用KeyboardRoot。`AiEditNotice` 优先定位宿主光标附近，定位无效时组成区靠左，并从出现开始渐隐，`aiUndoBadge` 开关在模型服务页、默认值及PreferenceBundle中统一登记。见[配色与撤销验收](verification/compact-palette.md)。

学习词查询由 `AiWordHistory.Lookup` 的不可变词序快照和 `AiWordMemory` 热度桶缓存支持，后台拼音／纠错匹配不持学习锁。`LatestOnlyTaskQueue.submitCancellable`／`AuxiliaryLookup` 提供辅助查询取消，`requestAuxiliary` 设500ms匹配预算，`changed` 使旧请求失效；`PersonalLexicon` 就绪索引仍即时召回。见[锁竞争修复验收](verification/memory-contention.md)。

六种质感由 `KeyboardTexture` 统一登记，`KeyView` 绘制键帽，`TextureKeyColors.baseFace` 保持Flat与原实体键帽的配色一致；`TriggerSurface` 提供有上限的共享凸面／内凹阴影图集。`TexturePicker` 展示设置与引导入口，桥接和备份均从枚举读取可选值。符号页继续独立使用平面网格。见[Trigger／Flat验收](verification/trigger-flat.md)。

符号面板的原生平面网格由 `SymbolPanel` 管理四列、共享底板、轻量按压及自适应行高；`KeyboardRoot.symbolBoard` 保留分类／网格各自的滚动位置。符号单格使用普通原生文字点击区，独立于 `KeyView` 键帽质感与键帽间距。见[符号网格验收](verification/symbol-panel-grid.md)。

个人词排序由 `PersonalLexicon` 的已就绪索引和 `CandidateWeights.savedWordWeight/rankLocal` 统一决定；`ModularImeService.publishFrame` 在建立点击快照前召回和排序，原生地址与显示位置分开。`AiWordMemory` 按既有半小时热度桶缓存权重，真实确认／恢复／清空后失效；`KeyboardRoot` 按首个显示项着色。见[个人词优先级验收](verification/personal-candidate-ranking.md)。

助手交互由 `AiPanel.setBusy` 统一锁定情景／语言及重复启动；`AssistantPreferences.orderedLanguages` 保存首格默认语言；`AssistantPromptEditor` 提供叉号／铅笔与多行回车。`EditorDirectionPad` 长按重复，`TouchpadJoystick` 固定速度，`HistoryToolGesture` 与 `CommitController.editHistory` 连接左右划动、宿主编辑历史及外设快捷键，仍区分精确AI撤销。详见[本轮验收](verification/assistant-controls.md)。

符号网格的原生质感与独立滚动由 `KeyboardRoot.symbolBoard`／`KeyView.scrollable` 维护；`CommitController` 统一记录已确认的 AI 逆操作，`AiEditNotice` 提供不抢焦点的完成提示和撤销。见[符号与 AI 撤销验收](verification/symbols-ai-undo.md)。

词库后续优化：`VocabularyManager`的个人词表与`VocabularyReviewPanel`分类内滚动；`VocabularyReport`独立展示阶段、场景、等待重试、结果分页和历史报告。`VocabularyInventory`在App数据worker核对已校验基础词库、外部词库、个人词及完整片段，`VocabularyExpansionClient`负责自适应限流续跑，`VocabularyReviewStore`保存报告和删除排除表。交互、容量及实际范围见[词汇报告验收](verification/vocabulary-reports.md)。

品牌落地页位于[`website/`](../website/README.md)，独立静态构建。GSAP负责桌面分段滚动与空间动效，手机采用自然流；原生四质感截图与网站配色独立切换，原图可查看。公开源码不含APK、服务Key或分析脚本。实现、浏览器检查与发布边界见[落地页验收](verification/landing-page.md)。

宣传素材：测试APK的`ShowcaseActivity`提供独立原生聊天/随手记宿主，实际IME负责全部输入和工具。重新拍摄的README图片见[来源与摘要](images/README.md)，环境、实际验证和未通过的采集试验见[截图更新记录](verification/promo-capture.md)，宣传片的三个待选脚本见[分镜方案](promo/storyboards.md)。

公开项目入口见[README](../README.md)，首次构建见[开发指南](DEVELOPMENT.md)，特色截图见[来源目录](images/README.md)。GitHub公开前检查、CI资源准备及联想生成脚本修订见[发布记录](verification/github-publication.md)。

`VocabularyWorkspace`把分页、连续加词、外部来源管理和周期分析接到生产Vue桥，文件/词典读取均在worker；`VocabularyManager`用个人/外部/整理三个页签统一管理。`SelectedPhrase.Step.spelling`保留同一已确认组合的原始拼写用于自造词入库；`VocabularyReminder`在原透明区显示到期入口。`AppearancePreferences.keyGapDp`、`KeySpacingGeometry`与`KeyView.surfaceBounds`分别统一分轴键距、固定键面和Glass遮罩，配色卡同时完整展示两强调色。`VocabularyUiReplayTest`覆盖实际Vue横竖屏与持久化，`VocabularyProviderTest`以固定合成资料验证真实场景拓词/主题接口。见[总体验收](verification/vocabulary-studio.md)、[词库与备份边界](verification/vocabulary-backend.md)、[周期拓词流水线](verification/vocabulary-review-pipeline.md)。

个人词库后端由 `data/PersonalLexicon` 保持五字段词条与单独来源元数据，兼容旧偏好、原子加密快照、50000条容量、离线可靠读音生成、待补编码、常用语统一分页及宿主确认构词入口。`data/ExternalLexiconStore` 按独立来源保存、预览和删除外部Rime/TSV词库，不写入Rime用户库；`core/HanReadingTable`、`LocalLexiconIndex`、`ExternalLexiconParser` 提供有证据的读音消歧、无逐键全库扫描的索引及有界整批解析。见[后端API、迁移和实际定向验证](verification/vocabulary-backend.md)。

输入补全、拼写建议与智能联想的独立深度偏好由`AiPreferences.passiveThinkingDefaults`管理，设置/备份共用校验；`ReasoningPolicy.passiveThinking`默认关闭或选最低真实档位。`themeThinking`专门优先中等、其次高，避免普通档位归一化升至超高。配色提示词暂未再改，见[旧版与当前完整原文](verification/reasoning-defaults-prompts.md)。

`ReasoningPolicy.requestLimit`区分功能正文预算、推理余量、已确认模型容量与固定小探测；写作/主题/长流使用更宽但有限的预算。语音快捷写作由`VoicePanel`呈现等待与实时写入；`SpeechExpressionPolish`验证模型仅按句添加表情，`CommitController.replaceTailContextual`核对原尾段后采用。`TouchpadJoystick`使用可调倍率及完整偏移渐进曲线。`ConnectionTestStatus`展示分组检测状态，`PolishSceneWizard`在两步完整确认后新增情景。见[本轮实现与验证进度](verification/voice-writing-controls.md)。

`ReasoningPolicy`按Chat兼容供应商、模型与显式格式解析实际思考档位、开关/力度/预算、总Token参数和结构化输出能力；`CompletionClient.probeReasoningFormat`只在主动选择时用固定文字逐档验证，`MainActivity`保持旧配置直到验证成功。`ThemeGenerationClient`使用同一策略、严格八色Schema或JSON校验，支持流式专用模型并隔离思考内容。`EditorContext`/`EditorContextReader`在停顿后异步构造光标前后和有界文档，`CommitController`复核原位置及右侧内容，`AiTransport`分别传入Chat资料、FIM后缀与Partial背景。`CandidateWeights.rankLocal`让已确认词按现有时间权重晋升，保持Rime索引；空格复用不可变候选点选路径。见[上一轮实现与实际验收](verification/theme-provider-context.md)。

剪贴板采集：`ClipboardText.snapshot/plain`冻结复制项并把HTML、URI和分享文字转为可保存文本；不请求外部链接或任意内容提供者。`ModularImeService.clipboardWorker`独立于学习/候选工作，正常销毁时排空已接受快照；隐私在采集时判断，显式关闭/私密/清空仍能阻止待写任务。无编辑框TYPE_NULL仅在剪贴板链路放行，AI与学习原有门禁不变；结束的受保护字段不再误挡后续复制。`ClipboardHistory.record`在文件锁内复核清空代次，跨实例旧写入不覆盖较新的顺序与去重标记。新隐私筛选保留实际凭据保护而减少普通文档误判。见[剪贴板采集与持久化验收](verification/clipboard-capture.md)。

连续刷新修复：`KeyboardRoot.pendingNativeInput/freezeCandidateBindings` 保留实际候选或工具栏的绘制内容，撤销旧触控绑定，真实结果到达后原位恢复；提交后的 `pendingCandidates` 仍负责立即清除旧词。`PendingPreedit.displayBase` 保留最近完整解码的显示结构，`PreeditProjection` 只映射确认过的分词边界与等价字形，防止源ACK造成音节区宽度反复跳变。`PreeditProjectionTest`、`PendingPreeditTest` 和 `MeetingInteractionTest` 分别覆盖格式、源ACK和真实Rime/原生控件等待状态；固定长文本性能对照不修改解码频率。见[验证与实测](verification/render-stability.md)。

FIM 简化引导：`OnboardingView` 不再收集独立 FIM 地址，`CompletionModePicker` 的引导模式提供原生风格复选交互；`FimEndpoints` 只从当前配置构造有界常用路径，`CompletionClient.probeFimEndpoints` 按序执行原有 FIM 语义验证并返回已确认的地址。`MainActivity.probeApiBinding` 原子保存成功的地址与协议，防止自身偏好监听器撤销结果；新主服务绑定不继承旧服务隐藏的 FIM 地址。`FimTransportTest`、`AiBindingFlowTest` 与引导回放分别覆盖路径发现、取消/失败边界及真实 Vue—原生绑定。见[本轮记录](verification/fim-discovery.md)。

资源恢复修订：`VerifiedDownloader.transfer` 处理真实分片续传、单次完整重试、缓存失配及有限断线恢复；在新响应可接受前保留原断点，最终仍要求固定长度和 SHA。`ResourceCatalog` 的固定主机包括新增词库 CDN 与 GH-Proxy .org；两个随包清单同步。`frontend/resources.ts` 统一全局下载条显隐，`App.vue` 在引导中也保留进度和状态弹窗，`workspace.css` 为其留出空间。`VerifiedDownloaderTest` 覆盖协议故障，`ResourceDownloadNetworkTest` 仅在显式参数下下载六项真实公开资源，UI状态回放与网络证据分开记录。见[本轮修复与实际验证](verification/resource-download-recovery.md)。

可选云语音：`QwenRealtimeClient` 处理百炼实时 ASR 会话、PCM16 发送、分段 text/stash/completed 和情绪元数据；`CloudSpeechProbe` 只做零音频验证，`CloudSpeech` 隔离真实录音与当前应用/编辑器授权。默认仍为 `OfflineSpeech`，不自动回退。`SpeechExpression` 在已确认句子上按真实情绪与内容做本地点缀，原始转写继续用于唤醒/写作，不增加语言模型请求。`SpeechSettings`、`LivelySpeechSettings`、`speech-settings` 提供显式云端选择和默认关闭的表情选项；引导根据已绑定 API、百炼地址与云语音验证结果逐级展示页面。`QwenRealtimeClientTest`、`AiBindingFlowTest` 和 `MeetingInteractionTest` 分别验证协议、保存门禁和隐私拒绝录音。

屏幕快速输入：`core/PendingPreedit` 维护尚未确认的源按键及有序原生 ACK；`KeyboardRoot.pendingNativeInput` 只回显待解码拼写，不提供候选或提交，固定候选槽清空旧绑定。`OrderedBatchQueue`/`RimeEngine.commandTyping` 在全局 FIFO 内合并尚未开始的连续字母、默认不固定降频，控制/生命周期/维护操作构成屏障。`RimeNative.appendSpelling` 验证原生 speller 条件后合并源编辑、保留真实完整语法与候选，其他情况回退逐键；`ModularImeService` 仅消费中间源 ACK，真实有序提交仍经 CommitController。

`BurstInputPerformanceTest`/`tools/burst_input_performance.py` 使用固定连续声母、插字标记及自然句夹具、完整校验语法模型，分别测控件回显、原生确认、实际解码批数与可选线程 CPU 时间；不读取或记录用户输入，不代表显示 FPS。`MeetingInteractionTest` 覆盖堵塞时即时拼写及确认、退格、拼写光标、清除、会话重启屏障。

外设与外观追加：`Candidate.nativeAbsolute` 保留 Rime 迭代器候选的索引性质，`RimeEngine.command(op10)` 标记，屏幕横向/外设点选统一使用绝对选择命令；`HardwareCandidateMenu`/`KeyboardRoot` 按实际内容测量、显示空英文工具行。`MainActivity`/`SettingsWebContainer` 与 `settings-editor-focus` 只交换编辑焦点状态，避免预览锚点抢焦点；`usePhysicalPresentation` 在同包外观预览保留屏幕表面。`app-theme` 映射自定义八色，`ThemePicker`/`ThemeEditor` 支持长按管理、原地更新与安全删除回退；`ensureSelfAiDefault` 仅默认自身授权，总联网和其他隐私门禁独立。

`AiSuggestionRules.completion` 共享单行/原文回显边界，`CompletionClient` 在Chat兼容 COMPLETE 中保留固定续写例子，显示前复核。`AiTransport`分离真正FIM prompt/suffix/choices.text、百炼Partial Mode与普通Chat；`AiBindingProbe/probeMode`仅在主动选择时固定内容验证所选单接口。默认Chat、成功才存aiCompletionMode、失败保持旧选项，无自动fallback；非默认选择不能用通用set/导入绕过验证。`fimBaseUrl`仅本机保存。`PinyinReadingValidator.matchesWithSingleKeyRepair`只为AI结果允许有界单处邻键/颠倒，原严格匹配不变。

`OwnEditorReadbacks` 为AI准备/写后校验提供原输入线程异步快照，未知绝对位置不猜测。`CommitController`按同owner与精确内容转换确认、采用或撤销待定补全，`ModularImeService`保留等待期间普通输入顺序，未采纳建议/同锚点阻止自动重发。`KeyView`隔离建议变化期间的接受键按压，避免建议取消后变成回车。`FimTransportTest`、`GhostCommitTest`、`SelfAiConfigurationTest`、`AiInteractionTest`、`AppEditorConnectionTest`覆盖传输探测、严格所有权、自用配置、触控竞态和真实外观网页编辑。性能、各方案对照和交付记录见[本轮验收](verification/burst-input.md)。

外设目标边界修订：`ModularImeService.hasPhysicalEditor/onKeyDown/physicalKey` 仅在缺少编辑器连接或 TYPE_NULL 时绕开输入法。普通文本框中的英文直输、退格、回车经 CommitController；物理 Shift/Caps 大小写及中文有序组词保留。`MeetingInteractionTest` 覆盖旧包会失败的英文连接写入和空连接透传；`PeripheralRepairWindowTest` 增加实际 Android 物理事件进入只支持 InputConnection 编辑的宿主验证。见[修复记录](verification/physical-editor-routing.md)。

四项输入修复：`rime_jni.cpp/commit_selected_prefix`在真实Rime选择后，经原生提交通知完成已确认前缀并重建未处理后缀；原生写入仍走CommitController。`ModularImeService`区分原始按键目标、英文直输与中文组词，配对透传原按键，原生候选加载依据会话/音节而非AI严格revision；自身组合区清除ACK不再清掉下一段拼写。

`HardwareKeyboardSettings`经`hardwarePreview`挂载专用原生输入框，自动用真实Rime准备预览，支持两套参数实时更新、重新显示与退出清理；预览禁止AI和学习。卡片菜单的屏幕键盘按钮及条形菜单长按中/英可退出外设展示。`AccessibilityCaptureService`和未导出的`AccessibilityCaptureRelayService`位于`:capture`，`AccessibilityCaptureClient`通过同UID Messenger接收连接状态和单次JPEG；`ScreenCaptureBroker`仍控制宿主、布局和取消门禁。见[四项修复与真实验证边界](verification/input-peripheral-repair.md)。

外设候选定位补丁：KeyboardRoot.hardwareAnchor/positionHardwareCandidates保留屏幕锚点，布局/绘制前按真实窗口原点重算；安全区域交集与紧凑编辑框避让由原生层完成。HardwareCandidates.place保留横向裁切光标的纵向定位；HardwareAnchorWindowTest验证实际Activity—IME窗口、真实CursorAnchorInfo和Rime候选。见[对照与截图](verification/hardware-anchor.md)。

键盘内常用语编辑：`PhraseDraftEditor`提供独立原生多行编辑器和本地InputConnection；`ModularImeService.editPhrase/savePhraseDraft/closePhraseDraft`负责目标隔离、引擎生命周期、验证和后台保存。`KeyboardRoot.phraseEditor`在候选栏上方挂载编辑区，触摸范围和悬浮定位包含该区域；宿主写入仍统一经过CommitController。见[专项验收](verification/phrase-editor.md)。

触摸板与工具栏补丁：`CommitController.beginCursorGesture/moveCursor`维护手势期间固定起点、延迟空格删除与宿主上下移动顺序；`ModularImeService`排队到终点完成后结束，`KeyGestureRouter/CursorTouchpad`补入抬手位移。`ToolbarEditor`独立编辑顶部/底部、按位置操作底部重复项，复用原生互斥确认和实时底栏预览。见[专项验收](verification/trackpad-toolbar.md)。

Beta1：`OwnEditorReadbacks` 为App自己注册且当前聚焦的编辑器提供同线程只读连接；宿主写入仍走框架连接和`CommitController`，失效token不回退为阻塞读取。`OwnEditorEditText`及AgentWeb自有WebView登记弱引用，`VoiceReadinessLog`只保存64条可用状态变化。`BetaEnrollment`从本机构建资产解析临时配置，不向Vue回传密钥。

`CommitController.consumeNativeCompositionAck`仅维护手写组合区的原生通知，不替代严格AI证明；`ActualHandwritingFlowTest`使用已下载真实模型验证自动上屏、候选触控和快捷手写结束。`AppEditorConnectionTest`走实际原生/WebView输入及TYPE_NULL焦点回交，工具预览延迟收起/恢复由`DeviceUiFlowReplayTest`验证。见[Beta稳定性记录](verification/beta1-stability.md)。

最新修订：`ModularImeService.voiceOwnsEditor` 隔离普通语音与拼音/AI组合写入，`AiWakeFlowTest` 验证真实EditText回调与迟到结果。`EditorDirectionPad` 统一4dp间隔。`NativeFeatureDemo.DemoPreferences` 正确继承行高与动画；`MainActivity.tourReceiver` 在结束时释放预览强制展开，`FeatureTour` 可原地重播。`onboarding` 移除后续章节空过渡，原生与App步骤间隔1.8秒；词库与备份动作使用窄屏等宽列。

本轮追加：`TouchpadJoystick.Mode` 区分默认跟随和位置控速摇杆；`KeyboardRoot` 顶层绘制活跃摇杆指示。`NativeFeatureDemo` 按键盘测量包装层，`demo_touch` 使用官方 Lucide pointer。`MainActivity` 普通外观采用透明原生焦点锚点、教学采用可见专用编辑器。`InlineSelect/ColorControl` 提供网页自己的选择弹窗；`FeatureHelp/FeatureTour` 对应简短步骤与固定播放底栏。见[开发与验收记录](verification/peripheral-settings.md)。

设置整理：`VocabularyManager/lexicon` 管理个人词库的对齐布局、校验和原生保存回执；`AppPicker/apps` 共用组件内滚动的本机应用复选列表，`InstalledAppIcons` 只为 PackageManager 已枚举应用提供有界缓存的本地图标，`SettingsWebContainer` 限定图标路径。`InlineSelect/ColorControl` 与 `BaseModal/modal-stack` 管理内嵌选项、颜色确认和最上层返回焦点；`workspace` 的 input-method 路由显示独立输入法状态及并排动作，完成引导后的显式设置导航退出手动引导回放。`core/Layouts` 的数字模式左右四行侧栏统一1.1权重。

`demos/DemoCatalog/FeatureTour` 对接原生脚本状态；`app-demos/AppFeatureDemo` 为领域词和万象提供标明不联网、不保存的完整预设操作教学。`AiPreferences.validateModel` 及备份白名单统一验证可编辑模型 ID；MainActivity、ModularImeService 和 ThemeGenerationClient 均读取配置，不固定覆盖用户选择。

外设候选与自动演示修订：`core/HardwareCandidates` 与 `ui/HardwareCandidateMenu` 定义条形/双层独立配置、真实候选分页、光标/编辑框锚点及屏幕钳制；`ModularImeService` 路由独立 Shift、方向翻页、原文回车和有序确认。`CommitController` 对宿主音节及提交的迟到回调保留内容证明。`NativeFeatureDemo` 是仅本 App 专用编辑器可运行的自动原生触摸脚本，AI预设明确标记且无网络，Rime采用独立无学习会话。`FeatureTour` 仅展示原生播放状态。

`TouchpadJoystick.edgeRepeat` 默认关闭，显式开启后外圈扩大到约90%可用行程；`ResourceReadiness` 区分检查、下载、准备与确认就绪，未知进度不再夹到99%。Vue `HardwareKeyboardSettings` 对应原生白名单及备份；`ThemeEditor/theme-flow` 分意象、生成、预览应用；设置工具栏入口直接打开原生调控页。当前测试结果见 `docs/STATUS.md`，未运行项目不作为完成证明。

无线实机修订：`frontend/onboarding.ts` 和 `OnboardingView` 管理紧凑分步，`ResourceOverview` 只呈现全资源总任务；`FeatureTour/HelpTip` 提供显式示例及真实编辑器练习。`SettingsWebContainer.imeVisible` 驱动导航隐藏，顶部返回与 `workspace` 滚动记忆配合；`TouchpadSettings` 通过原生原子确认处理冲突。`SettingsPublicationTest`、`DeviceUiFlowReplayTest`、候选生命周期及手势专项记录真实运行结果，见[无线验收记录](verification/device-ux-stability.md)。

会议App重构：提供的v1.4.1 Vue工作区已接入原生AgentWeb，三导航、四步引导、六项外观与独立AI设置使用真实桥接状态。外观的预览是原生EditText呼出的本IME；主题、图片裁剪、底栏调节、个人词库通过原生白名单保存。见[Vue映射](verification/meeting-vue-app.md)、[原生外观](verification/meeting-appearance.md)。

资源下载：`resources/ResourceCatalog`提供固定文件、字节、SHA与镜像清单；`VerifiedDownloader`负责断点/切源/原子安装，`ResourceDownloadService`维持用户发起的后台任务，底层 `ResourceNetworkPolicy` 保留旧偏好兼容，新下载统一取消 Wi-Fi 限制与模型子集选择。词库先就绪，语法/语音/手写分别报告真实状态；`RimeResources`在安全边界部署并重载。主APK不包含大词库/grammar/ONNX，保留runtime/小型索引/许可。详见[来源校验与限制](verification/meeting-resources.md)。

快捷手势与外设：`KeyGestureRouter`区分静止 400ms 录音、移动光标、双击滑动选择和删除手势；`GlobalInkArea`只从字母起笔接管临时手写，`CursorTouchpad`是编辑盘的可选模式。`ModularImeService`负责真实物理键事件、第二位AI建议及Tab采用，并由`CommitController`统一上屏；现有文本关键词仍为候选点按入口。alpha03 会议范围见[总验收记录](verification/meeting-acceptance.md)，本轮 alpha04 以[无线实机修订](verification/device-ux-stability.md)为准。

按住语音：`speech/HoldSpeechSegments`约8秒封段、FIFO累计与当前段修订，最多两个等待段、一个推理及当前采集；`OfflineSpeech.startHeld`独立采集、合并UI最新revision并在松手时完成。取消清音频，饱和明确提示且保留已接收段，普通语音静默结束不变。见[边界、13项单元与35秒实际通道验证](verification/meeting-voice-hold.md)。


会议外观/大屏源码：`core/KeyboardAppearance`定义质感、分离行及键帽尺寸边界，`core/Theme`保留新四浅四深与旧主题兼容；`data/AppearancePreferences`统一命名八色自定义校验。`ui/KeyboardBackground`后台有界解码与单次共享Glass雾化，`TypingRow`独立左右触区，`FloatingKeyboardViews`提供拖动/缩放；`KeyboardRoot.hardwareMode/hardwareAnchor/touchRegion`复用候选条并让外围触摸穿透，`selectionCard`提供强调色选中态。`PreferenceBundle`扩展外观、快捷手势与明确保存个人词库白名单，临时预览/秘密/授权不导出。源码与待测边界见[会议实施记录](verification/meeting-appearance.md)。

背景裁剪：`settings/BackgroundCropDialog`共用`decodeSource/keyboardAspect/saveBackground`，依次处理有界本地EXIF解码、真实预览或布局比例、PNG与平均色保存；`MainActivity`仅负责IO调度及UI回调。裁剪保留宽屏真实比例，输出沿用1200×2400分配上限，唯一私有临时源在结束时删除；照片与网格分开绘制，revision同时触发服务刷新并使背景缓存失效。`BackgroundCropFlowTest`走真实Dialog、当前设备尺寸和原生绘制链路，结果见[总验收](verification/meeting-acceptance.md)。

原生交互修订：`HeightMotion`/`MotionProgress`按显示帧合并高度更新并限制长帧跃迁，`MotionFrameRate`在动画期间请求最高同分辨率刷新率；`TypingRow`复现参考节距并保留连续触控区域。`EditorDirectionPad`提供四扇区与中心选择，`CommitController.key`发送有时戳的虚拟键盘DPAD/Shift。`ClipboardHistory`在私有文件中保存完整本地历史，服务监听默认输入法可读的新复制事件，列表只加载短预览；多选操作与常用语频率/置顶保留。`KeyboardRoot.adjustBottomToolbar`实时预览三个底栏滑块，Vue与备份采用相同范围；`AiPanel`使用Lucide图标Tab与固定动作栏。见[实现、测试、帧数据与截图](verification/ui-refresh/README.md)。本条取代下方历史“仅系统当前剪贴板”描述。

语音直写修订：`WakeTriggers.voiceRules`将名字语音与可配置文本动作分开；`ModularImeService.startVoiceWriting`返回原键盘，使用`CompletionClient.Profile.VOICE_WRITE`直接流式上屏。`invokeWake`恢复文字入口原动作，`AssistantDraft`不自动因语音结束生成。`AiContracts`与`CompletionClient`仅为语音写作提高输出预算和超时，普通业务不扩容。`aiPreviewMode`在服务、Vue、原生设置和备份中默认`composing`，保留显式`visual`选项。见[语音直写与默认值验收](verification/ai/voice-direct-writing.md)。

纠错习惯：`core/CorrectionEvidence`从真实Rime读音/已供给音节提取单次邻键或换位证据，`Session`暂存部分选词，服务仅在`CommitController.commitObserved`验证上屏后写`data/CorrectionMemory`。`core/PaletteUsage`统一短期热度与跨14天稳定晋升；`cpp/rime_correction_weights.h`严格解析最多128条聚合规则，使用固定表及JNI会话局部作用域影响现有纠错路径。`PreferenceBundle`保存词典组的聚合习惯；清除学习同时清除常用语频率和永久下限。见[专项报告](verification/ai/correction-habits-voice-wake.md)及[14份开销记录](verification/performance/correction-habits/README.md)。

语音助手：`core/WakeTriggers`实现录音开头的可修订唤醒路由与手动文本入口；`ModularImeService.showVoice/consumeVoiceRoute`将转写和指令分流，`VoicePanel`显示星标、指令预览和仅唤醒后待机。`invokeWake`与`AssistantDraft`保持当前输入方式并隔离指令；`CommitController.stream/finishStream/consumeStreamAck`验证主动助手流式写入和自身选择回调，普通`ghost`仍独立预览。`AiWakeFlowTest`用本地拦截SSE验证生产路由，不作为真人ASR准确率证据。

长串拼音性能：`cpp/CMakeLists.txt`的`IME_OPTIMIZE_NATIVE`令Debug原生模块使用`-O2`；`tools/long_input_performance.py`与`LongInputPerformanceTest`只在显式开启时运行真实引擎固定夹具，校验安装APK身份并输出聚合指标。基线、三个独立优化分支、组合和最终选择的21份数据见[长串实验](verification/performance/long-input/README.md)。

确认候选清理：`KeyboardRoot.frame/pendingCandidates`在保留42dp候选层时立即释放已经上屏的词与点击绑定；`ModularImeService.showAssociations`在异步结果到来前使用该等待态。`AiInteractionTest`与`ImeCandidateLifecycleTest`覆盖容器不变、旧候选不可点及阻塞联想的真实选词场景。后者通过框架虚拟getter注入普通编辑器元数据，不读取Android隐藏字段。

Emoji 默认黄皮：`core/EmojiLexicon`在建立查询索引前过滤肤色修饰符，`all/search`共用同一语料；服务常用页在排序截断前按当前表情/颜文字集合筛选旧使用记录。`EmojiSkinToneTest`覆盖五种修饰符、复杂组合和非肤色的颜色保留。

候选渲染性能：`KeyboardRoot`复用候选行/文字View并拒绝按下后已换绑定的点击；`CompositionOverlay`缓存可见状态和纠错范围，避免辅助候选返回时重复拼写排版。独立诊断入口`tools/typing_performance.py`显式运行固定合成数据，不记录真实输入；详见[性能测量](verification/performance/README.md)。

右上AI建议学习：`core/AiWordHistory`以有界个人词和聚合曝光/采用次数记录学习；`data/AiWordMemory`接入本地频率存储、实际读音检索、备份和清除。`CommitController`将宿主提交与可验证采纳分开，只有确认写入的建议才进入记忆。隐私或关闭学习时不写入也不提供个人候选。

Emoji与联想学习修订：`AiWordHistory.learn/learnAssociation`接通已确认的普通候选、Emoji和联想；`CandidateWeights`统一合并与稳定排序，保留本地槽位和原生索引。`EmojiLexicon`与`AssociationLexicon`在截取前排序，命中缓存也更新权重；`PinyinReadingValidator.singleKeyRepairRule`只从已采纳且唯一可验证的AI纠错提取聚合错误类。备份沿用原词记忆格式，普通采纳不增加AI计数。见[验证与复测](verification/candidate-learning.md)。

逐字组词学习：`core/SelectedPhrase`聚合同一原生拼写轮次已确认的汉字片段；`CommitController.confirmedWordTail`以实际尾部、连接和端点验证连续性，完整消费源后才记忆整词，取消/改写/失焦/隐私或提交拒绝则清除临时状态。真实前缀仍立即上屏，后续按键不取消已排序的原生确认。见[验证与复测](verification/partial-selection-learning.md)。

灰色补全默认使用`aiPreviewMode=composing`，建议放在宿主组合区，设置明确说明直接发送可能包含未采用文本。可选`visual`只由`CommitController.ghost`暂存建议与宿主快照，`acceptGhost`才写入；`ui/CompletionPreview.kt`根据CursorAnchorInfo绘制不可触摸的IME子窗口，`CompositionOverlay.completionText`提供安全回退。Vue、原生白名单与备份共用缺省值，保留用户明确保存的模式。见[默认值修订](verification/ai/voice-direct-writing.md)和[独立预览边界](verification/ai/ghost-preview.md)。

工具栏：`ToolbarConfig`与`AppPrefs.toolbarItems`统一固定两端/中间最多五项；原生`ToolbarEditor`实现升高面板、工具卡长按拖入、插入重排与点按删除。Vue `ToolOrder`与备份兼容同一约束；底部栏独立允许重复功能并按位置编辑，全部工具目录仍唯一。Lucide `wand-sparkles`区分AI输入与`sparkles`助手，剪贴板保留`clipboard-list`，开关选中态来自真实偏好。

当前修订：`core/PredictionEligibility.kt`区分真实输入与AI灰色预览；`AiSuggestionRules.kt`限定短语与跨区域去重；`PinyinReadingValidator.kt`用随包真实读音逐字校验拼写建议。`setKeywordEntry`只作为手动AI入口；短语预测回归右上浮层，不再进入候选栏。`KeyboardRoot.collapseForCapture`与Broker布局版本门禁控制截图前收缩。

剪贴板监听可读的系统`primaryClip`新复制，并在私有目录维护最近300条完整本地历史；不加密、不导出或联网；`PhraseStore`独立保存多行常用语，复用`PaletteUsage`的衰减频率并支持置顶，`.bset` v3保留元数据并兼容v1/v2。`PhraseSettings.vue`管理原编辑顺序，键盘面板使用三列卡片。英文/Emoji词库及拼写校验读音在后台载入，避免IME启动阻塞。最新验证见[本轮报告](verification/ai/phrase-clipboard.md)。

剪贴板/常用语的操作底栏仅在长按复选时出现；`PhraseStore.addAll/setPinned/removeAll`一次持久化批量动作。系统数据复制/保存前再次检查有效性与敏感标记。普通常用语面板使用顶部加号新增。

拼写分节：`cpp/cmake/PatchedSyllabifier.cmake`校验上游源码SHA后生成本地编译副本；`rime_adjacent_correction.h`提供有界QWERTY邻键替换/相邻字母换位，`rime_min_abbreviation.h`以三态路径保留原有简拼与一次换位备选，并保护完整音节分节。两种纠错共享一次预算，不修改依赖缓存。`PreeditMapping`保留最小差异对齐；对应core、真实Rime仪器测试及host-native smoke覆盖精确错字符、原文回车与合法输入。见[输入纠错验证范围](verification/typing-corrections.md)。

离线语法：`third_party/grammar.lock.json`固定万象LTS模型；`tools/prepare.py`准备模型、署名及PACK；`cpp/CMakeLists.txt`静态编入Octagram对象，`rime_jni.cpp`显式加载模块。四个全拼/九键schema保留各自学习策略并共享语法评分；`RimeEngine.installAssets`沿用清单校验与原子部署。独立AI业务不受其接管。见[语法模型验收](verification/grammar.md)。

AI分流修订：`core/AiPrompts.kt`集中七类简短提示词，`core/AiSpelling.kt`提取未确认音节并保留已选前缀。`ModularImeService.scheduleAi/scheduleInline`分别协调拼写/灰色补全与上屏后预测，`KeyboardRoot.setAiCandidate`保持候选索引、`KeyView`处理笔形回车采用/刷新。`data/AiPreferences.kt`校验领域词与唤醒规则；Vue `AiSettings.vue`及MainActivity提供分功能直达和可选已有词库整理。`KeyboardRoot.syncNavigationInsets`处理冷启动导航重叠。验收、截图和边界见[AI分流报告](verification/ai/routes.md)。

无障碍截图：`ai/AccessibilityCaptureService.kt`提供主动单帧截图，`res/xml/accessibility_capture.xml`仅声明截图能力；`ScreenCaptureBroker`在已连接时使用此路径，否则保持系统授权。`AiSettings.vue`展示连接状态并通过MainActivity进入系统无障碍设置。Android 11以下组件禁用。见[专项验收](verification/ai/accessibility-capture.md)。


AI会议实现入口：`ime/ModularImeService.kt`协调原生场景/编辑版本/指令缓冲与采用；`ui/AiPanel.kt`提供稳定流式结果面板；`ime/AssistantDraft.kt`隔离指令；`ime/CommitController.kt`独占宿主写入与灰色预览；`ai/CompletionClient.kt`处理DeepSeek Flash有界SSE。`ai/ScreenCaptureBroker/Activity/Service`实现一次系统授权截图。`frontend/src/components/AiSettings.vue`管理能力和应用情景；`BackupSettings.vue`、`data/PreferenceBundle.kt`负责`.bset`分组转移。`core/AiContracts.kt`保存纯逻辑契约。完整验证另见[AI验收报告](verification/ai/README.md)。

AI 设置与备份字段、恢复边界和浏览器测试见[专项记录](verification/alpha02/ai-settings-backup.md)；真实 Android / Rime / 提供商结果以 AI 验收报告为准。

最新修正：文字编辑恢复原布局。`tools/generate_mode_icons.py`维护输入方式图标，输出`app/src/main/assets/mode-icons/*.svg`和同源原生VectorDrawable；`KeyboardRoot.inputModes`处理角标、方形目标及当前模式强调色。下方“文字编辑动作复用顶部栏”为已撤销的上一批设计。

最新面板修订：`ui/VoicePanel.kt`管理语音待机/录音、顶部语言选择及内嵌列表；`KeyboardRoot.tabHeader/centerHeader/inputModes`复用固定顶部栏和方形模式入口；`ModularImeService.showClipboard`改为剪贴板/常用语Tab。表情搜索移除粘贴/清空按钮；此前双栏方案已被替换。详细行为见[设计约定](design.md)。

2026-10-29：蓝心输入法。`KeyboardAdjustView`保留拖动View实时调节；`KeyboardRoot.candidateBoard`增量跨格列表、`emojiBoard`局部查询；`ModularImeService`双栏剪贴板/固定常用语与语音语言选择；`SpeechModel`语言缓存与预热；`Feedback`原创合成预设；`CompositionOverlay`真实纠错波浪线；`settings/PhraseEditorActivity`独立常用语输入页，避免IME内部弹窗无法键入。

alpha02 主控实现与设备结果见 [实机记录](verification/alpha02/README.md)；Vue/AgentWeb 首轮见 [交接](APP-REBUILD-HANDOFF.md)，应用后续由用户接手的会话调优。

2026-10-28 实机参考走查与 alpha01 穿模复现见 [图文报告](device-audit/2026-10-28/report.html) 和 [实现约束/验收清单](device-audit/2026-10-28/README.md)。此报告不表示 alpha02 源码已通过构建或设备验收。

本索引反映当前源码，不反映全部设计愿望。表中应用包路径相对 `app/src/main/java/me/djyx/modularime/`，core 路径相对 `core/src/main/kotlin/me/djyx/modularime/core/`。

| 路径 | 职责 |
| --- | --- |
| `core/Model.kt` | 模式、候选、输入快照、会话代次、隐私判定、键位、手势分类 |
| `core/SseDecoder.kt` / `BoundedLines.kt` | SSE 事件边界、长度上限、Unicode/秘密字符串防御 |
| `core/EnglishEngine.kt` | 小型英文词典/编辑距离建议 |
| `core/AssociationLexicon.kt` / `engine/AssociationEngine.kt` | 实际词库前缀续词、SHA校验、异步本地联想 |
| `core/PreeditMapping.kt` / `ui/CompositionOverlay.kt` | Rime音节caret映射、两侧内容测宽、范围高亮、展开滚动与精确触控 |
| `core/AiPrompts.kt` / `core/AiSpelling.kt` | 场景提示词、音节优先消歧、已选前缀与待选拼写分离 |
| `data/AiPreferences.kt` | 唤醒词动作白名单、领域关键词长度/格式校验、旧配置迁移 |
| `core/PaletteUsage.kt` | 常用符号/表情的长期次数与6小时衰减热度排序、稳定同分、有界聚合统计 |
| `core/Theme.kt` | 八主题与 HEX 校验 |
| `ime/ModularImeService.kt` | Android 生命周期、输入协调、面板动作与 AI 采用校验 |
| `ime/CommitController.kt` | 唯一宿主文本写入点、组合输入、回车、字素退格、固定锚点选区移动 |
| `ime/HandwritingSession.kt` | 手写当前字预览/定稿/候选选择/整字退格，结束识别与撤销生命周期 |
| `engine/RimeEngine.kt` | 串行 JNI 调用、资产校验部署、会话、userdb 重置 |
| `engine/RimeNative.kt` / `cpp/rime_jni.cpp` | Rime C API 桥接，UTF-8 与 JNI String 转换 |
| `ui/KeyboardRoot.kt` | 固定三层结构、可见AI精确触控区域、候选/工具栏、独立滚动符号侧栏与固定锁/删除、Emoji和颜文字单层分类、编辑选择状态与下栏 |
| `ui/KeyView.kt` | 原生单键绘制、触摸仲裁、上滑、长按、删除、空间光标 |
| `ui/LucideIcons.kt`、`res/drawable/lucide_*` | 官方 Lucide SVG 独立资源与系统 VectorDrawable；原件与哈希随包 |
| `ui/Feedback.kt` | 触觉、系统/自定义声音、静音/勿扰门禁 |
| `ui/InkCanvas.kt` | 笔迹采集、撤销、清屏、书写中暂停全部渐出、50ms后按笔数分配660ms总窗口 |
| `ai/CompletionClient.kt` | 真实 HTTPS SSE，严格取消、限长和错误隔离 |
| `speech/OfflineSpeech.kt` | 授权下载并核验的 SenseVoice ONNX，独立录音/推理、当前片段修订与静默结束 |
| `speech/MicrophonePermissionActivity.kt` | 明确权限提示，不在后台申请录音 |
| `handwriting/InkProvider.kt` | ML Kit 模型状态/下载与向量笔迹识别 |
| `data/AppPrefs.kt` | 轻量偏好、动作顺序、主题/隐私配置 |
| `data/SecretStore.kt` | Keystore AES-GCM 服务密钥；剪贴板不使用此加密层 |
| `data/LocalStore.kt` | 英文词条计数与兼容迁移；当前历史由 ClipboardHistory 管理 |
| `settings/MainActivity.kt` / `SettingsWebContainer.kt` | Vue静态设置资源与AgentWeb原生桥接、系统启用和权限入口 |
| `settings/ResourcePreparation.kt` | 引导资源准备与真实部署状态 |
| `frontend/` | 用户接手会话维护的Vue设置前端，构建到assets/settings |

## 设置页面

开始；外观；工具；AI；手写 / 语音；隐私。

## 工具面板

四列功能菜单；候选展开/分页；输入方式选择；Emoji/颜文字单层分类与混合常用网格；剪贴板；常用语；文字编辑；语音预览；键盘手写 / 加高画板。

## 开发约束

本地环境与 APK 打包入口见 [DEVELOPMENT.md](DEVELOPMENT.md)。`tools/setup_windows.py` 准备目录内工具链，`tools/dev.ps1` 激活会话，`tools/package_demo.py` 验证并复制真实 APK 到 `dist/`。应用与系统输入法显示名统一为“蓝心输入法”；包名和 JNI 路径保持 `me.djyx.modularime`。

`tools/emulator.ps1` 启动D盘独立Android 15虚拟机；`tools/emulator_test.py` 仅接受显式模拟器序列号，检查虚拟设备属性后安装和运行真实Android测试。环境与截图结果见[验收记录](verification/alpha02/README.md)。

新增宿主写入必须进入 CommitController。新增联网必须进入隐私与授权门禁。不得复用当前真实输入作为默认连接测试内容。新增工具必须有实际动作；未接通 Provider 用状态说明，不用随机结果冒充成功。

### alpha04 原生补充

`ui/DefaultScenarioPanel.kt` 管理按应用默认动作卡片；`ui/AiConsentPanel.kt` 管理逐应用授权；`core/TouchpadJoystick.kt` 管理相对偏移持续移动与迟滞。`ScreenCaptureBroker.readyForLayout` 防止授权窗口抢焦点期间误取消。`CommitController` 区分经过内容证明的宿主 ACK 与真实光标移动；AI 仍严格按 revision 失效。

助手工作流：`data/AssistantPreferences`统一回复逐条要求、润色情景、输出位置和语言设置；Vue `AssistantSettings`、`AssistantTextField`提供独立设置与五行编辑浮层。`AssistantPromptEditor`在原生工具栏之上承载本地指令，`CommitController.TextTarget`验证选区或整段原文，直接生成只流入宿主，预览生成只进入助手卡片。`AssistantWorkspaceReplayTest`验证真实Vue—原生页面和主题请求阶段的预览保持；`AiWakeFlowTest`验证实际SSE分段到达、单一输出位置、逐条回复配置及局部/宿主焦点切换。见[助手工作流验收与复测](verification/assistant-workflows.md)。

演示说明补丁：`DemoStepCaption`和`demo-timing.ts`统一展示当前动作及真实停留倒计时；`NativeFeatureDemo.State`经原生广播带出步骤阶段与时间，未知引擎等待不伪造进度。全屏手写或过高面板由`NativeDemoStepCaption`在原生窗口内显示同一说明，不增加IME测量高度。颜色选择内层弹窗打开/关闭后，说明随最上层窗口移动。`AssistantChoicePanel`共用于真实助手和教程，四项主动助手在引导中各有独立环节。见[逐步讲解验收记录](verification/tutorial-step-guidance.md)。

- [小蓝通用助手、双端 Agent 与快速关键词扩词](verification/agent-workspace.md)：工具边界、Beautiful UI 源码接入与验证。
