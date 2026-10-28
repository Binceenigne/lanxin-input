package me.djyx.modularime.ime
import android.icu.text.BreakIterator
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.ExtractedTextRequest
import java.util.Locale

/** The only component that writes to the host editor. */
class CommitController(private val connection:()->InputConnection?) {
    var composing="";private set
    fun compose(text:String){val c=connection()?:return;if(text==composing)return
        if(text.isEmpty()){if(composing.isNotEmpty())c.setComposingText("",1);c.finishComposingText()}else c.setComposingText(text,1);composing=text
    }
    fun commit(text:String){if(text.isEmpty())return;connection()?.commitText(text,1);composing=""}
    fun finish(){connection()?.finishComposingText();composing=""}
    fun forget(){composing=""}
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
