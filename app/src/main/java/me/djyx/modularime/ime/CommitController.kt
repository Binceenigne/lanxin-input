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
    fun commit(text:String){if(text.isEmpty())return;connection()?.commitText(text,1);composing=""}
    fun finish(){connection()?.finishComposingText();composing=""}
    fun forget(){composing="";selectionMode(false)}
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
    fun context(limit:Int):String {
        val text=connection()?.getTextBeforeCursor(limit+composing.length,0)?.toString().orEmpty()
        return if(composing.isNotEmpty() && text.endsWith(composing))text.dropLast(composing.length)else text
    }
}
