package me.djyx.modularime.ime
import android.icu.text.BreakIterator
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.ExtractedTextRequest
import java.util.Locale

/** The only component that writes to the host editor. */
class CommitController(private val connection:()->InputConnection?) {
    private var selectionAnchor:Int?=null
    private var selectionHead:Int?=null
    private val ownSelections=mutableSetOf<Pair<Int,Int>>()
    fun selectionMode(enabled:Boolean){
        selectionAnchor=null;selectionHead=null;ownSelections.clear()
        if(enabled){connection()?.getExtractedText(ExtractedTextRequest(),0)?.let {selectionAnchor=it.startOffset+it.selectionStart;selectionHead=it.startOffset+it.selectionEnd}}
    }
    fun selectionChanged(start:Int,end:Int){
        if(ownSelections.remove(start to end))return
        if(selectionAnchor!=null && (start!=selectionAnchor || end!=selectionHead)){selectionAnchor=start;selectionHead=end}
    }
    fun move(code:Int,select:Boolean=false){
        val c=connection()?:return
        val value=c.getExtractedText(ExtractedTextRequest(),0)
        if(value==null || value.text==null){key(code,select);return}
        val text=value.text.toString();val offset=value.startOffset
        val start=value.selectionStart.coerceIn(0,text.length);val end=value.selectionEnd.coerceIn(0,text.length)
        if(select && selectionAnchor==null){selectionAnchor=offset+start;selectionHead=offset+end}
        val position=if(select)((selectionHead?:offset+end)-offset).coerceIn(0,text.length)else end
        val breaks=BreakIterator.getCharacterInstance(Locale.ROOT).apply {setText(text)}
        val next=when(code){
            KeyEvent.KEYCODE_DPAD_LEFT->if(!select&&start!=end)minOf(start,end)else breaks.preceding(position).let {if(it<0)0 else it}
            KeyEvent.KEYCODE_DPAD_RIGHT->if(!select&&start!=end)maxOf(start,end)else breaks.following(position).let {if(it<0)text.length else it}
            else->{
                val lineStart=if(position==0)0 else text.lastIndexOf('\n',position-1)+1
                val column=position-lineStart
                if(code==KeyEvent.KEYCODE_DPAD_UP){
                    if(lineStart==0)0 else {val previousEnd=lineStart-1;val previousStart=if(previousEnd==0)0 else text.lastIndexOf('\n',previousEnd-1)+1;minOf(previousStart+column,previousEnd)}
                }else{val lineEnd=text.indexOf('\n',position);if(lineEnd<0)text.length else {val followingEnd=text.indexOf('\n',lineEnd+1).let {if(it<0)text.length else it};minOf(lineEnd+1+column,followingEnd)}}
            }
        }
        val head=offset+next;val anchor=if(select)selectionAnchor?:head else head
        if(ownSelections.size>=32)ownSelections.clear()
        ownSelections.add(anchor to head)
        if(c.setSelection(anchor,head)){selectionHead=head}else key(code,select)
    }
    var composing="";private set
    fun compose(text:String){val c=connection()?:return;if(text==composing)return
        if(text.isEmpty()){if(composing.isNotEmpty())c.setComposingText("",1);c.finishComposingText()}else c.setComposingText(text,1);composing=text
    }
    fun commit(text:String){commitChecked(text)}
    /** Keep large clipboard entries intact without a single oversized Binder transaction. */
    fun commitChecked(text:String):Boolean {
        if(text.isEmpty())return true
        val c=connection()?:return false
        c.beginBatchEdit()
        try {
            var from=0
            while(from<text.length){
                if(connection()!==c)return false
                var end=minOf(from+8192,text.length)
                if(end<text.length&&Character.isHighSurrogate(text[end-1]))end--
                if(!c.commitText(text.substring(from,end),1))return false
                composing="";from=end
            }
            return true
        }finally {c.endBatchEdit()}
    }
    fun finish(){if(hasGhost){discardGhost();return};connection()?.finishComposingText();composing=""}
    fun forget(){composing="";ghostState=null;selectionMode(false)}
    fun delete(){val c=connection()?:return
        val selected=c.getSelectedText(0)
        if(!selected.isNullOrEmpty()){c.commitText("",1);return}
        val before=c.getTextBeforeCursor(128,0)?.toString().orEmpty()
        if(before.isNotEmpty()) {
            val iterator=BreakIterator.getCharacterInstance(Locale.ROOT);iterator.setText(before)
            val start=iterator.preceding(before.length)
            val count=if(start>=0)before.length-start else Character.charCount(before.codePointBefore(before.length))
            c.deleteSurroundingText(count,0)
        }else {c.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DEL));c.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DEL))}
    }
    fun key(code:Int,select:Boolean=false){val c=connection()?:return;val meta=if(select)KeyEvent.META_SHIFT_ON else 0;c.sendKeyEvent(KeyEvent(0,0,KeyEvent.ACTION_DOWN,code,0,meta));c.sendKeyEvent(KeyEvent(0,0,KeyEvent.ACTION_UP,code,0,meta))}
    fun menu(id:Int)=connection()?.performContextMenuAction(id)?:false
    fun pair(open:String,close:String){val c=connection()?:return;c.beginBatchEdit();try {commit(open+close);key(KeyEvent.KEYCODE_DPAD_LEFT)}finally{c.endBatchEdit()}}
    fun enter(info:EditorInfo?) {
        val c=connection()?:return
        val action=info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)?:EditorInfo.IME_ACTION_NONE
        if(info!=null && (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION)==0 && action!=EditorInfo.IME_ACTION_NONE && action!=EditorInfo.IME_ACTION_UNSPECIFIED) {
            if(!c.performEditorAction(if(info.actionId!=0)info.actionId else action))c.commitText("\n",1)
        }else c.commitText("\n",1)
    }
    private data class Ghost(val owner:InputConnection,val start:Int,val text:String)
    private data class Snapshot(val text:String,val offset:Int,val start:Int,val end:Int) {
        val absoluteStart get()=offset+start
        val absoluteEnd get()=offset+end
        fun rangeMatches(first:Int,last:Int,expected:String):Boolean {
            val relative=first-offset
            return relative>=0 && last>=first && last-offset<=text.length &&
                text.substring(relative,last-offset)==expected
        }
    }
    private var ghostState:Ghost?=null
    val hasGhost get()=ghostState!=null
    private fun snapshot(c:InputConnection):Snapshot? {
        val value=c.getExtractedText(ExtractedTextRequest(),0)?:return null
        val text=value.text?.toString()?:return null
        if(value.startOffset<0 || value.startOffset.toLong()+text.length>Int.MAX_VALUE ||
            value.selectionStart !in 0..text.length || value.selectionEnd !in 0..text.length)return null
        return Snapshot(text,value.startOffset,value.selectionStart,value.selectionEnd)
    }
    private fun replacementObserved(before:Snapshot,after:Snapshot?,first:Int,last:Int,replacement:String):Boolean =
        after!=null && after.offset==before.offset &&
            after.text==before.text.replaceRange(first-before.offset,last-before.offset,replacement) &&
            after.absoluteStart==first+replacement.length && after.absoluteEnd==first+replacement.length
    private fun matchesGhost(value:Snapshot,state:Ghost,requireCaret:Boolean)=
        value.rangeMatches(state.start,state.start+state.text.length,state.text) &&
            (!requireCaret || value.absoluteStart==state.start+state.text.length && value.absoluteEnd==state.start+state.text.length)
    private fun clearGhost(state:Ghost){
        if(ghostState===state)ghostState=null
        if(composing==state.text)composing=""
    }
    /** A reversible host preview; the model never owns any text outside this exact range. */
    fun ghost(text:String,color:Int):Boolean {
        if(text.isEmpty() || (composing.isNotEmpty()&&!hasGhost))return false
        val c=connection()?:return false
        val previous=ghostState
        if(previous!=null && previous.owner!==c)return false
        val value=snapshot(c)?:return false
        if(value.start!=value.end)return false
        if(previous!=null && !matchesGhost(value,previous,true))return false
        val start=previous?.start?:value.absoluteEnd
        if(start.toLong()+text.length>Int.MAX_VALUE)return false
        val styled=android.text.SpannableString(text).apply {setSpan(android.text.style.ForegroundColorSpan(color),0,length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)}
        val last=start+(previous?.text?.length?:0)
        c.beginBatchEdit()
        try {
            // Remote InputConnection booleans acknowledge dispatch, not the host's result.
            // Select and read back the old range even if the host already ended composition.
            if(previous!=null){
                if(!c.finishComposingText() || !c.setSelection(start,last))return false
                val selected=snapshot(c)?:return false
                if(selected.absoluteStart!=start || selected.absoluteEnd!=last || !matchesGhost(selected,previous,false))return false
            }
            if(!c.setComposingText(styled,1))return false
            val next=Ghost(c,start,text)
            ghostState=next;composing=text
            val after=snapshot(c)
            if(!replacementObserved(value,after,start,last,text)){
                if(after!=null && !matchesGhost(after,next,false)){
                    ghostState=previous;composing=previous?.text.orEmpty()
                }
                return false
            }
            return true
        }finally{c.endBatchEdit()}
    }
    fun acceptGhost():Boolean {
        val state=ghostState?:return false
        val c=connection()
        if(c!==state.owner){clearGhost(state);return false}
        val value=snapshot(c)?:return false
        if(!matchesGhost(value,state,true))return false
        if(!c.finishComposingText())return false
        val after=snapshot(c)?:return false
        if(!matchesGhost(after,state,true))return false
        clearGhost(state);return true
    }
    fun discardGhost():Boolean {
        val state=ghostState?:return true
        val c=connection()
        // onStartInput can already expose the new editor before an old cancellation arrives.
        if(c!==state.owner){clearGhost(state);return false}
        val value=snapshot(c)?:return false
        if(!matchesGhost(value,state,false)){clearGhost(state);return false}
        val last=state.start+state.text.length
        fun adjusted(position:Int)=if(position<=state.start)position else if(position>=last)position-state.text.length else state.start
        c.beginBatchEdit()
        try {
            if(!c.finishComposingText())return false
            if(!c.setSelection(state.start,last))return false
            val selected=snapshot(c)?:return false
            if(selected.absoluteStart!=state.start || selected.absoluteEnd!=last ||
                !matchesGhost(selected,state,false) || c.getSelectedText(0)?.toString()!=state.text)return false
            if(!c.commitText("",1)) {
                c.setSelection(value.absoluteStart,value.absoluteEnd)
                return false
            }
            if(!replacementObserved(selected,snapshot(c),state.start,last,"")){
                c.setSelection(value.absoluteStart,value.absoluteEnd)
                return false
            }
            clearGhost(state)
            c.setSelection(adjusted(value.absoluteStart),adjusted(value.absoluteEnd))
            return true
        }finally{c.endBatchEdit()}
    }
    fun replaceTail(expected:String,replacement:String):Boolean {
        val c=connection()?:return false
        if(expected.isEmpty() || hasGhost)return false
        val value=snapshot(c)?:return false
        val last=value.absoluteEnd;val first=last-expected.length
        if(value.start!=value.end || !value.rangeMatches(first,last,expected))return false
        c.beginBatchEdit()
        try {
            if(!c.finishComposingText())return false
            composing=""
            val current=snapshot(c)?:return false
            if(current.absoluteStart!=last || current.absoluteEnd!=last || !current.rangeMatches(first,last,expected))return false
            if(!c.setSelection(first,last))return false
            val selected=snapshot(c)?:return false
            if(selected.absoluteStart!=first || selected.absoluteEnd!=last ||
                !selected.rangeMatches(first,last,expected) || c.getSelectedText(0)?.toString()!=expected)return false
            // One replacement operation keeps the original intact when the host refuses it.
            val committed=c.commitText(replacement,1)
            val observed=committed && replacementObserved(selected,snapshot(c),first,last,replacement)
            if(!observed)c.setSelection(last,last)
            return observed
        }finally{c.endBatchEdit()}
    }
    fun selected():String=connection()?.getSelectedText(0)?.toString().orEmpty()
    fun replaceSelected(expected:String,replacement:String):Boolean {
        val c=connection()?:return false
        if(expected.isEmpty() || hasGhost || c.getSelectedText(0)?.toString()!=expected)return false
        val value=snapshot(c)?:return false
        val first=minOf(value.absoluteStart,value.absoluteEnd);val last=maxOf(value.absoluteStart,value.absoluteEnd)
        if(!value.rangeMatches(first,last,expected))return false
        c.beginBatchEdit()
        try {
            if(!c.finishComposingText())return false
            composing=""
            val current=snapshot(c)?:return false
            if(current.absoluteStart!=value.absoluteStart || current.absoluteEnd!=value.absoluteEnd ||
                !current.rangeMatches(first,last,expected) || c.getSelectedText(0)?.toString()!=expected)return false
            return c.commitText(replacement,1) && replacementObserved(current,snapshot(c),first,last,replacement)
        }finally{c.endBatchEdit()}
    }
    fun context(limit:Int):String {
        val text=connection()?.getTextBeforeCursor(limit+composing.length,0)?.toString().orEmpty()
        return if(composing.isNotEmpty() && text.endsWith(composing))text.dropLast(composing.length)else text
    }
}
