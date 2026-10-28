# Changelog

## 0.1.0-alpha01 · 本地 APK demo · 2026-10-28

项目暂定名改为“甲鱼输入法alpha”，统一启动器、系统输入法列表与设置页名称。建立目录内 Python/JDK/SDK/NDK/Gradle 环境及本地 Git 仓库；下载校验全部七个原生归档，随包装配中文四组词库与英文起步词典，补入 Marisa COPYING.md。

修正 ML Kit 19 recognition 包名导入，完成 core 39 项检查、静态 73 项检查、arm64-v8a/x86_64 原生链接、主 APK/测试 APK 构建及 Lint（0 错误、26 警告）。签名、ZIP/ELF 16KB 静态对齐通过；设备安装、候选和模型识别仍未验证。范围以 STATUS.md 为准。

## 0.1.0-alpha01 · Source preview

从 Design v0.3 进入原生源码实现。新增 core/app 模块、Rime C API JNI、四套全拼/T9/私密 schema、词库依赖锁、裸键和顶部双透明区、SSE 网络客户端、可配置主题与工具、系统语音、ML Kit 手写、设置、测试和构建说明。

仅 core 与静态检查在本交付环境运行。没有 APK，没有 Android 编译/设备测试结论。不以本条 changelog 替代 STATUS.md。
