export type HardwareLayout = 'strip' | 'card'
export type HardwareField = 'Candidates' | 'FontSize' | 'PreeditSize' | 'RowHeight' | 'MaxWidth' | 'Radius' | 'MaxLength' | 'PreeditLocation'
export const hardwareDefaults = {
  hardwareIdleIndicator:'always', hardwareEnglishWordMode:false, hardwareLocalApps:'com.termux\ncom.termux.x11', hardwarePassthroughApps:'',
  hardwareLayout:'strip', screenPreeditLocation:'menu',
  hardwareStripCandidates:7, hardwareStripFontSize:16, hardwareStripPreeditSize:16,
  hardwareStripRowHeight:40, hardwareStripMaxWidth:480, hardwareStripRadius:8,
  hardwareStripMaxLength:60, hardwareStripPreeditLocation:'host',
  hardwareCardCandidates:5, hardwareCardFontSize:18, hardwareCardPreeditSize:18,
  hardwareCardRowHeight:44, hardwareCardMaxWidth:360, hardwareCardRadius:12,
  hardwareCardMaxLength:40, hardwareCardPreeditLocation:'menu',
} as const
export const hardwareRanges = {
  Candidates:[1,9], FontSize:[12,28], PreeditSize:[12,28], RowHeight:[28,64],
  MaxWidth:[240,960], Radius:[0,24], MaxLength:[8,120],
} as const
export function hardwareLayout(value:unknown):HardwareLayout {return value==='card'?'card':'strip'}
export function hardwareKey(layout:HardwareLayout,field:HardwareField){return `hardware${layout==='card'?'Card':'Strip'}${field}`}
