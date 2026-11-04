import {appDemoFeatures,type AppDemoFeature} from './app-demos.ts'
export const demoFeatures = ['completion','spell','inline','panel','gestures','reply','write','proofread','translate','default_action','ai_stop','ai_input','text_keyword','voice_wake','space_voice','space_select','bottom_select','edge_repeat','flick','delete_preedit','delete_all','handwriting','all'] as const
export type DemoFeature = typeof demoFeatures[number]
export type DemoId = DemoFeature | AppDemoFeature
export type DemoGroup = '输入与建议' | '主动 AI' | '快捷手势'
export interface DemoDefinition {
 id: DemoId; title: string; group: DemoGroup; icon: string
 before: string; after: string; steps: string[]; controls: string[]
}
const definitions: DemoDefinition[] = [
 {id:'completion',title:'输入补全',group:'输入与建议',icon:'pen',before:'今天想去',after:'湖边走走，看看风景。',steps:['已有文字后，输入补全可以给出灰色续写。','点铅笔采用；长按刷新，退格舍弃。','组合文本属于输入框内容；独立预览在点按采用时才写入。'],controls:['铅笔键采用','长按刷新','退格舍弃','组合文本与独立预览']},
 {id:'spell',title:'拼写建议',group:'输入与建议',icon:'sparkles',before:'qian hou duan lian tiao',after:'前后端联调',steps:['输入拼音或手写，停顿后查看右上角带星建议。','当前音节是主要参考，领域关键词帮助消歧。','点建议才采用；继续输入取消旧建议，本地候选栏保持独立。'],controls:['音节后显示建议','点按采用','继续输入取消']},
 {id:'inline',title:'智能联想',group:'输入与建议',icon:'text',before:'今天想去',after:'公园散步',steps:['先输入或选词，把文字真正上屏。','停顿后，右上角可以出现下一小段建议。','点按采用；聚焦输入框或接受输入补全不会触发联想。'],controls:['上屏后触发','点按采用','继续输入取消']},
 {id:'panel',title:'AI 键与面板',group:'主动 AI',icon:'wand',before:'从键盘菜单进入 AI',after:'回复 · 写作 · 润色 · 翻译',steps:['点菜单打开工具；长按菜单执行 AI 默认动作。','AI 键按当前应用场景打开回复或写作；四个标签可以切换。','面板含返回和设置入口。演示只展示设置去向，保留在本 App 测试框。'],controls:['菜单点按','菜单长按','AI 键','四个场景标签','返回键','设置入口']},
 {id:'reply',title:'AI 回复',group:'主动 AI',icon:'chat',before:'对方：周末一起去走走吗？',after:'好呀，我们约个时间。',steps:['点截屏回复；每条要求与思考深度在回复设置中独立配置。','生成结果先展示，点一条才采用；发送仍由你决定。','演示展示截图入口与预设错误重试，不启动截图或网络请求。'],controls:['回复标签','截屏回复','回复结果采用','错误重试']},
 {id:'write',title:'AI 写作',group:'主动 AI',icon:'pen',before:'写一段简短的周末邀约',after:'周末一起去湖边走走吧。',steps:['工具栏上方输入独立指令，左侧选择思考深度，原输入框光标保留。','右侧铅笔发送、回车换行；一次生成一份正文，可直接输入或先预览。','演示两种输出位置，以明确预设片段操作原生控件，不联网。'],controls:['写作指令栏','思考深度选择','原光标保留','预览后采用','直接逐段输入']},
 {id:'proofread',title:'AI 润色',group:'主动 AI',icon:'sparkles',before:'明天下午我们讨论下这个事情',after:'我们明天下午一起讨论这件事。',steps:['先有已上屏文字，在网格里选择润色情景。','选区优先，否则处理全文；可先预览或流式替换，在设置中选择。','情景可编辑、排序，第一项是 AI 键默认；自动拼写建议独立设置。'],controls:['润色情景网格','第一项默认情景','预览润色结果','点选替换']},
 {id:'translate',title:'AI 翻译',group:'主动 AI',icon:'translate',before:'周末一起去散步。',after:'Let’s go for a walk this weekend.',steps:['点选目标语言后直接翻译选文或全文；长按排序，首格为默认。','快捷翻译左侧选语言、右侧铅笔发送；回车只换行。','演示中固定译文逐段追加到原光标，不联网，也不改真实语言设置。'],controls:['翻译语言网格','思考锁定与直接替换','快捷翻译指令栏','目标语言选择','原光标逐段输入']},
 {id:'default_action',title:'AI 默认动作',group:'主动 AI',icon:'lightning',before:'点按打开工具，长按执行默认动作',after:'按应用场景进入主动 AI',steps:['菜单点按打开工具，长按执行 AI 默认动作。','面板内的默认动作入口可以选择回复、写作、润色或翻译。','应用场景与授权分别保存，默认动作不绕过隐私门禁。'],controls:['菜单长按默认动作','面板默认动作按钮','默认动作选择']},
 {id:'ai_stop',title:'停止与返回',group:'主动 AI',icon:'stop',before:'生成中，也可以随时停下',after:'停止后保留已经写入的文字',steps:['生成中点停止，后续内容不再继续写入。','返回键关闭当前面板；设置按钮进入对应设置。','演示只在隔离测试框中播放预设过程，不发起真实生成。'],controls:['停止按钮','停止后保留文字','返回按钮','设置按钮']},
 {id:'ai_input',title:'输入补全开关',group:'主动 AI',icon:'wand',before:'在工具栏开启灰色续写',after:'笔形回车采用，也可以随时关闭',steps:['输入补全工具按钮是开关，不是主动写作的指令入口。','开启后显示灰色建议，点笔形回车才采用；各预览模式的正文归属见输入补全。','演示开关和采用操作，固定示例不请求服务，也不改变真实保存的开关。'],controls:['输入补全开关','按钮开启状态','笔形回车采用','再次关闭']},
 {id:'text_keyword',title:'文字关键词入口',group:'主动 AI',icon:'key',before:'输入“小蓝”或已启用的唤醒词',after:'点带星的候选入口，执行指定动作',steps:['拼音或手写命中启用的规则时，候选首位显示带星入口。','必须点按才进入对应动作；普通文字候选保持独立。','领域关键词只是用词参考，与唤醒词规则分别设置。'],controls:['拼音关键词入口','手写关键词入口','带星候选点按','规则动作分流']},
 {id:'voice_wake',title:'语音“小蓝 / 小兰”',group:'主动 AI',icon:'mic',before:'主动录音开头说“小蓝”或“小兰”',after:'留在语音页等待，正文实时写入输入框',steps:['需要主动开始语音，不在后台持续监听。','开头的“小蓝 / 小兰”唤醒通用助手，可写作、解释或交流；指令不写入聊天正文。','演示使用已标示的预设指令，不打开麦克风，也不伪造识别结果。'],controls:['主动语音入口','名字开头分流','同页思考与实时写入','停止保留正文']},
 {id:'gestures',title:'光标与文字编辑',group:'快捷手势',icon:'hand',before:'先定位光标，再调整选区',after:'跟手移动 · 编辑按钮 · 扇形操作',steps:['触摸板内小幅拖动，光标跟随手指。','文字编辑区提供光标、选择和编辑操作；按你的设置使用触摸板或扇形。','外圈持续移动默认关闭，底栏选择与空格双击选择可单独查看。'],controls:['光标跟手拖动','文字编辑触摸板','编辑按钮','扇形编辑操作']},
 {id:'space_voice',title:'按住空格语音',group:'快捷手势',icon:'mic',before:'按住空格，再松手完成',after:'上滑后松手可以取消',steps:['按住空格达到等待时间后进入主动语音。','松手完成；上滑到取消方向后松手则取消。','演示只播放原生手势与录音控件的预设状态，不录音、不产生识别文字。'],controls:['空格按住','松手完成','上滑取消']},
 {id:'space_select',title:'空格双击选择',group:'快捷手势',icon:'hand',before:'快速双击空格，再拖动',after:'扩展选区，不留下自有的多余空格',steps:['快速双击空格后继续滑动，进入文字选择。','拖动调整选区端点，松手完成这次手势。','仅撤回本次手势明确产生的空格，不删除已有正文。'],controls:['空格双击','拖动选区','松手结束','自有空格撤回']},
 {id:'bottom_select',title:'底栏按住选择',group:'快捷手势',icon:'hand',before:'在底栏触摸板按住不动 400 毫秒',after:'再拖动选区端点',steps:['先将触摸板放在自定义底栏中央，中央只保留触摸板。','按住不动 400 毫秒，进入选择后再拖动端点。','等待时移动或离开区域会取消按住判断；普通拖动仍然跟手。'],controls:['底栏光标拖动','静止按住 400 毫秒','选择端点拖动','离开区域取消等待']},
 {id:'edge_repeat',title:'外圈持续移动',group:'快捷手势',icon:'resize',before:'普通范围跟手，外圈才连续移动',after:'推入外圈启动，回到内圈停止',steps:['这项功能默认关闭，关闭时拖动只跟随手指。','开启后，推入接近可用空间边缘的外圈才持续移动。','进入或退出外圈有一次轻振；回到内圈或松手停止重复。'],controls:['默认关闭','外圈重复移动','进入与退出轻振','返回内圈停止']},
 {id:'flick',title:'上滑与长按副字符',group:'快捷手势',icon:'arrow-up',before:'字母键上方，也有数字和标点',after:'上滑输入副字符，长按查看提示',steps:['从按下位置向上滑过阈值，输入该键上方的副字符。','长按可以查看副字符提示。','阈值较小时更容易误触，可在外观按键设置中调整。'],controls:['按键上滑','副字符输入','长按副字符提示','滑动阈值']},
 {id:'delete_preedit',title:'左滑清除拼音',group:'快捷手势',icon:'backspace',before:'当前还有未确认的拼音',after:'从退格键向左滑，一次清除',steps:['先输入一段尚未确认的拼音。','从退格键向左滑，清除当前拼音。','已经上屏的正文不属于这次清除范围。'],controls:['退格左滑','清除未确认拼音','保留已上屏正文']},
 {id:'delete_all',title:'快速双滑清除正文',group:'快捷手势',icon:'trash',before:'两次快速左滑退格',after:'只在普通可回读文字字段清除',steps:['这是高影响操作，默认关闭。','开启后，两次快速左滑退格尝试清除当前可回读文字。','受宿主回读范围和隐私门禁限制；演示只清除本 App 测试框。'],controls:['退格快速双滑','普通文字范围检查','清除测试框正文']},
 {id:'handwriting',title:'全局手写',group:'快捷手势',icon:'pen',before:'在字母区快速连贯书写',after:'进入临时手写，识别后回到键盘',steps:['启用后，在字母区快速连贯书写，可以临时进入手写。','演示播放真实笔迹路径；模型就绪时才调用本机识别。','模型未就绪会明确提示，不会展示示例识别候选。'],controls:['字母区手写进入','真实笔迹路径','本机模型识别','临时手写退出']},
 {id:'domain_keywords',title:'领域关键词整理与采用',group:'主动 AI',icon:'key',before:'从示例词条整理用词参考',after:'先看预设建议，再采用和编辑',steps:['真实整理只使用已保存词库，需单独满足 AI 授权；不会读取当前输入框。','本地教学展示固定示例词条与建议，不请求服务，也不读取你的词库。','演示点按采用并继续编辑；只更新教学里的关键词框。'],controls:['查看示例词条','展示预设建议','采用到预设关键词','继续编辑']},
 {id:'theme_generate',title:'万象主题生成与应用',group:'主动 AI',icon:'palette',before:'意象 → 生成 → 预览微调',after:'先看配色，再应用到键盘',steps:['真实生成需要配置并授权模型服务；没有授权时不会请求。','本地教学用固定配色说明意象、生成与预览步骤，不代表服务返回。','自动微调颜色和名称，再应用到教学预览；真实主题与键盘保持原样。'],controls:['填写意象','展示预设配色','预览八色','微调与命名','应用到预设预览']},
 {id:'all',title:'全部功能演示',group:'主动 AI',icon:'play',before:'从输入建议，到主动 AI 与快捷手势',after:'App 自动逐项播放，可以随时停止',steps:['先播放屏幕按键、AI 面板和触摸手势，再播放领域关键词与万象主题的本地预设流程。','AI 文字明确标为预设；不联网、不录音、不截图。','仅在本 App 测试框与教学控件中操作，停止或离开后退出演示。'],controls:['输入与建议','主动 AI 按钮与场景','文字编辑与快捷手势','领域关键词整理与采用','万象主题预览微调与应用']},
]
export const demoCatalog = definitions as readonly DemoDefinition[]
const catalogById = Object.fromEntries(demoCatalog.map(item=>[item.id,item])) as Record<DemoId,DemoDefinition>
const aliases: Record<string, DemoFeature> = {spelling:'spell',prediction:'inline',assistant:'panel',ghost:'completion',wake:'text_keyword'}
export function demoFeature(value: unknown): DemoId {
 const id=String(value??'')
 if(appDemoFeatures.includes(id as AppDemoFeature))return id as AppDemoFeature
 return demoFeatures.includes(id as DemoFeature)?id as DemoFeature:aliases[id]??'completion'
}
export function demoDefinition(value: unknown): DemoDefinition { return catalogById[demoFeature(value)] }

/** Settings route to the same native script as the corresponding on-keyboard action. */
export const settingDemos: Readonly<Record<string,DemoId>> = {
 aiInputMode:'completion',aiPreviewMode:'completion',aiDelay:'completion',aiLength:'completion',aiCompletionThinking:'completion',
 aiProofread:'spell',aiSpellDelay:'spell',aiSpellingThinking:'spell',aiInline:'inline',aiInlineDelay:'inline',aiAssociationThinking:'inline',
 aiWriteVariants:'write',aiThinking:'write',aiVariants:'reply',aiReplyProfiles:'reply',aiWriteThinking:'write',aiWriteOutput:'write',
 aiPolishScenes:'proofread',aiPolishOutput:'proofread',aiTranslateLanguage:'translate',aiTranslateThinking:'translate',aiTranslateOutput:'translate',aiWake:'text_keyword',aiWakeRules:'text_keyword',
 aiKeywords:'domain_keywords',aiKeywordReview:'domain_keywords',backgroundPaletteEnabled:'theme_generate',
 spaceTouchpad:'gestures',touchpadLocation:'gestures',touchpadMode:'gestures',touchpadEdgeRepeat:'edge_repeat',
 spaceDoubleSwipeSelect:'space_select',editTouchpad:'gestures',spaceHoldVoice:'space_voice',
 swipeDeletePreedit:'delete_preedit',doubleSwipeDeleteAll:'delete_all',globalHandwriting:'handwriting',
 flick:'flick',flickDp:'flick',flickMap:'flick',longPressHints:'flick',
}
export function settingDemo(name: string): DemoId | undefined { return settingDemos[name] }
