# 本地独立开发环境

项目暂定名：**甲鱼输入法alpha**。Android 包名仍为 `me.djyx.modularime`，避免更改 JNI 符号和数据路径。

## Windows 初始化与构建

```powershell
python tools\setup_windows.py
. .\tools\dev.ps1
python tools\prepare.py
python tools\audit_project.py
.\gradlew.bat --no-daemon :core:test
.\gradlew.bat --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
python tools\package_demo.py
```

`setup_windows.py` 需要本机已安装 Android SDK command-line tools；可用 `--sdk-source PATH` 指定来源。它复制工具和已接受的 SDK licenses 到项目内，安装 SDK 35、build-tools 35.0.0、NDK 27.2.12479018、CMake 3.22.1。JDK 固定为 Temurin 17.0.17+10，从官方发布下载并核对官方 SHA256。

`dev.ps1` 仅修改当前 PowerShell 会话的环境变量，选择以下目录；不改全局 PATH 或其他工程配置。

| 目录 | 内容 |
| --- | --- |
| `.venv/` | Python 虚拟环境；项目工具仅使用标准库 |
| `.dev/jdk-17/` | 项目 JDK |
| `.dev/android-sdk/` | 项目 SDK、NDK、CMake、adb |
| `.dev/gradle-user-home/` | Gradle 依赖缓存及本机代理配置 |
| `.dev/android-user-home/` | Android 用户状态和开发签名 |
| `.cache/` | 已校验的 Gradle 8.11.1 分发 |
| `third_party/archives/`、`third_party/src/` | 按 lock 校验的原生源码和词库来源 |
| `dist/` | demo APK、SHA256、打包内容记录 |

这些目录均被 Git 忽略。SDK、模型归档、API 密钥和签名私钥不得提交。仓库仅在本机初始化，没有配置远端上传。

## APK 的离线资源范围

随包资源是白霜 `8105/base/ext/others` 四组中文词库与现有英文起步词典。`prepare.py` 校验来源归档；`package_demo.py` 再从真实 APK 中检查四个词库的哈希、两个 ABI 的 Rime 原生库和许可文件。

现有 ML Kit 手写 API [只支持动态模型下载](https://developers.google.com/ml-kit/tips/installation-paths)，没有支持的随 APK 静态模型导入接口。保留设置页中中文/英文模型的主动下载入口，下载后离线识别。系统 SpeechRecognizer 的模型由设备管理，不是本工程可提取分发的模型。本 demo 没有新增语音/手写引擎或本地 AI 大模型。

## 验证与安装

构建和检查日志保留在 `.dev/`，最终验收结论见 `STATUS.md`、`TESTING.md`。`assembleDebugAndroidTest` 只编译测试 APK，不等于已在设备上运行测试。

有已授权 USB 调试设备时运行：

```powershell
. .\tools\dev.ps1
adb devices -l
.\gradlew.bat :app:connectedDebugAndroidTest
adb install -r .\dist\jiayu-ime-alpha-0.1.0-alpha01-debug.apk
```

手机安装后打开“甲鱼输入法alpha”，进入系统输入法设置启用，再选择该输入法，在应用测试框验收。Debug 签名仅用于开发体验。
