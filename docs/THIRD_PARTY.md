# 依赖与来源说明

本包不是第三方源码镜像。`prepare.py` 按 lock 中的精确 archive revision/SHA256 从各原始上游获取，不下载其他输入法 APK、不复用它们的 JNI 二进制，也不调用静默 install 脚本。

| 组件 | 用途 / 已知许可标签 |
| --- | --- |
| rime/librime | C++ 输入引擎；BSD-3-Clause；含 bundled headers 的独立 notice |
| boostorg/boost 1.89.0 | C++ 依赖；BSL-1.0 |
| jbeder/yaml-cpp | YAML；MIT |
| google/leveldb | 用户词库持久化；BSD-3-Clause |
| s-yata/marisa-trie | 字典结构；按上游实际许可文件保留 |
| BYVoid/OpenCC | librime 转换依赖；Apache-2.0，包含其他 bundled deps |
| gaboolic/rime-frost | 中文8105/base/ext/others字典数据；GPL-3.0 |
| Google ML Kit Digital Ink | 可选手写 SDK/下载模型；Google 条款，不是开源 ONNX 权重 |
| AndroidX / Kotlin / OkHttp | Gradle 获取；保留各自元数据和许可 |

原生归档锁值的公开参考清单：
https://raw.githubusercontent.com/feelime/feelime/main/third_party/manifest.json

这里只采用上游归档的版本/哈希元数据作为锁定参考，**没有复制 Feelime 应用源码、adapter、APK 或已编译数据**。2026-10-28 已在本工程下载全部七个归档并逐包匹配 lock 中的 SHA256；哈希未更改，也未跳过校验。下载和离线重校验记录在 `.dev/prepare.log` 与 `.dev/prepare-offline.log`。

原始上游：
https://github.com/rime/librime
https://github.com/gaboolic/rime-frost
https://github.com/boostorg/boost
https://github.com/jbeder/yaml-cpp
https://github.com/google/leveldb
https://github.com/s-yata/marisa-trie
https://github.com/BYVoid/OpenCC

API/SDK参考：
https://developer.android.com/develop/ui/views/touch-and-input/creating-input-method
https://developer.android.com/reference/android/speech/SpeechRecognizer
https://developers.google.com/ml-kit/vision/digital-ink-recognition/android
https://developers.openai.com/api/reference/resources/chat/subresources/completions/methods/create

prepare 会复制可找到的顶层 LICENSE/COPYING（包括 Marisa 的 `COPYING.md`）到 assets/licenses。**顶层复制并不等于完整的传递依赖许可审查**；正式发布需要继续覆盖 librime/OpenCC bundled headers、AndroidX/ML Kit/模型条款及对应源码提供义务。原始应用实现 GPL-3.0-or-later，不授予任何第三方模型额外权利。本包不宣称所有组合许可已完成审查。

现有 ML Kit 手写模型[仅支持动态下载](https://developers.google.com/ml-kit/tips/installation-paths)，不通过复制设备缓存绕过官方管理接口；系统语音模型由设备维护。随包离线资源为经校验的白霜四组词库与现有英文起步词典，范围见 `DEVELOPMENT.md`。
