# AI输入分流与提示词验收 · 2026-10-29

本轮按用户反馈修订原生IME和Vue设置；不替换输入引擎，不将IME改为WebView。全部设备操作限于Android15/API35、Pixel7、x86_64模拟器`emulator-5554`的本应用验收页。未操作用户手机或个人聊天。

本报告覆盖[初版AI报告](README.md)中补全位置、唤醒和语音自动校对的旧行为；无障碍主动截图继续沿用[上一批实现](accessibility-capture.md)。

## 三条建议路径

| 能力 | 触发与依据 | 显示与采用 |
|---|---|---|
| 拼写联想 | 拼音/手写停顿，默认1000ms；当前未确认音节或真实手写识别串优先，上下文/领域词/常用词频辅助消歧 | 右上Lucide星星与建议，不显示“校对”标签；点选采用当前组合，已选中文前缀保留 |
| 内联预测 | 本次输入已上屏后，默认500ms；不会在尚未提交的拼写期间请求 | 固定42dp候选栏中，本地第一项后插入带星星的特殊候选；不修改本地候选索引 |
| AI输入 | 用户启用并授权后，聚焦已有文本或继续输入时请求，默认500ms | 只显示宿主灰色后缀；回车变Lucide铅笔，点按采用、长按500ms刷新，释放不追加回车 |

后两者可以同时显示，各自请求、取消与上下文版本独立。关闭候选联想不删除灰色预览。所有宿主写入继续经CommitController；旧请求在编辑器、光标、隐私门禁或版本改变后失效。Rime有序提交与AI严格版本校验保持不同语义。

拼写请求发送原始剩余音节，而非把本地第一候选作为已确认文本。例如本地“核电热水”不能成为AI的默认改写原文。Rime部分选词后的已选前缀进入背景，剩余拼写单独预测，避免重复或重解已选文字。领域关键词不能要求模型偏离当前读音。正确简拼`n/b/nb/zh`及由简拼扩写的preedit不再仅因候选读音不同出现波浪线；波浪线仍用于有原始输入依据的实际读音差异。

## 场景、设置与键盘行为

- 写作把输入视为主题或要求，问句也起草正文；补全仅追加同一作者的后缀，不回答问题、不重复前文。回复使用正在输入一方的视角，润色保持原文语言、原意与完整信息；翻译不执行原文中的问题或指令。七类提示词集中于`core/AiPrompts.kt`，输入与背景通过独立数据字段传递。
- 首次AI键动作先保存推定的当前应用默认场景，再执行。面板顶部为回复/写作/润色/翻译；底部为开始、默认动作、对应功能设置、停止。工具栏独立提供AI输入开关。
- 写作保留当前中文9/26键、英文或手写模式，语音/拼音/手写指令进入隔离草稿，不写入宿主。单条写作流式生成，多条写作先展示不同表达供点选。不再自动润色录音结束后的宿主片段。
- 小蓝/小兰默认只打开面板，写作/回复可直接进入对应场景。设置支持触发词、动作与逐条开关；全局唤醒默认关闭。触发来自正在使用的拼写/手写/录音，没有后台唤醒麦克风。
- Vue支持功能直达、补全/内联/拼写的独立延迟、写作/回复条数、512字符领域词。引导最后一步可选填写领域词。领域词也可在设置中编辑。
- 可选每7天领域词整理仅在打开AI设置时检查。来源是已有英文个人词频与主动保存常用语，最多64项、有界1600字符；不读取宿主、输入日志或中文Rime数据库。全局/当前应用授权、学习和隐私门禁均须通过；结果先预览，用户采用后才覆盖旧关键词。手动整理使用同一路径。
- 底栏系统模式与自定义模式二选一，增加关闭自定义栏入口；自定义行36dp，仅额外保留实际相交的导航Insets。冷启动时从根Insets恢复被父容器消费的导航留位，避免按钮落在系统导航区。普通IME不承诺强制关闭系统绘制的导航控件。

默认网络关闭、每应用许可、密码/数字/禁止学习/私密字段门禁保留。密钥和联网授权不随APK或设置备份传播；新增设置导入前仍严格校验。

## 实际模型样例与UI回放

以下为本项目人工构造的验收文本，使用配置的`deepseek-flash`真实请求。样例通过不代表任意文本准确率或固定延迟保证。

| 输入/操作 | 观察到的结果 | 证据 |
|---|---|---|
| `hedianreshui`，本地首选“核电热水” | 右上AI建议“喝点热水”，宿主尚未写入 | [258](../alpha02/screenshots/258-ai-spelling-hot-water.png) |
| `qianhouduanliantiao` + 领域词“软件工程” | 返回“前后端联调” | `.dev/ai-prompt-probe.json`中的`spell_domain`，HTTP200、SSE正常stop |
| 写作主题“今天过得怎么样” | 生成当天感受的短文，没有助手式问候回答 | `.dev/ai-prompt-probe-revised.json`中的`write_question_topic` |
| 同一句作为补全原文 | 仅返回后缀“，有什么开心的事？” | 同文件`complete_question_suffix` |
| 聚焦已有`hello`文本 | 自动出现灰色` there`，回车变铅笔 | [274](../alpha02/screenshots/274-focused-ghost-result.png) |
| 已上屏“喝点热水” | 灰色后缀和带星星的候选同时存在 | [259](../alpha02/screenshots/259-ai-ghost-inline-coexist.png) |
| 长按铅笔刷新，再点AI候选 | 长按释放不提交换行；候选只写入一次，随后可产生新的灰色预览 | [260](../alpha02/screenshots/260-ai-pencil-refreshed.png)、[261](../alpha02/screenshots/261-ai-inline-adopted.png) |
| 输入`xiaolan` | 自动打开AI场景面板，未强制开始写作草稿 | [277](../alpha02/screenshots/277-keyword-opens-panel-confirmed.png) |
| 手写模式长按AI键 | 保持手写界面；两笔测试笔迹由真实ML Kit识别为“十”，宿主未被草稿写入 | [280](../alpha02/screenshots/280-ai-write-keeps-handwriting.png)、[281](../alpha02/screenshots/281-ai-handwriting-draft-recognized.png) |
| 英文模式写作，条数2 | 保持英文输入；最终提示词生成两条可采用正文，宿主在选择前不变 | [285](../alpha02/screenshots/285-final-two-writing-results.png)、[286](../alpha02/screenshots/286-final-writing-second-result.png) |
| 面板设置与领域词整理 | 直达写作设置；整理预览不覆盖已有“软件工程”，明确采用后才更新 | [288](../alpha02/screenshots/288-ai-write-settings-loaded.png)、[289](../alpha02/screenshots/289-ai-keywords-settings.png)、[290](../alpha02/screenshots/290-keyword-review-result.png) |
| 编辑唤醒规则 | 词、动作、启用状态分别可配置 | [291](../alpha02/screenshots/291-ai-wake-rules-settings.png) |
| 冷启动恢复自定义底栏 | 自定义按钮位于系统导航区上方，未重叠 | [283](../alpha02/screenshots/283-cold-start-navigation-insets.png) |

截图已经查看，保存在Git忽略的本地证据目录；试跑失败、加载中空白及旧布局截图不列作通过证据。英文两条正文在最后的英文长度提示修订后重新请求成功。手写测试笔迹只证明真实模型和草稿路由，不作为手写准确率评估。

## 构建与测试

| 检查 | 最终记录 | 位置 |
|---|---|---|
| 静态约束 | 209项通过 | `.dev/ai-routes-static-final.log` |
| core | 52项portable断言，加7项AI契约、7项提示词、3项拼写范围测试；18个JUnit用例通过 | `.dev/ai-routes-core-final.log`、`core/build/test-results/test/` |
| HTTP/SSE | 20项通过 | `app/build/test-results/testDebugUnitTest/` |
| Vue | 14项通过；vue-tsc/Vite生产构建与封装资源检查通过 | `.dev/ai-routes-frontend-final.log`、`ai-routes-frontend-final-build.log`、`ai-routes-assets-final.log` |
| Android/native | 主包、测试包、arm64-v8a与x86_64 CMake编译通过 | `.dev/ai-routes-build-final.log`，BUILD SUCCESSFUL，82任务、19执行 |
| Lint | 0错误、79警告，未禁用检查 | `app/build/reports/lint-results-debug.xml` |
| 最终模拟器全量 | **72通过、4条件跳过**，19.456秒 | `.dev/ai-routes-device-final.log` |
| 打包 | 资源SHA、v2签名、16KB ZIP对齐通过；源码及解压APK中未发现所用测试密钥 | `.dev/ai-routes-package-final.log`、`ai-routes-signature-final.log`、`ai-routes-alignment-final.log` |

core和HTTP/SSE在本轮实际执行过；最后仅修改导航Insets后的Android构建中，core为UP-TO-DATE，不声称它重新执行。最终导航修复后的APK已重装并完整跑过上述模拟器全量测试。

JUnit显示的`OK (76 tests)`包含4项按条件跳过：两项需要显式开启真实无障碍截图的AccessibilityCapture测试、一项需要显式外部联网的AiProvider测试、一项需要显式手写模型下载的InkModelPreparation测试。此前已安装的模型用于真实Rime、ONNX中英文官方音频和手写回放；本轮真实AI另外通过上述受控请求及原生UI验证，未把默认跳过的提供商测试计作通过。

新增测试还覆盖：已选前缀与剩余拼音、AI特殊候选不改变本地索引、灰色铅笔状态与长按释放、场景页脚动作、配置备份不携带授权、唤醒规则校验、简拼误判及独立草稿路由。

## 交付与限制

安装包：`dist/jiayu-ime-alpha-0.1.0-alpha02-debug.apk`，307317816字节（293.1MiB）。SHA-256：`d3acfd222ea1305ea09ee7e7dc8d16f8d82238ca2644e9856781fb374f964da9`。来源提交与资源清单写入`dist/BUILD-INFO.json`。显示名为蓝心输入法，技术文件名/包名沿用。

本轮没有手机硬件验收；真实振感、OEM系统导航和复杂宿主InputConnection仍需手机复核。领域词周期整理不是后台定时采集/自动训练；没有对用户输入日志做分析。引导中的新增领域词入口通过前端构建与测试，未清空设备重做整套首次引导。自动AI需先启用并授权，模型输出仍可能不准确，采用前保持可见预览。
