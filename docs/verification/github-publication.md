# GitHub源码公开与README · 2026-11-01

基线`10a6cc6`，工作分支`codex/github-publication`。用户明确指定公开目标为[Binceenigne/lanxin-input](https://github.com/Binceenigne/lanxin-input)，主分支使用`main`。保留现有提交历史，不重写本地基线；只推当前提交链，不批量上传本地标签或其他工作分支。

## 内容

- README从初版alpha说明改为蓝心Beta介绍，按本地输入、三项被动AI、四项助手、个人词库/周期拓词、语音手写、外观和大屏外设组织。
- 11张实际App/原生输入法截图，区分本轮截图、历史验收与固定教程；来源和SHA见[截图目录](../images/README.md)。没有真实聊天、模型Key或模拟成成功的模型结果。
- 开发指南补齐speech AAR、查词/Emoji/图标许可、前端构建与完整资源准备；区分主包、测试包、设备下载的大权重及公开源码。
- CI补齐Python/Node、固定pypinyin、四阶段资源准备、前端测试和构建、Core/App JVM、完整Android/native、lint、签名/16KB检查及无内测凭据的APK artifact。

## 构建工具修订

实际执行准备步骤时，`prepare_associations.py`把PACK中的二进制`.gram`作为UTF-8词库读取而失败；空缓存的slim准备也会因未下载语法文件失败。现在只读取`cn_dicts/*.dict.yaml`，仍逐文件验证精确摘要，来源元数据也只记录真实参与生成的词典。语法和模型的独立校验没有关闭。

3项完整脚本回归通过：slim包缺少语法、存在不可解码二进制语法、词典摘要不匹配时拒绝并保留原输出。实际四阶段准备全部通过；生成60000个前缀、1959168字节，`associations.tsv`与元数据均和原有提交相同。没有改运行时引擎或引入新候选。

## 实际检查

- 298项静态检查通过，88项前端测试通过，前端资源/CSP/native边界检查通过。
- Core/App JVM检查通过（203/213；生产代码未变时复用Gradle结果）。
- 完整Android主/测试包、双ABI任务与lint通过；C++未改，原生任务复用现有产物。
- README、开发指南、截图说明中的40个本地文件/图片链接存在，11张截图摘要一致。
- 公开前扫描当前提交链全部历史blob，包括API Key、GitHub token及私钥标记；命中仅为两组隐私测试固定假凭据的历史版本，未发现实际凭据。没有把SDK、AAR、APK、模型权重、签名或`.dev`缓存纳入上传。

截图采集期间，旧`UiRefreshReplayTest`成功截取前四页，但后续底栏滑块等待失败；重试又遇到窗口/可见性等待失败，没有计为通过，也未发布临时测试修改。本轮随后在当前App预览中实际操作并直接截取键盘、剪贴板和编辑盘，保留原图。上一轮192通过/2跳过是[独立功能基线记录](vocabulary-studio.md)，没有把本轮截图尝试混入其计数。

本地日志为`.dev/github-static-final.log`、`github-unit-final.log`、`github-android-final.log`、`github-frontend-tests.log`、`github-prepare*.log`和`github-source-audit.json`。GitHub冷环境执行不由本地结果代替，实际状态查看[Actions](https://github.com/Binceenigne/lanxin-input/actions)。本机含私有内测绑定的APK没有公开上传。

## 远端复核

`6403125be1764c1d57fe66880edcf105cb598c19`已推送至公开仓库`main`，远端SHA与本地一致；GitHub实际Markdown接口渲染得到11张特色截图、8张表格，README blob也与本地一致。首次[托管运行41304337480](https://github.com/Binceenigne/lanxin-input/actions/runs/41304337480)因GitHub账户侧限制未启动，steps为空，未执行任何编译步骤。README因此没有展示暗示构建已通过的CI徽章，并明确暂用本地构建；工作流保留供账户恢复后手动运行。
