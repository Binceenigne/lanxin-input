package me.djyx.modularime.ui

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.*
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Native spans only. No HTML/WebView, remote images, or executable link schemes. */
object MarkdownText {
    private val main=android.os.Handler(android.os.Looper.getMainLooper())
    private val worker=ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,LinkedBlockingQueue(),{r->Thread(r,"markdown-render").apply {isDaemon=true}}).apply {allowCoreThreadTimeOut(true)}
    private class Binding(val raw:String,val accent:Int,val links:Boolean,var task:FutureTask<Unit>?=null)
    private val bindings=WeakHashMap<TextView,Binding>()
    fun bind(view:TextView,raw:String,accent:Int,links:Boolean=true){
        val previous=bindings[view];if(previous?.raw==raw&&previous.accent==accent&&previous.links==links)return
        previous?.task?.let {it.cancel(true);worker.remove(it)}
        val binding=Binding(raw,accent,links);bindings[view]=binding
        view.movementMethod=if(links)android.text.method.LinkMovementMethod.getInstance()else null
        fun apply(value:CharSequence){if(bindings[view]===binding)view.text=value}
        if(raw.length<=4000){apply(render(raw,accent));return}
        val weak=WeakReference(view)
        val task=FutureTask<Unit> {
            val rendered=render(raw,accent)
            if(!Thread.currentThread().isInterrupted)main.post {weak.get()?.let {target->if(bindings[target]===binding){target.text=rendered;if(links)target.movementMethod=android.text.method.LinkMovementMethod.getInstance()}}}
        }
        binding.task=task;worker.execute(task)
    }
    private val inline=Regex("(\\*\\*|__)(.+?)\\1|~~(.+?)~~|`([^`]+)`|\\[([^]\\n]+)]\\((https?://[^\\s)]+)\\)|(?<!\\*)\\*([^*\\n]+)\\*(?!\\*)")
    fun render(raw:String,accent:Int):CharSequence {
        val out=SpannableStringBuilder();var code=false
        fun span(value:Any,first:Int,last:Int){if(last>first)out.setSpan(value,first,last,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)}
        fun formatted(text:String){
            var at=0
            for(m in inline.findAll(text)){
                if(Thread.currentThread().isInterrupted)return
                out.append(text.substring(at,m.range.first));val start=out.length
                when {
                    m.groups[2]!=null->{out.append(m.groupValues[2]);span(StyleSpan(Typeface.BOLD),start,out.length)}
                    m.groups[3]!=null->{out.append(m.groupValues[3]);span(StrikethroughSpan(),start,out.length)}
                    m.groups[4]!=null->{out.append(m.groupValues[4]);span(TypefaceSpan("monospace"),start,out.length)}
                    m.groups[5]!=null->{out.append(m.groupValues[5]);val uri=android.net.Uri.parse(m.groupValues[6]);if(uri.scheme in setOf("http","https")&&!uri.host.isNullOrBlank()&&uri.userInfo==null){span(URLSpan(m.groupValues[6]),start,out.length);span(ForegroundColorSpan(accent),start,out.length)}}
                    else->{out.append(m.groupValues[7]);span(StyleSpan(Typeface.ITALIC),start,out.length)}
                };at=m.range.last+1
            };out.append(text.substring(at))
        }
        for(line in raw.replace("\r\n","\n").split('\n')){
            if(Thread.currentThread().isInterrupted)break
            if(line.trimStart().startsWith("```")){code=!code;if(out.isNotEmpty()&&out.last()!='\n')out.append('\n');continue}
            val start=out.length
            if(code){out.append(line);span(TypefaceSpan("monospace"),start,out.length)}
            else {
                val heading=Regex("^(#{1,6})\\s+(.+)$").matchEntire(line)
                when {
                    heading!=null->{formatted(heading.groupValues[2]);span(StyleSpan(Typeface.BOLD),start,out.length);span(RelativeSizeSpan(1.35f-heading.groupValues[1].length*.04f),start,out.length)}
                    line.matches(Regex("\\s*[-*_]{3,}\\s*"))->out.append("────────")
                    line.trimStart().startsWith("> ")->{formatted(line.trimStart().drop(2));span(QuoteSpan(accent),start,out.length);span(LeadingMarginSpan.Standard(16),start,out.length)}
                    line.matches(Regex("\\s*[-*+]\\s+.*"))->{out.append("• ");formatted(line.trimStart().drop(2));span(LeadingMarginSpan.Standard(0,18),start,out.length)}
                    line.matches(Regex("\\|?\\s*:?-+:?\\s*\\|.*"))->Unit
                    line.count {it=='|'}>=2->{formatted(line.trim().trim('|').split('|').joinToString("   │   "){it.trim()});span(TypefaceSpan("monospace"),start,out.length)}
                    else->formatted(line)
                }
            };out.append('\n')
        }
        if(out.isNotEmpty())out.delete(out.length-1,out.length)
        return out
    }
}
