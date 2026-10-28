# 交付状态 / 范围差异

名称：**甲鱼输入法alpha**；版本：0.1.0-alpha01；基线：用户审定 Design v0.3。

2026-10-28 状态：**已在本地 Windows 独立环境完成 Android/NDK 构建，生成 Debug APK 与测试 APK；尚未进行模拟器或真机测试**。交付文件：`dist/jiayu-ime-alpha-0.1.0-alpha01-debug.apk`。环境、激活与打包说明见 `DEVELOPMENT.md`。

## 必须理解的验证等级

39 项核心检查经 Gradle、Kotlin 2.1.20、JDK 17 编译执行通过；73 项静态断言通过；`assembleDebug`、`assembleDebugAndroidTest`、`lintDebug` 通过。Lint 为 0 错误、26 警告，未禁用检查或添加基线。Android 主代码、测试代码及两个 ABI 的 JNI 已编译链接；这仍不代表设备运行、Rime 解码、模型识别或外部网络集成已经通过。实际记录见 `verification/`，完整构建日志在 `.dev/`。

| 能力 | 本次源码范围 | 未完成 / 未验证 |
| --- | --- | --- |
| Android IME | Service 声明、系统启用向导、InputConnection 统一写入；APK 已构建 | 安装、设备运行与 OEM 生命周期未测 |
| 中文26 | Rime JNI 两个 ABI 已链接；全拼/简拼 schema、白霜四组词库下载装配并随包 | 真实解码、命中率与冷启动未测 |
| 中文9 | 数字键盘、Rime xlit 数字棱镜、与中文共享 user_dict 名称 | 无独立读音锁定 UI；消歧、长句、跨模式学习待实测 |
| 英文26 | 字母、Shift、原文优先、小词典前缀与编辑距离建议、用户词条计数 | 起步词典很小，不是成熟英文预测引擎 |
| 本地学习 | Rime 正常/禁用 userdb 双 schema、英文计数开关与重置 | 非端侧神经训练；学习质量/撤销反馈未测 |
| 顶部双透明区 | 独立左拼音与右 AI TextView，42dp 候选/工具槽固定 | IME 窗口内透明承载，不是真正窗口外全局悬浮 |
| 上滑与触感 | 主键/副字符互斥、长按、删除重复、空格横滑、可调触感音效 | 多指快打、TalkBack 和长按冲突需真机测 |
| 主题 | 八套 preset、颜色、圆角/边框、键高、背景图、深浅策略 | 无 Material 动态壁纸取色；无配置包导入导出 |
| 工具 | 常用 Emoji、剪贴板、文字编辑、常用语、工具排序 | 无 Emoji 搜索/最近/肤色面板；无富媒体 commitContent |
| 下栏 | 系统模式 + 上方自定义 accessory，最多六动作 | 不隐藏/替换系统导航区；无 Android16 协商增强 |
| AI | HTTPS Chat Completions SSE、真实 HTTP client、流式更新、白名单/敏感拦截/版本校验/点击采用 | 未连接真实模型测试；无 Responses / WS / 本地 LLM；无大模型训练 |
| 语音 | Android SpeechRecognizer、端侧检测、明确联网许可、结果预览 | 未测具体服务；无 Sherpa / 云 STT 自定义端点；无动态波形 |
| 手写 | ML Kit vector Ink、中英模型选择、下载状态、停笔识别、键盘/加高画板 | 未下载运行；无 ONNX 权重、全屏、叠写分割或后台笔迹采样 |
| 数据层 | 小型设置 SharedPreferences、Keystore 加密密钥/剪贴板，私有 Rime userdb | 尚未引入设计中提到的 Room/DataStore；大规模数据需迁移 |
| 分发 | 本目录独立工具链、本地 Git、开发签名 APK/测试 APK、固定依赖获取、CI 工作流 | 没有 CI 执行结果；未完成正式发布签名与许可证组合审查 |

随包离线资源为白霜 `8105/base/ext/others` 四组中文词库与现有英文起步词典。现有 ML Kit 手写只支持安装后主动下载语言模型；系统语音模型由设备维护。本次未接入额外引擎、本地 AI 大模型或复制设备模型缓存。

## 已知风险与发布阻断

1. **设备运行是下一道未通过的门槛**。Android/Compose/NDK 编译已通过，但当前 `adb devices -l` 没有设备；未执行安装与仪器测试，不能据此宣称日用质量。
2. **Rime 真正能否部署和 T9 能否产出正确候选必须先验收**。不要用 core 的 T9 数字映射测试代替 `RimeIntegrationTest`；它不测试解码。
3. 两个 ABI 已链接；APK 签名、ZIP 16KB 对齐及包内全部六个原生库的 ELF LOAD 16KB 对齐静态检查通过。设备安装、16KB 页面设备兼容性仍未验证，不等于兼容认证。
4. 独立 IME 窗口中透明区、系统 Insets、横屏高度、键盘收起再打开、宿主光标跳动与快速切换 App，需要实机测试。
5. 默认英文词典只用于基础建议，用户仍可照常输入词典外单词；不要宣传与 Gboard 等成熟产品同等纠错。
6. 手写模型与系统语音服务依赖具体设备/网络条件；失败应回到键盘，不能阻止字母/中文输入。
7. 自绘按键目前有独立按钮语义，但没有完成 TalkBack 手势验收，不能声称完整无障碍支持。
8. 特定 App 可能不规范声明密码/OTP 字段。敏感规则和字符串启发式是防御措施，不是完美识别承诺；严格隐私用户应维持云端关闭。
9. 当前剪贴板加密操作及英文偏好读取仍有部分主线程工作；需要设备 profiling 后再作性能优化。
10. 正式发布之前需要依赖许可证/模型条款审查、运行时权限审查、崩溃测试、签名与渠道配置。

## 下一道验收门槛

已完成 `prepare → core:test → assembleDebug + assembleDebugAndroidTest → lintDebug`。下一步为 `connectedDebugAndroidTest → 三家 OEM 真机回放`。首次 Android 编译暴露的 ML Kit 19 包名不匹配已修复；失败与成功日志分别保留在 `.dev/android-build-1.log`、`.dev/android-build-2.log`。不能将“测试 APK 编译成功”改写成“设备测试成功”。
