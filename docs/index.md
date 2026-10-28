# 组件与页面索引

本索引反映当前源码，不反映全部设计愿望。表中应用包路径相对 `app/src/main/java/me/djyx/modularime/`，core 路径相对 `core/src/main/kotlin/me/djyx/modularime/core/`。

| 路径 | 职责 |
| --- | --- |
| `core/Model.kt` | 模式、候选、输入快照、会话代次、隐私判定、键位、手势分类 |
| `core/SseDecoder.kt` / `BoundedLines.kt` | SSE 事件边界、长度上限、Unicode/秘密字符串防御 |
| `core/EnglishEngine.kt` | 小型英文词典/编辑距离建议 |
| `core/Theme.kt` | 八主题与 HEX 校验 |
| `ime/ModularImeService.kt` | Android 生命周期、输入协调、面板动作与 AI 采用校验 |
| `ime/CommitController.kt` | 唯一宿主文本写入点、组合输入、回车、字素退格 |
| `engine/RimeEngine.kt` | 串行 JNI 调用、资产校验部署、会话、userdb 重置 |
| `engine/RimeNative.kt` / `cpp/rime_jni.cpp` | Rime C API 桥接，UTF-8 与 JNI String 转换 |
| `ui/KeyboardRoot.kt` | 固定三层结构、本地候选/工具栏、公用工具面板与下栏 |
| `ui/KeyView.kt` | 原生单键绘制、触摸仲裁、上滑、长按、删除、空间光标 |
| `ui/LineIcons.kt` | 原创 Canvas 线图标；不依赖图标字体 |
| `ui/Feedback.kt` | 触觉、系统/自定义声音、静音/勿扰门禁 |
| `ui/InkCanvas.kt` | 笔迹采集、撤销、清屏 |
| `ai/CompletionClient.kt` | 真实 HTTPS SSE，严格取消、限长和错误隔离 |
| `speech/SystemSpeech.kt` | Android 系统端侧/默认语音服务 |
| `speech/MicrophonePermissionActivity.kt` | 明确权限提示，不在后台申请录音 |
| `handwriting/InkProvider.kt` | ML Kit 模型状态/下载与向量笔迹识别 |
| `data/AppPrefs.kt` | 轻量偏好、动作顺序、主题/隐私配置 |
| `data/SecretStore.kt` | Keystore AES-GCM 密钥及剪贴板密文 |
| `data/LocalStore.kt` | 主动剪贴板历史、英文词条计数 |
| `settings/MainActivity.kt` | Compose 设置六页、系统启用、真实测试 EditText |

## 设置页面

开始；外观；工具；AI；手写 / 语音；隐私。

## 工具面板

四列功能菜单；候选展开/分页；输入方式选择；Emoji 网格；剪贴板；常用语；文字编辑；语音预览；键盘手写 / 加高画板。

## 开发约束

本地环境与 APK 打包入口见 [DEVELOPMENT.md](DEVELOPMENT.md)。`tools/setup_windows.py` 准备目录内工具链，`tools/dev.ps1` 激活会话，`tools/package_demo.py` 验证并复制真实 APK 到 `dist/`。应用与系统输入法显示名统一为“甲鱼输入法alpha”；包名和 JNI 路径保持 `me.djyx.modularime`。

新增宿主写入必须进入 CommitController。新增联网必须进入隐私与授权门禁。不得复用当前真实输入作为默认连接测试内容。新增工具必须有实际动作；未接通 Provider 用状态说明，不用随机结果冒充成功。
