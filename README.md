<div align="center">
  <img src="frontend/src/brand.svg" height="104" alt="蓝心输入法 Logo">
  <h1>蓝心输入法 · Lanxin Input</h1>
  <p>本地输入，随心表达。把拼音、手写、语音和 AI 放进同一块键盘。</p>
  <p>
    <img alt="Version" src="https://img.shields.io/badge/version-1.1.0--beta6-31558C">
    <img alt="Android 9 and later" src="https://img.shields.io/badge/Android-9%2B-3DDC84?logo=android&amp;logoColor=white">
    <a href="LICENSE"><img alt="GPL-3.0-or-later" src="https://img.shields.io/badge/license-GPL--3.0--or--later-697586"></a>
  </p>
  <p><a href="#特色功能">特色功能</a> · <a href="#开始使用">开始使用</a> · <a href="#从源码构建">从源码构建</a> · <a href="#验证与当前边界">验证与当前边界</a></p>
</div>

蓝心是一款 **Kotlin 原生 Android 输入法**。中文输入使用 Rime 与本地词库，离线语音使用 SenseVoice；AI 是可选能力，由你配置服务、选择接口、授权应用。设置工作区使用 Vue，实际键盘、候选词、手写画板和编辑工具均为原生 Android View。

当前开发版本 **1.1.0-beta6**（versionCode `10106`），以 Beta5 为本轮比较基线，支持 Android 9+、`arm64-v8a` 与 `x86_64`。修复浏览器分字选词后的音节续接、异步上屏确认与首键触控目标重建；[更新记录](CHANGELOG.md#110-beta6--2026-11-04)、[底层修复、实测与边界](docs/verification/browser-first-key.md)。公开源码不包含 API Key、内测账号、签名私钥或大型模型权重。

品牌落地页使用真实原生截图与响应式交互，源码见 [website](website/README.md)，可独立本地运行和部署；[页面预览](docs/verification/landing-page/desktop.jpg)。

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/images/keyboard.png" width="280" alt="蓝心原生键盘"><br><b>原生键盘与可定制工具栏</b></td>
    <td align="center" width="50%"><img src="docs/images/appearance.png" width="280" alt="双色配色卡与真实键盘预览"><br><b>质感切换，实时预览</b></td>
  </tr>
</table>

截图已在关闭模拟器系统输入法底栏后重新拍摄，保留蓝心自己的工具栏。聊天场景是仅供录制的原生演示宿主，使用固定虚构对话；键盘、候选与工具均为实际运行界面。AI 面板展示界面，不把预设文案当作模型回复。来源见 [截图说明](docs/images/README.md)。

## 特色功能

### 01 · 本地输入与纠错学习

- **拼音与英文**：中文26键、9键、英文键盘与单词模式，上滑副字符、大小写状态、数字及符号面板。
- **真实候选词**：Rime + 白霜词库 + 万象 Octagram 语法模型；横向滚动追加候选，展开查看更多。
- **拼写纠错**：有界处理邻近键、漏键、重复／多余键及跨隐式音节颠倒；根据真实纠错轨迹显示波浪线、换位弧线、插入符或删除线，保护合法拼写和明确的分词边界。
- **学习自己的说法**：已确认词语、Emoji、联想和纠错采纳参与时间权重排序；逐字选完的整词也可进入个人词库。
- **快速输入即时回显**：拼写显示与原生解码队列分开，尚未开始的连续输入可合并处理，旧 AI 结果按会话和编辑版本失效。

### 02 · 三种被动 AI，各有自己的位置

| 能力 | 做什么 | 出现位置 |
| --- | --- | --- |
| **输入补全** | 根据光标两侧及有界输入框上下文，续写正在表达的内容 | 组合预览或独立幽灵文本，可采纳、刷新 |
| **拼写建议** | 以当前拼写音节为主要线索，结合上下文与领域词，推测合适的词语 | 拼写期间的右侧 AI 区，带星标、去重 |
| **智能联想** | 在选词后提供偏短语的后续表达 | 右侧 AI 区，与本地候选去重 |

三项功能可分别开关、配置延迟和思考深度，默认使用最低已确认思考档位。接口不支持某项能力时如实禁用，不把请求失败伪装成建议。采纳后的可验证词语计入词频学习。

### 03 · 不离开输入框的 AI 助手

**回复、写作、润色、翻译**有独立设置，也可配置 AI 键在不同应用中的默认动作。

- **回复**：主动截取聊天内容，生成1–3条回复；每条可分别设置要求和思考深度。
- **写作**：在工具栏上方的指令栏输入要求，保留宿主光标；选择在键盘中预览，或将真实流式增量直接写入输入框。
- **润色**：建立自己的情景，如“简洁得体”“工作汇报”；优先处理选区，未选择时处理输入框。情景可排序，第一项为默认。
- **快捷翻译**：选择目标语言，使用独立指令栏，将结果流式写入保存的宿主位置；内置20种翻译目标，包含文言文等选项。
- **语音通用小蓝**：说“小蓝”并接上要求，可写文章、解释问题或交流想法，按需搜索；只给所需正文或回答，留在语音页显示思考与真实流式写入。

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/images/assistant.png" width="280" alt="原生 AI 助手四项能力"><br>四项助手与简洁操作栏</td>
    <td align="center" width="50%"><img src="docs/images/writing-prompt.png" width="280" alt="键盘上方的独立写作指令栏"><br>独立指令栏，保留宿主光标</td>
  </tr>
</table>

**App 第二屏是小蓝 Agent**：查找和调整设置、打开用法演示、方向性拓词、设计并微调万象配色，或私密填写主模型／语音模型配置。设置附调整记录与撤回；配色由用户选择保存或应用。外观入口位于设置独立分组。

**键盘全部工具 → 小蓝**：原生对话与思考／工具轨迹、顶部问题输入栏、多轮交流、公开搜索、向当前输入框写入、设置入口与经授权的屏幕读取。可加入上下工具栏。App 与键盘会话仅保存在进程内存，导航不清空，“新对话”清空；不写聊天历史数据库。主动 Agent 使用 Chat 工具协议，需当前模型支持。

词库页的 **快速关键词扩词** 可按一次要求做单领域拓展，与基础／外部／个人词库去重并校验读音，区别于原有周期整理报告。

服务支持 **Chat、FIM、百炼 Partial Mode**。默认 Chat，切换前做真实连通性验证；FIM 可自动探测同一服务的常用地址。思考参数按供应商、模型与已验证格式适配。截图可选择系统授权或无障碍方式，仍受 Android 系统能力与权限限制。

### 04 · 我的词库，从记住名字到拓展专业词

个人词、原有常用片段与外部词库在同一工作区管理，来源清楚，保留各自的数据语义。

- **连续加词**：输入一个词、回车保存，再接着输入；刚加入的词显示在输入栏上方。
- **自动构词**：同一串拼写分多个音节选字，全部完成并经宿主确认后，学习拼成的整词。
- **个人词库**：最多5万条，支持搜索、来源筛选、编辑和分页；可靠读音自动补齐，多音或未知读音保留补充入口。
- **外部来源**：导入受支持的 Rime `.dict.yaml` 或三列 TSV，独立列出来源、分页预览，删除来源时连同文件移除。
- **周期整理**：每3天或7天汇总高频词和新增词，到期只提醒；主动开始后，AI 分析最多6个有依据的场景，按实际支持的最高思考档位拓词。并发初始上限10，受场景数约束，遇到TPM／RPM限制自动降并发、等待和重试。
- **增量更新**：保存场景索引、阶段进度与历史结果，排除已有词；离页暂停，返回后手动继续，完成的新词经本机校验后入库。

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/images/continuous-words.png" width="280" alt="连续回车添加词语"><br>连续录入，回车即保存</td>
    <td align="center" width="50%"><img src="docs/images/vocabulary-review.png" width="280" alt="本地周期整理与主动拓词入口"><br>本地查看，主动开始场景拓词</td>
  </tr>
</table>

整理只保存已确认词语的粗粒度次数与来源，不保存按键日志、录音或原始上下文。外部来源原文件目前不包含在 `.bset` 备份中，换设备需重新导入。

### 05 · 离线语音、手写与表情

- **本地语音默认**：下载 SenseVoice int8 模型后离线使用；支持随键盘、自动中英、普通话及英语选项。
- **可选云语音**：可配置兼容的百炼千问 Audio 实时识别，切换前检测；服务配置变为不兼容时回退本地。
- **语音表情**：可选由语言模型为已确认分句添加 Emoji / 颜文字；同类情绪有多种表达，单次会话内保持稳定。兼容的百炼原生情感能力另行选择。
- **手写**：ML Kit Digital Ink 中文/英文识别，支持半屏、全屏与快捷手写，需先下载官方语言模型。
- **手写笔**：跟踪笔指针、压感、历史点及系统取消，支持防掌触；中／英26键笔尖可直接进入快捷手写。仅对系统开放的输入设备触觉执行器发送移动反馈，未实测认证具体厂商的笔端马达。
- **连续使用**：语音完成后留在待机页，点开始再录音；手写首选可自动上屏，并继续书写或改选候选。

手写模型由 Google SDK 官方分发，不能承诺所有无 GMS 或国内网络环境均可下载。固定语音、词库和语法资源采用多源回退与 SHA-256 校验，见 [资源下载记录](docs/verification/resource-download-recovery.md)。

### 06 · 外观由你决定

**Jelly、Material、Glass、Lan、Trigger、Flat** 六种原生质感，配色与几何独立设置。Trigger 使用柔和凸面／按压内凹，Flat 使用无边框、无阴影的小圆角撞色块。

- 四浅四深预设、跟随系统明暗、手动八色与照片背景。
- **万象主题**：描述意象，由配置的 AI 设计颜色；提示词说明颜色用途和空间关系，给模型保留配色空间，生成与结果页保持真实键盘预览。
- 配色卡始终完整展示 **两个强调色**，不随质感改变结构。
- 键帽宽高 **50%–200%**，上下与左右 gap 分别移动键位、伸缩实际范围，键帽大小保持；默认2dp布局保留，超出屏幕的范围会裁切。
- 工具栏长按拖动添加、点按移除，上下栏分别定制；底栏边距、图标与高度实时调整。
- 跟手 / 摇杆触摸板、空格滑动、双击或按住选区；外圈持续移动可单独选择，摇杆速度可细调。

### 07 · 手机、大屏和外设键盘

标准、单手、悬浮与分离布局适配不同屏幕。外设键盘拥有独立设置和预览，继承屏幕键盘配色，几何与候选数量单独调整。

- 条形 / 卡片两套候选样式，音节位置与屏幕键盘独立。
- 根据输入框和光标位置安放候选菜单，候选较少时自动收窄。
- Shift 切换中英文、数字选词、方向键翻页、回车提交原始音节。
- 没有可编辑输入框时透传外设按键，避免干扰远控等场景；具体宿主兼容性仍需设备实测。

<p align="center"><img src="docs/images/tablet-split.png" width="900" alt="平板原生分离键盘"><br>大屏分离布局</p>

<details>
<summary>查看更多：剪贴板、文字编辑、外设候选与原生工具</summary>

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/images/clipboard.png" width="260" alt="本地剪贴板历史"><br>剪贴板与常用语切换，长按进入多选</td>
    <td align="center" width="50%"><img src="docs/images/editor.png" width="260" alt="原生文字编辑工具"><br>文字编辑、方向移动与选区</td>
  </tr>
  <tr>
    <td align="center" width="50%"><img src="docs/images/peripheral-card.png" width="340" alt="外设卡片候选"><br>外设卡片候选</td>
    <td align="center" width="50%"><img src="docs/images/tools.png" width="260" alt="蓝心原生工具面板"><br>工具集中呈现，随时切换</td>
  </tr>
</table>

剪贴板在当前输入法运行、系统允许读取时保存历史，已保存内容可跨输入法切换保留；Android 不开放任意时刻的完整系统历史，未投递的复制事件无法保证补录。教程使用固定示例，可停止、重播。

</details>

## 开始使用

1. 从源码或成功的 [GitHub Actions](https://github.com/Binceenigne/lanxin-input/actions) 构建获取 APK。当前仓库未提供内置账号或已签名的正式发行包。
2. 安装并打开蓝心，在系统设置中启用并切换到蓝心输入法。
3. 按引导明确允许下载本地资源。词库、语法及离线语音大文件不随源码或主 APK 分发，下载时保留固定摘要校验。
4. 可跳过 AI；需要时填写自己的 HTTPS 地址、模型 ID 和 Key，连接测试成功后开启云端总授权及应用授权。
5. 在外观页实时调整质感、配色、尺寸与工具栏，不熟悉的功能可点问号观看演示。

托管CI首轮任务因GitHub账户侧限制未启动，暂请按下方文档本地构建；云端构建状态见Actions页面。

### 数据与权限

- **默认云端关闭**，不配置 AI 也可使用已就绪的本地功能。新装默认勾选蓝心自身应用，其余应用由用户选择。
- 密钥保存在 Android Keystore 保护的本地存储中，不回传设置页面，不进入设置备份。
- 密码、禁止学习、数字、私密等字段保留隐私门禁；学习只基于宿主确认的文本。
- 开启 AI 时，相关能力会向配置的服务发送必要的有界上下文、主动截图或明确开始整理的词汇资料。
- 麦克风、截图、无障碍按需申请；不承诺越过系统限制。云语音、AI 和资源下载是不同的授权路径。
- 不上传原始按键、音频或输入日志；云语音启用时按用户选择向识别服务发送音频。

## 从源码构建

| 工具 | 版本 |
| --- | --- |
| JDK / Python | 17 / 3.10+ |
| Node.js | 22.12+ |
| Gradle | 8.11.1 |
| AGP / Kotlin | 8.9.2 / 2.1.20 |
| Android SDK / Build Tools | 35 / 35.0.0 |
| Android NDK / CMake | 27.2.12479018 / 3.22.1 |
| ABI / 最低系统 | arm64-v8a、x86_64 / API 28 |

首次构建需联网获取固定依赖、原生源码和小型资源，并核对 lock 中的摘要。普通构建不下载大型语音权重或语法模型；安装后由用户明确发起下载。

### Windows

先安装 Android SDK command-line tools 并接受 SDK 许可，再运行：

```powershell
python tools\setup_windows.py
. .\tools\dev.ps1
.\.venv\Scripts\python.exe -m pip install pypinyin==0.54.0
npm.cmd --prefix frontend ci
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
.\.venv\Scripts\python.exe tools\build.py :app:testDebugUnitTest :app:assembleDebugAndroidTest :app:lintDebug
.\.venv\Scripts\python.exe tools\audit_project.py
.\.venv\Scripts\python.exe tools\package_demo.py
```

### Linux / macOS

准备同版本的 SDK/NDK/CMake，设置 `JAVA_HOME`、`ANDROID_HOME` 后：

```bash
python3 -m venv .venv
. .venv/bin/activate
python -m pip install pypinyin==0.54.0
npm --prefix frontend ci
npm --prefix frontend test
npm --prefix frontend run build
python tools/build.py :app:testDebugUnitTest :app:assembleDebugAndroidTest :app:lintDebug
python tools/audit_project.py
python tools/package_demo.py
```

主 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。打包脚本核对资源和许可后输出 `dist/` 下的 APK、摘要和构建记录。资源准备、缓存与设备测试见 [开发指南](docs/DEVELOPMENT.md)。

`gradlew` / `gradlew.bat` 是显式 Python 引导器，使用固定版本 Gradle，下载官方分发时验证 SHA-256。Debug 包使用开发签名，正式分发需自行配置签名；GitHub 构建不含本机私有内测绑定资源。

## 验证与当前边界

本轮小蓝 Agent 本地验收（2026-11-04），完整范围及失败迭代见[验收记录](docs/verification/agent-workspace.md)：

| 检查 | 实际结果 |
| --- | --- |
| 工程静态检查 | 320项通过 |
| Core / App JVM / 前端测试 | Core236／App238／前端94通过；Vue TypeScript、Vite与CSP检查通过 |
| Android主包、测试包、双ABI任务 | 通过；该轮未改C++，复用已编译原生产物 |
| Lint | 0错误，178警告 |
| 相关模拟器用例 | 89项中88通过、1个旧供应商条件用例未启用；覆盖Agent、语音唤醒、截图、撤销与背景 |
| 真实模型专项 | 1项、4个固定合成场景通过：写作、解释、交流与真实搜索；不代表所有供应商 |
| 快速输入对照 | 最终交替测试两版各12轮；控件回显p95组中位数旧16.5–16.6ms／新16.6–17.6ms，未新增限频；早期较快结果和末轮环境波动均保留 |
| 安装包检查 | v2签名、16KB对齐、原生字节链与安装摘要一致 |

这是固定环境与明确范围的结果，不等于所有ROM、远控软件、供应商或长期语义质量都已验收。长串声母的原生候选解码仍有延迟；控件回显不能等同于解码或屏幕帧率。模型缺失时显示真实不可用状态，下载仍受网络和上游服务影响。

[当前交付状态](docs/STATUS.md) · [本轮验收与重点实测](docs/verification/agent-workspace.md) · [测试指南](docs/TESTING.md)。本轮依用户要求只做本地测试；Android设置WebView受Windows模拟器宿主访问冲突限制，编译资产浏览器检查与原生用例分开记录。未新增实体手机、真实麦克风准确率或模型图片读屏验收。GitHub Actions 的结果以仓库页面为准，本地检查不代替云端执行。

## 工程导航

| 目录 | 内容 |
| --- | --- |
| [`app/`](app) | 原生IME、Rime JNI、语音/手写、宿主提交与设置桥 |
| [`core/`](core) | 状态机、输入投影、词库索引、排序与纯Kotlin约束 |
| [`frontend/`](frontend) | Vue设置、引导、主题与个人词库工作区 |
| [`tools/`](tools) | 依赖准备、摘要验证、构建、检查与打包 |
| [`third_party/`](third_party) | 依赖/模型lock及许可，不含下载缓存 |
| [`docs/index.md`](docs/index.md) | 模块索引、设计合同与历史验收 |

所有宿主文字写入经过 `CommitController`。有序Rime提交与AI修订使用不同失效规则；原生键盘与设置WebView分开，隐私与网络门禁在原生层再次检查。

## 反馈与贡献

欢迎提交 [Issue](https://github.com/Binceenigne/lanxin-input/issues)，附版本、Android/机型、场景、复现步骤与脱敏截图。请不要上传 Key、私密聊天、原始录音或个人词库。

修改前阅读 [AGENTS.md](AGENTS.md)、[设计合同](docs/design.md) 和 [当前状态](docs/STATUS.md)。先做核心及静态检查，再运行完整Android构建与对应设备测试，如实记录范围。

## 许可

项目代码采用 **GPL-3.0-or-later**，见 [LICENSE](LICENSE)。Rime、白霜、万象、SenseVoice、ML Kit、图标等依赖遵循各自许可；固定来源和许可位于 [`third_party/`](third_party)，构建时保留随包声明。ML Kit SDK 的可用性不代表模型权重开源，分发前请核对相应条款。
