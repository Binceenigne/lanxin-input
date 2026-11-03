# 拼音纠错对照：测试协议

日期：2026-11-03。生产基线`7c6e456`（APK生产源`6553b52`）。本目录是研究证据，不表示已修改生产纠错算法。

## 环境与边界

- 讯飞来自[官方网站](https://srf.xunfei.cn/)的[下载元数据](https://imeclient.openspeech.cn/open-platform/official-downloads)，Android 16.0.1／15972。APK SHA-256：`6a0319234660250c5d67e93da6f46b42c48cf8423da93c78e593ddb56eba3a56`。
- 蓝心APK SHA-256：`7dfe988a049662629fb1ea0f395839e13f4109f0a0136762bc0248fa6acc1fa3`。使用锁定清单验证过的四个公开词典和Wanxiang语法模型，不复制个人词库或API配置。
- Android 15／API 35，1080×2400、420dpi的隔离模拟器。讯飞ARM库经过系统翻译，蓝心使用x86_64库；两者绝对耗时不能直接作为真机速度比较。
- 讯飞全新安装默认九键。26键对照仅切换布局，保留默认皮肤及纠错设置。断网基线确认`Active default network: none`；后续网络、开关和学习实验另起profile。
- 只在测试APK的`ImeHostActivity`输入固定合成语料，不截取真实聊天、不导出应用私有数据、不记录真实用户输入／按键／音频。测试须显式传入`correctionAudit=true`。

## 语料与真实点按

`tools/correction_cases.py`用种子20261103生成963条、26类输入：14个干净词、884条逐位置变体、65条专项。变体覆盖横向／斜向邻键、换位、漏键、重复键和额外键；专项覆盖分词符、组合错误、简拼、合法拼写、ü/V、首字母、模糊音、罕见词、同音词、领域词、中英混输、前后文和长串。`interactions.json`另供九键、英文、选词和边界实验使用。

期望词只是预先声明的意图，绝不是预设候选。`shenqi`本来可以是“神奇”，不能把所有期望词未排第一都算作产品错误。

屏幕测试通过真实`MotionEvent`点按键盘。`ACTION_SET_TEXT`只用于清空测试框、放入固定上下文，不用于输入待测拼音。异步注入仅在测试进程借用系统测试权限，末事件作处理屏障；保留实际耗时，不把配置间隔当成实际吞吐量。

```powershell
. tools/dev.ps1
.venv/Scripts/python.exe -m unittest discover -s tools/tests -p test_correction_cases.py -v
.venv/Scripts/python.exe tools/audit_project.py
.venv/Scripts/python.exe tools/gradle.py --offline :core:test :app:assembleDebug :app:assembleDebugAndroidTest
adb -s emulator-5556 shell am start -n me.djyx.modularime.test/me.djyx.modularime.ImeHostActivity
adb -s emulator-5556 shell am instrument -w -r -e class me.djyx.modularime.PinyinCorrectionAuditTest -e correctionAudit true -e engine ifly -e profile final-offline -e asyncInjection true -e resetWaitMs 600 -e intervalMs 80 -e holdMs 20 -e warmupMs 2500 -e limit 963 me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner
```

26键讯飞中心坐标：Q行y1696／A行y1865／Z行y2028，分词x80／退格x994；候选和预编辑裁图y1350–1630。切换布局、尺寸或输入类型后必须重新校准。

## 原生解码与实际键盘分开

`PinyinDecoderAuditTest`在独立`resource-test-*`目录部署真实JNI／词典／语法的私密schema，不读取已有用户词频。逐键与已有批量路径分别测量。原文回车和可选的首候选采纳由引擎实际返回；采纳使用全新会话，防止已提交历史影响下一条。

```powershell
adb -s emulator-5556 shell am instrument -w -r -e class me.djyx.modularime.PinyinDecoderAuditTest -e correctionAudit true -e profile native-per-key-final -e feed per-key -e verifyAcceptance true me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner
```

这是解码器证据：不带宿主前后文，不经过个人词／英文／Emoji合并和非法V保护，不等于完整IME或宿主写入测试。实际键盘与CommitController的结果另列。

## 采集与识别

`PinyinCorrectionAuditTest`保存真实候选栏PNG、固定输入定义、上下文、测试框实测值和时间。蓝心另存原生无障碍候选节点。讯飞自绘候选不提供可读节点，使用本地RapidOCR和人工核图，不上传图片。

```powershell
.venv/Scripts/python.exe tools/correction_audit_collect.py --adb .dev/android-sdk/platform-tools/adb.exe --serial emulator-5556 --profile ifly-final-offline --output D:/correction-audit/captures --follow
# 在独立QA环境安装RapidOCR、Pillow、numpy，勿加入生产依赖。
python tools/correction_audit_ocr.py D:/correction-audit/captures/ifly-final-offline --output D:/correction-audit/ifly.jsonl --badge-template D:/correction-audit/ifly-correction-badge.png
```

OCR先分离蓝色首候选，并排除实际截图校准的蓝色纠错图标，避免混入图标或相邻候选。低置信、缺失、接近目标但不一致的项需人工核图；识别失败不能算作解码失败。阈值不适用于任意皮肤。

讯飞的显示拼写可能折叠重复字母或展示纠正后的路径，不能只凭显示缺字判断输入漏键。对拼写无法核对的项，使用较长重置等待、较慢点按与原文回车读回另行验证，保留重放profile；不把这些实验的时序混写成性能指标。

## 指标含义

1. **期望词首选命中**：固定意图是否成为首候选，不是整体输入准确率。
2. **恢复本机干净输入首选**：避免把“背景／北京”等词频差全部归因于纠错。
3. **明确错拼／合法分节**：以公开读音表独立分类，不代表讯飞内部算法，合法串另作歧义分析。
4. **完整采纳**：实际提交和剩余音节分别记录；候选文本命中不意味着完全消费了错拼。
5. **原文与反馈**：预编辑、标记、原文回车、逐字修改、部分选词和隐私字段分别观察。

无选词基线仍记录测试框是否被自动写入，以发现长度上限或特殊模式的自动提交。学习实验安排在基线之后。几分钟的重复选词不能证明长期衰减、永久权重或闭源模型内部实现。具体已跑范围以最终报告为准。

## 最终交付数据

[逐例CSV](comparison.csv)、[分类汇总](summary.json)、[环境与profile收据](receipt.json)、[人工覆盖](manual-review.json)。`interactions.json`最终82条，包含新增61/62/63/64/65/129长度哨兵。屏幕专项只运行所选mode与caseIds，不能把未执行的交叉组合视为通过。

合并主语料的讯飞来源依次为final-offline、fidelity-return、fidelity-context-final、fidelity-first-final，后者覆盖同ID但保留来源。手动覆盖以profile加ID定位，避免套用到重新运行后的候选。`ifly-mark-off`等早期profile名是实验标签，实际开关条件以receipt.json和XML确认状态为准。

原文回读将exact、delimiters-elided和prefix-shortened分别记录；九键与英文的原文操作另看专项，不套用26键定义。屏幕工具的预热与专用空宿主重试只解决测试绑定；完整冷启动首输入仍需实体手机验证。
