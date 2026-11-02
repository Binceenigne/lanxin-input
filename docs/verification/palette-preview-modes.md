# 配色卡默认示意与按需实时预览 · 2026-11-02

基线 `23c688c`，分支 `codex/compact-palette-cards`。

默认保持每行四张小卡、名称在下。缩略图采用六个短键帽与底部空格／回车的简化结构；空格展示辅助强调色、回车展示主要强调色，背景、候选底色、主／副文字、键面与边框也参与展示。图示沿用质感的边角／简化阴影，不依赖真实键位数据。

配色页右上角增加自绘“查看实时效果”复选框，新外观页面默认不勾选。勾选后才创建完整的 `PaletteKeyboardMini`，使用原有原生键位／宽度及键面元数据；取消后卸载完整组件并恢复示意图。其他外观分类不显示此复选框，本次页面内往返分类保留勾选状态。开关只影响卡片缩略图，不写入主题偏好、不切换已选配色、不控制原生IME。引导页共用默认示意图，未添加新的网络请求。

## 实际验证

- 305静态检查、91前端测试、Vue类型及生产构建、资源／CSP检查通过。
- Core 214项／App 229项JVM任务复用通过结果；完整Android主包／测试包与双ABI任务通过，native源码未修改并复用产物，lint0错误／164警告。
- 浏览器使用实际编译后的Vue资产、明确的测试桥接夹具和此前记录的原生键位几何，在411×495、320×236、720×204三种压缩视口各遍历六种质感。18组组合均通过：默认关闭、六键示意、每行四卡、全部八色、顶部勾选项边界、真实指针点击缩略图选色、勾选后完整组件出现、取消后卸载、分类往返保留本次勾选。切换显示不发送偏好写入，不改变夹具中的选中主题。见[浏览器结果](palette-preview-modes/browser/summary.json)。
- Android15模拟器四次回放均被宿主QEMU进程退出中断，未产生通过结果；Windows事件及前台进程返回访问冲突 `0xC0000005`。尝试SwiftShader、关闭Vulkan的SWANGLE及guest渲染后仍中断，未确认具体原因。没有把浏览器夹具当成原生IME／手机验收，也未证明当前包已完成设备界面联动验证。官方[图形配置](https://developer.android.com/studio/run/emulator-acceleration)和[模拟器问题排查](https://developer.android.com/studio/run/emulator-troubleshooting)仅用于核对尝试的启动参数，不能证明本次退出原因。

浏览器截图：[默认四列示意](palette-preview-modes/browser/portrait-scheme-trigger.png)、[勾选后的完整缩略图](palette-preview-modes/browser/portrait-live-trigger.png)、[小屏默认](palette-preview-modes/browser/small-scheme-jelly.png)、[横屏默认](palette-preview-modes/browser/landscape-scheme-flat.png)。均为设置前端的浏览器夹具截图，没有原生键盘画面或设备效果保证。

实际计数与范围见[验收汇总](palette-preview-modes/summary.json)。后续重点在手机上检查：进入配色页默认示意图、勾选／取消后的切换、选色与自定义配色长按管理，以及原生键盘仍保持展开。日志位于忽略目录 `.dev/palette-preview-modes-*.log`；其他任务的宣传片修改保留。

## 更新包

生产提交 `3b91929`，`dist/lanxin-ime-beta-1.0.0-beta1-palette-preview-modes-debug.apk`，107748434字节。SHA-256 `10c48e21e58430b28e14318f81c8b8035b2530ac1e4b8165710a0d9c343cf09a`。v2签名、16KB对齐、双ABI原生字节链通过；生产源码与提交一致。命名包旁提供BUILD-INFO及sha256文件，见[产物校验](palette-preview-modes/artifact.json)。本轮未完成实际安装摘要及设备UI验收。
