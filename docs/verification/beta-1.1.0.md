# Beta 1.1.0版本核验 · 2026-11-03

版本 **1.1.0-beta1**，versionCode **10101**，applicationId `me.djyx.modularime`。发布前main为 `53310d4`；功能交付 `cb4fc6c`，纠错生产源 `61c3555`，版本构建源 `0190a63b4c22c6febde7599a09a1f64b84975b29`。发布引用为 `main` 与注释标签 `v1.1.0-beta1`，标签指向包含最终收据的版本提交。

## 更新范围

[完整更新记录](../../CHANGELOG.md)以原main为比较基线，逐项包括拼音纠错及分类提示、学习词查询性能、稳定候选栏、个人词首选与高亮、助手快捷栏及生成锁、编辑历史工具、Trigger／Flat、符号网格、配色预览模式、照片背景覆盖、独立语音API和可配置AI撤销。

本次版本整理只改版本号和说明，不改变生产纠错、解码、词频、宿主写入或联网策略。`app/src/main`、`core/src/main`与版本构建提交逐文件核对一致；双ABI原生库与上一轮纠错交付的SHA-256完全相同。

## 本次实际验证

| 项目 | 结果与范围 |
| --- | --- |
| 静态检查 | 314项通过 |
| Core JVM | 230项通过，代码未变，Gradle复用通过缓存 |
| App JVM | 232项实际执行通过，0失败／跳过 |
| Android构建 | 主APK、测试APK及lint通过；双ABI原生任务复用此前已编译且验证过的产物 |
| lint | 0错误，174警告 |
| 签名与对齐 | v2签名、同旧包证书、16KB ZIP对齐通过；ELF载荷与此前已验证的两ABI完全一致 |
| 覆盖安装 | 同签名 `install -r` 成功，没有卸载或清空数据 |
| 已安装版本 | 1.1.0-beta1 / 10101，由设备包管理器回读 |
| 安装摘要 | 已安装base.apk的SHA-256与交付文件一致 |
| Android专项 | 同一新版主／测试APK，35项通过，0失败／跳过，32.811秒 |
| 设备 | Android 15 x86_64隔离模拟器；无新增实体手机或物理外设验收 |

专项按[明确的35项方法列表](beta-1.1.0/selected-tests.txt)执行，覆盖实际Rime、纠错类别、原文保护、分字接续、物理选词、候选点击及旧点击失效。见[完整Instrumentation结果](beta-1.1.0/integration-verified.txt)、[检查摘要](beta-1.1.0/checks.json)和[构建摘要](beta-1.1.0/build-summary.txt)。

上轮884个错误变体、独立1209个变体和30轮性能对照保留在[纠错验收](pinyin-correction-fix.md)。本次没有重复该大型语料／性能压测，也不把历史各阶段用例相加后称为全App全量回归。

## 中断、失败与恢复

1. 首次版本构建漏用原项目签名环境，系统拒绝覆盖安装（`INSTALL_FAILED_UPDATE_INCOMPATIBLE`）。改用 `tools/dev.ps1` 重新构建，验证与旧包证书相同后覆盖安装成功；错误签名文件不作为最终交付。见[首次拒绝](beta-1.1.0/install-signature-first.txt)及[最终安装](beta-1.1.0/install-restored-avd.txt)。
2. 首批按完整测试类选出36项，其中32项完成通过；旧 `realChineseAndT9` 测试主动打开MainActivity时，Windows的 `qemu-system-x86_64-headless.exe` 发生访问冲突 `c0000005`，整批中断，不能计作36项通过。这与此前设置页触发宿主崩溃的边界一致，未宣称完整Android设置页已重验。
3. 重启恢复AVD时先读到1.0.0-beta1旧包，旧包与所选测试组合得到35项／3失败；这批不计入新版验收。随后重新覆盖新版主／测试包，强制核对设备versionName、versionCode和APK摘要，再执行原先的35项专项；最终35项全部通过。中断及旧包探测原日志保留在本机 `D:/CodexRuntime/lanxin-beta-1.1.0-20261103`，摘要见上述checks.json。

## 安装包收据

- 文件：`dist/lanxin-ime-beta-1.1.0-beta1-debug.apk`。
- 大小：103205450字节，约98.4MiB。
- SHA-256：`7e4de9f156ad149b91955203ccfd4b7dc396cd6873610187b948f394d5a20775`。
- 签名证书SHA-256：`d82167906b4a07b87d4d7048422cc572ab79e427c80f1845fd321d696c4b2e4f`，与上一轮纠错交付一致。
- 版本构建来源：`0190a63b4c22c6febde7599a09a1f64b84975b29`；最终收据提交仅改变文档及证据。
- 打包时 `sourceDirty=true` 如实记录：工作区保留无关宣传／录制编辑及发布文档整理，主程序源单独核对一致。无关工作不纳入本版Git或主APK。
- APK、私有内测配置、模型权重、SDK／缓存和签名私钥不上传公开Git仓库；公开main及标签提供源码和详细更新记录。

[机器可读收据](beta-1.1.0/artifact.json)、[设备版本](beta-1.1.0/installed-version.txt)、[签名验证](beta-1.1.0/signature.txt)、[对齐](beta-1.1.0/alignment.txt)。

## 保留的问题与升级后重点

冷态屏幕回放曾漏首键，热身复测正常；极端快输仍有个别尖峰，一次编辑预算不能恢复任意多处错误；显式错误分界可能仍只确认前缀。具体例子与失败证据保留在纠错验收，不能因改版本号就标为消除。

手机优先复测刚呼出时快速首键、长拼音插入／退格、前缀分字选词、连续联想点选、个人同音词竞争、宿主撤销及独立语音配置。原applicationId及签名保留，同签名旧调试包可覆盖升级；其他签名不能保证直接覆盖。
