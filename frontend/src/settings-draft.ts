export type SettingsTextDraft={value:string;nativeValue:string;focused:boolean;dirty:boolean}
export function createSettingsTextDraft(value:unknown):SettingsTextDraft {
 const text=String(value??'')
 return {value:text,nativeValue:text,focused:false,dirty:false}
}
export function changeSettingsTextDraft(draft:SettingsTextDraft,value:unknown){
 draft.value=String(value??'');draft.dirty=draft.value!==draft.nativeValue
}
export function syncSettingsTextDraft(draft:SettingsTextDraft,value:unknown){
 draft.nativeValue=String(value??'')
 if(draft.value===draft.nativeValue){draft.dirty=false;return}
 // Keep an unfinished edit while focus moves between fields as well.
 if(draft.dirty)return
 draft.value=draft.nativeValue;draft.dirty=false
}
export function focusSettingsTextDraft(draft:SettingsTextDraft,focused:boolean){draft.focused=focused}
export function acceptSettingsTextDraft(draft:SettingsTextDraft,value:unknown){
 draft.value=String(value??'');draft.nativeValue=draft.value;draft.dirty=false
}
