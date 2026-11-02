# 符号平面网格 · 2026-11-02

基线 `7c262c1`，分支 `codex/symbol-panel-grid`。依据用户给出的符号面板截图调整原生UI，其他任务的既有宣传片编辑保留。

## 实现

- 右侧固定四列，共用一个跟随当前主题填色的圆角底板。单元之间只画细分隔线，符号用原生文字点击区，不再套用Material／Glass／Lan等独立键帽，也不应用键帽间距、阴影或凸起。
- 单格保留轻量原生按压反馈、触感和按钮无障碍角色；短屏／窄屏自动分配行高，长标签缩字或省略。无内容的格子为空白且不可点击，不制造符号数据。
- 左侧分类共用一个可滚动分组；锁定／连续输入删除及返回在分组外固定。保留原有分类和输入动作，包括成对标点。顶部固定工具区与原生宿主写入链路不变。
- 右侧纵向内部滚动，从文字格上起手也能滚动，不误输入。左右滚动位置分别保存；切换分类和刷新质感后恢复。关闭后重新打开的初始化行为沿用原版。

## 实际验证

303静态检查、206 Core JVM／229 App JVM通过（Core未改并复用结果，App JVM重跑）；完整Android主／测试包、双ABI构建任务及lint通过，native源码未改并复用产物。lint为0错误／172警告，新增项为仅程序创建的组件构造器和4项KTX写法建议。前端未改，本轮不重复前端构建。详细计数见[检查摘要](symbol-panel-grid/summary.json)。

模拟器首批10项全部通过，耗时8.439秒，包括符号格起手拖动、触摸取消后不输入、实际点击动作、四种质感下单格保持平面底色、主题文字颜色、320dp窄屏及640dp宽屏的四列／固定动作边界，以及原有表情／语音／输入方式面板检查。另一个真实附着窗口用例通过，耗时3.516秒，核对左右独立滚动、分类切换、质感刷新后的位置恢复。

证据：[参考布局的实际原生窗口裁图](symbol-panel-grid/reference-native.png)、[320dp组件位图](symbol-panel-grid/panel-320.png)、[640dp组件位图](symbol-panel-grid/panel-640.png)、[Material](symbol-panel-grid/symbols-material.png)、[Glass](symbol-panel-grid/symbols-glass.png)、[Jelly](symbol-panel-grid/symbols-jelly.png)、[Lan](symbol-panel-grid/symbols-lan.png)、[暗色](symbol-panel-grid/symbols-dark.png)。第一张是模拟器自身测试窗口中实际符号组件的截屏裁图，仅裁去窗口外部及固定顶部栏；其余为生产原生控件在明确测试输入下的 `View.draw` 位图。窄／宽组件测试使用合成标签检验边界，未将其加入生产符号集。

本地日志在忽略目录 `.dev/symbol-grid-{static,unit,build,device,device-receipt}.log`。最终只重编测试包以增加附着窗口滚动核对，生产APK没有变化。没有新增真实手机、真实系统旋转、语音模型或输入性能验收；不把原生控件位图当作物理屏幕帧率证据。

## 安装包

`dist/lanxin-ime-beta-1.0.0-beta1-symbol-grid-debug.apk`，生产源提交 `9bbf0bc517d7e5633c7adab9113d74087be3571f`，107748434字节。SHA-256：`b48c12a3533c19f386a20853d6d260addc152c32d95f7c3807fbe7e56ba45c48`。

v2签名、16KB ZIP对齐、双ABI原生库与Gradle strip产物，以及模拟器实际安装包摘要均一致，见[包证据](symbol-panel-grid/artifact.json)。其他任务未提交编辑保留，构建信息如实记录 `sourceDirty=true`，主程序源码单独核对与生产提交一致。私有内测配置仍仅来自本机忽略目录，未加入源码，APK没有上传公开发布附件。

## 重点实测

1. 切换四种质感及自定义配色后打开符号页：网格共用底板，颜色随主题，单格不出现独立键帽。
2. 打开日文／数学等长分类，从任意符号格上下拖动；应仅内部滚动，左侧固定动作不动且不误输入。
3. 左右分别滚动，切换分类再切回、刷新质感，检查各自位置仍在；连续输入、删除和成对标点保持原动作。
