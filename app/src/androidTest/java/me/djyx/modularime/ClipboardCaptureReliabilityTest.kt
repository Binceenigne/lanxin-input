package me.djyx.modularime

import android.content.*
import android.net.Uri
import android.os.SystemClock
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.*
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.speech.OfflineSpeech
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/** Real Android clipboard values with a private history directory. Nothing leaves the device;
 * the real user history is disabled and preserved during these explicit fixture copies. */
@RunWith(AndroidJUnit4::class)
class ClipboardCaptureReliabilityTest {
    private val i get()=InstrumentationRegistry.getInstrumentation()
    private fun field(name:String)=ModularImeService::class.java.getDeclaredField(name).apply{isAccessible=true}
    private fun main(action:()->Unit)=i.runOnMainSync(action)
    private inner class Fixture(val context:Context){
        val prefs=AppPrefs(context);val history=ClipboardHistory(context)
        val manager=context.getSystemService(ClipboardManager::class.java)
        val engine=RimeEngine(context);val speech=OfflineSpeech(context)
        var editor=EditorInfo().apply {inputType=InputType.TYPE_CLASS_TEXT;packageName=context.packageName}
        val service=object:ModularImeService(){
            override fun getCurrentInputEditorInfo()=this@Fixture.editor
        }
        val worker get()=(runCatching {field("clipboardWorker")}.getOrElse {field("localWorker")}.get(service) as ExecutorService)
        fun capture(clip:ClipData){
            manager.setPrimaryClip(clip)
            (field("clipboardChanged").get(service) as ClipboardManager.OnPrimaryClipChangedListener).onPrimaryClipChanged()
        }
        fun records()=history.entries().map {history.text(it.id)}
        fun drain(){worker.submit {}.get(5,TimeUnit.SECONDS)}
    }
    private fun fixture(test:(Fixture)->Unit){
        val base=i.targetContext;val name="capture-reliability-${UUID.randomUUID()}";val directory=File(base.cacheDir,name).apply{check(mkdirs())};val names=mutableSetOf<String>()
        val context=object:ContextWrapper(base){override fun getFilesDir()=directory;override fun getSharedPreferences(key:String,mode:Int)=base.getSharedPreferences("$name-$key",mode).also {names+="$name-$key"}}
        val basePrefs=AppPrefs(base);val previousFlag=basePrefs.raw.all["clipboardHistory"];var previous:ClipData?=null
        val f=Fixture(context)
        try {
            main {
                previous=f.manager.primaryClip;basePrefs.put("clipboardHistory",false)
                ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",Context::class.java).apply{isAccessible=true}.invoke(f.service,context)
                f.prefs.raw.edit().putString("mode","EN26").putBoolean("clipboardHistory",true).putBoolean("private",false).commit()
                field("prefs").set(f.service,f.prefs);field("engine").set(f.service,f.engine);field("speech").set(f.service,f.speech)
                f.service.onStartInput(f.editor,false)
            }
            test(f)
        }finally {
            main {
                field("serviceDestroyed").set(f.service,true);f.service.onFinishInput()
                (field("main").get(f.service) as android.os.Handler).removeCallbacksAndMessages(null)
                previous?.let(f.manager::setPrimaryClip)?:f.manager.clearPrimaryClip()
                val edit=basePrefs.raw.edit();if(previousFlag==null)edit.remove("clipboardHistory")else edit.putBoolean("clipboardHistory",previousFlag as Boolean);edit.commit()
                (field("ink").get(f.service) as me.djyx.modularime.handwriting.InkProvider).close()
            }
            for(worker in setOf(f.worker,field("localWorker").get(f.service) as ExecutorService)){worker.shutdown();assertTrue(worker.awaitTermination(5,TimeUnit.SECONDS))}
            f.engine.close();f.speech.dispose()
            for(key in listOf("completion","inlineCompletion"))(field(key).get(f.service) as me.djyx.modularime.ai.CompletionClient).close()
            @Suppress("UNCHECKED_CAST")
            (field("workClients").get(f.service) as List<me.djyx.modularime.ai.CompletionClient>).forEach {it.close()}
            (field("auxiliary").get(f.service) as me.djyx.modularime.engine.AuxiliaryLookup).close()
            names.forEach {base.deleteSharedPreferences(it)};check(directory.canonicalFile.parentFile==base.cacheDir.canonicalFile);directory.deleteRecursively()
        }
    }
    @Test fun anAcceptedCopySurvivesAnEditorChangeAndImeDestruction()=fixture {f->
        val blocked=CountDownLatch(1);val release=CountDownLatch(1)
        f.worker.execute {blocked.countDown();release.await(10,TimeUnit.SECONDS)};assertTrue(blocked.await(3,TimeUnit.SECONDS))
        try {
            main {
                f.capture(ClipData.newPlainText("fixture","已读到的复制必须保存"))
                f.editor=EditorInfo().apply {inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD;packageName=f.context.packageName}
                f.service.onStartInput(f.editor,false)
                field("serviceDestroyed").set(f.service,true)
            }
        }finally{release.countDown()}
        f.drain();assertEquals(listOf("已读到的复制必须保存"),f.records())
        val reopened=ClipboardHistory(f.context);assertEquals("已读到的复制必须保存",reopened.text(reopened.entries().single().id))
    }
    @Test fun clearingHistoryCancelsAnAcceptedCopyStillWaitingForDisk()=fixture {f->
        val blocked=CountDownLatch(1);val release=CountDownLatch(1)
        f.worker.execute {blocked.countDown();release.await(10,TimeUnit.SECONDS)};assertTrue(blocked.await(3,TimeUnit.SECONDS))
        try {
            main {f.capture(ClipData.newPlainText("fixture","清空前等待保存的复制"));f.prefs.put("clipboardGeneration",1)}
            f.history.clear()
        }finally{release.countDown()}
        f.drain();assertTrue(ClipboardHistory(f.context).entries().isEmpty())
    }
    @Test fun browserLinksHtmlAndSharedTextBecomePersistentPlainText()=fixture {f->
        main {f.capture(ClipData.newRawUri("fixture",Uri.parse("https://example.test/copied-page")))};f.drain()
        assertTrue("A browser link was dropped",f.records().contains("https://example.test/copied-page"))
        SystemClock.sleep(2)
        main {f.capture(ClipData.newHtmlText("fixture","","<b>富文本</b>与<a href='https://example.test'>链接</a>"))};f.drain()
        assertTrue("A rich copy with an empty text fallback was dropped",f.records().contains("富文本与链接"))
        main {f.capture(ClipData.newIntent("fixture",Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT,"分享操作提供的复制文字")))};f.drain()
        assertTrue("A shared text item was dropped",f.records().contains("分享操作提供的复制文字"))
        assertEquals(3,ClipboardHistory(f.context).entries().size)
    }
    @Test fun anEndedProtectedEditorDoesNotBlockLaterPublicCopies()=fixture {f->
        main {
            f.editor=EditorInfo().apply {inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD;packageName=f.context.packageName}
            f.service.onStartInput(f.editor,false)
            f.capture(ClipData.newPlainText("fixture","受保护字段的复制"))
            f.service.onFinishInput() // The overridden EditorInfo intentionally remains stale.
        }
        f.drain();SystemClock.sleep(2)
        main {f.capture(ClipData.newPlainText("fixture","离开输入框后的公开复制"))};f.drain()
        assertEquals(listOf("离开输入框后的公开复制"),f.records())
    }
    @Test fun aNonEditableRawTargetAllowsCopiesButExplicitNoLearningStillBlocksThem()=fixture {f->
        main {
            f.editor=EditorInfo().apply {inputType=InputType.TYPE_NULL;packageName=f.context.packageName}
            f.service.onStartInput(f.editor,false);f.capture(ClipData.newPlainText("fixture","没有输入框也可以复制"))
        }
        f.drain();assertEquals(listOf("没有输入框也可以复制"),f.records())
        main {
            f.editor.imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;f.service.onStartInput(f.editor,false)
            f.capture(ClipData.newPlainText("fixture","禁止学习标记仍然受保护"))
        }
        f.drain();assertEquals(listOf("没有输入框也可以复制"),f.records())
    }
}
