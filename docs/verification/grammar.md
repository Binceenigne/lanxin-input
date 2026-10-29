# 离线语法模型主线集成 · 2026-10-29

承接旁支`.dev/grammar-poc/INTEGRATION.txt`及`summary.json`，将已验证的Octagram与万象LTS简体语法模型接入正式APK。本轮不依赖联网AI、硬编码候选或更换白霜词表。

## 实现与资源

当前锁定librime的ScriptTranslator默认`max_homophones`为1，组句图在评分前就会丢掉其他同音词。四个生产schema均设置为8，并采用旁支验证的语法参数：长度2–8、collocation=-15、non_collocation=-5、weak=-100、rear=-10。`contextual_suggestions:false`保留独立本地联想和AI业务；普通方案继续启用用户词库，私密方案继续禁用。

Octagram四个源文件直接作为对象编入JNI库，避免静态注册被链接器丢弃；初始化显式加载default和octagram，并检查模块存在。两架构均沿用Rime禁用日志配置。CommitController及AI请求、候选栏、语音和手写业务没有修改。

| 资源 | 固定来源和校验 |
|---|---|
| Octagram | `lotem/librime-octagram`提交`57d18b9f58e5284bd891d559f6bdd16cf60341e9`；归档SHA-256 `7b9c77bcf17566b64204791b72cdb1b4471e22efec5eef9b79ca764ab99a1576`；[BSD-3-Clause许可](https://github.com/lotem/librime-octagram/blob/57d18b9f58e5284bd891d559f6bdd16cf60341e9/LICENSE) |
| 万象模型 | [wanxiang-lts-zh-hans.gram](https://github.com/amzxyz/rime-wanxiang-data/releases/download/LTS/wanxiang-lts-zh-hans.gram)，418078764字节；SHA-256 `e34500ab44626dc039a0641792ecba98ab63307646eb3d29186be56608ffe094`；[上游CC-BY-4.0许可](https://github.com/amzxyz/rime-wanxiang-data/blob/main/LICENSE) |

`third_party/grammar.lock.json`锁定模型，prepare下载/离线缓存均校验，PACK v2包含模型SHA，应用私有目录部署沿用完整清单校验。APK核验同时核对模型、锁文件和署名许可。模型本身未经修改，不进入Git；墨奇模型和旁支万象整词表没有打包。

## 本轮实际验收

| 检查 | 结果与记录 |
|---|---|
| prepare离线缓存 | 成功，源码/模型校验通过，`.dev/grammar-prepare.log` |
| 静态约束 | 214项通过，`.dev/grammar-static.log` |
| core | 实际重新执行18个JUnit用例：52项portable断言、17项AI专项，`.dev/grammar-core-rerun.log` |
| HTTP/SSE | 20项通过，`.dev/grammar-core.log`及app测试XML |
| Android/native | 主包/测试包、arm64-v8a和x86_64编译链接通过；最终schema修订后再次构建，`.dev/grammar-build.log`、`grammar-build-final.log` |
| lint | 0错误、79警告，未新增基线或关闭检查 |
| 最终APK模拟器 | Android15/API35 x86_64，**73通过、4条件跳过**，28.229秒，`.dev/grammar-device.log` |
| 产物 | 全部PACK资源SHA、模型锁、四个schema字节一致、v2签名、16KB ZIP对齐通过，`.dev/grammar-package.log`、`grammar-signature.log`、`grammar-alignment.log` |

77个JUnit计数包含4个条件跳过：两项显式授权的真实无障碍截图测试、外部AI提供商测试、显式手写下载测试。已有Rime、ONNX、部分选词、ü、AI隔离、隐私、备份、候选和布局测试正常运行；本轮不重复未改动的Vue测试，也没有手机验收。

新增真实Rime测试分别在普通和私密全拼验证以下首选，并验证原文回车仍提交原始字母。普通和私密九键均能输入/选取“你好”。测试不调用AI客户端；私密方案不借助个人词库学习。

| 拼写 | 本地首选 |
|---|---|
| hedianreshui | 喝点热水 |
| hedianjishu | 核电技术 |
| qianhouduanliantiao | 前后端联调 |
| woxianghedianreshui | 我想喝点热水 |

随后关闭模拟器应用的AI许可及自动AI选项，在本应用验收页实际点按原生键盘。截图[294](alpha02/screenshots/294-grammar-local-hot-water.png)显示“喝点热水”为普通本地首选；点击后正确上屏，再输入领域短语，截图[295](alpha02/screenshots/295-grammar-local-domain.png)显示“前后端联调”为普通本地首选。右上没有AI建议。截图已查看，保存在忽略的本地证据目录。

## 成本和验证边界

新APK为678156112字节，**646.7MiB**；语法模型在APK内压缩后约353.6MiB，部署后的模型仍占398.7MiB。版本/包名沿用alpha02，显示名蓝心输入法。SHA-256：`defaed2925a0548cad1aa6379ca427d6596d7095ac928e9c6c821b00e8e36814`，源码提交记录在dist/BUILD-INFO.json。

本轮UI回放后整个应用进程的单次快照为PSS约547.7MiB、RSS约685.7MiB，含应用及其他已加载组件，不能归因于语法模型独占，也不能作为峰值或低端机预算。记录在`.dev/grammar-app-memory.txt`。

旁支16条手选语料从10/16提升到16/16，属于小型诊断集，不表示总体准确率100%。旁支独立进程测得的约276ms准备时间、265MiB RSS、143.5ms整句输入中位耗时不是正式APK性能指标，也不是单次按键耗时。本轮仍需后续ARM64手机延迟、内存和低内存回收复核；目前仅双架构编译、x86_64实际运行通过。

E盘空间不足曾中断prepare，未使用截断模型。将可重建缓存迁至D盘后重新完成全量SHA校验；`.dev/grammar-poc`、`third_party/archives`和`app/build`保留原路径junction，源码/Git未移动。具体位置见DEVELOPMENT.md。
