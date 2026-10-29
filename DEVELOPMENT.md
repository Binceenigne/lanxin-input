# 本地开发与打包

独立工具链位于 .venv/、.dev/jdk-17、.dev/android-sdk、.dev/gradle-user-home、.cache/gradle-8.11.1。这些目录、模型、AAR、签名与 APK 不进入 Git。

~~~powershell
. .\tools\dev.ps1
python -m pip install -r requirements-dev.txt
python tools/prepare.py
python tools/prepare_speech.py
python tools/prepare_lookup.py
python tools/prepare_associations.py
python tools/gradle.py :core:test
python tools/audit_project.py
python tools/gradle.py :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
python tools/package_demo.py
~~~

下载使用 third_party 下的版本锁与校验，许可证随包。前端由应用会话负责，修改后在 frontend/ 执行 npm ci、npm run test、npm run build、npm run check:assets；浏览器不能替代 Android 桥接与资源部署验收。

`prepare.py`同时准备Octagram与万象LTS语法模型（原文件约399MiB）；`--offline`要求已校验的归档和模型缓存齐全，不会跳过校验。模型被`.gitignore`排除，APK会包含它并在首次/升级部署时复制到应用私有目录。为下载、构建中间产物与APK预留数GiB空间。

本机E盘容量有限，2026-10-29已将`.dev/grammar-poc`、`third_party/archives`和`app/build`移至`D:/lanxin-build-cache/2026-10-29/`并保留目录junction。源码/Git位置未改变，缓存仍可重建；其他机器无需使用该盘符。

输出 dist/jiayu-ime-alpha-0.1.0-alpha02-debug.apk、SHA256SUMS.txt 与 BUILD-INFO.json。Debug签名仅用于本地Demo。

## 无线设备

开发者选项启用无线调试，用临时窗口地址运行 adb pair IP:配对端口，交互输入配对码；再从 adb mdns services 查找连接服务，或 adb connect IP:连接端口。不要把配对码存入项目。

迭代使用 install -r。已观察到 Gradle connected 测试结束会清理安装；需保留调试数据时直接调用 AndroidJUnitRunner：

~~~powershell
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s SERIAL install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s SERIAL shell am instrument -w me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner
~~~

测试APK包含独立 ImeHostActivity，不保存文字。普通离线测试不下载语言包；官方中文手写包准备需明确加参数 -e class me.djyx.modularime.InkModelPreparationTest -e prepareInk true。

能力与验证等级以 [STATUS](docs/STATUS.md) 和 [alpha02 实机记录](docs/verification/alpha02/README.md) 为准。

## 本地模拟器

E盘空间有限，模拟器运行时使用`D:/CodexRuntime/jiayu-emulator`，不进入Git。构建SDK仍在项目`.dev/android-sdk`。官方Android CLI安装命令（保留下载校验，关闭CLI使用统计）：

~~~powershell
.dev/android-sdk/cmdline-tools/latest/bin/android.exe --no-metrics --sdk=D:/CodexRuntime/jiayu-emulator/sdk sdk install emulator
.dev/android-sdk/cmdline-tools/latest/bin/android.exe --no-metrics --sdk=D:/CodexRuntime/jiayu-emulator/sdk sdk install system-images/android-35/google_apis/x86_64
Copy-Item .dev/android-sdk/cmdline-tools D:/CodexRuntime/jiayu-emulator/sdk/cmdline-tools -Recurse
Copy-Item .dev/android-sdk/platform-tools D:/CodexRuntime/jiayu-emulator/sdk/platform-tools -Recurse
. tools/dev.ps1
$env:ANDROID_HOME='D:/CodexRuntime/jiayu-emulator/sdk'
$env:ANDROID_SDK_ROOT=$env:ANDROID_HOME
$env:ANDROID_AVD_HOME='D:/CodexRuntime/jiayu-emulator/avd'
'no' | D:/CodexRuntime/jiayu-emulator/sdk/cmdline-tools/latest/bin/avdmanager.bat create avd -n jiayu-api35 -d pixel_7 -k 'system-images;android-35;google_apis;x86_64' -p D:/CodexRuntime/jiayu-emulator/avd/jiayu-api35.avd
./tools/emulator.ps1
python tools/emulator_test.py --prepare-ink
~~~

启动脚本使用独立`emulator-5554`、SwiftShader和3GB内存，默认后台运行。所有安装、输入、截图与测试必须显式`adb -s emulator-5554`，避免误操作无线手机。Windows Hypervisor Platform已启用，系统曾提示重启，但本次`emulator -accel-check`报告WHPX已可用；未自动重启。参考[官方命令行说明](https://developer.android.com/studio/run/emulator-commandline)与[加速要求](https://developer.android.com/studio/run/emulator-acceleration)。模拟器通过情况以验收日志为准，不由安装完成推断。
