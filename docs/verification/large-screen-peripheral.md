# Beta8 大屏布局与外设输入验收

2026-11-05。基线 `53a235c`（Beta7 英文匹配修复），分支 `codex/large-screen-peripheral`，交付版本 `1.1.0-beta8` / 10108。本轮没有改动原生解码器、输入调度频率或词频算法。

## 完成的行为

| 范围 | 行为 |
| --- | --- |
| 外设启停 | 分开保存外设候选、用户主动打开的屏幕键盘和隐藏状态；普通应用的显示请求不再误当成用户选择屏幕键盘。隐藏后的物理输入可恢复紧凑候选，主动打开屏幕键盘后继续外设输入不会将它关掉。退出外设呈现会重新绑定普通候选栏。 |
| 中英状态窗 | 设置 → 外设键盘新增“始终显示／隐藏”，默认始终显示。聚焦有输入连接的编辑器时显示一行紧凑状态；组词时由同一个候选窗接替。“隐藏”只隐藏空闲状态。两种语言均适用。 |
| 外设英文 | 状态窗中可切换“单词／直输”，默认直输，与屏幕英文独立。设置页修改立即更新浮窗，已有英文组合只确认一次。 |
| 输入路由 | 无输入连接时透传；普通编辑器通过 CommitController 提交；“终端与远程输入”提供两个应用选择列表。本机终端默认包含 Termux / Termux:X11；显式透传优先。Ctrl / Alt / Meta 等应用快捷键继续透传。 |
| 无光标锚点终端 | 有连接且选择本机输入法的 TYPE_NULL 终端允许本机组词，音节留在候选菜单，不把预编辑拼音写进终端。缺少锚点时放在可见视口边缘；不放宽学习、联网或敏感字段保护。 |
| 分离布局 | 九键左侧完整数字盘、右侧完整拼音盘；数字两侧完整数字盘。符号、表情保持中间分离区和内部滚动，长颜文字不跨中间留白。半屏手写两侧可写、中间留白不接收起笔，全屏手写仍使用整块画布。 |
| 悬浮布局 | 顶部把手直接拖动，右上角缩放柄直接改变宽高；两者都处于真实 IME 触摸区域，位于字键外。移动中实时更新，松手一次保存；位置精度提高到百分之一百分点，缩放保持左上位置并限制在视口内。旧备份、位置滑块和新参数兼容。 |
| 候选交互 | 外设方向键／触摸后取消本轮迟到的辅助重排，避免页码和当前选择被重置；新拼写仍正常检索，不把补充词固定末尾。保留原有即时原生回显及候选绘制稳定修复。 |
| 销毁保护 | 连续切换输入法时发现旧词库提醒回调向关闭线程池提交任务而闪退。销毁时清理本服务 Handler，提醒入口拒绝已销毁、已结束或已隐藏的服务。 |

全程沿用原生 IME、当前动态配色和 CommitController；设置仍使用项目已有 Vue 页面，没有使用网页替代键盘。

## 环境与参考

专用 AVD `lanxin-large-20261105`，`emulator-5562`，Android 15 / API35、x86_64、SwiftShader、2 核 / 2GB。横屏 2160×1350、240dpi（1440×900dp）；竖屏 1350×2160（900×1440dp）。Rime 大词库和语法文件按项目锁定的大小及 SHA-256 校验后安装；手写使用 Google 官方实际下载的中文模型。

讯飞官方 16.0.1 的本地观察覆盖九键左右盘、输入方式切换、外设状态与组词显示；未声称完整复刻其所有布局。蓝心采用一个候选／状态窗，按本次要求避免组词时另留一个空闲窗。悬浮拖动和缩放使用本项目原生实现。

Android 的窗口可见性与输入编辑器生命周期是不同的状态，参见 [InputMethodService](https://developer.android.com/reference/android/inputmethodservice/InputMethodService)。Termux 默认提供 TYPE_NULL 输入连接并实现文本提交，见 [TerminalView](https://github.com/termux/termux-app/blob/v0.118.3/terminal-view/src/main/java/com/termux/view/TerminalView.java)。它也可以主动禁用 Android 键盘；其“KEYBOARD”入口／Ctrl+Alt+K 可启用，见 [TermuxTerminalViewClient](https://github.com/termux/termux-app/blob/v0.118.3/app/src/main/java/com/termux/app/terminal/TermuxTerminalViewClient.java)。输入法不拦截应用尚未交给 Android 输入连接的按键。

## 实际验证

- Core **266**、App **242** JVM 测试；前端 **97** 测试、TypeScript / Vite 构建及本地资产 / CSP 检查通过；**327** 静态断言通过。
- 实际 Android 主包、测试 APK 与 lint 编译通过，lint **0 错误 / 193 警告**。这不是语法解析代替编译。
- 最终横屏 **66 项原生回归全部通过**，包含真实 Rime、外设分页与按键路由、候选像素／连续联想、笔输入、实际 Activity + IME 窗口启停、实际触屏拖动／缩放和真实手写识别。另 **11 项竖屏回归通过**。
- 手写在真实模型下验证半屏、全屏、快捷手写、第一候选自动预览、点选其他候选替换及快捷覆盖层退出，不注入识别结果。
- 真实 Termux 0.118.3：使用原始 termux.properties，明确选为本机输入目标并启用其 Android 键盘入口；通过 Android SOURCE_KEYBOARD 注入外设按键，真实 Rime 选词后，终端测试文件精确收到 `你好\n`。没有读取终端历史或真实用户内容，见[接收凭据](large-screen-peripheral/termux-receipt.json)。未更改生产环境的 Termux 设置。
- 六个 arm64-v8a / x86_64 原生库与基线逐文件相同；资源校验和、许可证、同签覆盖安装、16KB ZIP 与 ELF 对齐检查通过。

证据：[最终横屏](large-screen-peripheral/native-final.txt)、[最终竖屏](large-screen-peripheral/portrait-final-repaired.txt)、[真实终端](large-screen-peripheral/termux-final.txt)、[真实模型下载](large-screen-peripheral/ink-model.txt)、[JVM](large-screen-peripheral/unit-delivery.txt)、[Android 构建](large-screen-peripheral/build-delivery-after-lifecycle.txt)、[包检查](large-screen-peripheral/package-check.json)。

### 对照与失败记录

基线在九键完整盘、悬浮手势保存、中文空闲状态三项针对性断言上均失败，新版通过；见[基线对照](large-screen-peripheral/baseline-presentation.txt)，不是缺少新 API 的链接错误。过程中保留[连续启停的真实闪退](large-screen-peripheral/portrait-delivery.txt)；同一销毁回调测试在[修复前失败](large-screen-peripheral/pre-lifecycle-guard.txt)、[修复后通过](large-screen-peripheral/final-lifecycle-guard.txt)。

首个共用模拟器存在其他测试切换前台的干扰，未计为最终验收；独立实例还遇到自动熄屏和测试夹具过早重启编辑器。测试 runner 会强制停止作为被测目标的输入法，真实窗口夹具需要重新绑定；崩溃中断的夹具也曾遗留终端路由设置，最终终端测试显式保存、配置并恢复其所需状态。以上准备失败没有计为成功结果。

## 快输性能

同一专用实例，真实字键 DOWN / UP，97 字符固定序列中插入 K、10ms 间隔；完整英文／表情检索、512 条个人词、512 条拼写偏好，解码间隔配置 **0ms**。分离／悬浮与路由实现先做新旧各六轮交替对照，随后增加销毁回调保护，再为最终包单独跑六轮复核。各阶段 APK 摘要均随数据记录。

| 指标（每类三轮的中位数） | 基线 | 布局改动包 |
| --- | ---: | ---: |
| 自然句音节控件回显 p95 | 9.50ms | 8.43ms |
| 自然句末键候选可用 | 18.05ms | 16.42ms |
| 长声母音节控件回显 p95 | 8.92ms | 8.49ms |
| 长声母末键候选可用 | 120.08ms | 105.67ms |

最终包六轮全部通过：自然句回显 p95 中位数 **8.19ms**、末键候选 **14.64ms**；长声母分别 **7.76ms / 116.72ms**。没有新增解码等待或降频，没有观察到快速输入退化。主机共享负载、轮数有限，原生长声母仍存在长尾，不把数值差异作为解码加速或物理屏幕帧率的承诺。

[新旧原始数据](large-screen-peripheral/performance.json) / [汇总](large-screen-peripheral/performance-summary.json) / [最终包数据](large-screen-peripheral/performance-final.json)。

## 原生画面

九键图为实际原生 View 的固定测试夹具渲染，周围透明区在查看器中为黑色；其余为真实 Activity + IME 窗口截图，均只含合成测试输入。

![分离九键](large-screen-peripheral/split-nine.png)

![横屏实际悬浮拖动与缩放](large-screen-peripheral/floating-landscape.png)

![竖屏实际悬浮拖动与缩放](large-screen-peripheral/floating-portrait.png)

![真实 Rime 候选避开底部光标](large-screen-peripheral/peripheral-caret.png)

## 安装包与实机边界

[Beta8 安装包](../../dist/lanxin-ime-beta-1.1.0-beta8-debug.apk)，99.6MiB，SHA-256 `522a608785dffcd44d57ae2029389f1d9e99d4e0808820860fb7eef0532fbf70`。主代码提交见安装包旁的构建凭据。

本轮没有连接实体平板、网易 UU 远程会话或完整 XFCE / Termux:X11 桌面，不能将普通 Termux 验收等同于所有远控／X11 版本认证。真实设备重点复核：外设接拔和系统返回、状态窗隐藏后主动展开、九键左右拇指操作、旋转后的悬浮边界、UU 透传及 X11 是否向 Android 提供输入连接。
