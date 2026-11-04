export interface AgentTrace {id:string;name:string;status:string;summary:string;durationMs?:number}
export interface AgentCard {id:string;kind:string;title?:string;summary?:string;[key:string]:unknown}
export interface AgentPart {id:string;type:'text'|'tool';text?:string;thinking?:string;trace?:AgentTrace;card?:AgentCard}
export interface AgentTurn {id:string;prompt:string;text:string;thinking:string;status:string;traces:AgentTrace[];cards:AgentCard[];parts?:AgentPart[]}
export interface AgentState {busy:boolean;revision:number;error:string;turns:AgentTurn[]}
export const emptyAgent:AgentState={busy:false,revision:0,error:'',turns:[]}
export const presentedAgentDemos=new Set<string>()
export const formToolNames={read_form:'读取表单',fill_form_field:'填写表单'}
export function agentParts(turn:AgentTurn):AgentPart[]{return turn.parts??[{id:turn.id+':text',type:'text',text:turn.text,thinking:turn.thinking},...turn.traces.map(trace=>({id:trace.id,type:'tool' as const,trace})),...turn.cards.map(card=>({id:card.id,type:'tool' as const,card}))]}
export const agentToolNames:Record<string,string>={...formToolNames,web_search:'搜索网络',add_words:'写入词库',search_settings:'查找设置',set_setting:'调整设置',configure_toolbar:'调整工具栏',open_keyboard_tool:'打开键盘调节',read_input:'读取输入框',replace_input:'替换文字',move_cursor:'移动光标',show_demo:'打开演示',design_theme:'设计配色',configure_model:'模型配置',write_input:'写入输入框',open_settings:'设置入口',read_screen:'读取屏幕'}
