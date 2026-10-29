# AI 分流、工具栏与系统剪贴板修订 · 2026-10-29

本轮所有设备操作仅限 Android 15 / Pixel 7 / x86_64 模拟器 `emulator-5554` 的验收输入框，没有操作用户手机或个人聊天。截图是本地验证记录，不包含到生产 APK；普通截图目录依仓库规则不进入 Git。

## 交互与数据边界

- 工具栏编辑：真实窗口平滑升高，左“更多”与右“收起”固定，中间默认剪贴板/表情/编辑/语音四项，最多五项。下方长按拖入，顶部点按移除、长按插入重排；满额时不覆盖已有项。支持恢复默认与完成。Vue 设置、旧配置迁移、备份统一限制。
- 官方 Lucide `sparkles` 用于 AI 助手，`text-cursor` 用于 AI 输入；AI 输入/私密/夜间采用选中背景与状态标记。开关变更提示开启/关闭。底部两端图标28dp、向内16dp、增加6dp底边距，导航栏仍按实际Insets留位。
- 系统剪贴板是唯一来源：只读当前 `primaryClip` 能提供的文本项。没有应用历史、置顶库或加密剪贴板副本；旧加密剪贴板缓存被删除。Android 普通接口不公开系统历史列表，不模拟历史记录。
- 剪贴板与常用语三列小圆角卡片、顶部Tab、窗口比普通键盘略高32dp。平时无底部操作栏；长按进入复选，剪贴板底部为“添加常用语 / 复制 / 删除条目 / 返回”，常用语为“置顶 / 编辑 / 删除条目 / 返回”。单条可编辑，多条可批量置顶/删除；全部已置顶时可取消置顶。常用语新增入口在顶栏加号。
- 系统剪贴板不设人为字数截断，预览可省略而上屏保留全文；宿主写入由 `CommitController` 分块处理，不拆UTF-16代理对。常用语单条10000 Unicode码点，支持换行；批量新增先整体验证再一次保存。频率排序复用长期次数与6小时半衰热度，置顶优先；重新进入面板重排，私密/禁止学习时不计数。
- 短语预测只由允许的真实上屏触发，中文2–8字/英文1–4词；右上展示、与本地候选及灰色后缀去重。聚焦/幽灵文本预览/刷新/采用不能触发短语或本地联想。拼写中的右上区域用于拼写建议，两个业务独立取消。
- 唤醒词只提供候选栏内的手动入口，不自动执行。截图先缩小实际IME至42dp工具栏，再等待布局与原编辑器有效后截图；按最终高度裁剪。权限超时/拒绝/取消可回到回复面板。
- 英文/Emoji索引改后台载入。实际ANR堆栈定位到旧英文词库逐词创建正则并在主线程运行；改用ASCII检查并异步加载，缺资源时显示真实加载/失败状态。
- 相邻键纠错进入真实Rime路径，3–6字母完整音节、单次QWERTY邻键替换、合法完整拼音优先；`shebgqi`首选“生气”，原文仍是`shebg'qi`，只给误触b画波浪。普通/私密方案均覆盖，九键不扩张此规则；上游文件SHA校验后生成编译副本，依赖缓存不被改写。

## 已查看的 UI 证据

| 截图 | 观察 |
|---|---|
| [307](../alpha02/screenshots/307-keyword-manual-entry.png) / [308](../alpha02/screenshots/308-keyword-open-panel.png) | `xiaolan`只出现入口，点入口才打开助手 |
| [309](../alpha02/screenshots/309-capture-compact-or-permission.png) | 实际窗口收缩，宿主输入框获得更多可见空间 |
| [310](../alpha02/screenshots/310-capture-result-or-permission.png) / [311](../alpha02/screenshots/311-capture-cancel-restored.png) | MediaProjection授权页，以及等待超时后回到回复面板 |
| [312](../alpha02/screenshots/312-capture-replies.png) | 再次授权后真实Flash根据验收页截图生成回复 |
| [318](../alpha02/screenshots/318-toolbar-editor-default.png) / [319](../alpha02/screenshots/319-toolbar-drag-active.png) / [320](../alpha02/screenshots/320-toolbar-five-items.png) | 默认四项、原生拖动影子/落点、五项结果 |
| [322](../alpha02/screenshots/322-toolbar-reordered.png) / [323](../alpha02/screenshots/323-ai-input-enabled.png) | AI输入拖到第一中间位，开启后的背景与标记 |
| [324](../alpha02/screenshots/324-ghost-focus-no-inline.png) | 聚焦时灰色后缀出现，候选/短语栏没有被误触发；此图仅验证路由，不代表措辞质量 |
| [326](../alpha02/screenshots/326-short-phrase-right-overlay.png) | 真正上屏后短语只在右上，本地联想栏保留；此图使用了残留测试领域词“你好”，不作为准确率证据 |
| [328](../alpha02/screenshots/328-clipboard-normal-no-footer.png) / [329](../alpha02/screenshots/329-clipboard-checkbox-footer.png) / [330](../alpha02/screenshots/330-clipboard-two-selected.png) | 系统多项剪贴板：普通状态无底栏；长按开启复选与四动作，支持追加选择 |
| [331](../alpha02/screenshots/331-phrases-normal-no-footer.png) / [333](../alpha02/screenshots/333-phrases-batch-edit-disabled.png) / [334](../alpha02/screenshots/334-phrases-pinned-normal.png) | 批量加入常用语成功；多选禁用编辑，批量置顶成功后退出复选，底栏消失 |
| [335](../alpha02/screenshots/335-phrases-unpin-action.png) / [336](../alpha02/screenshots/336-system-clipboard-delete-only-selected.png) | 已置顶项提供取消置顶；系统剪贴板只删除所选gamma，保留alpha与beta |
| [337](../alpha02/screenshots/337-clipboard-copy-joins-selection.png) / [338](../alpha02/screenshots/338-clipboard-copied-text-inserted.png) / [339](../alpha02/screenshots/339-phrase-edit-single.png) | 两项复制为带换行的系统内容，点击卡片完整上屏（断言核对全文）；单选编辑打开对应原文 |
| [343](../alpha02/screenshots/343-adjacent-typo-ready.png) / [344](../alpha02/screenshots/344-adjacent-candidate-committed.png) / [345](../alpha02/screenshots/345-valid-shengqi-no-wave.png) | 实际点按shebgqi→生气并上屏，误触b有波浪；正确shengqi不标波浪 |
| [346](../alpha02/screenshots/346-final-ghost-only.png) / [347](../alpha02/screenshots/347-ghost-accept-no-inline.png) / [348](../alpha02/screenshots/348-final-phrase-after-real-commit.png) | 清除残留领域词后，真实Flash hello→灰色there，采用后不触发候选/短语；真实输入“去”后“今天想去”得到右上“公园散步” |

313–316为本轮中途的旧剪贴板管理方式，已被后续复选底栏需求替代，不作为最终交互截图。

## 当前颜色构成

原生键盘与Vue设置使用不同配色体系，现状并不是统一的Catppuccin/OneDark原生键盘。八套键盘预设均可按token覆盖；以下为两套相关默认值。

| 用途 | 原色蓝 | 云白 |
|---|---|---|
| 键盘底色 | `#066CF7` | `#F5F7FB` |
| 候选/工具栏 | `#0863E5` | `#EEF2F8` |
| 主文字 | `#FFFFFF` | `#243347` |
| 副字符 | `#9CC5FF` | `#6D7E94` |
| 主强调色 | `#FFFFFF` | `#1769D2` |
| 辅助色 | `#FFD48B` 浅金 | `#E47843` 橙 |
| 填充 | `#247DF7` | `#FFFFFF` |
| 边框 | `#539CFF` | `#D3DEED` |

分类选中、AI入口、选择状态等会使用辅助色，因此蓝色界面可出现暖色。拼音当前音节另有固定 `#FFD78A` 浅金高亮，纠错波浪线为 `#FFB4AB` 浅红；浮层为半透明灰 `#88808080` 与白字。这些浮层颜色目前不随键盘主题token变化。本轮新开关背景从主强调色取约19%透明度，没有新增橙色token。

Vue浅色底 `#EFF1F5`、文字 `#4C4F69`、主强调 `#456B51`；深色底 `#282C34`、文字 `#E4E7ED`、主强调 `#A5C88B`。来源为 `Theme.kt`、`CompositionOverlay.kt` 与 `frontend/src/style.css`。

## 验证进度及限制

最终包含复选底栏、相邻键纠错和提示词修订的构建通过：217项静态断言；53项portable断言与43项其他core用例；22项HTTP/SSE测试；18项前端测试与生产构建/资源检查。Android主包/测试包、arm64-v8a与x86_64 native均实际编译通过，lint 0错误/88警告。

最终APK在Android15模拟器全量 **105通过、4条件跳过**，45.891秒（JUnit的109含跳过）。跳过项为两项需显式开启的真实无障碍截图、外部AI三路图片测试和手写模型下载准备；没有把跳过算成通过。另有本轮真实服务UI截图回复、最终Flash补全/短语UI回放及上表原生操作证据。日志在本地忽略目录`.dev/round-static11.log`、`round-core11.log`、`round-build12.log`、`round-emulator-latest.log`。

纠错另有27例独立native探针，普通全拼/私密自动回归及最终UI点按：shebgqi、shebg'qi、shehgqi→生气。与旧实现共有24例对比中，21例首8候选完全不变，变化为两项shebg和nihso→你好；小样本不代表整体准确率。关闭学习后首次切换私密引擎的UI脚本曾在初始化未完成时过早输入（340–341），不是纠错验证；等待引擎就绪后343–345通过。初始化仍有等待成本。

交付：`dist/jiayu-ime-alpha-0.1.0-alpha02-debug.apk`，690160296字节 / 658.2MiB；随包词库/英文/Emoji/ONNX/语法模型SHA、v2签名及16KB ZIP对齐验证通过。SHA-256：`d273c2250065c849a2ee407ae84d51a7dc503b835a03b4f1bd0e813d376ad32b`。密钥、模型缓存、SDK、测试截图均未提交Git。

拼写提示词增加真实音节/声母顺序约束；输出经过随包真实汉字读音校验，不合音建议不展示，重复建议不展示。真实服务小样本仍有同音词排序错误。此前 `jinjianceng` 可本地首选金渐层，`jjianceng` 分节已修为 `j'jian'ceng`，但首选仍可能为渐渐层，不能声称总体词频/专名准确率已解决。

模型准确率与交互路由是不同验证项。模拟器也不能证明真实振感、手机OEM剪贴板权限、微信输入连接或真人手写/语音体验。
