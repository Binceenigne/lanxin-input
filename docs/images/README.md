# README截图

所有图片均为真实Android App/原生输入法截图，使用固定测试文本。未使用HTML键盘或绘制的假候选；没有修改截图中的界面内容，也没有包含真实聊天、账号、Key或录音。

| 文件 | 来源 |
| --- | --- |
| `keyboard.png` | 本轮Android15 x86_64模拟器，实际App外观页和Material原生键盘，adb screencap |
| `assistant.png` | 本轮实际IME助手面板，专用测试输入框；未发送模型请求 |
| `clipboard.png` | 本轮实际App和原生剪贴板，三条固定测试文字；等待系统复制浮层消失后截屏 |
| `editor.png` | 本轮实际App和原生文字编辑盘 |
| `appearance.png` | [个人词库验收](../verification/vocabulary-studio.md)的实际配色页回放 |
| `continuous-words.png` | 同一验收的连续加词弹窗，固定词“蓝心”“工作流” |
| `vocabulary-review.png` | 同一验收的新增词预览和主动拓词入口，未联网 |
| `writing-prompt.png` | [助手工作流](../verification/assistant-workflows.md)的原生固定教程，展示独立写作指令栏；不是模型生成结果 |
| `tablet-split.png` | [会议布局验收](../verification/meeting-vue-app.md)的平板分离键盘，保留当时界面 |
| `peripheral-card.png` | [输入/外设修订](../verification/input-peripheral-repair.md)的真实外设预览，固定拼音测试 |
| `guided-demo.png` | [逐步教程说明验收](../verification/tutorial-step-guidance.md)的固定示例，展示真实步骤解释 |

历史截图用于展示相应功能，不声称每一张都来自本轮最新包。各图片的原始来源、大小与SHA-256记录于[manifest.json](manifest.json)。浏览器里的设置预览不具备原生键盘和权限能力，不作为这些图片的来源。
