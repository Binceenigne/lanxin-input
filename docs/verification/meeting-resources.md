# 会议资源下载与瘦包实现 · 2026-10-30

本记录区分代码、已执行测试和网络探测。Android 编译、APK 大小、设备引导和推理结果由本轮最终验收另行填写；Python 解析或端点返回成功不等于 APK 验收通过。

## 用户流程与状态

应用打开调用 `ResourcePreparation.refresh(context)`，只验证和复用本地文件。用户明确开始下载、重试或继续时调用 `start(context)`，单独持久保存资源下载许可，不修改 AI、应用联网或隐私许可。下载文件的 HTTP 请求不含输入、音频、Cookie、API 密钥或宿主上下文。

原生 `ResourceDownloadService` 使用私有 `dataSync` 前台服务持有任务，通知可回到引导或暂停。离开 Activity 不取消任务。系统重建服务时，只在已有资源许可且未暂停的情况下继续。`pause(context)` 取消当前 HTTP 请求并保留断点；继续/重试复用同一资源版本的断点，校验后才能安装。没有在前台服务禁止的系统启动广播里启动下载。

`downloadWifi` 默认开启：自有 HTTP 任务在非 Wi-Fi 时显示 `waiting_wifi`，不发送资源请求；前台服务通过默认网络回调等待恢复。Wi-Fi 模式下 DNS 和 socket 同时绑定到当次 Wi-Fi `Network`，连接丢失后不会由系统路由悄悄切到移动网络；切网取消当前传输并保留断点，恢复 Wi-Fi 自动继续。用户关闭仅 Wi-Fi 时才允许正常默认网络下载。Google SDK 的新任务使用同一偏好的 `DownloadConditions`；SDK 开始后不能改变条件，界面和桥接在手写任务期间暂时锁定该开关。`ACCESS_NETWORK_STATE` 为普通状态权限，不授权发送输入。

`POST_NOTIFICATIONS` 声明为可选通知权限；资源引导不会强制请求它，不授权仍可启动原生前台下载。Android 13+ 若未授予该许可，只使用前台服务启动时系统管理的通知；后续 `NotificationManager.notify` 分别检查旧系统版本与 `ContextCompat.checkSelfPermission` 的真实授权，不为更新进度强迫用户授予通知许可。应用内仍显示全部进度。

通知分支修复后单独执行 `python tools/gradle.py :app:lintDebug --no-watch-fs`：实际重新编译 main Kotlin 并完成 lint，`BUILD SUCCESSFUL in 44s`，`NotificationPermission` 诊断为 0；没有运行 assemble 或设备命令。日志为本地 `.dev/meeting-resource-notification-lint.log`。

顺序是词库四文件 → 真实 Rime 初始化 → 可选语法 → 离线语音 → 用户选择的手写语言。词库成功即可完成引导和使用基础中文输入，语法、语音、手写分别以真实就绪状态解锁。语法下载失败不删除词库，语法失败后仍尝试准备语音。所有来源失败则保留明确错误，重试由用户操作触发。

资源 JSON 保留 `phase/rime/speech/error/failedStage`，增加 `grammar/consented/running/canFinish/current/bytesDownloaded/bytesTotal/percent/source/tasks`。每个任务有 `id/group/title/state/bytesDownloaded/bytesTotal/percent/source/error/ready/indeterminate`。固定文件的总字节为 675,083,556，手写未知字节不计入这个数字。`phase=ink` 使用不定进度，不能把固定文件的 100% 解释为全部手写模型完成。

## 完整性、恢复与安装

`third_party/resource-downloads.lock.json` 是随 APK 携带的固定清单，六项文件具有相同的来源顺序、精确字节数与 SHA-256。`ResourceCatalog` 只接受固定 HTTPS 主机，不接受服务端返回的新摘要或任意 URL。镜像只是传输来源，不能更改校验依据。

`VerifiedDownloader` 限制预期长度，验证 `Content-Range` 的起点和总长，服务器忽略 Range 时从零重写。不同来源重新开始，避免坏镜像的半个文件污染原站续传；同来源的新下载器实例可以恢复已保存的断点。SHA 不匹配先删除坏临时文件再切源，成功后用同文件系统的原子替换安装，失败不覆盖之前的安装。断点 SHA 和来源存于应用私有目录，不保存用户输入。

旧版 `rime-shared/` 与 `speech/` 先验证固定摘要后复用。Rime 安装以私有临时目录校验后交换，重建中断可恢复 `.old`；不可变语法文件优先使用私有硬链接以避免再复制约 418MB。词库就绪而语法未就绪时，部署的 schema 移除尚不可用的 grammar 配置，正常保留本地句子搜索。没有微型样例词库或伪造识别结果。

二次审查确认当前 `PACK.files` 只有四份词库、`han_readings.tsv` 和语法，不含 schema，部署时移除语法配置不与其摘要冲突。部署 stamp 另外覆盖实际 schema 内容。安装快路径也会核对实际 shared 文件、schema、PACK 与小 metadata，不能因为下载缓存有效或 `.installed` 存在便跳过损坏的 shared 文件；成功交换后中断的 `.old/.new` 残留会清理。文件 SHA 缓存增加设备号、inode、纳秒级 mtime/ctime，并确认哈希前后的身份一致，拒绝同长同毫秒时间戳的原子替换或硬链接改写误命中。安装交换与 `RimeNative.initialize` 共用同一个资源锁，原生唯一队列抓取的是该次初始化实际使用的版本。

`RimeEngine.resourcesNeedReload()` 表示新资源已安装但原生引擎仍使用旧版本。主流程只在空组合且无待提交的边界调用 `reloadResources(callback)`；该方法在 Rime 唯一有序队列上增加 `sessionGeneration`、重启原生引擎并重新建立会话。资源部署不参与宿主写入。

`SpeechModel.prepare()` 只读取已校验的应用私有 ONNX，缺少权重就返回未就绪，不在预热中隐式联网。APK 仍包含 native runtime、词表、PACK 和完整许可。快捷按住语音通过 `holdToTalk=true` 关闭静默自动结束，松手前已停止则不会在初始化后意外开始录音；仍保留单次 30 秒内存上限，到限有明确状态。

## 来源、许可与国内后备

白霜固定 `96278d8` 的四份 GPL-3.0 词库、万象 LTS 固定 SHA 的 CC-BY-4.0 语法沿用已锁定资源。语音沿用同一份 SenseVoice int8，不切换识别器；Hugging Face 仓库固定提交 `2365baeacb507f821a0c8120fcee3d484dba7a07` 的 ONNX 摘要与旧包相同。完整 FunASR 模型许可、sherpa-onnx 和 ONNX Runtime 许可继续保留在 APK。

词库/语法优先 GH-Proxy，备用 Ghfast，再到原站。语音优先 HF-Mirror，再到 Hugging Face 固定提交原站。构建下载共用 `tools/fetch_verified.py`，HTTPS 源顺序、断点、大小与 SHA 校验同样不能绕过；Ghfast 的源码压缩包使用其支持的 GitHub `archive` 地址，不使用被它拒绝的 `codeload` 主机形式。

核对的一手资料：

- [白霜仓库与 GPL-3.0](https://github.com/gaboolic/rime-frost)
- [万象数据与许可范围](https://github.com/amzxyz/rime-wanxiang-data)
- [sherpa 官方 SenseVoice 模型下载说明](https://k2-fsa.github.io/sherpa/onnx/sense-voice/pretrained.html)
- [固定 ONNX 文件的官方仓库摘要](https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/blob/2365baeacb507f821a0c8120fcee3d484dba7a07/model.int8.onnx)
- [HF-Mirror 自身的端点说明](https://hf-mirror.com/)
- [GH-Proxy 自身的公开下载说明](https://gh-proxy.com/docs)
- [固定 FunASR 模型许可](https://github.com/modelscope/FunASR/blob/940b0d2463141a2e9ace8a9fd965b4aea93f2db5/MODEL_LICENSE)

Google 手写仍由 [ML Kit 官方 RemoteModelManager](https://developers.google.com/ml-kit/vision/digital-ink-recognition/android) 管理。官方接口没有可替换模型镜像、字节进度或中止下载 API，[条款](https://developers.google.com/ml-kit/terms)也没有授权提取后另行分发模型。因此不声明手写有国内备用，UI 显示官方来源、未知进度与真实失败。暂停可以停止自有下载队列，已交给 Google SDK 的下载由其管理，完成后才启用手写；现有本地 Google 模型可继续使用。ML Kit 官方说明还包括性能/利用率指标请求，不能笼统承诺该 SDK 完全不联网。

## 本轮已执行的证据

- `python tools/test_resource_downloads.py`：7/7 通过，覆盖 HTTP 错误回退、坏 SHA 拒绝、失败保留旧文件、进程实例恢复 Range、服务器忽略 Range、无效范围切源、离线不请求。
- `python tools/prepare.py --offline`：已缓存八份固定 native 源码校验复用；词库/PACK/许可准备成功。没有运行 Android 编译。
- `python tools/prepare_speech.py --offline`：固定 runtime、词表、许可与 PACK 校验准备成功；没有下载大模型或运行 Android 编译。
- 两个国内词库来源各完整获取四文件，合计每来源 17,770,951 字节，八次完整 SHA-256 均匹配固定清单。
- HF-Mirror 和 Hugging Face 原站各完整获取 315,894 字节 `tokens.txt`，均匹配 `f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc`。
- 语法 GH-Proxy、Ghfast、GitHub 原站各返回真实 65,536 字节，`206` 与 `Content-Range .../418078764` 正确，前缀与已锁定缓存一致。这是分片探测，不是本轮三次完整语法下载证明。
- 语音 HF-Mirror 与原站各返回真实 65,536 字节，`206` 与 `Content-Range .../239233841` 正确，前缀与已锁定缓存一致。
- 随后单独进行两次完整语音权重传输：HF-Mirror 与原站各为 HTTP 200、239,233,841 字节，SHA-256 均为 `c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51`，与固定提交及旧 APK 模型一致。两请求同时运行，分别耗时 186.922 / 184.235 秒；这是本机网络观察，不代表国内所有运营商或手机速度。权重流式校验后丢弃，没有新增权重文件进入 Git。
- 构建 Octagram 源码：GH-Proxy、修正后的 Ghfast archive 地址各完整返回 5,860 字节，摘要均为 `7b9c77bcf17566b64204791b72cdb1b4471e22efec5eef9b79ca764ab99a1576`。Ghfast 原 `codeload` 形式确实返回 403，未隐藏此失败。
- sherpa runtime 的 GH-Proxy 实际返回 65,536 字节及 `.../38577050`；Ghfast 此 runtime URL 返回 403。构建器继续固定摘要的原站回退，不据此宣称每家代理都可用。

`app/src/test/.../VerifiedDownloaderTest.kt` 的 7 个 JVM 测试已用项目缓存 Kotlin 2.1.20 编译器与固定 OkHttp/MockWebServer/JUnit 依赖实际编译执行，**7/7 通过，0.602 秒**，覆盖 HTTP/摘要错误、暂停/取消后新实例恢复与原子安装。首轮有 6 项失败，原因是 MockWebServer 本机 canonical hostname 不属于测试专用明文回环许可；夹具改为显式绑定 `127.0.0.1` 并固定回环 URL 后通过，生产 HTTPS 约束未放宽。这个独立 JVM 运行没有启动 Gradle，也不是完整 Android 类型检查或 native 编译证明；本轮 Gradle 结果另记。

Wi-Fi 约束加入后又补了“网络策略拒绝时保留断点、不得自动尝试另一镜像”的用例，独立编译与 JUnit 最终 **8/8 通过，0.563 秒**；Python 下载测试再次 **7/7 通过，0.131 秒**。没有以该用例冒称实测了手机 Wi-Fi/蜂窝切换。

网络检查可用 `python tools/verify_resource_sources.py` 重现，`--full-speech` 才请求对两来源完整权重计算 SHA；默认大模型只读 64KiB，输出会明确区分。

公开资源的聚合原始证据：[下载源探测](meeting-resources/source-probes.json)、[完整语音传输](meeting-resources/speech-full.json)、[构建来源探测](meeting-resources/build-sources.json)。这些文件只包含资源标识、来源主机、HTTP 状态、字节数、摘要和耗时，没有输入/按键/音频或密钥。

## 隔离 Android 资源测试

新增 `ResourceDeploymentTest` 六项仪器测试：首次无语法时四个 schema 的真实 native 初始化、全拼/九键真实“你好”候选与提交；旧版 `.old` 中断恢复且保留用户目录；有效 stamp 不掩盖 shared 损坏及交换后的清理；同尺寸同时间戳原子替换/硬链接改写使校验缓存失效；并行安装不能进入原生初始化窗口；Android 私有文件系统上的取消与新实例 Range 恢复。

`stageResourceTestFixtures` 只把构建缓存中四份固定官方词库放入测试 APK 的 generated assets，主 APK 的词库/模型排除不变。`ResourceTestFixtures` 在隔离 `resource-test-*` 目录中逐份校验官方 SHA，优先复用私有硬链接，平台拒绝时复制；files、cache、database 和命名 preferences 均隔离，不读取真实用户词库。`internal withIsolatedRuntimeForTest` 仅供该类测试在 Rime 唯一队列同步调用 JNI，finally 关闭 native 并失效旧 handle，不暴露给界面或 JS。

这些新源码与测试已使用 Kotlin 编译器、Android 35 与项目固定依赖做独立类型编译通过。主控随后在 `emulator-5554` 实际安装 APK，独立执行本类和 `MeetingInteractionTest`：14 项中 13 通过、1 失败，29.151 秒；首次无语法四 schema、恢复、安装互斥和传输恢复已通过。唯一失败是缓存测试直接要求 `Os.link`，该模拟器在隔离目录返回真实 `EACCES`，尚未走到摘要断言；生产安装器已有复制后备。

测试现改为仅对 `EACCES/EPERM` 记录“平台不可硬链接”，仍执行完整原子替换拒绝断言；随后用同 inode 就地改写并恢复精确 mtime，严格要求缓存因 ctime 变化而失效，不跳过整个测试或放宽 SHA。支持硬链接的平台还额外验证旧链接保留原始字节。本次仅修测试与记录，等待主控重跑该 case；不把这处能力限制说成缓存误接受，也不预报重跑成功。

后续实际全量仪器运行在计划 208 项的第 173 项附近因模拟器进程退出、ADB 消失而中断；主控统计当时 165 通过、6 条件跳过，不能计为全量通过。其中缓存 case 又暴露了真实生产缺陷：同一文件系统时钟刻度内，连 `Os.stat` 纳秒 ctime 都未变化，旧缓存接受了已改写字节。

生产 `ResourceCatalog` 因此增加 **2 秒 ctime 安静期**，给 1 秒粗粒度刻度留出余量。哈希开始时仍在安静期内、时间戳在未来或不合法的文件，先撤销缓存条目并且每次真实计算完整 SHA；跨安静期后也要重新 SHA 才能晋升缓存。长哈希不能仅因为结束时已跨过刻度就把“开始时仍近期”的文件放进缓存。成熟文件仍保留设备/inode/mtime/ctime 身份比对，不通过睡眠或删除断言隐藏问题。

新增 `ResourceCachePolicyTest` 四个纯策略边界测试，覆盖近期写入、精确安静期边界、亚毫秒时间戳、未来/非法时间与时钟回退。独立 Kotlin 编译与 JUnit 实际 **4/4 通过，0.045 秒**；没有运行 Gradle 或 ADB。原仪器 case 保留同 inode、精确恢复 mtime 与必须拒绝坏摘要的断言，并额外确认磁盘实际摘要已改变；若 ctime 仍相同，会明确输出该能力观察。修复后的设备结果仍待主控重跑。

性能代价是安装、硬链接或最近写入后的短时间内可能多次完整读取语法 418,078,764 字节或语音 239,233,841 字节；安静期不会主动等待，成熟资源恢复摘要缓存，按键解码热路径不调用此校验。本机 Windows 缓存文件经 Python SHA 两轮实测：语法 0.308/0.343 秒，语音 0.195/0.197 秒；这只量化宿主缓存 I/O 与 SHA 成本，不是 Android/JNI、模拟器或手机延迟证明，设备初始化成本须实际验收。

## 后续合并验证

主控在最终APK `311e8297cd8479fa4849b20c6443b3ca709ae369182f41036035a62cbb446037` 上重新执行本类6项与服务路由8项，**14/14通过，37.666秒**。原子替换、同inode恢复mtime、粗时钟刻度、取消/续传与无语法首次初始化的断言保留；上面的缓存缺陷已修复，不再是待测项。正式Gradle的56项App单元测试包含8项下载器及4项缓存策略，均通过，不与独立执行的同一批用例重复累计。

主包、测试包、双ABI原生构建任务及lint已通过。用户发起前台下载任务使用的通知权限采用Android版本和实际授权分支，未隐藏MissingPermission错误或强制申请通知许可。完整最终UI、官方手写准备、真实ONNX夹具、APK签名与原生字节证据以[总验收](meeting-acceptance.md)为准；本段不声称实测了手机蜂窝/Wi-Fi切换或国内所有网络。
