# 幽灵文本不写入宿主 · 2026-10-29

旧版通过`setComposingText`给宿主添加灰色组合文本。组合区也是宿主Editable的一部分，外部发送按钮可直接读到它；“尚未finishComposingText”不能保证不发送。这次将默认预览移出宿主。

## 两种模式

- **独立预览（默认，visual）**：CommitController只暂存建议与原文/光标/连接快照。可视坐标来自CursorAnchorInfo，灰字由IME所属PopupWindow绘制，不可聚焦、不可触摸。无法安全定位时回退到键盘上方“预览”区，也不拦截宿主触摸。没有使用无障碍内容读取或悬浮窗权限。
- **输入框组合文本（兼容，composing）**：用户要求保留的旧方式，可在“AI输入 → 预览方式”手动选择。它会改变宿主组合文本，直接发送可能包含未采用建议；设置说明明确告知这一差异。原有连接与范围校验、精确撤销保留。

缺省和升级无此设置均使用visual。原生设置只允许这两个值，备份可往返保留选择。两种预览所有权不能混用；切换设置时旧输入会话先取消。独立模式刷新、取消、失焦、点击宿主发送都不需要删除或还原宿主文本；点铅笔采用时才复核完整快照并提交一次。陈旧光标、同长度原文变更、连接切换、编辑器拒绝或假成功均拒绝采用。AI输入仍不会触发短语预测。

写作面板已有显式“生成”动作，其流式过程同样改为内存/面板预览，完成后按原有写作动作一次上屏，避免中途生成文本混入宿主发送。

## 设备证据

本轮仅Android15模拟器，不操作手机。验收APK的发送按钮只把文本显示在本地测试页，不向任何联系人发消息。

| 截图 | 结果 |
|---|---|
| [349](../alpha02/screenshots/349-ghost-visual-only.png) | 真实Flash返回there并绘制灰字，宿主UI树中的编辑框仍严格等于hello |
| [350](../alpha02/screenshots/350-send-excludes-ghost.png) | 未接受直接点击宿主发送，结果严格等于hello，不含there；灰字自动消失 |
| [351](../alpha02/screenshots/351-default-visual-preview.png) / [352](../alpha02/screenshots/352-refresh-still-not-input.png) | 351为建议返回前的原文；352长按刷新后宿主原文仍为hello |
| [353](../alpha02/screenshots/353-explicit-acceptance.png) / [354](../alpha02/screenshots/354-send-accepted-text.png) | 点铅笔采用后宿主变为hello there，此时发送才包含there |
| [355](../alpha02/screenshots/355-preview-mode-settings.png) / [356](../alpha02/screenshots/356-preview-mode-options.png) | 预览方式默认独立预览；可在下拉选项切换组合文本兼容模式，说明其发送差异 |
| [357](../alpha02/screenshots/357-legacy-composing-preview.png) / [358](../alpha02/screenshots/358-legacy-preview-discarded.png) | 兼容模式真实生成灰色组合文本，屏幕退格可完整撤销建议，恢复hello |
| [359](../alpha02/screenshots/359-legacy-hardware-delete.png) | 硬件退格也经输入法预览撤销路径，恢复hello |
| [360](../alpha02/screenshots/360-final-visual-preview.png) / [361](../alpha02/screenshots/361-final-send-excludes-preview.png) | 图标/底栏修订包：灰字there可见，但宿主原文及直接发送均严格等于hello；AI输入已改为官方wand-sparkles |
| [362](../alpha02/screenshots/362-unique-tool-catalog.png) | 底部两侧均配置剪贴板，全部工具目录仍只有一个剪贴板条目 |
| [363](../alpha02/screenshots/363-bottom-settings.png) | Vue底部工具配置允许重复剪贴板，待添加工具目录仍每项一条 |

## API依据

[CursorAnchorInfo请求](https://developer.android.com/reference/android/view/inputmethod/InputConnection#requestCursorUpdates(int))仅获取宿主提供的光标位置信息；[PopupWindow](https://developer.android.com/reference/android/widget/PopupWindow)使用不可触摸、不可聚焦的子窗口绘制。定位失败时回退预览区，不回退为宿主组合写入。

## 验证结果

右上拼写/短语建议的曝光和采用按建议生命周期去重；只有完整回读确认的用户点选写入才进入个人词记忆。普通提交与可验证采纳分开：不提供完整回读的宿主仍可输入，但不更新学习。记忆上限512词，复用频率与短期热度，真实读音过滤，全拼/简拼/混拼和英文前缀参与补充；保留Rime前两项及原始索引，九键尚不扩展个人拼音词。词库备份、旧格式恢复、失败回滚、清学习和隐私门禁均有专项回归。

统一修复版：222项静态断言、53项Portable断言及51项其他core用例、22项HTTP/SSE测试通过；18项前端测试、Vue生产构建与资源检查通过。完整Android主包/测试包及双ABI native构建通过，lint 0错误/93警告。Android15模拟器全量125项通过、5项条件跳过（130项，51.481秒），其中包含18项新学习/宿主回读专项。第五项跳过是显式开启才运行的性能诊断；其余为真实外部AI、手写下载和两项主动无障碍条件测试。当前继续执行性能与拼写颠倒任务，最终APK统一打包。

模拟器不能证明所有OEM/微信编辑器均提供准确光标坐标；不支持时展示位置会回退，但默认模式“不写入未接受建议”的数据边界不依赖坐标支持。
