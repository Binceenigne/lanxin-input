# 会议资源下载与瘦包实现 · 2026-10-30

本记录区分代码、已执行测试和网络探测。Android 编译、APK 大小、设备引导和推理结果由本轮最终验收另行填写；Python 解析或端点返回成功不等于 APK 验收通过。

## 用户流程与状态

应用打开调用 `ResourcePreparation.refresh(context)`，只验证和复用本地文件。用户明确开始下载、重试或继续时调用 `start(context)`，单独持久保存资源下载许可，不修改 AI、应用联网或隐私许可。下载文件的 HTTP 请求不含输入、音频、Cookie、API 密钥或宿主上下文。

原生 `ResourceDownloadService` 使用私有 `dataSync` 前台服务持有任务，通知可回到引导或暂停。离开 Activity 不取消任务。系统重建服务时，只在已有资源许可且未暂停的情况下继续。`pause(context)` 取消当前 HTTP 请求并保留断点；继续/重试复用同一资源版本的断点，校验后才能安装。没有在前台服务禁止的系统启动广播里启动下载。

顺序是词库四文件 → 真实 Rime 初始化 → 可选语法 → 离线语音 → 用户选择的手写语言。词库成功即可完成引导和使用基础中文输入，语法、语音、手写分别以真实就绪状态解锁。语法下载失败不删除词库，语法失败后仍尝试准备语音。所有来源失败则保留明确错误，重试由用户操作触发。

资源 JSON 保留 `phase/rime/speech/error/failedStage`，增加 `grammar/consented/running/canFinish/current/bytesDownloaded/bytesTotal/percent/source/tasks`。每个任务有 `id/group/title/state/bytesDownloaded/bytesTotal/percent/source/error/ready/indeterminate`。固定文件的总字节为 675,083,556，手写未知字节不计入这个数字。`phase=ink` 使用不定进度，不能把固定文件的 100% 解释为全部手写模型完成。

## 完整性、恢复与安装

`third_party/resource-downloads.lock.json` 是随 APK 携带的固定清单，六项文件具有相同的来源顺序、精确字节数与 SHA-256。`ResourceCatalog` 只接受固定 HTTPS 主机，不接受服务端返回的新摘要或任意 URL。镜像只是传输来源，不能更改校验依据。

`VerifiedDownloader` 限制预期长度，验证 `Content-Range` 的起点和总长，服务器忽略 Range 时从零重写。不同来源重新开始，避免坏镜像的半个文件污染原站续传；同来源的新下载器实例可以恢复已保存的断点。SHA 不匹配先删除坏临时文件再切源，成功后用同文件系统的原子替换安装，失败不覆盖之前的安装。断点 SHA 和来源存于应用私有目录，不保存用户输入。

旧版 `rime-shared/` 与 `speech/` 先验证固定摘要后复用。Rime 安装以私有临时目录校验后交换，重建中断可恢复 `.old`；不可变语法文件优先使用私有硬链接以避免再复制约 418MB。词库就绪而语法未就绪时，部署的 schema 移除尚不可用的 grammar 配置，正常保留本地句子搜索。没有微型样例词库或伪造识别结果。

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
- 构建 Octagram 源码：GH-Proxy、修正后的 Ghfast archive 地址各完整返回 5,860 字节，摘要均为 `7b9c77bcf17566b64204791b72cdb1b4471e22efec5eef9b79ca764ab99a1576`。Ghfast 原 `codeload` 形式确实返回 403，未隐藏此失败。
- sherpa runtime 的 GH-Proxy 实际返回 65,536 字节及 `.../38577050`；Ghfast 此 runtime URL 返回 403。构建器继续固定摘要的原站回退，不据此宣称每家代理都可用。

`app/src/test/.../VerifiedDownloaderTest.kt` 另有 7 个 Android 工程的 JVM 测试，覆盖 HTTP/摘要错误、暂停/取消后新实例恢复与原子安装。其实际执行结果须以本轮 Gradle 结果填写。网络检查可用 `python tools/verify_resource_sources.py` 重现，`--full-speech` 才请求对两来源完整权重计算 SHA；默认大模型只读 64KiB，输出会明确区分。
