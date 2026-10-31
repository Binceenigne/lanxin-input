package me.djyx.modularime.data

import android.content.ClipData
import android.content.Intent
import androidx.core.text.HtmlCompat

/** Freeze the actual clip before queuing disk work. URI values stay links: resolving an
 * arbitrary provider here could block all later copies or perform unintended I/O. */
object ClipboardText {
    data class Part(val text:String?=null,val html:String?=null,val uri:String?=null)
    fun snapshot(clip:ClipData):List<Part> = (0 until clip.itemCount).mapNotNull {index->
        val item=clip.getItemAt(index)
        val text=item.text?.toString()?.takeIf {it.isNotBlank()}
            ?:runCatching {item.intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf {it.isNotBlank()}}.getOrNull()
        val html=if(text==null)item.htmlText?.takeIf {it.isNotBlank()}else null
        val uri=if(text==null&&html==null)item.uri?.toString()?:runCatching {item.intent?.dataString}.getOrNull()else null
        if(text==null&&html==null&&uri==null)null else Part(text,html,uri)
    }
    fun plain(parts:List<Part>):List<String> = parts.mapNotNull {part->
        part.text?:part.html?.let {HtmlCompat.fromHtml(it,HtmlCompat.FROM_HTML_MODE_LEGACY).toString()}?:part.uri
    }.filter {it.isNotBlank()}
}
