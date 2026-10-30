package me.djyx.modularime.ime

import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import androidx.annotation.RequiresApi
import java.lang.ref.WeakReference
import java.util.UUID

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
    fun wrap(framework:InputConnection,token:String?):InputConnection=object:InputConnectionWrapper(framework,false){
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
