# 浏览器音节续接与首键底层修复

2026-11-04，本地 `1.1.0-beta6`／10106。比较基线为 Beta5（生产源 `86196cd`，文档头 `6658b7e`），分支 `codex/browser-composition-first-key`。主要修复 `5ec734b`，最终生产源 `43e4bbc`。本轮按要求只做本地测试，没有连接实体手机或宣称完成 Edge 实机认证。

## 实际复现与原因

旧 Beta5 的三个可重复用例均失败：[旧包复现](browser-first-key/baseline-reproduced.txt)。

1. `woaini` 选择实际 Rime 候选“我”之后，浏览器返回非零偏移的局部文本窗口。旧代码只接受完整输入框作为原生上屏凭据，将它误判为外部光标移动，清掉应保留的 `aini`。
2. 同一个网页编辑器调用 `restartInput`，旧代码无条件重开 Rime 会话，丢弃未确认音节和已经排队的下一按键。
3. 第一颗屏幕按键处于 DOWN／UP 之间时，相同布局的重复绑定移除了旧 View，UP 无法完成原来的点击。

真实 Chromium 回放又暴露了更深的时序：`commitText` 返回不表示渲染器已完成写入；下一段预编辑读取到的可能仍是旧拼音。重连还可能废弃尚未执行的预编辑，或先发光标通知、暂时让旧连接读不到内容。单纯扩大选词范围、增加延迟或只修 UI 无法覆盖这些情况。

## 修复的协议边界

| 层级 | 现在的行为 |
| --- | --- |
| Android 文本协议 | 按 `partialStartOffset` 判断真实增量；它为负时不再解释未使用的 `partialEndOffset`。相对选区、非零窗口偏移、越界与溢出分别校验。 |
| 来源与范围 | 内部 `EditorTextSnapshot` 显式标记完整输入框／光标窗口。自家线程转接和 surrounding-text 回退保留来源，局部窗口不能取得整框 AI 替换权限。 |
| 原生写入凭据 | 使用有限的前后文、位置、插入摘要校验。上屏确认区分已验证、尚待回读和外部修改；待回读不是词频学习成功，也不是 AI 写入授权。 |
| 有序预编辑 | 前一上屏尚待确认时，下一段原生预编辑沿已派发的写入终点接续，保留确认队列；不使用旧回读重新定位。 |
| 浏览器重连 | 同一编辑器身份及当前文本证明连续时保留原生 epoch、Rime 队列、音节和逐字造词尾部；有证据的未执行预编辑可在原位置重新派发。 |
| 失效范围 | 换输入框、真实光标移动、同长度外部替换、隐私重启仍清理旧原生状态。AI、流式替换、撤销与补全令牌始终按原来的严格版本退役。 |
| 首键触控 | 相同布局复用真实按键 View；新编辑器和实际布局／英文单词模式改变仍刷新，不能让旧按键写进新输入框。 |

没有增加按键等待、固定解码间隔或降低解码频率；没有改 C++ 解码器、词库算法或生产 STT／手写输出。诊断用的临时事件钩子已移除；生产不记录输入、按键或音频，原生仅保留内存中的有限所有权凭据。

协议依据为 Android 官方 [ExtractedText](https://developer.android.com/reference/android/view/inputmethod/ExtractedText) 与 [InputMethodService 生命周期](https://developer.android.com/reference/android/inputmethodservice/InputMethodService)。原生续接和 AI 精确替换使用不同范围的凭据。

## 已运行检查

环境：Windows 本地 Android 15／API35 x86_64 模拟器 `emulator-5556`。真实浏览器测试运行测试 APK 专用的离线、软件渲染 Chromium WebView Activity；不访问网站，不替换生产 IME，也不把它当成实体 Edge。场景为 textarea、contenteditable、URL 输入框及输入框内预编辑。

| 检查 | 结果与记录 |
| --- | --- |
| 静态 | 321 条通过，[记录](browser-first-key/static-shipping.txt)。 |
| Core／App JVM | 240／238，0 失败、错误或跳过；包含共享文本窗口规则。 |
| Android 主／测试包与 lint | 实际构建通过，双 ABI native 任务复用未修改产物。lint 0 错误／178 警告；[最终构建](browser-first-key/build-release.txt)。 |
| 原生与 AI 回归 | 190 项中189通过、1项原有条件用例未启用；覆盖候选接续、原生有序队列、真实移光标／外部修改、硬件键盘、纠错、补全、流式与撤销、语音和手写宿主所有权。[记录](browser-first-key/native-regression-final.txt)。 |
| 最终按键状态补测 | 最终源73项全部通过，包含原生／浏览器续接、重复绑定首键、新编辑器取消旧触控和英文单词模式显示。[记录](browser-first-key/native-cache-final.txt)。与190项有重叠，不能相加当作独立用例总数。 |
| 真实 Chromium | 移除临时钩子后两轮各四场景通过：[第一轮](browser-first-key/chromium-shipping-1.txt)、[第二轮](browser-first-key/chromium-shipping-2.txt)。最终73项又覆盖一轮。 |
| 冷进程首键 | 三次分别启动 instrumentation／真实 IME 窗口，等布局绘制后立即真实触屏输入 `woaini`，未等待词库热身，原文 Enter 回读通过：[1](browser-first-key/cold-shipping-1.txt)、[2](browser-first-key/cold-shipping-2.txt)、[3](browser-first-key/cold-shipping-3.txt)。系统动画仅在坐标测试时关闭，随后恢复。 |

前端和 C++ 源码未改；不将以前的前端检查重新计为本轮运行。所有输入内容都是固定合成测试文本，真实 Rime 返回和候选索引直接参与断言。

## 失败迭代与未覆盖边界

- 真实 Chromium 的首次修复仍失败，依次暴露重连清空确认记录、确认通知重复、异步旧回读及重连丢弃预编辑。这些失败没有计入通过；保留[时序证据](browser-first-key/chromium-native-tail-restart.txt)与[待回读修复后的33项](browser-first-key/chromium-pending-native.txt)。
- 原生大回归最初有一个手写测试失败。它用未使用的 `partialEndOffset` 假造局部窗口；现在改为真实的非零偏移窗口，同时断言原生确认可用、整框 AI 替换不可用。[原失败](browser-first-key/native-regression-shipping.txt)。两个控制器用例也明确区分“extracted-text 不可用但前后文可读”与“所有回读均不可用”。
- 早期测试选“我”只看前11候选、隐私字段设置顺序，以及新测试调用旧包不存在的方法造成的二进制不兼容，均属测试夹具问题，已校正；不将它们当作旧包功能失败。
- 三个既有词频排序用例在原 Beta5 主包配原测试 APK 时也失败，最终不属于本轮已解决范围：[原包控制](browser-first-key/ranking-beta5-original-test.txt)。这些与浏览器音节协议修复分开记录，不能宣称全仓库所有原生测试均通过。
- 本地完整设置 Activity 的 WebView 受 Windows QEMU 宿主访问冲突限制；本轮改用测试 APK 的软件 WebView 验证真实 Chromium／IME 协议，没有借此宣称完整设置 App、实体 Edge、所有网页脚本、真实麦克风或实体笔触感通过。

## 快速输入对照

固定屏幕真实触摸回放，97键／轮（含中途标记键）、10ms间隔、512条隔离个人词，真实校验的语法模型开启，解码 cadence 为0。两个文本类型各三轮；旧包和新包分别保留两组共12轮，后一组在相近环境交替安装比较。输入、候选和最终标记均校验，不将控件回显当作物理屏幕 FPS 或完整候选解码延迟。

| 组别／文本 | 控件回显p95中位数 | 请求至回显p95中位数 | 原生确认p95中位数 | 每轮原生CPU中位数 |
| --- | --- | --- | --- | --- |
| 旧包较早组／长串简拼 | 16.19ms | 16.67ms | 192.17ms | 1790.81ms |
| 旧包较早组／自然拼音 | 16.24ms | 17.33ms | 33.41ms | 350.08ms |
| 新包第一组（5ec734b）／长串简拼 | 6.12ms | 7.34ms | 142.26ms | 1219.68ms |
| 新包第一组（5ec734b）／自然拼音 | 6.18ms | 7.25ms | 15.23ms | 258.69ms |
| 旧包相邻组／长串简拼 | 5.93ms | 7.02ms | 93.16ms | 1142.07ms |
| 旧包相邻组／自然拼音 | 6.07ms | 7.58ms | 13.05ms | 245.36ms |
| 新包最终组（43e4bbc）／长串简拼 | 6.04ms | 6.82ms | 96.60ms | 1140.82ms |
| 新包最终组（43e4bbc）／自然拼音 | 6.18ms | 7.26ms | 14.17ms | 237.55ms |

相邻组回显差约0.1ms；长串原生确认p95中位数93.16→96.60ms，CPU基本相同。相邻组请求至回显最大值旧83.08ms／新86.52ms；全部组最大值旧297.98ms／新148.78ms，均保留。样本和虚拟机噪声不足以证明速度提升或绝对没有回归。

[机器摘要](browser-first-key/performance-summary.json) · [旧包较早](browser-first-key/performance-beta5-before.txt) · [新包第一组](browser-first-key/performance-beta6-a.txt) · [旧包相邻](browser-first-key/performance-beta5-late.txt) · [新包最终](browser-first-key/performance-beta6-late.txt)。

较早的旧包组回显约16ms，后续环境会变化；全部原始数据保留，不用早期较慢样本声称本次获得巨大性能提升。此轮重点是修复正确性且不引入逐键等待。极端长串仍存在原生解码和主线程长尾，不能以组中位数掩盖。

## 交付与重点实测

本地包：[lanxin-ime-beta-1.1.0-beta6-debug.apk](../../dist/lanxin-ime-beta-1.1.0-beta6-debug.apk)，104174737字节，SHA-256 `c8936801b1344202aa27ea0528d1ff565badf84fef3a7aa2ecb9dd93412213d5`。与Beta5同签，v2签名、16KB ZIP和六个ELF的16KB加载对齐通过，双ABI全部原生库与Beta5逐字节一致；安装后拉回APK摘要相同。见[机器收据](browser-first-key/artifact-final.json)、[签名](browser-first-key/signature-final.txt)、[对齐](browser-first-key/alignment-summary.txt)、[检查计数](browser-first-key/checks-final.json)。

最终生产源与 `43e4bbc` 一致；构建工作树有既有宣传文档、视频和独立测试编辑，因此记录 `sourceDirty=true`，这些没有混入本轮生产提交。打包后另跑一次[最终包冷进程回放](browser-first-key/cold-release.txt)通过，共四次冷进程；动画设置恢复为原值。私密内测配置、APK、模型、SDK与签名私钥不提交源码仓库。

建议实体手机重点测：

1. Edge 地址栏、网页 textarea 和可编辑聊天输入框，输入 `woaini` 只选“我”，继续选择“爱”“你”；分别测试音节在候选菜单和输入框内，展开／横滑候选后重复。
2. 第一个字上屏后立即继续打字、删除，或网页自动重排输入框；确认后续音节不丢、不重复上屏。手动移动光标、切换两个输入框后，旧音节应结束。
3. 完全关闭进程后首次呼出，以及反复收起／展开、切应用后立即点首键；再连续输入长串并在中途插 `k`，检查跟手与字母次序。
4. 中英文、英文单词模式与硬件键盘切换；旧 AI 补全／替换在输入框或光标变化后不得写入新位置。局部文本窗口仍不能授权整框 AI 替换。

本轮没有推送或合并 main；Beta5 APK 与既有 main／Beta1 标签保留。
