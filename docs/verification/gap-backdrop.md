# 收紧gap的侧边背景 · 2026-11-04

基线Beta3／`ce9f41e`，分支`codex/key-spacing-backdrop`，版本 **1.1.0-beta4／10104**，生产构建源`f064c043067c0eec73f128c162dcfd44daf7ad67`。旧版两项像素回归失败：收紧后的侧边为透明，在白底上得到白色而非键盘canvas或照片颜色。[旧包失败](gap-backdrop/baseline-pixels.txt)。

新版仅补齐原键盘范围内的两侧；纯色跟随当前canvas，启用键盘照片覆盖时使用共享视口延续同一图片，下次上传裁切测量包含补齐区。关闭键盘照片覆盖则退回纯色，单手／悬浮范围外保持透明。填色区纳入IME触控范围，键帽尺寸和键位不变。

绘制只增加在侧边补齐区，照片沿用已有单次后台解码和共享位图；不增加资源下载或图片模糊任务。默认2dp及较大间距不需要补齐，原有裸键、候选／音节、宿主提交和解码调度保持。

## 实际验证

- 315静态、Core234（复用未变化代码缓存）／App232 JVM通过。
- 实际Android主／测试APK及双ABI任务通过；原生C++未改，复用已验证载荷。lint0错误／177警告。
- [10项原生专项](gap-backdrop/native.txt)整批通过、0跳过。包含六质感×浅深×标准／单手／悬浮共36个纯色状态；Jelly／Glass／Flat三种照片状态及覆盖开关；侧边和范围外像素、补齐区域触控、键距与新位置点按、外设透明、照片续接与裁切测量。
- 旧照片测试修正为查找真实嵌套画板背景，适配此前英文26键也包裹GlobalInkArea的结构；没有放宽颜色／比例断言。
- [1项原生视图图像记录](gap-backdrop/visual.txt)通过。下图为实际编译View在80%键盘宽度、gap0下的绘制；透明区域在查看器中可能显示为黑色，不是实体手机截图。
- Android15／API35／x86_64模拟器，1080×2400、density420。未新增实体手机、完整Android WebView设置页、语音质量或输入吞吐验收；前端源码与解码器未改，未重复上一轮快输压测。[检查摘要](gap-backdrop/checks.json)。

![收紧后的两侧背景已补齐](gap-backdrop/compact-fixed.png)

## 安装包

- [本地Beta4 APK](../../dist/lanxin-ime-beta-1.1.0-beta4-debug.apk)，103239406字节。
- SHA-256：`5210ed877e2632c404ab73afd62770037319cb7eba592847d8897b3f1fa1bce9`。
- 签名证书`d82167906b4a07b87d4d7048422cc572ab79e427c80f1845fd321d696c4b2e4f`与旧版一致；v2签名／16KB ZIP对齐通过，双ABI原生载荷与Beta3相同。
- 已安装10104／1.1.0-beta4及base.apk摘要与交付一致。主程序、core和版本文件与构建源`f064c04`单独核对一致；`sourceDirty=true`保留无关宣传工作，旧Beta3 APK保留，main／Beta1标签保持。

[机器收据](gap-backdrop/artifact.json)、[安装版本](gap-backdrop/installed-version.txt)、[签名](gap-backdrop/signature.txt)。手机重点复测gap0／1、浅深主题切换、照片覆盖开关及单手／悬浮边界。
