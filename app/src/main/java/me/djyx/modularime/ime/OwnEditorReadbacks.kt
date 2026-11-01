package me.djyx.modularime.ime

import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.Handler
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import androidx.annotation.RequiresApi
import java.lang.ref.WeakReference
import java.util.UUID

/** Reads on an editor's own input thread; completion writes still use the framework. */
internal interface AsyncEditorSnapshot {
    fun readEditorSnapshot(done:(ExtractedText?)->Unit)
    /** Context reads use a bounded extraction hint; exact ghost readbacks retain their existing semantics. */
    fun readEditorSnapshot(maxChars:Int,done:(ExtractedText?)->Unit)=readEditorSnapshot(done)
}

/** Only the App's own editors can register here; nothing is exported or copied to disk.
 *
 * A RemoteInputConnection read on the IME main thread can wait for that very same
 * main thread when the App contains both the WebView and the IME. Read the original
 * editor connection on its UI thread instead. Chromium explicitly supplies its
 * current cached TextInputState for this same-thread WebView case (crbug/643477).
 * Writes still use the framework connection, exclusively through CommitController.
 */
internal object OwnEditorReadbacks {
    private const val TOKEN="me.djyx.modularime.OWN_EDITOR_READER"
    private data class Entry(val view:WeakReference<View>,val connection:WeakReference<InputConnection>)
    private val entries=linkedMapOf<String,Entry>()

    fun capture(view:View,info:EditorInfo,connection:InputConnection?):InputConnection? {
        check(Looper.myLooper()==Looper.getMainLooper())
        entries.entries.removeAll {it.value.view.get()==null||it.value.view.get()===view}
        if(connection!=null){
            val token=UUID.randomUUID().toString()
            info.extras=(info.extras?:Bundle()).apply {putString(TOKEN,token)}
            entries[token]=Entry(WeakReference(view),WeakReference(connection))
            while(entries.size>16)entries.remove(entries.keys.first())
        }
        return connection
    }
    fun release(view:View){entries.entries.removeAll {it.value.view.get()==null||it.value.view.get()===view}}
    fun token(info:EditorInfo?)=info?.extras?.getString(TOKEN)
    private fun reader(token:String?):InputConnection? {
        if(token==null||Looper.myLooper()!=Looper.getMainLooper())return null
        val entry=entries[token]?:return null
        val view=entry.view.get()?:return null
        if(!view.isAttachedToWindow||!view.hasFocus()||!view.isShown)return null
        return entry.connection.get()
    }
    /** The captured token stays fixed: a delayed action cannot read a newly focused field.
     * An unregistered/stale own-app field returns unavailable, never a blocking IPC fallback. */
    fun wrap(framework:InputConnection,token:String?):InputConnection=object:InputConnectionWrapper(framework,false),AsyncEditorSnapshot{
        override fun readEditorSnapshot(done:(ExtractedText?)->Unit)=readEditorSnapshot(0,done)
        override fun readEditorSnapshot(maxChars:Int,done:(ExtractedText?)->Unit){
            val source=reader(token)?:run {done(null);return}
            val main=Handler(Looper.getMainLooper());var delivered=false
            fun deliver(value:ExtractedText?){
                if(delivered)return
                delivered=true
                done(value.takeIf {reader(token)===source})
            }
            // A stalled or closed renderer must not stall the IME's input queue.
            main.postDelayed({deliver(null)},1200)
            val read={
                val request=ExtractedTextRequest().apply {if(maxChars>0){hintMaxChars=maxChars;hintMaxLines=64}}
                val value=runCatching {source.getExtractedText(request,0)?.let {original->
                    ExtractedText().apply {
                        text=original.text?.toString();startOffset=original.startOffset
                        partialStartOffset=original.partialStartOffset;partialEndOffset=original.partialEndOffset
                        selectionStart=original.selectionStart;selectionEnd=original.selectionEnd;flags=original.flags
                    }
                }}.getOrNull()
                main.post {deliver(value)}
            }
            val handler=source.handler
            if(handler!=null&&handler.looper!=Looper.getMainLooper())handler.post {read()}else read()
        }
        override fun getTextBeforeCursor(n:Int,flags:Int)=reader(token)?.getTextBeforeCursor(n,flags)
        override fun getTextAfterCursor(n:Int,flags:Int)=reader(token)?.getTextAfterCursor(n,flags)
        override fun getSelectedText(flags:Int)=reader(token)?.getSelectedText(flags)
        override fun getExtractedText(request:ExtractedTextRequest?,flags:Int):ExtractedText? {
            val source=reader(token)?:return null
            if(source.handler?.looper?.let {it!=Looper.getMainLooper()}!=true)return source.getExtractedText(request,flags)
            // Chromium getExtractedText asserts the background IME thread even though
            // its surrounding-text getter explicitly supports the UI-thread workaround.
            // Preserve Chromium's conservative partial-end marker, so this read cannot
            // silently become proof of a complete editor for destructive/AI writes.
            if(Build.VERSION.SDK_INT<31)return null
            val value=source.getSurroundingText(Int.MAX_VALUE,Int.MAX_VALUE,0)?:return null
            return ExtractedText().apply {
                text=value.text;startOffset=value.offset;selectionStart=value.selectionStart;selectionEnd=value.selectionEnd
                partialStartOffset=-1;partialEndOffset=value.text.length
            }
        }
        override fun getCursorCapsMode(reqModes:Int)=reader(token)?.getCursorCapsMode(reqModes)?:0
        @RequiresApi(Build.VERSION_CODES.S)
        override fun getSurroundingText(beforeLength:Int,afterLength:Int,flags:Int)=reader(token)?.getSurroundingText(beforeLength,afterLength,flags)
    }
}
