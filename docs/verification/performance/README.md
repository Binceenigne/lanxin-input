# 输入性能诊断与基线

## 最新长串专项 · 2026-10-29

用户确认问题集中在长串未选词。已保存基线、按三个独立分支及组合分别实际测量，最终采用Debug原生`-O2`并修复上屏后旧候选等待联想才消失。96字母后半段JNI p95中位数37.207→7.491ms，192字母延长检查73.746→12.757ms；具体开销、原始数据、身份核验及范围限制见[长串报告](long-input/README.md)。下面为上一阶段组件优化记录，其旧的“Debug native未优化”描述不再代表当前交付；其历史动画检查失败仍未作为已解决。

## 本轮结果与移交 · 2026-10-29

完成辅助检索移出主线程、有界索引/缓存、候选 View 复用与版本校验、同编辑器隐藏再显示的候选恢复，以及英文展开页接收晚到辅助结果。所有本地 Rime 命令和提交仍按原队列顺序执行；AI 采用仍使用严格 revision。

**实际验证**：223项静态检查、65项 core JUnit（含53个 Portable 断言）、22项 HTTP/SSE 测试通过；Android主包/测试包与双ABI native工程构建通过，lint 0错误/90警告。最终性能代码全量仪器回归为 **135通过、5条件跳过、1失败**，失败项是 `PanelMotionTest` 的动画中间帧检查；新加5项服务生命周期测试全部通过。原测试和隔离原生窗口的诊断都曾仅看到567→0，诊断更新间隔一次为438ms；没有证据足以归因为本轮View复用或某次GC。一次单项复跑通过，不能据此把全量失败记为通过。用户随后要求交互/动画由其手工验收，已停止重复UI回放，撤回临时测试窗口与几何探针，保留原有断言和生产动画。

英文第一版优化实测回退（warm p95 6.747–10.241ms），该数据保留在 `optimized-debug-*`，未用作最终提升证据。最终去除学习词序Map重建与全量热排序后，另行运行同进程、交替顺序的新旧算法对照，每次结果均逐项一致：

| 最终 lexical 诊断 | p50 | p95 |
|---|---:|---:|
| 同进程旧英文算法 | 0.831ms | 4.216ms |
| 同进程新英文算法 | 0.073ms | 0.209ms |
| 英文首次未缓存查询 | 0.723ms | 3.024ms |
| Emoji 首次未缓存查询 | 0.202ms | 0.858ms |
| Emoji 预热后查询 | 0.010ms | 0.033ms |

这是一次固定夹具组件诊断，不能代表手机端到端延迟。英文/Emoji读取及建索引分别515ms/959ms，仍有后台首次加载成本。前一版三轮候选绑定新建View由p95 13降为0；root绑定CPU时间没有稳定下降，Rime往返出现整体漂移，本轮不宣称native解码变快。最终没有重新跑三轮all或ARM64手机基准。

原始聚合指标保存在 [measurements](measurements/)，只含固定指标名、数量、耗时和构建元数据，不含用户输入。`source_commit` 是测量时工作区HEAD，最终英文对照来自其后的本阶段源码改动；调试包与x86_64模拟器、native `-O0`边界不变。

`TypingPerformanceDiagnosticTest` 和 `tools/typing_performance.py` 是独立诊断入口。主控已在功能基线提交 `1d2f675` 上完成三次 Debug/x86_64/Android35 模拟器测量；实际最终编译、回归与对照结果见上方。普通全量仪器回归会条件跳过此测试；只有显式传入 `-e benchmarkTyping true` 才执行。诊断不启用联网、不访问宿主输入框、不使用个人词频；固定合成拼写只在测试内存中存在，输出只有固定指标名、耗时、数量和构建/设备类型元数据。

三次实际基线文件为 `.dev/typing-perf/baseline-debug-{1,2,3}.json`。下表是各次 p95 的范围，View 数量为各次一致的 p50/max；这些数据只代表该模拟器及组件夹具。

| 指标 | 三次基线 |
| --- | --- |
| English 查询 p95 | 3.493–5.110ms |
| Emoji 查询 p95 | 29.453–32.225ms |
| root.frame 绑定 CPU p95 | 1.476–2.736ms |
| 每次绑定新增候选 View p50/max | 11 / 13 |
| Rime 串行按键请求到回调 p95 | 5.901–6.642ms |

优化实现以排序前缀/首字母与长度索引替代英文词集遍历和逐词距离矩阵；Emoji 使用别名前缀、三字符及单汉字倒排索引，并在原别名上复核子串。查询缓存仅在进程内有界保留（English 前缀/纠错各96、Emoji 64），英文个人计数不进入查询缓存，SharedPreferences 的重置/恢复/跨实例更新会使计数快照失效。打字辅助查询使用独立后台线程，一个运行中任务和一个可替换待执行任务；没有停笔等待，也不共享 Rime 命令队列。每份显示候选绑定版本、输入会话、模式、原始组合串与来源，旧列表的 index 无法选中新的词。

首轮优化的三个真实结果仍保存在 `.dev/typing-perf/optimized-debug-{1,2,3}.json`：English p95 为10.241/6.747/8.309ms，比旧基线回退；Emoji p95 为0.189/0.138/0.081ms；Rime 串行按键 p95 为9.935/12.156/11.851ms。同期模型加载及全量回归也整体变慢，不能凭 native 源码没改就忽略 Rime 的回退，更不能宣称全面改善。

针对英文已进一步去掉每次重建学习词序 Map、合并去重整个 prefix 集及全量热排序：静态零权重顺序只缓存一次，动态学习项与最前面的未学习项只维护前11个不同规范拼写；前缀足够时不查纠错。大前缀回归约束热查询的词频探测量，并用旧算法验证大小写重复、负/零/正权重及学习变化后的完整前12项。该修订的最终性能由主控复测，不把代码检查等同提速。

## 运行

先由主控完成 core/static 门槛、完整 Android/native 编译并安装主包与测试包。脚本只运行已安装测试，不构建、不安装、不注入输入、不切换 IME、不读取 logcat。所有操作仅针对显式模拟器 serial。

```powershell
# 默认两轮测量，另有一轮预热；结果保存在被忽略的 .dev/typing-perf/。
python tools/typing_performance.py --serial emulator-5554 --label baseline-debug --fresh-process
python tools/typing_performance.py --serial emulator-5554 --label optimized-debug --fresh-process

# 分项检查，便于区分检索、原生队列和 UI 组件成本。
python tools/typing_performance.py --serial emulator-5554 --label lexical-debug --stage lexical
python tools/typing_performance.py --serial emulator-5554 --label rime-debug --stage rime
python tools/typing_performance.py --serial emulator-5554 --label render-debug --stage render

# 显式配对诊断：同进程交替旧/新 English，逐项验证完全相同的结果。
python tools/typing_performance.py --serial emulator-5554 --label english-paired --stage lexical --english-pair --fresh-process
```

`--fresh-process` 会结束本项目应用和测试应用的进程，测试仍不等于首次安装、清空数据或冷文件缓存。执行前后使用相同 APK 类型、ABI、轮数、词频夹具数量和设备状态；至少保留三次独立运行，比较各次的 p50/p95/max，避免把一次 GC/调度波动当成改进。`source_commit` 只表示工作区 HEAD；测前仍需确认当前安装包来自对应已构建源码。

也可直接执行：

```powershell
.dev/android-sdk/platform-tools/adb.exe -s emulator-5554 shell am instrument -w -r -e class me.djyx.modularime.TypingPerformanceDiagnosticTest -e benchmarkTyping true -e typingPerfStage all -e typingPerfRounds 2 me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner
```

## 指标含义

| 指标 | 实际测量 | 不能据此声称 |
| --- | --- | --- |
| `english_asset_load_and_index` / `emoji_asset_load_and_index` | 真实随包资源读取与构造；记录资源行数 | 每次按键都读磁盘 |
| `english_suggest` / `emoji_search` | 真实 EnglishEngine/EmojiLexicon 查询；英文词频夹具取自随包词典，默认512项 | 完整服务主线程延迟或个人词频 I/O 成本 |
| `english_first_query` / `emoji_first_query` | 另外24个固定且未预热查询的首次缓存未命中耗时 | 与旧基线直接对比（旧包未记录这两个指标） |
| `english_pair_indexed` / `english_pair_reference` | 显式开启的同进程热查询配对，交替执行次序，所有返回列表与旧实现完全验真 | 沿用不同进程/不同机器状态的旧数据得出相同结论 |
| `rime_start_roundtrip` | 本进程真实私密全拼 schema 的 start 请求到主线程回调 | 首次部署、真正冷启动或 release 解码速度 |
| `rime_serial_*_roundtrip` | 单次请求到回调，包含排队、JNI、回主线程调度 | 纯 JNI 时间 |
| `rime_burst_*` | 连续提交固定命令序列；校验全部回调保序与原文 commit 完整性 | 宿主写入延迟或丢字验收 |
| `root_frame_bind_cpu` | 主线程真实 KeyboardRoot.frame，包括候选绑定和 ghost 更新 | 全帧 GPU/呈现时间 |
| `candidate_new_views` | 每次绑定后相对上次新出现的候选子树 View 数量 | Java/native 全部分配量 |
| `root_measure_layout_cpu` / `*_software_draw_cpu` | 未挂窗组件的 measure/layout 与软件 Canvas 绘制 CPU 耗时 | 屏幕实际显示、GPU 帧率或触摸到高亮的端到端延迟 |
| `key_down_handler_cpu` | 主线程直接派发合成 ACTION_DOWN 的 KeyView 处理耗时；声音/振动关闭 | ADB 注入延迟、真实触摸硬件延迟或振感 |

`render` 阶段先从真实英文/Emoji 和 Rime 查询取得绘制夹具，使用独立临时偏好命名空间，不改用户主题或读取用户背景图。完整 `all` 在同一进程顺序执行这些组件，比较时不要和单项 stage 混用。此诊断没有测异步服务候选失效、AI revision、CommitController 宿主提交或按键端到端反馈；这些仍需专门回归与实际 IME 帧跟踪。

原来的 `english_suggest`/`emoji_search` 仍保持相同12个查询和预热，优化后主要测缓存命中；不能将其降幅套到任意首次查询。新增 first-query 指标分别报告，没有旧基线可比。`LookupIndexTest` 与实际随包资源的 `LookupIndexIntegrationTest` 使用旧算法作为召回及排序 oracle，覆盖英文学习变化、中文/拼音/子串、FE0F 去重和不同 limit；`LatestOnlyTaskQueueTest` 校验待执行合并、已投递结果失效、取消/关闭和异常恢复。

诊断新增各阶段的进程级 GC 次数/累计时间、分配/回收字节增量，以及结束时 managed heap 使用/保留字节；只记录数值，不强制 GC，不收集对象或输入内容。[Android Runtime 统计](https://developer.android.com/reference/android/os/Debug#getRuntimeStats()) 本身是近似值，也可能包含服务后台初始化的活动。`all` 的局部词库对象在 lexical 返回后可回收，其暂存对象可能影响随后的 Rime；Rime 本身请求到回调仍混有调度。可再跑独立 `--stage rime` 区分阶段影响；当前未凭旧报告确认 GC 是回退原因。配对 English 默认关闭，避免新增旧算法工作量混进常规原生比较。

## 实际 IME 交互复核入口（主控执行）

以下使用测试 APK 的 `ImeHostActivity`，其输入框不保存内容。用已安装的最终 APK，关闭 AI、开启英文单词模式，在真实键盘上点按固定夹具；ADB 的注入耗时不纳入性能指标。

```powershell
.dev/android-sdk/platform-tools/adb.exe -s emulator-5554 shell ime enable me.djyx.modularime/.ime.ModularImeService
.dev/android-sdk/platform-tools/adb.exe -s emulator-5554 shell ime set me.djyx.modularime/.ime.ModularImeService
.dev/android-sdk/platform-tools/adb.exe -s emulator-5554 shell am start -W -n me.djyx.modularime.test/me.djyx.modularime.ImeHostActivity
```

1. 英文逐键 `hell`：宿主显示组合文字；待系统确认 composing selection 后，真实 `hello` 候选仍出现且可点。选择后宿主恰为 `hello`，没有重复原串。
2. 再次输入 `hell`，点 `hello` 后立即点 `w`，再点 `o`：宿主应为 `hellowo`，新组合仍能出现 `world` 等真实建议。确认旧宿主 ack 不使刚输入的下一字母丢失。
3. 在上一步组合中把宿主光标移到首字母后：旧候选不能采用；点 `z` 应只在新光标处插入，不能采用原位置候选。真实光标移动仍使用原有 restart/session 守卫，AI revision 失效规则保持不变。
4. 中文逐键 `nihao`，点真实本地 `你好` 后立即点 `n`、`i`，再点 `你`：宿主应为 `你好你`，后一组合不丢字。若已有真实采用的记忆词，再对该本地记忆候选重复“选中后立即下一键”：手动选择按同会话有序提交，仅 verified 写入加强学习；右上 AI 采用仍严格检查 revision。

主控已在关闭 AI 的 Android 15 模拟器、测试 APK 专用输入框完成上述真实按键回放：`hell` 选 `hello` 后连续点 `w/o` 得到 `hellowo`；光标移到首字母后点 `z` 得到 `hzellowo`；`nihao` 选 `你好` 后立即点 `n/i` 再选 `你` 得到 `你好你`。截图为 [364](../alpha02/screenshots/364-performance-english-candidates.png)、[365](../alpha02/screenshots/365-performance-english-fast-next.png)、[366](../alpha02/screenshots/366-performance-cursor-invalidation.png)、[367b](../alpha02/screenshots/367b-performance-chinese-candidates.png)、[367c](../alpha02/screenshots/367c-performance-chinese-next-candidate.png)、[367](../alpha02/screenshots/367-performance-chinese-fast-next.png)。这些验证不代表 ARM64 手机延迟；冷启动词库仍需就绪后输入，未实现或声称零加载成本。

候选栏复用 TextView 与右侧动作键，真实换组重置横向位置并结束旧惯性滚动；同组 AI 重绘保留滚动位置。按下时绑定的候选版本在抬起时重新核对，消费长按或离开窗口会清除按下状态。工具键复用前恢复按压/缩放状态，避免菜单返回后保持缩小。CompositionOverlay 对相同内容与几何跳过重复绑定，缓存纠错范围与图标。分别有仪器回归覆盖长按/旧列表点击、联想换组滚动和工具键状态复位。

## 后续 profile/release 验证建议（尚未实施）

当前 Debug native 工程中 librime 使用 `-O0`；不能用其延迟代表 release。后续若做 release 专项，可增加独立 `profile` build type，继承 release、仅调试签名供本地安装，并使用独立 manifest 的 `<profileable android:shell="true"/>`。保持完整语法模型与8个同音备选，核对实际 `build.ninja` 中 librime、Octagram、JNI 的最终优化参数；不要只看 build type 名称。release/native 优化和 Java 可调试状态分别记录，不以签名或语法解析代替编译。

真实 IME 测量时只增加固定名称 Trace 段和耗时/数量聚合，分离：事件到主线程、ACTION_DOWN 到首次可见绘制、Rime 队列等待/JNI、辅助查询、候选绑定/布局、提交。系统跟踪选调度/图形/View 和本包固定 Trace 标签，不采 input 键内容。`gfxinfo ... framestats` 可辅助判断挂窗界面卡帧，但本诊断的未挂窗 Canvas 不会生成可用于该比较的窗口帧。模拟器用于定位阻塞；最终还需相同配置的 ARM64 手机实测，当前没有手机性能结论。
