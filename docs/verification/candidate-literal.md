# 中文候选中的原拼音兜底修复 · 2026-11-04

基线 `0498781`，分支 `codex/agent-controls-markdown-search`，内部版本仍为 `1.1.0-beta7` / 10107。本轮只修复候选来源，不移动 main 或旧标签。

## 原因与改动

英文单词模式的 `EnglishEngine.suggest` 原本会无条件把原文放在第一位，以便输入词表之外的英文。中文补充查询复用了这个接口，并把前三项标为英文候选，导致 `nihao`、`woaini` 等没有英文匹配的拼音也占用候选栏。

增加 `includeUnknownRaw` 参数，默认保持英文单词模式行为；中文补充查询明确关闭这个兜底。实际英文词、英文前缀／纠错结果及英文单词模式仍然保留。中文回车仍可以直接上屏原拼音，不修改原生候选、词频、CommitController 或有序提交。

检索复用现有索引，只增加词表成员判断；没有新增拼音扫描、解码等待、频率限制或主线程检索。上一轮的原生即时回显、后台补充、触摸保护及无变化不重绑保持不变。

## 实际验证

只在 Android 15 / x86_64 模拟器 `emulator-5556` 验证，本轮未连接实体手机。

- 旧包安装后运行新回归，在 `nihao` 上明确复现“原拼音占用英文候选”失败；新版通过。
- Core 263、App 242 单元测试通过；326 项静态检查通过。
- 实际 Android 主 APK、测试 APK 与 lint 构建通过；lint 为 0 错误、191 警告。
- 34 项原生回归全部通过，包括实际英文词表＋Rime 的六组拼音、真实英文 `hello` 点选、前缀匹配、emoji、原拼音回车、英文模式、后排点选、剩余音节以及候选／联想防闪烁。
- 快速输入专项通过：真实控件 DOWN／UP、每轮 97 键、10ms 间隔，中途插入 `k`；完整内置英文／表情检索、512 条学习词、512 条拼写偏好，长声母和自然句各 3 轮，`burstCadence=0`。六轮均未丢键。音节控件回显 p95 的组中位数为 7.09ms／6.94ms；末键候选可用时间中位数为 76.94ms／13.94ms。这是单版冒烟回归，不作为新旧性能提升对照，也不等同实体触屏延迟或 FPS。

证据：[旧包复现](candidate-literal/old-regression.txt)、[最终原生](candidate-literal/native.txt)、[原生用例范围](candidate-literal/native-selection.txt)、[快输](candidate-literal/burst.txt)、[单元测试](candidate-literal/unit.txt)、[静态检查](candidate-literal/static.txt)、[实际构建](candidate-literal/build.txt)、[检查摘要](candidate-literal/package-check.json)。

## 安装包

[英文匹配修复包](../../dist/lanxin-ime-beta-1.1.0-beta7-english-match-fix-debug.apk)，109455702 字节，原签名同版本覆盖安装。SHA-256：`852d19d87d493fea5aeccf5394569c3c32fe0837c8795d25b1b4a09b32467fdd`。

资源／词库固定校验和与许可证检查通过；双 ABI 的 6 个原生库与基线逐文件相同。16KB ZIP 对齐、签名及已安装 APK 摘要校验通过，见[签名](candidate-literal/signature.txt)和[安装核验](candidate-literal/installed.json)。
