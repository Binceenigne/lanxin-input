package me.djyx.modularime.core

/** Main-thread source acknowledgement, not decoder output. Never supplies candidates
 * or commits. Unknown operations form a barrier until their real native result. */
class PendingPreedit {
    private data class Edit(val stamp:SessionStamp,val op:Int,val value:Int)
    private var epoch=Long.MIN_VALUE
    private var base=EngineFrame()
    private var displayBase=EngineFrame()
    private val pending=ArrayDeque<Edit>()
    val isPending get()=pending.isNotEmpty()
    fun clear(){epoch=Long.MIN_VALUE;pending.clear();base=EngineFrame();displayBase=EngineFrame()}
    fun enqueue(stamp:SessionStamp,op:Int,value:Int,confirmed:EngineFrame){
        if(epoch!=stamp.epoch){clear();epoch=stamp.epoch;base=confirmed;displayBase=confirmed}
        pending.addLast(Edit(stamp,op,value))
    }
    fun acknowledge(stamp:SessionStamp,confirmed:EngineFrame){
        if(epoch!=stamp.epoch)return
        while(pending.firstOrNull()?.stamp?.revision?.let {it<=stamp.revision}==true)pending.removeFirst()
        base=confirmed
        if(!confirmed.displayDeferred)displayBase=confirmed
    }
    fun preview():EngineFrame? {
        if(pending.isEmpty())return null
        var raw=base.raw;var caret=base.rawCaret.coerceIn(0,raw.length);var known=true
        for(edit in pending)when(edit.op){
            0,5,6,10->Unit
            4->{raw="";caret=0;known=true}
            8->if(known)caret=edit.value.coerceIn(0,raw.length)
            1->if(known)when(edit.value){
                in 'a'.code..'z'.code,39->{raw=raw.substring(0,caret)+edit.value.toChar()+raw.substring(caret);caret++}
                0xff08->if(caret>0){raw=raw.removeRange(caret-1,caret);caret--}
                else->known=false
            }
            else->known=false
        }
        return if(!known)null else PreeditProjection.preview(displayBase,raw,caret)
    }
}
