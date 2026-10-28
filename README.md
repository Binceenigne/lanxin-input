# Modular IME · 0.1.0-alpha01

基于已审定 v0.3 布局的 **Kotlin 原生 Android 输入法源码初版**。不是 WebView 包装，也不是静态网页候选演示。

> **交付状态必须先读：本包没有 APK。** 本次环境没有 Android SDK/NDK，且容器无法下载外部依赖，因此没有完成 Android 编译、JNI 链接、模拟器或真机测试。已运行的是纯 Kotlin 核心测试和静态检查。这里交付可继续构建的工程源码、依赖锁定脚本和 CI 配置，**不声称已经构建成功或达到日用质量**。
>
> 初版代码不是全部产品设计的完成版；实际范围见 `docs/STATUS.md`。构建也仍可能暴露需修复的问题。

## 1. 这次实现的工程内容

- 原生 `InputMethodService`、`InputConnection` 和独立 `CommitController`；中文 Rime 在串行工作线程执行。
- v0.3 结构：**左拼音半透明块 / 右 AI 半透明块 → 42dp 本地候选或工具栏 → 无键帽字母区 → 可选自定义下栏**。AI 仅更新自己的 TextView。
- 中文 26 键、实验性中文 9 键、英文 26 键、数字/符号；上滑副字符、长按副字符、长按删除、空格左右滑动光标。
- `librime` JNI、独立 Rime schemas、白霜 `8105/base/ext/others` 精简词库构建脚本。**没有用几条硬编码汉字假装拼音引擎。** 词库和原生库须在构建时获取并编译。
- 本地 Rime userdb；不学习的私密 schemas；小型英文起步词典与编辑距离建议，非自动替换。
- 可调整的工具栏、扩展下栏；Emoji 常用网格、主动读取剪贴板及可选加密历史、文字编辑盘、常用语。
- 8 套颜色预设、跟随系统深浅色、自定义 HEX 色值、裸键/描边/填充、间距/圆角/键高、背景图片、音效/振动。
- HTTPS Chat Completions SSE 接入、API Key Keystore 加密、应用白名单、请求取消/过期拒绝、上下文核验、完成后点击采用；**不内置密钥或虚假模型结果**。
- Android 系统语音服务：权限按需申请、离线优先但不暗中降级联网、识别预览后插入。
- ML Kit Digital Ink：中文/英文按模式选择；用户主动下载模型后识别；键盘高度/加高半屏画板、清空和撤销。
- Compose 设置中心、构建脚本、GitHub Actions、纯 JVM 测试、Android 仪器测试源码。

## 2. 明确没有交付的部分

**没有 APK、没有真机截图、没有已验证的中文准确率/输入延迟。** 没有打包 ONNX 手写权重、Sherpa-ONNX 语音模型、全屏手写、完整 T9 读音锁定 UI、成熟英文大词典、任意脚本插件、模型微调或“永久自学习大模型”。

AI 当前只适配 **Chat Completions SSE**；不是所有声称兼容 OpenAI 的接口都支持同样字段。不支持 Responses/WebSocket/本地 LLM。中文九键代码是 Rime 数字映射棱镜的初始方案，必须先跑实际 Rime 测试，不能当成成熟商业九键。

## 3. 构建环境

| 项目 | 本工程固定版本 |
| --- | --- |
| JDK | **17**（本机/Android Studio Gradle JDK 都选择它） |
| Python | 3.10 或更高 |
| Gradle | 8.11.1 |
| AGP / Kotlin | 8.9.2 / 2.1.20 |
| Android SDK | platform 35；build-tools 35.0.0 |
| Android NDK | 27.2.12479018 |
| CMake | 3.22.1 |
| 最低 Android / 目标 SDK | API 28 / API 35 |
| ABI | arm64-v8a、x86_64；暂不产出 32 位 ARM |

首次构建需要可访问 Google Maven、Maven Central、GitHub/codeload、Gradle 分发站。仅 Boost 与白霜两个源码归档就约 200 MB；这个 ZIP 没有把它们、SDK 或模型伪装成已打包依赖。

### Windows / Android Studio

1. 安装 JDK 17、Python 3.10+，在 Android Studio SDK Manager 中安装上表组件。
2. 解压到较短且最好不含空格的路径，例如 `D:\work\modular-ime`。
3. 在该目录运行：

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
python tools\build.py
```

也可分开执行，再用 Android Studio 打开工程：

```powershell
python tools\prepare.py
.\gradlew.bat :core:test :app:assembleDebug
```

**先 prepare，后 Gradle Sync**：CMake 配置需要已经验证/解压的 native sources。`local.properties` 也可由 Android Studio 写入 SDK 路径，不要提交该文件。

### Linux / macOS

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/Android/Sdk
python3 tools/build.py
```

成功时输出位置：

```text
app/build/outputs/apk/debug/app-debug.apk
```

上面是**预期构建产物路径**，不是本次已生成的文件。Debug APK 使用开发签名，不能替代正式发布签名。

`gradlew` / `gradlew.bat` 在本工程是显式 Python 引导器，**不是伪造的官方 wrapper.jar**。它使用已安装的固定版本 Gradle，或下载官方分发与 SHA256 校验；没有已缓存的 Gradle/依赖时不支持离线构建。你也可直接用自己的 Gradle 8.11.1。

### GitHub Actions

包内 `.github/workflows/android.yml` 提供在线构建配置。把源码纳入自己的仓库后，可手动执行 `Android source build`；**工作流目前仅写好，没有在本次会话中实际执行**。成功后才会出现 APK artifact；失败时保留诊断报告。没有自动上传用户输入数据的逻辑。

## 4. 安装与首轮验收

构建成功后安装 Debug APK，打开应用，依次点击“打开系统输入法设置”“选择 Modular IME”。保留原输入法作为回退，不要直接替换成唯一输入法。

先在应用自带测试框输入 `nihao`、选择“你好”，再试空格、删除、中英切换与上滑 `Q → 1`。中文初次部署可能较慢，界面不应因网络请求阻塞；引擎失败应显示错误，而不是返回演示词。

九键测试 `64426` 是否能得到“你好”，并验证退格、继续输入、选词后的组合态。完整矩阵见 `docs/TESTING.md`。

### 配置 AI

在“AI”页保存 HTTPS Base URL（通常到 `/v1`）、模型与 API Key；打开云端授权，再将允许的宿主应用包名逐行加入白名单。应用自带测试框包名是 `me.djyx.modularime`。从键盘打开设置时可以明确添加当前来源包名。

“测试流式连接”只发送代码中固定的测试句，不读取宿主文本。正常输入时最多发送光标前 80 个字符及当前组合短语；结果完成后才能点击上屏。取消、切换输入框、改变光标、隐藏键盘应废弃旧请求。

### 配置手写 / 语音

手写页主动通过 Wi-Fi 下载简体中文或英文模型；没有模型时显示提示，不伪造识别。语音默认仅选择系统端侧服务；设备没有此服务时会提示不可用。关闭“仅端侧”并授权“系统服务可能联网”后才调用默认系统服务。国产 ROM、无 GMS 与不同厂商服务需分别测试。

## 5. 已做与未做的验证

交付时的实际日志在 `docs/verification/`：

- 已执行：39 项 Kotlin 核心检查；Kotlin PSI 语法检查；工程静态一致性检查。
- 未执行：Gradle Android 编译、NDK/CMake 链接、实际 Rime 部署/候选测试、设备仪器测试、云端 API 调用、ML Kit 模型下载、麦克风测试、APK 安装。

```bash
# 不依赖 Android SDK；需要 Kotlin CLI + JDK
python3 tools/test_core.py
python3 tools/audit_project.py

# 有完整依赖以后
./gradlew :core:test :app:assembleDebug :app:lintDebug
./gradlew :app:connectedDebugAndroidTest
python3 tools/test_native.py  # Linux/macOS 上真实 librime host smoke
```

这些检查的边界和已知问题见 `docs/STATUS.md` 与 `docs/TESTING.md`。**源码存在、语法通过、测试源码存在，都不等于 Android 构建或运行通过。**

## 6. 工程导航

`docs/index.md` 是模块/页面索引，`docs/design.md` 是实际布局与状态合同；`docs/STATUS.md` 记录相对 v0.3 的交付差距。新增功能时维护这三份文档，而不是继续向 Service 中堆界面代码。

原始实现采用 GPL-3.0-or-later（见 LICENSE）；第三方引擎、词库、SDK 各自许可单独保留。ML Kit 不是开源模型权重。生产分发前还需完成第三方许可证组合与模型条款审查，本初版不宣称完成这项审查。
