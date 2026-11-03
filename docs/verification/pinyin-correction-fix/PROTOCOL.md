# 复现

全部命令仅用于固定合成输入；Android15隔离模拟器安装经过SHA校验的公共词典／语法模型，禁用网络。不要导出用户数据或把真实输入接入本工具。

```powershell
adb -s emulator-5556 shell am instrument -w -r -e class me.djyx.modularime.PinyinDecoderAuditTest -e correctionAudit true -e profile run-per-key -e feed per-key -e verifyAcceptance true me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner
adb -s emulator-5556 shell am instrument -w -r -e class me.djyx.modularime.PinyinDecoderAuditTest -e correctionAudit true -e profile run-append -e feed append me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner
adb -s emulator-5556 shell am instrument -w -r -e class me.djyx.modularime.PinyinDecoderAuditTest -e correctionAudit true -e corpus heldout -e profile run-heldout -e feed append -e verifyAcceptance true me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner
```

用 `run-as` 仅收集 `files/pinyin-correction-audit/<profile>.jsonl`，不可收集整个应用目录。逐例对照：

```powershell
python tools/correction_fix_compare.py --before docs/verification/pinyin-correction-fix/before-original.jsonl --after docs/verification/pinyin-correction-fix/per-key.jsonl --append docs/verification/pinyin-correction-fix/append.jsonl --heldout-before docs/verification/pinyin-correction-fix/before-heldout.jsonl --heldout-after docs/verification/pinyin-correction-fix/after-heldout.jsonl --output .verification/correction-comparison
```

快输使用 `BurstInputPerformanceTest`，`benchmarkBurst=true`、`burstLength=96`、`burstRounds=3`、`burstRoute=screen`、`burstCadence=0`，分别 `burstPace=0|5`、`burstLearnedWords=0|512`。512组额外 `burstMemoryPattern=true`。每轮固定97键含唯一中段k；原始汇总位于performance/，主线程确认不等于物理显示帧。

屏幕回放使用 `PinyinCorrectionAuditTest`，`engine=lanxin`、`corpus=interactions`、ZH26，IDs `0001,0002,0003,0006,0007,0008,0009,0017,0018,0019,0032,0058`；`intervalMs=80`、`holdMs=20`、`settleMs=500`、`resetWaitMs=600`，qy1717／ay1885／zy2050，候选点按y1565，裁图1350–1650。先显式选择模拟器蓝心IME。首次2秒热身的首字缺失保留在ui-cold/；ui-warm/仅重放0001，热身10秒、settle600ms／reset800ms。不能把复测覆盖为冷态通过。
