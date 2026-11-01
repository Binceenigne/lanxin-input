# README截图

11张图片均于2026-11-01在Android15 x86_64模拟器重新拍摄，系统额外输入法导航栏已关闭，蓝心自己的工具栏和Android手势提示线保留。全部为未经裁切或改绘的完整屏幕PNG。

聊天背景使用仅在测试APK内提供的原生`ShowcaseActivity`，固定虚构对话用于公开展示；它不进入主包，也不实现候选、识别或AI响应。所有键盘、候选、助手及工具仍由实际蓝心IME渲染。图片中没有私人聊天、账号、Key或录音；本轮没有用模型生成内容填充面板。

| 文件 | 本轮实际场景 |
| --- | --- |
| `keyboard.png` | 新聊天录制宿主、Material原生键盘与自定义底栏 |
| `appearance.png` | App配色工作区，完整双强调色卡与Jelly键盘 |
| `assistant.png` | 新聊天宿主中的原生回复面板，未发送生成请求 |
| `writing-prompt.png` | 同一宿主上方的真实独立写作指令栏，未生成正文 |
| `continuous-words.png` | App连续加词弹窗，实际保存固定词“蓝心”“工作流”后拍摄 |
| `vocabulary-review.png` | 本地周期整理工作区的真实空状态和主动拓词入口，未联网 |
| `tablet-split.png` | 1920×1200、240dpi的大屏原生聊天宿主与分离键盘 |
| `clipboard.png` | 同一手机宿主的原生剪贴板，三条固定公共文字，无系统复制浮层 |
| `editor.png` | 同一宿主的原生扇形文字编辑面板 |
| `peripheral-card.png` | App外设卡片候选预览，固定`nihao`由真实Rime解码 |
| `tools.png` | 原生全部工具面板，替换旧教程截图 |

环境、实际检查和拍摄试验边界见[截图更新记录](../verification/promo-capture.md)。文件尺寸与SHA-256见[manifest.json](manifest.json)；原始PNG与发布图片逐字节一致。
