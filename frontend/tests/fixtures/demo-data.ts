// Browser demo data only. These declarations never enter the Android entry point.
export const demoActions: Record<string, string> = {
  menu: '更多', clipboard: '剪贴板', emoji: '表情', edit: '文字编辑', voice: '离线语音', hide: '收起',
  layout: '输入方式', ink: '手写', ai: 'AI 补全', ai_mode: 'AI 输入模式', settings: '设置', theme: '主题', private: '私密',
  ime: '系统输入法', left: '光标左', right: '光标右', phrases: '常用语', resize: '键盘调节',
  haptics: '音效与振动', toolbar: '定制工具栏', night: '夜间模式',
}
const palettes = [
  ['blue','原色蓝','066cf7','0863e5','ffffff','9cc5ff','ffffff','ffd48b','247df7','539cff'],
  ['light','云白','f5f7fb','eef2f8','243347','6d7e94','1769d2','e47843','ffffff','d3deed'],
  ['mint','薄荷','e5f7f0','d6eee4','183930','567e6c','06765e','8757c5','f6fffb','a6d2bf'],
  ['lavender','蓝莓','f3f0ff','e6e1ff','292544','746a96','6556c5','dc607e','fdfaff','c8c2ee'],
  ['coral','珊瑚','fff0e8','ffdacb','3b231d','9b7160','d85232','7b56b8','fff8f3','f1b7a4'],
  ['cream','奶油','fff8e8','f8e6c8','3c3029','8b7860','af5a35','5b5ed6','fffefa','dbc4a1'],
  ['dark','极夜','171923','232636','f4f2ff','a4a7ba','b8a6ff','64d9c5','303548','454a60'],
  ['amber','黑曜','181b1f','26282d','f9f5eb','aaa69f','ffcb72','72c8e0','35363b','4f5056'],
]
export const colorKeys = ['canvas','candidate','label','muted','accent','accent2','fill','border']
export const demoThemes = palettes.map(([id, title, ...colors]) => ({
  id, title, colors: Object.fromEntries(colorKeys.map((key, index) => [key, `#${colors[index]}`])),
}))
export const ranges: Record<string, [number, number]> = {
  rowHeight:[40,76], keyboardWidth:[65,100], keyboardOffset:[0,100], keyFontSize:[14,25], radiusDp:[0,24],
  borderDp:[0,3], gapDp:[0,8], imageOpacity:[0,100], vibrationMs:[0,40], amplitude:[1,255],
  volume:[0,100], flickDp:[12,32], aiDelay:[200,2000], aiInlineDelay:[200,2000], aiSpellDelay:[200,3000], aiWriteVariants:[1,3], aiLength:[20,300], aiVariants:[1,3],
}
export const choices: Record<string, string[]> = {
  appTheme:['system','light','dark'], colorMode:['custom','system','light','dark'],
  theme:demoThemes.map(item => item.id), keyStyle:['bare','outline','filled'], bottomMode:['system','accessory'],
  vibrationPolicy:['follow_dnd','always'], mode:['ZH26','ZH9','EN26','NUMBERS','SYMBOLS'],
  aiThinking:['disabled','low','medium','high'],
}
