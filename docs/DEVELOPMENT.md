# 蓝心输入法 · 开发指南

显示名称为蓝心输入法，包名保持 `me.djyx.modularime`。实际能力、历史验收和交付差异以 [STATUS.md](STATUS.md) 为准；视觉设计稿不是运行证明。

## 环境

JDK17、Python3.10+、Node22.12+、Gradle8.11.1、Android SDK35 / Build Tools35.0.0、NDK27.2.12479018、CMake3.22.1。构建 `arm64-v8a`、`x86_64`，最低API28。Node依赖由`frontend/package-lock.json`锁定；查词生成工具需`pypinyin==0.54.0`，仅用于构建。

Windows先安装Android SDK command-line tools并接受许可，执行：

```powershell
python tools\setup_windows.py
. .\tools\dev.ps1
.\.venv\Scripts\python.exe -m pip install pypinyin==0.54.0
npm.cmd --prefix frontend ci
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
.\.venv\Scripts\python.exe tools\build.py :app:testDebugUnitTest :app:assembleDebugAndroidTest :app:lintDebug
.\.venv\Scripts\python.exe tools\audit_project.py
.\.venv\Scripts\python.exe tools\package_demo.py
```

`setup_windows.py --sdk-source PATH`可选择已有SDK。它准备项目内JDK/SDK/NDK/CMake，不修改全局PATH；`dev.ps1`只设置当前PowerShell会话。Node需自行安装。

Linux/macOS设置`JAVA_HOME`、`ANDROID_HOME`并安装上述SDK组件后：

```bash
python3 -m venv .venv
. .venv/bin/activate
python -m pip install pypinyin==0.54.0
npm --prefix frontend ci
npm --prefix frontend test
npm --prefix frontend run build
python tools/build.py :app:testDebugUnitTest :app:assembleDebugAndroidTest :app:lintDebug
python tools/audit_project.py
python tools/package_demo.py
```

## 首次克隆必须准备的资源

`tools/build.py`依次执行以下四步，再运行Gradle：

| 脚本 | 作用 |
| --- | --- |
| `prepare.py` | 校验原生源码、准备白霜词库/许可和Rime PACK；默认不下载大型语法模型 |
| `prepare_speech.py` | 校验并准备sherpa-onnx AAR、SenseVoice tokens、许可及下载元数据；默认不下载ONNX权重 |
| `prepare_lookup.py` | 按lookup lock生成英文/Emoji查找资料、图标及许可，需要固定pypinyin版本 |
| `prepare_associations.py` | 从已校验的真实词库生成本地联想索引 |

首次构建需访问Android/Maven/Gradle依赖及lock指定的资源来源。SDK、下载归档、生成的许可目录、AAR和模型不进Git；克隆后直接Gradle Sync可能因资源未准备而失败。先完成四步，再在Android Studio打开/同步。

需要分开执行时：

```bash
python tools/prepare.py
python tools/prepare_speech.py
python tools/prepare_lookup.py
python tools/prepare_associations.py
python tools/audit_project.py
python tools/gradle.py :core:test :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
```

## 主包、测试包与离线资源

- 主包：`app/build/outputs/apk/debug/app-debug.apk`。
- 测试包：`app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`，包含真实词库测试夹具，不等于主包运行资源。
- `package_demo.py`检查包内资源、lock与许可后复制主包至`dist/`，写入SHA256和源提交/是否脏工作区等构建记录。
- 主包保留原生运行库、schemas、tokens、清单和小型查询数据。大型Rime词库、语法、SenseVoice权重在设备端明确授权下载，仍验证精确长度与SHA256。
- ML Kit手写模型由SDK官方动态下载，没有声明可从自定义镜像导入兼容权重。
- `prepare.py --include-models`和`prepare_speech.py --include-models`可为完整设备测试准备大模型；主包的slimAssets规则仍排除大权重。

`prepare.py --offline`、`prepare_speech.py --offline`只复用已存在且摘要正确的缓存，不提供空缓存离线构建。不要删除校验来绕过网络问题。公开源码/CI不包含`.dev/beta-enrollment.json`；本机私有内测包不能直接作为公开APK上传。

## 项目内目录

| 目录 | 用途 |
| --- | --- |
| `.venv/` | Python构建依赖 |
| `.dev/jdk-17/`、`.dev/android-sdk/` | Windows隔离工具链 |
| `.dev/gradle-user-home/`、`.cache/` | Gradle依赖/固定分发缓存 |
| `third_party/archives/`、`third_party/src/` | 摘要验证后的来源与解压目录 |
| `dist/` | APK与构建/校验资料 |

上述本地目录均忽略。不得提交Key、签名私钥、SDK、缓存或模型权重。`.bset`设置备份不包含API Key；外部词库来源原文件目前需另行保存并重新导入。

## 设备测试

先在模拟器/设备上启用并选择蓝心，使用专用测试输入框。不要对真实聊天执行未经确认的录音、截图或输入回放。

```powershell
adb devices -l
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb install -r app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk
.\gradlew.bat :app:connectedDebugAndroidTest
```

多设备时明确指定adb序列号或Gradle设备过滤。默认仪器套件对真实网络、录音和界面全程回放使用显式开关，未开启会跳过；总数不能当成全通过。词库真实页面回放示例：

```bash
adb -s emulator-5554 shell am instrument -w -r -e vocabularyReplay true -e class me.djyx.modularime.VocabularyUiReplayTest me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner
```

真实供应商测试只用固定合成内容，必须另行明确开启并提供本地配置；不要打印密钥、输入或思考正文。详细测试与已执行范围见 [TESTING.md](TESTING.md)、[个人词库验收](verification/vocabulary-studio.md)。

## GitHub Actions

[Android source build](../.github/workflows/android.yml)在main/master推送、PR或手动触发时，准备完整小型资源、构建/测试前端，运行Core与App JVM、Android主包/测试包和lint，再验证签名/16KB对齐并封装APK。成功后上传无内测凭据的Debug主包、测试包、摘要和报告，保留7天；失败仅上传诊断资料。

CI不运行模拟器仪器测试，不调用用户模型服务，也不下载测试录音大权重。首次运行和后续状态以仓库Actions为准，不用本地成功替代云端运行结果。GitHub Debug签名与本机开发签名可能不同，不能假设可覆盖安装。
