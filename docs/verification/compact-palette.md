# 四列键盘配色预览与直角撤销 · 2026-11-02

基线 `3775a0d`，分支 `codex/compact-palette-cards`，UI阶段 `c29757d`、`6de8a70`。本页以用户最后确认的一行四张小卡、完整键盘缩略图和出现即渐隐的撤销为准；早期大字加八键方案已被替换。

## 实现

配色卡每行四张、名称在下、长名称省略，选中标记放在名称旁。只读SVG使用原生 `Layouts` 的按键顺序、占位与宽度权重，复用原生键面、文字及副符号配色；工具栏、字母行、分词、空格、语言及回车均按实际布局显示。八色色标补充透明质感下未直接露出的颜色。元数据按签名缓存，单张缩略图共用阴影效果；不在输入热路径运行，也不替换原生IME。小屏及短横屏使用组件内部滚动。

AI写入／替换确认完成后，在组成区右下角、候选／工具栏上沿显示独立36×20dp直角“撤销”。实心强调色背景，出现即按显示帧线性渐隐，默认1.5秒后移除；尊重无障碍超时与减少动态效果。模型服务页的 `aiUndoBadge` 默认开启，可关闭并随设置备份恢复。提示不占联想词位置，不改变键盘高度或焦点；撤销仍由 `CommitController` 恢复本次原文及原选区，失效时不覆盖后续输入。

## 实际检查

- 305项静态检查、91项前端测试、完整Vue构建／CSP检查通过。Core 214项复用通过结果，App 229项实际重跑通过；完整Android主／测试包、双ABI native任务与lint通过，native源码未修改并复用产物。最终lint 0错误／164警告。
- 真实设置页三个规格各1/1通过：约411×914dp、320×640dp、720×480dp。每个规格遍历六种质感的浅／深选择，共12状态；核对四列、原生键位与宽度、全部八色、卡片触摸区域、预览边界、持久化和真实IME inset。最终耗时24.904、23.270、59.353秒。
- 自定义配色管理通过：真实触摸长按、编辑／删除、长名称省略及App颜色同步。首轮模型服务检查已通过默认开启／关闭保存／重入恢复／重新开启，其后旧语音表情隐藏断言与已有通用LLM装饰能力不符，已修订为存在且默认关闭，单独复核结果见结构化记录。
- 53项原生控件／精确AI撤销／设置备份全部通过。实际1.5秒提示生命周期为1729ms，650ms时alpha为0.576；实际触摸可撤销，提示与AI联想同时显示、无圆角、不换焦点、不改输入区高度。过期后无隐藏命中区域。
- 真实App WebView编辑器经本地HTTP补全夹具、真实IME采纳及原生撤销按钮，完整恢复原文，1/1通过，30.833秒。不是仅调用编辑控制器的单元夹具。

最终工作包的候选稳定性扩大回归及模型页复核，见[结构化记录](compact-palette/summary.json)和[候选稳定性验收](candidate-strip-stability.md)。最终App补全回放批次中请求200但灰字未保持所有权，编辑器原文未变化；同包单独重跑28.455秒通过，采纳后撤销正常。没有放宽生产所有权校验，尚未证明该偶发已消除。初次横屏44px缩略图使滚动区中的选中卡差数像素不能完整显示，调整为40px及更紧凑间距后复核通过；不隐去这些失败。

## 证据与边界

[竖屏数据](compact-palette/portrait.json)、[小屏数据](compact-palette/small.json)、[横屏数据](compact-palette/landscape.json)包含实际键位及颜色核对。[竖屏Trigger](compact-palette/portrait-palette-trigger-porcelain.png)、[深色Flat](compact-palette/portrait-palette-flat-ink.png)、[小屏Jelly](compact-palette/small-palette-jelly-porcelain.png)、[横屏Trigger](compact-palette/landscape-palette-trigger-porcelain.png)、[独立撤销位置](compact-palette/ai-edit-badge.png)、[渐隐计时](compact-palette/badge-lifetime.json)为实际窗口截图／测量。

只有Android 15 x86_64模拟器验收，没有新增实体手机、完整引导流程或云端语义质量结论；不能将控件检查当作物理屏幕FPS。显示覆盖和测试偏好已恢复。日志保留在忽略目录 `.dev/compact-palette-*.log`、`.dev/candidate-stability-*.log`；其他任务宣传片编辑未纳入本次提交。
