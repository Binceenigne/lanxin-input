import { onBeforeUnmount } from 'vue'

/** A moving touch scrolls; only a stationary hold opens the destructive action sheet. */
export function useVocabularyPress(){
 let timer:ReturnType<typeof setTimeout>|undefined,start:{x:number;y:number}|undefined,suppressedUntil=0
 function cancel(){clearTimeout(timer);timer=undefined;start=undefined}
 function begin(event:PointerEvent,open:()=>void){cancel();if(event.button!==0)return;start={x:event.clientX,y:event.clientY};timer=setTimeout(()=>{timer=undefined;suppressedUntil=Date.now()+700;open()},500)}
 function move(event:PointerEvent){if(start&&Math.hypot(event.clientX-start.x,event.clientY-start.y)>10)cancel()}
 function clickAllowed(){return Date.now()>suppressedUntil}
 onBeforeUnmount(cancel)
 return {begin,move,cancel,clickAllowed}
}
