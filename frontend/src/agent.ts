export interface AgentTrace {id:string;name:string;status:string;summary:string}
export interface AgentCard {id:string;kind:string;title?:string;summary?:string;[key:string]:unknown}
export interface AgentTurn {id:string;prompt:string;text:string;thinking:string;status:string;traces:AgentTrace[];cards:AgentCard[]}
export interface AgentState {busy:boolean;revision:number;error:string;turns:AgentTurn[]}
export const emptyAgent:AgentState={busy:false,revision:0,error:'',turns:[]}
export const presentedAgentDemos=new Set<string>()
