# 无障碍主动截图 · 2026-10-29

基于AI版本`a7c8daf`，增加可选的无障碍截图。Android 11+用户在系统设置开启一次“蓝心 · 主动截图回复”后，服务连接期间再次点截屏回复无需逐次确认；服务关闭/未连接时使用原MediaProjection确认。没有将一次录屏授权冒充永久许可。

## 使用与实现

AI设置 → 截图方式 → 开启无障碍截图 → 在系统无障碍中开启“蓝心 · 主动截图回复”。返回AI页可看到“无障碍已连接”，同一按钮可进入系统设置关闭。系统开启服务的确认仍需用户手动完成。Android 9/10使用原路径，组件由版本资源禁用。

`AccessibilityCaptureService`只声明canTakeScreenshot，窗口内容、按键过滤与手势能力均为false，不订阅无障碍事件，运行flags为0。真实Android测试检查了系统解析后的权限/能力。服务只响应本进程的主动截图调用，没有导出的截图命令接口，绑定由BIND_ACCESSIBILITY_SERVICE保护。

无障碍开启不代表允许上传：IME仍需全局/当前应用AI授权且非敏感输入，前后核对原输入目标。Broker沿用原编辑器确认、取消代次和超时；图像复用裁键盘、1280×1600与700KiB限制，不写文件。HardwareBuffer、软件Bitmap及取消后JPEG及时释放/清除；截图服务本身没有网络调用、自动点击或循环采集。

## 实际验证

仅使用本地Android15 / API35 / emulator-5554和本项目测试输入框，没有操作用户手机。

| 检查 | 结果与日志 |
|---|---|
| 静态与核心 | 208项静态断言通过；core显示UP-TO-DATE，沿用51项既有断言与7项AI契约结果；16项HTTP/SSE单元测试执行通过。`.dev/accessibility-static.log`、`accessibility-core.log` |
| Vue设置 | 11项测试、vue-tsc/Vite生产构建、本地封装资源检查通过。`.dev/accessibility-frontend.log`、`accessibility-frontend-build.log`、`accessibility-assets.log` |
| Android/native | 主包/测试包与双ABI native工程构建通过；lint 0错误/76警告，未关闭检查。`.dev/accessibility-build.log`、`accessibility-test-build.log` |
| 模拟器专项 | **15项全部通过，7.097秒**：AccessibilityCapture 3、ScreenCapture 6、AiInteraction 6。包含真实连续截图、无确认Activity启动、结果大小与编辑器取消。`.dev/accessibility-device.log` |
| 完整UI与真实模型 | 系统手动开启→应用连接状态→连续两次截图并得到真实Flash回复→点结果写入；没有MediaProjection活动会话。关闭服务→原系统确认→取消回到AI面板。 |

首次专项13通过/2失败：instrumentation启动强停目标进程，无障碍服务被系统标记为crashed，且UiAutomation默认会抑制其他无障碍服务。测试使用FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES，并在隔离模拟器中、runner启动后重新绑定**已经由系统UI允许的**本服务，随后15项通过。没有通过放松生产门禁修复测试。失败记录保留于`.dev/accessibility-device-first.log`和`accessibility-device-suppression.log`；本轮没有重复上一批61项全量测试。

复跑真实截图用例需要先在系统UI允许服务，再传`-e accessibilityCapture true`；由于`am instrument`会强停目标，测试宿主需在启动后重新绑定已允许的服务。普通测试默认跳过这两个实际截图用例，不自动授予系统无障碍许可。

## 截图

| 证据 | 内容 |
|---|---|
| [243](../alpha02/screenshots/243-a11y-option-ready-to-enable.png) | AI设置截图入口 |
| [244](../alpha02/screenshots/244-a11y-system-list.png) / [245](../alpha02/screenshots/245-a11y-service-detail.png) / [246](../alpha02/screenshots/246-a11y-system-consent.png) | 系统服务列表、开关和一次开启确认 |
| [247](../alpha02/screenshots/247-a11y-enabled-in-app.png) | 返回应用显示无障碍已连接 |
| [249](../alpha02/screenshots/249-a11y-first-replies.png) / [250](../alpha02/screenshots/250-a11y-second-replies.png) / [251](../alpha02/screenshots/251-a11y-reply-adopted.png) | 连续两次真实截图回复，点选后写入 |
| [253](../alpha02/screenshots/253-a11y-disable-confirmation.png) / [254](../alpha02/screenshots/254-a11y-off-projection-fallback.png) / [255](../alpha02/screenshots/255-a11y-fallback-cancelled.png) | 关闭服务，恢复系统确认，拒绝后正常返回 |

241–242为滚动前页面，252为设置加载态，未作为成功证据。截图只含模拟器合成测试内容，保留在项目忽略的本地证据目录。

## 交付及边界

APK：`dist/jiayu-ime-alpha-0.1.0-alpha02-debug.apk`，293.1 MiB。SHA-256：`a80c07a8c331caf3db3af8cd51fb3dc87adf2d8ad131923df82fee7b82c998a5`。资源校验、v2签名、16KB ZIP对齐通过；日志`.dev/accessibility-package.log`、`accessibility-signature.log`、`accessibility-alignment.log`。

无障碍是系统管理的持续许可，关闭或被系统停用后需重新开启；不承诺进程强停后仍能立即使用。受保护页面不可截图。Android 9/10及OEM真机的设置入口/后台策略尚未在本轮实测；当前结果仅证明Android15模拟器与真实模型链路。

官方依据：[MediaProjection每会话授权](https://developer.android.com/media/grow/media-projection)、[Android11起的无障碍截图API](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#takeScreenshot(int,%20java.util.concurrent.Executor,%20android.accessibilityservice.AccessibilityService.TakeScreenshotCallback))、[UI自动化的无障碍抑制设置](https://developer.android.com/reference/android/app/UiAutomation#FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)。
