# 主题、思考参数、上下文与本地词排序

基线：`ca5bab5`（上一版逐步演示及全部验证记录已保存）。分支：`codex/theme-provider-adapters`。本文件在开发检查点建立；最终设备、性能与APK信息待下方补齐。

## 实现

| 项目 | 本轮行为 |
| --- | --- |
| 万象主题 | 意向主导大面积有色背景/键面，灰阶与柔和要求保留；较深思考、8192总预算及有界思考响应；千问已确认型号使用严格八色Schema，其他模型按真实JSON/流式能力处理 |
| 思考参数 | 识别平台及模型，保留实际档位；高级格式使用固定文字逐档验证，成功才保存；未知模型跟随服务默认，不能把参数被接受当作推理质量证明 |
| 双侧上下文 | 停顿后异步读取前2048/后1024码点；完整小字段提供最多2048码点摘录；过期读取合并，结果和采用前重新核对两侧及位置 |
| 拼写与短语 | 文档上下文辅助理解，原始音节与读音验证继续优先；AI不进入本地候选首选 |
| FIM/Partial/Chat | 保持用户选择；真实FIM后缀接光标后文，Partial将右侧作为背景，Chat采用结构化资料；无自动协议回退 |
| 词频首选 | 取消前二固定保护，改为解码偏好与现有衰减权重竞争；弱记忆保持原生偏好，多次确认可升到首选；空格采用显示的真实对象 |

原生候选42dp、独立预编辑/AI预览、有序Rime提交、CommitController、逐App授权和敏感字段门禁保留。不增加按键/音频/输入历史或原始内容日志。API密钥只使用本机已有私有配置，未写入Git、截图或证据。

## 适配范围与依据

实现现有Chat Completions兼容协议内的参数适配，不新增原生Messages/Responses传输或重型SDK。已知官方地址与型号可自动匹配；私有部署ID或未知网关不能凭名字猜测，须主动选择对应格式并验证。旧腾讯混元签名接口及尚未确认的专属型号保持服务默认；不宣称所有服务均已真机连通。

| 家族/平台 | 参数依据 |
| --- | --- |
| OpenAI | [模型特定reasoning_effort与总输出预算](https://developers.openai.com/api/docs/guides/reasoning?api-mode=chat) |
| 百炼 | [Chat参数及平台内模型差异](https://help.aliyun.com/zh/model-studio/qwen-api-via-openai-chat-completions)、[结构化输出支持名单](https://help.aliyun.com/zh/model-studio/qwen-structured-output) |
| DeepSeek | [thinking开关与力度](https://api-docs.deepseek.com/guides/thinking_mode/) |
| 智谱 | [按GLM版本区分开关、固定思考与力度](https://docs.z.ai/api-reference/llm/chat-completion) |
| Kimi | [K3.1的力度字段](https://platform.kimi.com/docs/guide/use-reasoning-effort) |
| 方舟 | [型号与版本相关的思考参数](https://docs.volcengine.com/docs/ark/deep-thinking?lang=zh) |
| Gemini | [OpenAI兼容字段](https://ai.google.dev/gemini-api/docs/openai/)、[型号实际档位](https://ai.google.dev/gemini-api/docs/thinking) |
| OpenRouter | [reasoning统一对象](https://openrouter.ai/docs/guides/best-practices/reasoning-tokens) |
| Claude兼容 | [兼容层转换范围](https://platform.claude.com/docs/en/cli-sdks-libraries/libraries/openai-sdk)；原生Messages未接入 |
| xAI / Mistral | [xAI思考能力](https://docs.x.ai/developers/model-capabilities/text/reasoning)、[Mistral思考与分块内容](https://docs.mistral.ai/studio/conversations/reasoning) |
| 硅基流动 / MiniMax | [硅基Chat参数](https://docs.siliconflow.cn/docs/api/chat-completions-post)；MiniMax同时参考百炼官方Chat型号表 |
| 腾讯TokenHub | [HY系列及托管模型参数](https://cloud.tencent.com/document/product/1823/131208)、[推理参数说明](https://cloud.tencent.com/document/product/1823/135872)；旧混元接口不猜字段 |
| 百度千帆 | [不同模型的思考开关、预算与力度](https://cloud.baidu.com/doc/qianfan-docs/s/Wm95lyynv) |
| 阶跃 | [Chat返回与参数](https://platform.stepfun.ai/docs/en/api-reference/chat/chat-completion-create)、[思考档位](https://platform.stepfun.ai/docs/en/guides/developer/reasoning)；空finish_reason仅作中间帧，仍需实际stop |

参考了[LiteLLM](https://github.com/BerriAI/litellm)与[Cherry Studio的推理参数架构](https://github.com/CherryHQ/cherry-studio/blob/main/packages/provider-registry/docs/reasoning-control.md)的归一化思路，实际Kotlin请求字段以供应商文档为准；未复制其实现或引入运行时SDK。GitHub树接口抓取遇到断流/网络失败，不当作完成整库审查。

## 验证进度与失败迭代

- 292静态、175 core、163 App JVM、78前端通过；完整Vue构建通过。
- Android主包、测试包与双ABI构建任务通过；native未修改，复用已有原生编译结果。
- 首次Kotlin编译发现成员扩展函数引用不被接受，改为显式lambda；随后JVM一条旧预算断言修订为实际保留正文空间的预算，再次全部通过。
- 首轮设备专项125项，3条旧夹具依赖向未知模型发送通用思考字段，现改用明确的OpenAI兼容型号与对应总Token字段，待复验。新自造词与双侧上下文用例未出现失败。
- 真实百炼`qwen3.7-flash`仅使用预设主题意向，无宿主输入。早期JSON Object模式出现多出的第九色，严格解析拒绝；加入供应商已确认支持的Schema后，三种预设意向均得到完整八色及真实思考元数据，约43.5–47.6秒。此样本只证明本次请求/解析，不证明所有意向的审美或所有平台连通。
- 后续188项设备回归实际177通过、11显式条件跳过、0失败（包含原生教学专项）；保留此运行范围，不把跳过记作通过。交叉审查发现自有异步编辑器中“短语＋灰字”共存采纳会丢失，已补精确撤销/异步提交；新增三条竞态与实际WebView补全、提取边界等9项定向全部通过。最终回归与性能仍在继续。
- 同时修正拼写请求仍保留的160码点旧截断，统一2048码点；Partial的关闭思考与Token字段也按实际千问型号处理。新增平台及边界后，175 core/168 App JVM通过，完整Android构建与lint通过，0错误/152警告。初次lint发现测试注解误用RequiresApi，改为SdkSuppress后复验通过；另一次旧拼写长度断言随新上下文预算更新后通过。

## 重点实测

1. 用显式单引号逐字拼合一个自造词，重复确认几次，观察它从后位晋升首选；分别点按、空格确认，结果应一致。再测部分选词及后页候选。
2. 在文本中间放光标，输入补全应承接右侧文字；等待结果时修改右侧，旧建议不得出现或采用。短语联想和拼写建议也应结合段落内容。
3. 自定义服务、切换模型后检查实际思考选项；手动格式失败时保持原选择，不能改变Chat/FIM/Partial。固定思考型号应显示真实限制。
4. 万象主题试彩色、灰阶、柔和及深浅意向；生成等待期间预览保持，取消/改配置不能应用旧结果。较深思考等待比旧版更长。
5. 连续快速输入、长串未选词、删除及上屏后继续输入，检查跟手和候选清除；本轮没有降低解码频率。
