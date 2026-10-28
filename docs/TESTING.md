# 验证报告与验收手册

## 本次执行记录

2026-10-28 在本目录的 Windows 独立环境实际编译并执行核心测试：**39 项检查通过**（由一个 JUnit `portableSuite` 承载）。包括会话过期、密码/数字/私密/白名单、26键与9键布局、上滑映射、SSE 多行/BOM/事件上限/逐字节 UTF-8、Unicode 截断、英语纠错与主题色值。此次使用 Gradle 8.11.1、Kotlin 2.1.20、JDK 17.0.17。

Android 主代码、测试代码、arm64-v8a/x86_64 的 Rime/JNI 已实际编译链接，主 APK 与测试 APK 已生成。Lint 通过，0 错误、26 警告（依赖更新建议、绘制分配、View 构造、KTX 建议、RTL 硬编码）；没有禁用规则或添加基线。旧 `kotlin-syntax.log` 是源码初版的历史 PSI 检查；本次编译不能替代设备运行、候选准确率、界面截图比对或性能验收。

| 验证 | 当前结果 |
| --- | --- |
| Kotlin core 编译+执行 | Gradle 实际运行，通过39项检查 |
| Kotlin/Gradle脚本 PSI 语法 | 初版历史记录；此次已运行真实 Android 编译 |
| Python/XML/manifest/source lock 静态一致性 | 73 项通过 |
| 真实外部依赖下载与归档哈希 | 七个归档下载后 SHA256 全部匹配原 lock |
| Android Gradle / NDK 编译 | 两个 ABI 编译链接；主 APK、测试 APK 构建通过 |
| Android Lint | 0 错误、26 警告，检查通过 |
| APK 签名 / 对齐 | apksigner 通过；ZIP 与全部六个原生库 ELF 16KB 对齐检查通过 |
| 本机 Rime host smoke | 未运行；当前环境为 Windows，脚本针对 Linux/macOS |
| Android 仪器测试 | 测试 APK 已编译；无连接设备，未执行 |
| 中文 / 英文词库 | 已下载装配中文四组词库；与英文起步词典随 APK 打包 |
| 云端模型 / ASR / ML Kit 手写语言模型 | 未调用、未下载，未测；手写保留主动下载入口 |
| OEM / 帧率 / 首段延迟 | 未测，不提供虚构数字 |

## 首次具备构建环境后的顺序

本次已执行到 `lintDebug`；接通设备后从 `connectedDebugAndroidTest` 继续。完整环境见 `DEVELOPMENT.md`。

```bash
python3 tools/prepare.py
./gradlew :core:test :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
./gradlew :app:connectedDebugAndroidTest
```

`KeyboardGeometryTest` 检查 AI 文本增长时本地候选内容和几何位置不变。`RimeIntegrationTest` 必须调用实际 librime/真实词库，验证 nihao / 64426 → 你好。测试构建失败或断言失败就保留失败，不改成假数据过关。

Linux/macOS 还可执行 `python3 tools/test_native.py`，使用真实 native host 环境检查四个 Rime schema；它不能替代 Android ABI 验证。

## 手机手工测试矩阵

- 中文26：nihao、zhongguo、简拼、长句、左右移动、选词后继续、退格、逐词候选、分页。
- 中文9：64426、多个同码词、长句、删除、空格选词、切全键。观察是否把数字串错误上屏。
- 英文：大小写、未知词原样提交、helo → hello 建议、拒绝建议不自动改写、连续空格/删除。
- 手势：轻点只出字母；Q 上滑只出1；长按只出副字符；三指快速打字；删除滑出不继续重复；空格移动不插空格。
- 生命周期：微信/浏览器/测试框间切换；编辑中转屏；键盘收起重开；进设置后返回；低内存进程被回收；密码切普通框。
- AI：未授权不发请求；白名单之外不发；密码/数字不发；取消响应不能显示；未完整生成不可采用；App改写内容后不插入旧补全；候选条不跳动。
- SSE：正常、慢首包、429/401/500、重定向、无DONE、非法JSON、过长行、断网、生成被长度截断。
- 模型：手写未下载提示；下载失败回退；中文/英文模式切换；权限拒绝后可继续打字；端侧语音不可用不偷偷联网。
- 工具：系统剪贴板敏感标记不落盘；历史开/关、删除、置顶；emoji ZWJ 删除；长按候选注释；编辑盘选择扩展；宿主不支持剪切等情况。
- UI：手势导航/三键导航、深浅主题、描边/裸键、系统字号、单手屏、横屏、120Hz、TalkBack。

建议用 Pixel + 至少两家国产 ROM 真机完成上述矩阵。未跑完前保留其他输入法，不作为唯一主力键盘。
