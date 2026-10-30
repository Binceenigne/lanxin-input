type EditingField = {tagName?:string;type?:string;disabled?:boolean;readOnly?:boolean;isContentEditable?:boolean}
/** Focus state only: never inspect the field's text, selection or key events. */
export function isTextEditingField(field:EditingField|null|undefined):boolean {
 if(!field||field.disabled||field.readOnly)return false
 return !!field.isContentEditable||field.tagName==='TEXTAREA'||(field.tagName==='INPUT'&&['text','search','email','url','tel','password','number'].includes(String(field.type)))
}
export function observeSettingsEditorFocus(document:Document,report:(editing:boolean)=>void):()=>void {
 let active=true,last:boolean|undefined
 function update(editing:boolean){if(active&&editing!==last){last=editing;report(editing)}}
 function focus(){update(isTextEditingField(document.activeElement as HTMLElement))}
 function leave(){queueMicrotask(focus)}
 function pointer(event:Event){
  const target=event.target as Element|null
  const field=target?.closest?.('input,textarea,[contenteditable]') as HTMLElement|null
  // Claim ownership before WebView's transient TYPE_NULL handoff is queued.
  if(isTextEditingField(field))update(true)
 }
 const changes=new MutationObserver(()=>{if(last&&!isTextEditingField(document.activeElement as HTMLElement))focus()})
 document.addEventListener('pointerdown',pointer,true)
 document.addEventListener('focusin',focus,true)
 document.addEventListener('focusout',leave,true)
 changes.observe(document.body,{childList:true,subtree:true})
 focus()
 return ()=>{active=false;changes.disconnect();document.removeEventListener('pointerdown',pointer,true);document.removeEventListener('focusin',focus,true);document.removeEventListener('focusout',leave,true)}
}
