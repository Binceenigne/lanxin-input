# 紧凑配色卡片 · 2026-11-02

基线 `3775a0d`，分支 `codex/compact-palette-cards`。

配色卡片沿用质感卡片的外框与选中反馈，改为64px横条；名称左置，缩略图右置。缩略图上方为纯大字“文 / A”，下面第一排四个主色按键，第二排为主色、拼色、强调色1、强调色2。拼色使用既有功能键的fill/accent2混合比例。所有颜色来自该卡的真实配色定义，主文字与背景也参与展示；Jelly的普通键保持裸键，指定的八个色彩按键保留填充。自定义名称省略与长按编辑/删除不变，普通两列、宽容器三列。

## 实际检查

- 304项静态检查、91项前端测试、Vue类型/生产构建与本地资源/CSP检查通过。Core/App JVM任务复用214/229项通过结果，本轮没有改动其生产源。
- 完整Android主包/测试包构建及双ABI native任务通过，native源码未改并复用产物；最终lint为0错误、166警告。没有把新增样式算作修复既有lint警告。
- 最终版本模拟器外观页三个规格各1/1通过：约411×914dp、320×640dp、720×480dp。每个规格遍历六种质感，并分别选择浅/深配色，核对8张卡片、顶部无按键的大字、两排各4键、实际颜色、预览边界、点击持久化及真实IME inset；12个状态/规格。横屏和小屏通过内部滚动查看，未把第二排卡片被滚动区裁切视作溢出。
- 自定义配色管理1/1通过：长名称省略、真实触摸长按、编辑原配色、删除并恢复默认色，App实际颜色同步。不是仅派发网页contextmenu事件。
- 原生预览始终是真正的Android IME；没有HTML键盘替换。引导页共用组件，但本轮没有完整重走引导；没有新增实体手机、语音、云模型或输入性能验收。显示覆盖与测试偏好已恢复。

汇总见[结构化记录](compact-palette/summary.json)，逐状态数据见[竖屏](compact-palette/portrait.json)、[小屏](compact-palette/small.json)、[横屏](compact-palette/landscape.json)。四次最终回放耗时分别为13.420、15.050、16.164、9.557秒。此前按用户追加说明调整过缩略图，本页证据均已覆盖为最终大字版本。

实际窗口截图：[竖屏Trigger](compact-palette/portrait-palette-trigger-porcelain.png)、[竖屏深色Flat](compact-palette/portrait-palette-flat-ink.png)、[小屏Jelly](compact-palette/small-palette-jelly-porcelain.png)、[横屏Trigger](compact-palette/landscape-palette-trigger-porcelain.png)。

日志位于忽略目录 `.dev/compact-palette-{static,frontend-tests,frontend-build,build,lint,portrait,small,landscape,custom}.log`。源码与生产构建资产一并保存，其他任务的宣传片文件和文档编辑保留。
