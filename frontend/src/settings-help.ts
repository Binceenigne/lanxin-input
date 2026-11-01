export const entryDemos:Readonly<Record<string,string>>={
 ai:'all',enhancement:'gestures',demos:'all',completion:'completion',prediction:'inline',spelling:'spell',assistant:'panel',reply:'reply',write:'write',proofread:'proofread',translate:'translate',keywords:'text_keyword',
}
export const entryDetails:Readonly<Record<string,string>>={
 'input-method':'这里直接查看 Android 的启用和当前选择状态，也可打开系统设置。已完成引导后无需重新走设置流程。',
 models:'所有词库、语法、语音和中英文手写都是首次引导的必需资源。只有实际下载时显示总进度，检查和准备阶段显示真实状态。',
 vocabulary:'个人词库统一管理自造词、手动词、AI拓展词与常用片段；外部Rime词库可单独预览、删除。周期只提醒，主动开始整理才向已配置服务发送词语汇总。',
 toolbar:'进入真实键盘的工具编辑页。底栏中央启用触摸板时只能保留两端工具，冲突修改会先说明影响。',
 hardware:'条形与卡片各自保存候选数量、字号、行高、宽度、圆角和音节参数。音节显示长度只截短可见内容，完整输入保留。屏幕键盘的音节位置独立保存。',
 service:'地址、模型 ID 与密钥默认留空。默认使用 Chat，选择 FIM 后自动寻找并验证可用地址；百炼前缀续写可单独选择。成功才保存，失败保留原选项。',
 speech:'默认本地识别。千问实时云语音只在明确百炼地址上主动验证，成功才切换；失败不改当前语音方式。本地随时可回，缺少本地模型会如实提示。云语音实际录音仍须联网与应用授权，自动表情默认关闭。',
 authorization:'勾选本机应用只授予该应用许可，不自动开启云端总授权。默认场景决定 AI 键进入哪个面板；隐私排除优先于授权。',
 privacy:'私密输入会停止学习并阻止云端请求。排除应用只在本机保存，密码、数字和禁止学习等敏感字段始终受保护。',
 backup:'备份按分组选择，导入前检查内容。API 密钥不进入备份，也不会回传页面。',
}
export const entrySteps:Readonly<Record<string,string[]>>={
 'input-method':['查看系统启用状态。','进入系统启用蓝心。','在系统选择器切换到蓝心。'],
 models:['同意后准备全部模型。','下载、检查与准备状态分别显示。','首次引导等待全部校验就绪。'],
 vocabulary:['输入词语，回车后继续添加。','按来源查看个人词与外部词库。','预览周期高频与新词，主动整理拓展。'],
 toolbar:['进入真实键盘工具编辑页。','添加、移除或拖动排序。','底栏中央触摸板与中间工具互斥。'],
 hardware:['选择条形或卡片布局。','分别调整候选与菜单音节参数。','屏幕键盘音节位置单独保存。'],
 service:['填写 HTTPS 服务地址和模型 ID。','粘贴密钥，保存并测试 Chat 连接。','选择 FIM 后自动检测常用地址，验证成功才启用。'],
 speech:['选择本地可直接返回，不联网。','点选千问云语音只做零音频检测，成功才保存。','已验证云语音可选择自动表情；默认关闭，示例不是真实识别结果。'],
 authorization:['搜索本机应用并勾选。','选择该应用的默认 AI 场景。','取消勾选可撤销授权，隐私排除始终优先。'],
 privacy:['按需开启私密输入。','勾选不学习、不联网的应用。','备份后再清理对应本机记录。'],
 backup:['选择需要导出或恢复的分组。','确认导入内容后再应用。','密钥始终不进入备份。'],
}
