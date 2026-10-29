# 输入性能诊断（待执行）

`TypingPerformanceDiagnosticTest` 和 `tools/typing_performance.py` 是独立诊断入口。本轮仅准备源码，**尚未编译、运行或得到基线数据**。普通全量仪器回归会条件跳过此测试；只有显式传入 `-e benchmarkTyping true` 才执行。诊断不启用联网、不访问宿主输入框、不使用个人词频；固定合成拼写只在测试内存中存在，输出只有固定指标名、耗时、数量和构建/设备类型元数据。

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
| `rime_start_roundtrip` | 本进程真实私密全拼 schema 的 start 请求到主线程回调 | 首次部署、真正冷启动或 release 解码速度 |
| `rime_serial_*_roundtrip` | 单次请求到回调，包含排队、JNI、回主线程调度 | 纯 JNI 时间 |
| `rime_burst_*` | 连续提交固定命令序列；校验全部回调保序与原文 commit 完整性 | 宿主写入延迟或丢字验收 |
| `root_frame_bind_cpu` | 主线程真实 KeyboardRoot.frame，包括候选绑定和 ghost 更新 | 全帧 GPU/呈现时间 |
| `candidate_new_views` | 每次绑定后相对上次新出现的候选子树 View 数量 | Java/native 全部分配量 |
| `root_measure_layout_cpu` / `*_software_draw_cpu` | 未挂窗组件的 measure/layout 与软件 Canvas 绘制 CPU 耗时 | 屏幕实际显示、GPU 帧率或触摸到高亮的端到端延迟 |
| `key_down_handler_cpu` | 主线程直接派发合成 ACTION_DOWN 的 KeyView 处理耗时；声音/振动关闭 | ADB 注入延迟、真实触摸硬件延迟或振感 |

`render` 阶段先从真实英文/Emoji 和 Rime 查询取得绘制夹具，使用独立临时偏好命名空间，不改用户主题或读取用户背景图。完整 `all` 在同一进程顺序执行这些组件，比较时不要和单项 stage 混用。此诊断没有测异步服务候选失效、AI revision、CommitController 宿主提交或按键端到端反馈；这些仍需专门回归与实际 IME 帧跟踪。

## 后续 profile/release 验证建议（尚未实施）

当前 Debug native 工程中 librime 使用 `-O0`；不能用其延迟代表 release。待正式优化 GO 后，可增加独立 `profile` build type，继承 release、仅调试签名供本地安装，并使用独立 manifest 的 `<profileable android:shell="true"/>`。保持完整语法模型与8个同音备选，核对实际 `build.ninja` 中 librime、Octagram、JNI 的最终优化参数；不要只看 build type 名称。release/native 优化和 Java 可调试状态分别记录，不以签名或语法解析代替编译。

真实 IME 测量时只增加固定名称 Trace 段和耗时/数量聚合，分离：事件到主线程、ACTION_DOWN 到首次可见绘制、Rime 队列等待/JNI、辅助查询、候选绑定/布局、提交。系统跟踪选调度/图形/View 和本包固定 Trace 标签，不采 input 键内容。`gfxinfo ... framestats` 可辅助判断挂窗界面卡帧，但本诊断的未挂窗 Canvas 不会生成可用于该比较的窗口帧。模拟器用于定位阻塞；最终还需相同配置的 ARM64 手机实测，当前没有手机性能结论。
