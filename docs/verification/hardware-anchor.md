# 外设候选动态定位修复 · 2026-10-30

基线 `ea43da4`，分支 `codex/app-input-anr`。本轮修复原生外设候选的屏幕坐标生命周期和可用区域；没有更换引擎、候选样式或宿主写入方式。

## 原因与修复

- 原先收到 `CursorAnchorInfo` 后立即减去 IME 的当前位置，保存为局部坐标。随后 IME 展开、祖先移动或窗口改变时，该坐标可能过期。现在保留经过宿主矩阵转换的屏幕坐标，在布局与绘制前使用真实窗口位置换算；未移动时不发起额外布局请求。
- 定位区域取 IME 可见区域与系统栏/刘海安全区域的交集。宽度按可用空间约束；光标在右侧时将菜单向左收回，顶部/中部优先放下方，下面空间不足则放上方。横向被裁切的光标不再使菜单退回默认底部。
- API 33+ 宿主提供紧凑输入框边界时，优先避开整个输入框，包括内边距；大文本框跟随当前行，不追随整个文档底端。宿主不提供输入框边界时依据光标；没有有效光标/边界时仍使用可见区域内的保守位置，不能凭空获知第三方编辑器几何。
- 候选菜单之外仍不拦截宿主触摸。确认候选后触摸区域清空，原生固定候选槽、CommitController 和 AI revision 边界保持。

## 实际测试方法

Android 15 x86_64 模拟器，density 420；分别使用 1080×2400 和 1600×1000。`HardwareAnchorWindowTest` 使用实际 Activity、EditText、框架 InputConnection、真实 Rime 与框架生成的 CursorAnchorInfo；不注入假光标坐标、不制造候选。按键事件从服务物理键路径注入，**没有连接实体蓝牙/USB键盘**。

每种尺寸分别验证横条/卡片布局：底部左侧 → 顶部左侧 → 中部左侧 → IME 原点移动而宿主光标不变 → 实际移动输入光标至右边并重新拼写 → 底部右侧 → 缩小并居中实际宿主窗口。校验菜单在安全区域内、避开输入框/光标；最后回车确认，检查候选触摸区域消失。测试用240dp菜单宽度使左右定位可见，界面仍使用当前保存配色；截图只含固定测试内容。

### 对照与修正记录

恢复基线 `KeyboardRoot` 定位实现做对照时，横条在 IME 原点下移48px后同样错误下移48px：`[49,1310,679,1415] → [49,1358,679,1463]`；修复后屏幕位置不变。最初普通底部卡片场景在基线已通过，因此没有宣称所有用户现场都已重现。

首轮脚本使用的 AppCompat 输入框未设置 InputType，导致未建立编辑连接；修正为真实文本字段。后续以唯一 privateImeOptions 和框架 restartInput 等待替换后的测试编辑器，避免原 Activity 旧编辑器仍在交接。横屏中部卡片在避开整个输入框后下方空间不足，应向上放置；断言调整为按实际空间验证。首次 lint 的两项API兼容错误已通过完整版本分支修复，没有添加豁免或基线。失败与最终成功结果分开保存于聚合证据。

## 截图

以下都是模拟器实际窗口截图；缩小宿主窗口后的黑色区域为窗口之外，候选受 IME 安全区域约束。

| 场景 | 竖屏横条 | 竖屏卡片 | 横屏横条 | 横屏卡片 |
|---|---|---|---|---|
| 底部左侧 | [图](hardware-anchor/1080x2400-strip-bottom-left.png) | [图](hardware-anchor/1080x2400-card-bottom-left.png) | [图](hardware-anchor/1600x1000-strip-bottom-left.png) | [图](hardware-anchor/1600x1000-card-bottom-left.png) |
| 顶部左侧 | [图](hardware-anchor/1080x2400-strip-top-left.png) | [图](hardware-anchor/1080x2400-card-top-left.png) | [图](hardware-anchor/1600x1000-strip-top-left.png) | [图](hardware-anchor/1600x1000-card-top-left.png) |
| 中部左侧 | [图](hardware-anchor/1080x2400-strip-middle-left.png) | [图](hardware-anchor/1080x2400-card-middle-left.png) | [图](hardware-anchor/1600x1000-strip-middle-left.png) | [图](hardware-anchor/1600x1000-card-middle-left.png) |
| IME原点变化 | [图](hardware-anchor/1080x2400-strip-ime-origin-moved.png) | [图](hardware-anchor/1080x2400-card-ime-origin-moved.png) | [图](hardware-anchor/1600x1000-strip-ime-origin-moved.png) | [图](hardware-anchor/1600x1000-card-ime-origin-moved.png) |
| 中部右侧 | [图](hardware-anchor/1080x2400-strip-middle-right.png) | [图](hardware-anchor/1080x2400-card-middle-right.png) | [图](hardware-anchor/1600x1000-strip-middle-right.png) | [图](hardware-anchor/1600x1000-card-middle-right.png) |
| 底部右侧 | [图](hardware-anchor/1080x2400-strip-bottom-right.png) | [图](hardware-anchor/1080x2400-card-bottom-right.png) | [图](hardware-anchor/1600x1000-strip-bottom-right.png) | [图](hardware-anchor/1600x1000-card-bottom-right.png) |
| 宿主窗口缩放 | [图](hardware-anchor/1080x2400-strip-host-window-resized.png) | [图](hardware-anchor/1080x2400-card-host-window-resized.png) | [图](hardware-anchor/1600x1000-strip-host-window-resized.png) | [图](hardware-anchor/1600x1000-card-host-window-resized.png) |

## 最终结果与交付

- 273项静态检查，115项core JVM、71项App JVM通过。
- 完整Android主包、测试包、双ABI native构建任务通过；未改native源码，复用既有编译缓存。lint为0错误、142警告。
- 最终包竖屏专项/回归58通过、0跳过、0失败（142.047秒）；横屏两套定位专项2通过、0失败（36.039秒）。两种尺寸合计28个几何场景和28张截图，重复回归不累计成独立用例。
- 原生编译→合并→独立strip→APK字节链、语音AAR一致性、v2签名、16KB ZIP对齐通过；模拟器已安装最终主包。
- APK：`dist/lanxin-ime-beta-1.0.0-beta1-hardware-anchor-debug.apk`，102401630字节，SHA-256 `1f50b7d147b4265b1151f71ad2c7535c438deaad1d3c077784eaea82d67bb26e`。版本仍为 `1.0.0-beta1` / code10001。

[聚合证据](hardware-anchor/evidence.json)。核心命令：`tools/audit_project.py`；`tools/gradle.py :core:test :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --no-watch-fs`；模拟器运行 `HardwareAnchorWindowTest`、`HardwareCandidateFlowTest`、`InteractionRefreshTest`、`PhraseDraftEditorTest`、`AppEditorConnectionTest#phrasesAreComposedSavedAndEditedInsideTheActualKeyboardWithoutHostWrites`、`ClipboardPanelFlowTest`、`ImeCandidateLifecycleTest`、`ToolbarEditorTest`、`MeetingInteractionTest`（App编辑回放开启 `appEditorReplay=true`）。

## 复测边界

本轮未操作手机，没有实体外设、第三方WebView、自绘编辑器、系统分屏或所有Android版本的验收结论。优先用实体外设在实际聊天App底部输入框、浏览器文本框、分屏/悬浮窗口分别验证两种布局；如果某App不提供有效光标位置，需要单独保留该App的可用性边界。
