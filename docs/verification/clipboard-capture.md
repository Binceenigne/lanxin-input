# 剪贴板漏记与切换保留 · 2026-11-01

基线 `a0bbaa0`，标签 `baseline/clipboard-capture-20261101`，分支 `codex/clipboard-capture`；生产修改 `109a7dc`。本轮没有更改包名、模型、默认联网策略或输入法绘制结构。

## 原因与修改

| 原因 | 修复 |
| --- | --- |
| 浏览器/聊天页无编辑框时，Android仍可绑定TYPE_NULL原始按键目标，旧隐私判断将其一并拒绝 | 剪贴板单独判断实际可编辑字段；无编辑框允许采集，但密码/数字/禁止学习/私密/锁屏/排除应用及系统敏感标记继续拦截。AI与学习对TYPE_NULL的门禁不变 |
| 只取ClipData.Item.text，链接、空纯文本回退的HTML、分享Intent文字会漏 | 捕获时冻结文字/HTML/URI/EXTRA_TEXT，工作线程转为文本；不请求网络或任意内容提供者，URI按链接保存 |
| 存储挤在学习工作线程，输入框切换递增代次和服务销毁会丢掉已允许的任务 | 独立顺序剪贴板线程；按复制当时的保护状态接受快照，正常销毁排空队列，切换不清空磁盘历史 |
| 已结束的受保护EditorInfo仍被当成当前字段 | 跟踪编辑器结束，仅实际当前字段参与字段保护；离开时抑制旧敏感事件，后续公开复制可继续记录 |
| 读取期间系统剪贴板变化或短暂不可用 | 复制通知触发最多三次40/120/300ms短重试，不做持续轮询 |
| 普通文章提及“验证码”即被误判 | 剪贴板筛选基于实际代码/凭据值，普通讨论文章允许保存；实际API/Bearer令牌、密码赋值、验证码值等仍排除，AI原有严格规则不变 |
| 旧实例写入晚于新实例，或清空时仍有排队副本 | 文件锁内复核显式历史/私密开关及清空代次，取消未写快照；旧事件不回退较新顺序与去重标记；失败提示真实存储状态 |

已有存储继续使用私有目录`files/clipboard-history`、逐条全文文件及原子索引，兼容原索引版本；不迁移或清空已有历史。单条全文不主动截断，条目以内容去重，复制同文更新时间。继续保留现有最近300条规则，不按时间自动过期；达到条数上限时移除更早条目。切换键盘只影响之后的新采集，不删除已经保存的历史。

## 验证

- 288静态、162 core /135 App JVM、70前端检查及完整Vue生产构建通过。
- 完整Android主/测试包及双ABI任务通过；native源码未变，任务复用已有编译产物并验证编译→合并→重现strip→APK字节一致。lint0错误/150警告；v2签名与16KB ZIP对齐通过。
- 在旧安装包上新增3项复现全部失败：已读副本随编辑器/销毁丢弃、链接漏记、结束的受保护字段拦截后续复制。[旧版复现](clipboard-capture/baseline-repro.json)。
- 修复后相关139项Android测试全部通过，0失败/0跳过。覆盖原生剪贴板多选/删除/复制/常用语、禁止学习/私密与迟到通知、清空后的排队副本、跨实例顺序、完整大文本、候选/词频、宿主提交及实际App编辑器。[逐项结果](clipboard-capture/runtime-tests.json)。
- Android15 x86_64模拟器通过另一个测试APK、无编辑框页面的真实系统ClipboardManager复制5条文本/URI/HTML/普通文档；切换到Gboard、强制停止蓝心、重新启动并切回后，索引与每条全文逐字一致。测试结束恢复原偏好/历史，载荷未写入日志。实际分享Intent另由原生专项覆盖。[跨应用与冷启动](clipboard-capture/device-replay.json)。
- 首次跨应用测试在无编辑框页的后续复制漏记，定位TYPE_NULL后补专项并通过。扩展回归一次在外观用例失败：测试先删除了编辑框再调用键盘按钮，存在隐藏窗口时序竞争；单独重跑通过后，改成在真实可见键盘上先使用工具入口、再清理测试字段，最终139项通过。
- [检查汇总](clipboard-capture/checks.json)、[完整构建](clipboard-capture/build.txt)、[最终测试包/lint](clipboard-capture/final-test-build.txt)、[原生字节链](clipboard-capture/native-proof.json)、[签名](clipboard-capture/signature.txt)。

复现入口是`ClipboardCaptureReliabilityTest`、`ClipboardHistoryTest`、`ClipboardPanelFlowTest`及`tools/clipboard_persistence_replay.py`。后者只接受本地模拟器，要求主包/测试包已安装，用固定合成内容操作真实跨应用系统路径，恢复原配置与历史，不记录原剪贴板载荷。

交付 `dist/lanxin-ime-beta-1.0.0-beta1-clipboard-capture-debug.apk`，107748434字节，SHA-256 `51a921c3985256ce83e40c06fb5628fd50396df13478c375fbdda0e3ec661fb8`；模拟器实际安装包摘要与原生证据一致。[包证据](clipboard-capture/artifact.json)。

## 边界与手机复测

Android公开API提供当前剪贴板及变化通知，不提供可补读的系统完整历史。Android10及以上，通常只有默认输入法或当前前台应用可读取；切换到其它输入法期间，蓝心不能承诺后台记录每一次复制。系统未投递、进程未运行、已被后续复制覆盖的旧内容无法完整追补。[Android官方限制](https://developer.android.com/about/versions/10/privacy/changes#clipboard-data)、[复制通知API](https://developer.android.com/reference/android/content/ClipboardManager.OnPrimaryClipChangedListener)。

本轮没有新增vivo手机、实际微信/浏览器App或所有厂商后台策略的验收；外部测试宿主不等同这些App。当前面板仍是文本历史，HTML转文本、URI保存为链接，不是图片/文件内容管理器。

建议手机重点测：

1. 蓝心保持当前输入法，键盘收起，在浏览器一键复制、微信长按复制间交替操作，回输入框查看各条是否齐全。
2. 连续复制不同文本后马上切到其它输入法，稍后切回；再退出/重开App或重启手机，核对已保存历史仍在。
3. 链接、富文本、含“验证码页面”等普通说明和长文本；已有相同文本应去重置前，全文粘贴不截断。
4. 密码/禁止学习/私密及系统敏感标记继续不入历史；清空后旧待写条目不应重新出现。
