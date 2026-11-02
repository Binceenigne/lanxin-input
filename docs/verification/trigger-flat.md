# Trigger／Flat 原生质感 · 2026-11-02

基线 `1f4ec7d`，分支 `codex/trigger-flat-textures`。新增两种原生键帽质感，旧四种质感与Jelly默认值保留。

## 实现与交互

- **Trigger**：近色凸面、左上柔光和右下软阴影；按下变为内凹，释放以90ms恢复。文字、键帽尺寸和触控范围不跟随表面变形；关闭动画或系统减少动态效果时即时恢复。阴影以几何／配色／按压状态共享图集，仅首次生成时栅格化模糊，缓存上限6MiB；刻意放大的单键超过像素预算时退为同色键面，不分配无上限位图。
- **Flat**：小圆角、不透明纯色块，无边框和阴影。按用户补充，沿用其他实体键帽的撞色规则：字母面用fill，功能面由fill与accent2按既有比例调色，确认键用accent，选中标记用accent；不另建Flat专属配色或改变已保存颜色。
- 外观页和引导页均提供六张质感卡，普通窄屏两列、宽容器三列；真实原生IME预览即时切换。短横屏在键盘压缩后收紧标题与导航，卡片在组件内滚动，至少完整展示一排；不以HTML替换键盘。
- 桥接设置和备份导入共用原生质感枚举。配色、键帽大小、横纵间距、布局独立保存，符号页仍是上一版的共享平面网格，工具栏图标保持原角色。

## 实际验收

304静态检查、208 Core JVM／229 App JVM、91前端测试、完整Vue构建与本地资源/CSP检查通过。Android主包／测试包、双ABI native构建任务及lint通过；native源码未改并复用产物，lint为0错误／174警告，新增2项是TriggerSurface的KTX写法建议。见[结构化摘要](trigger-flat/summary.json)。

首批模拟器原生41项中40通过、1项既有撤销提示的5秒就绪等待超时；构建结束后不改生产实现定向复核该项1/1通过。新质感3项另行复核3/3通过，覆盖按压绘制、固定几何与真实点击、纯色边缘无阴影、浅深配色、各键盘模式及缓存上限；备份恢复和快捷手势也在首批用例内。

真实App回放分别在常规竖屏（约411×914dp）、小屏（320×640dp）与横屏（720×480dp）各1/1通过，逐张点选六种质感，核对原生IME inset、偏好持久化、所有卡片边界及固定导航。首次横屏因卡片62px而滚动区只有约45px失败；收紧页头后滚动区约71px，卡片完整显示后复测通过。所有显示覆盖最后恢复。证据：[Trigger竖屏](trigger-flat/app-trigger-portrait.png)、[Flat竖屏](trigger-flat/app-flat-portrait.png)、[小屏](trigger-flat/app-flat-small.png)、[横屏](trigger-flat/app-trigger-landscape.png)。

键帽原生控件位图：[Trigger浮起](trigger-flat/trigger-light.png)、[按下内凹](trigger-flat/trigger-pressed.png)、[Flat](trigger-flat/flat-light.png)、[Trigger暗色](trigger-flat/trigger-ink.png)、[Flat暗色](trigger-flat/flat-ink.png)。这些为生产控件在测试偏好下的View.draw；上段App截图才是实际模拟器窗口。

渲染采样每质感96次热身后的单键软件draw：Trigger p50为0.1151ms、p95为0.2879ms；Flat p50为0.0351ms、p95为0.0868ms。图集在两次循环均约1.75MiB，无按帧增长。完整数据见[最终采样](trigger-flat/render-metrics.json)。[构建同时运行时的采样](trigger-flat/render-metrics-during-build.json)也保留，p95分别为4.9942ms与2.4418ms，体现宿主负载差异；这些数据不能当作物理屏幕帧率、解码耗时或手机性能保证。

忽略目录日志：`.dev/trigger-flat-{static,unit,frontend-tests,frontend-build,frontend-assets,build,device,notice-recheck,render-recheck,ui-portrait,ui-small,ui-landscape}.log`。本轮只有模拟器连接，未新增实体手机、语音模型、真实供应商或解码性能验收。原有宣传片编辑保留。

## 安装包

`dist/lanxin-ime-beta-1.0.0-beta1-trigger-flat-debug.apk`，生产源 `2cf391e97bcbd6d79d898fe84417befe2225a45e`，107748434字节。SHA-256：`1de8f33f177af5f616799fe5b8f947b97e88d7d2270269b7957787f51c8f101e`。

v2签名、16KB ZIP对齐、双ABI原生库与Gradle strip产物，以及模拟器实际安装APK摘要一致，见[包证据](trigger-flat/artifact.json)。其他任务未提交编辑保留，构建信息如实记录sourceDirty=true，主程序源码单独核对与生产提交一致；本地私有内测配置没有加入源码或公开发布附件。

## 重点实测

1. 外观→质感切换Trigger／Flat，分别选浅色、深色、自定义撞色配色，检查颜色角色与原有质感一致。
2. Trigger按下应内凹、释放恢复；Flat应始终无边框无阴影。快速连续点按、Shift选中、上滑及空格手势保持原行为。
3. 横屏、小屏、大屏及分离／单手布局下切换，观察卡片、键帽与预览；保存再进入或导入备份后保留选择。
