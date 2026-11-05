# 候选按实际拼写覆盖组织 · Beta10

以 `9662f26` / Beta9 为生产基线，沿用 `17f7ef6` 的[180组讯飞黑箱对照](candidate-organization.md)，分支 `codex/candidate-organization`，本地版本 `1.1.0-beta10` / 10110。实现的是对照报告中验证过的组织原则，没有声称复制讯飞闭源词库或内部算法。

## 实现

- 保留引擎原有首选。完整全拼的真实整词之后，按照实际消费拼音范围递减提供未纠错的前缀；组内保留原生词典／用户词典顺序。短语组采用有界头部和相对权重预算，单音节字组保留更多字供生僻字与造词使用。后续原生迭代仍可翻页，不删除低位同音字。
- 简拼／混拼没有完整全拼证据时保留原有整串竞争；真正首选修正仍允许同一修正读音的少量同音词，`niha → 你好` 之类的末尾漏字也保留入口。普通热度不把正确的 `xiaoxizhuang` 改成“小辛庄”；精确拼写的明确采纳仍可学习。
- 使用同一个真实 Rime 会话／字典图查找前缀，生成的仍是原生 Phrase；没有主线程逐项扫描到几千候选、第二解码会话、拼接候选文本或改小消费范围。选词写入仍走 CommitController，保留跨音节纠错携带与剩余原文。
- 去重按“文字＋消费范围＋实际编辑”区分；同文不同消费范围继续可选。JNI 的 `ca1` 元数据携带真实绝对地址，旧数据格式仍可读，原有 `ce1` 纠错元数据与原文回读不变。
- 横条、横向续载、展开面板和外设分页共享候选池。续载只追加、只排列新批次，不重新排列用户已经看到或触摸的候选。重叠分页共用进行中的原生加载，迟到补充发布不把目标分页退回旧位置。
- 中文默认补充预算为一个 Emoji／表达和至多一个完整英文单词；不把英文前缀、纠错或未知原拼音塞进中文候选。完整英文匹配直接查现有索引；独立英文单词模式保留前缀／纠错能力。表情的真实采纳仍影响下次预算内的胜出项。
- 个人词库保持异步、可取消检索；明确完整词的学习、精确拼写选词和原生词频继续生效，未受益于本次学习的前缀／修正按原生组织保留次序。没有硬置顶自造词，也没有更改时间衰减算法。
- 不改变输入队列、合并调度或解码频率；原生候选仍就绪即显示。迭代器按需推进，避免每次 Peek 多准备一个昂贵候选。

## 已运行的核心检查

真实字典与语法模型下，`nihao / woaini / maodie / xiaoxizhuang / lanxuciqiao / xi'an` 的目标前缀分别在第 `3 / 4 / 3 / 5 / 11 / 7` 项。真实点选后上屏前缀，剩余原文逐字一致；`nh` 保留丰富的完整短语，原生第64项以后仍可继续选择。

新增重叠外设分页用例在首版共享池修改中稳定失败，修复后与真实前缀、后页上屏专项合计3项通过。早期宽回归暴露的读音注释遗漏、补充预算旧断言、测试夹具误用虚拟外设与异步存储清理均已记录并修正；最终完整结果见下文。

## 快输对照

同一 API35 x86_64 模拟器、真实屏幕 KeyView DOWN／UP、97键固定序列、10ms请求节奏、原生语法模型、512个个人词／512个精确拼写偏好及完整英文／Emoji 索引。两组新旧交替，每版12轮；运行时停止本项目编译进程，只保留一个模拟器。

| 指标（六轮同类样本的中位数） | Beta9 | Beta10 |
| --- | ---: | ---: |
| 长声母串控件回显 p95 | 8.912ms | 8.953ms |
| 普通长句控件回显 p95 | 8.004ms | 7.969ms |
| 长声母串末键候选可用 | 119.997ms | 123.869ms |
| 普通长句末键候选可用 | 14.088ms | 14.428ms |
| 长声母串原生 CPU 合计 | 1256.053ms | 1276.937ms |
| 普通长句原生 CPU 合计 | 304.640ms | 317.581ms |

回显基本持平；真实候选组织有约1.7%／4.2%的原生 CPU 代价。本地负载和长尾仍存在，以上不是物理屏幕 FPS、实体机结论或统计上的绝对无回归。首版多推进一个候选的中间版本及其较差测量保留，未混入最终两组。

原始日志与新旧 APK 摘要位于 `D:/CodexRuntime/lanxin-candidate-organization-20261105/perf-*-final-*.json`；180组排序审计的稳定等待不作为性能测量。

## 180组实屏回放

同一1080×2400 / 420dpi模拟器，使用研究阶段完全相同的180组／12类固定输入；网络关闭，清空仅此合成测试实例的旧原生用户词典后运行，未采纳中文候选。**180/180原文回读、180/180共享池前缀一致、540张原始PNG尺寸与CRC检查通过**，180组原生首选没有变化。所有原有可观测的未纠错单字前缀均继续可观测，没有一组位置变晚。

下表为前192项真实原生候选中，首个未标纠错的单字前缀的中位位置，序号从1开始；不是中文识别准确率，也不是某个特定目标字的位置。

| 类别 | 组数 | Beta9 | Beta10 |
| --- | ---: | ---: | ---: |
| 常用双音节 | 24 | 45 | 4 |
| 常用三音节 | 16 | 37.5 | 4 |
| 长短语 | 12 | 33 | 5.5 |
| 生僻／专业词 | 16 | 25.5 | 3.5 |
| 专名 | 12 | 23.5 | 4 |
| 人工新造词 | 8 | 26 | 5 |
| 显式分词 | 12 | 5 | 4 |
| 输入框前后文 | 8 | 57.5 | 8 |

单音节、纯声母、混拼和错拼也在同一矩阵中。纯声母 `nh` 的丰富完整短语与原生顺序保持；`niha` 保留“你哈”首选和“你好”漏字修正。它们不能用上述全拼前缀的中位数代替评价。

`nihao` 的“你”从第50→3项，`maodie` 的“猫”36→3，`xiaoxizhuang` 的“小”60→5。`jinjianceng` 的首个单字前缀172→18，仍不是每组都能在最初横条中找到单字；“金渐层”首选保持。人工词 `lanxuciqiao` 的首个单字在第3项，而目标“岚”在第11项；未声称生造词在没有学习时自动成为正确首选。

`nihao / woaini / maodie` 的前20项带纠错元数据数量从18／18／19降为0／0／0；这是组织顺序变化，不能据此宣称纠错准确率提高。71组有表情补充，合计191→71项；英文补充从66组／168项缩为11组／11个完整单词。

实际原生画面：[常用词](candidate-organization-fix/images/0045-page-0.png)、[生僻词](candidate-organization-fix/images/0097-page-0.png)、[新造词](candidate-organization-fix/images/0125-page-0.png)、[简拼](candidate-organization-fix/images/0133-page-0.png)、[漏键](candidate-organization-fix/images/0163-strip.png)。没有替换或绘制候选内容。

数据：[逐项CSV](candidate-organization-fix/cases.csv)、[分类统计](candidate-organization-fix/matrix-summary.json)、[540张图像摘要](candidate-organization-fix/image-manifest.json)、[四组快输原始测量](candidate-organization-fix/performance.json)。完整未修改的JSONL、原生候选与PNG在 `D:/CodexRuntime/lanxin-candidate-organization-20261105/captures/lanxin-organization-v1`。

## 最终扩展回归与安装包

生产实现提交 `d346834`。最终已实际完成：

- Core272／App242项JVM测试、338项静态检查；真实Android主程序／测试APK与arm64-v8a、x86_64原生编译；最终lint 0错误／191警告。
- [147项Android原生回归](candidate-organization-fix/native-regression.txt)，全部通过、无跳过。覆盖真实前缀与剩余原文、晚页选词、重叠分页、同文不同消费范围、个人词与表情学习、明确拼写偏好、邻键／漏键／重复键／颠倒纠错、候选绘制与AI修订门禁。可用性opt-in也开启，没有用默认跳过代替检查。
- [真实Chromium输入窗口](candidate-organization-fix/browser-window.txt)中的textarea、contenteditable、URL字段及输入框内音节，共四个场景；分字选择后经过真实framework重连，剩余拼音与最终正文一致。这是模拟器WebView／Chromium协议实测，没有冒称实体Edge认证。
- 三次独立instrumentation冷进程的[首键实屏重放](candidate-organization-fix/cold-window-1.txt)，另两次见同目录`cold-window-2/3.txt`。仅等待真实按键窗口布局，不主动等待引擎预热；对AVD虚拟QWERTY使用显式的`softwareWindow`测试选项请求真实屏幕键盘，生产启停规则不改。
- [完整180组实屏排序](candidate-organization-fix/matrix-run.txt)及上文新旧各12轮快输；二者等待策略不同，不混作性能证据。

早期失败与修正：第一轮宽回归的未附着服务夹具误把AVD当作外设，测试进程被系统窗口异常终止；夹具改为其本意的手机配置，专用外设与真实窗口仍使用实际表面。随后旧的多Emoji／英文前缀断言按新业务规则改写；真实前缀缺少读音注释的生产问题已修。首版共享池重叠请求及迟到辅助发布可丢掉目标分页，[中间版本稳定失败](candidate-organization-fix/intermediate-pool-failure.txt)，最终共用加载并保留进行中目标，[专项通过](candidate-organization-fix/pool-fixed.txt)。异步存储清理失败通过等待测试夹具自己的工作线程退出修正，没有为此改变生产数据保存。初版额外推进候选的性能代价和全部失败日志仍在本地证据目录，不计入最终通过数量。

交付 [Beta10 APK](../../dist/lanxin-ime-beta-1.1.0-beta10-debug.apk)，109747314字节，SHA-256 `602bf9f669d58805d8b8a59b864358455f030e6b003e6e445805fa10b4e7667e`。签名与基线一致，实际已安装摘要一致，16KB ZIP／全部六个ELF通过；只有两个ABI的Rime库改变，四个手写／语音库以及所有原有assets逐字一致。[收据](candidate-organization-fix/package-check.json)、[签名](candidate-organization-fix/signature.txt)、[对齐](candidate-organization-fix/zipalign.txt)。

只做本地模拟器验收，未新增实体手机、完整Edge、真实麦克风或手写笔认证；不宣称未知词首选质量全面提高或覆盖所有拼音组合。原有宣传编辑保留，main／旧标签未移动，也未推送远程。测试结束后已关闭唯一的测试模拟器，并停止本项目闲置编译进程。

复现入口：

```powershell
. .\tools\dev.ps1
python tools/audit_project.py
python tools/gradle.py :core:test :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
# 独立AVD需先安装已校验的公开字典与语法模型；仅使用固定合成测试宿主。
adb -s emulator-5564 shell am instrument -w -r `
  -e class 'me.djyx.modularime.CandidateOrganizationAuditTest#collectFixedCandidateOrganization' `
  -e candidateAudit true -e engine lanxin -e learning true -e profile organization-v1 -e pages 2 `
  me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner
# 拉取仅此profile后，与研究阶段未采纳的Beta9 comparison.json比较：
python tools/verify_candidate_organization.py --baseline <baseline-comparison.json> --current <pulled-profile> --output <comparison-output>
```

重点实体实测：快速连打／长按删除，常用与生僻词逐字续接，边触摸候选边横滑／展开，多轮换选后的个人词竞争，以及Edge输入框的后续音节。涉及本人历史词库与设备时，行为可能与本轮空个人库固定资料不同。
