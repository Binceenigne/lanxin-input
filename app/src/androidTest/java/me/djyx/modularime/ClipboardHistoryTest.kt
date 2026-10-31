package me.djyx.modularime

import android.content.*
import android.os.SystemClock
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.*
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.speech.OfflineSpeech
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ClipboardHistoryTest {
    @Test fun drainingAnOlderImeWriterCannotReorderOrResurrectTheNewCurrentClip()=isolated {context->
        val first=ClipboardHistory(context);val replacement=ClipboardHistory(context)
        first.record(listOf("先复制"),10,true);replacement.record(listOf("后复制"),20,true)
        first.record(listOf("延后保存的旧复制"),15,true);first.record(listOf("后复制"),9,true)
        assertEquals(listOf("后复制","延后保存的旧复制","先复制"),replacement.entries().map {replacement.text(it.id)})
        assertEquals(20,replacement.entries().first().copiedAt)
        replacement.remove(setOf(replacement.entries().first().id))
        assertFalse(first.record(listOf("后复制"),20,true));assertEquals(2,ClipboardHistory(context).entries().size)
        assertFalse(first.record(listOf("已清除的待写副本"),30,true,isCurrent={false}))
        assertEquals(2,ClipboardHistory(context).entries().size)
    }
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun isolated(block:(Context)->Unit){
        val base=instrumentation.targetContext;val prefix="clipboard-test-${UUID.randomUUID()}-";val names=mutableSetOf<String>()
        val directory=File(base.cacheDir,prefix).apply {check(mkdirs())}
        val context=object:ContextWrapper(base){
            override fun getFilesDir()=directory
            override fun getSharedPreferences(name:String,mode:Int)=base.getSharedPreferences(prefix+name,mode).also {names+=prefix+name}
        }
        val global=AppPrefs(base);val previous=global.raw.all["clipboardHistory"]
        instrumentation.runOnMainSync {global.put("clipboardHistory",false)}
        try{block(context)}finally{
            instrumentation.runOnMainSync {val edit=global.raw.edit();if(previous==null)edit.remove("clipboardHistory")else edit.putBoolean("clipboardHistory",previous as Boolean);edit.commit()}
            names.forEach {base.deleteSharedPreferences(it)};check(directory.canonicalFile.parentFile==base.cacheDir.canonicalFile);directory.deleteRecursively()
        }
    }
    @Test fun clipboardKeepsUntruncatedLargeUnicodeTextOutsideTheMetadata()=isolated {context->
        val store=ClipboardHistory(context);val large="甲".repeat(1_100_000)+"😊\n结尾"
        assertTrue(store.record(listOf(large),1,true))
        val entry=store.entries().single();assertEquals(large,store.text(entry.id));assertTrue(entry.preview.length<400)
        assertTrue(File(context.filesDir,"clipboard-history/index.json").length()<2000)
        assertEquals(large,ClipboardHistory(context).text(entry.id))
    }
    @Test fun deletingCurrentEntryDoesNotResurrectItUntilANewCopyEvent()=isolated {context->
        val store=ClipboardHistory(context);store.record(listOf("第一条"),10,true);store.record(listOf("第二条"),20,true)
        val second=store.entries().first();store.remove(setOf(second.id))
        assertFalse(ClipboardHistory(context).record(listOf("第二条"),20,true));assertEquals(listOf("第一条"),store.entries().map {store.text(it.id)})
        assertTrue(store.record(listOf("第二条"),21,true));assertEquals("第二条",store.text(store.entries().first().id))
        store.clear();assertTrue(store.entries().isEmpty());assertFalse(store.record(listOf("第二条"),21,true))
    }
    @Test fun deniedAndSensitiveCopiesCreateNoHistoryFiles()=isolated {context->
        val store=ClipboardHistory(context)
        assertFalse(store.record(listOf("普通夹具"),1,false))
        assertFalse(store.record(listOf("敏感夹具"),2,true,sensitive=true))
        assertFalse(File(context.filesDir,"clipboard-history").exists())
    }
    @Test fun recentEntryBoundDoesNotTruncateAnyEntryAndClearRecoversCorruptMetadata()=isolated {context->
        val store=ClipboardHistory(context)
        store.record((0 until ClipboardHistory.MAX_ENTRIES+3).map {"条目 $it"},1,true)
        assertEquals(ClipboardHistory.MAX_ENTRIES,store.entries().size)
        assertEquals("条目 0",store.text(store.entries().first().id))
        val file=File(context.filesDir,"clipboard-history/index.json");file.writeText("corrupt fixture")
        assertTrue(runCatching {store.record(listOf("不能静默覆盖"),2,true)}.isFailure)
        store.clear();assertTrue(store.entries().isEmpty())
        assertEquals(listOf("index.json"),file.parentFile!!.listFiles()!!.map {it.name})
        val bundle=PreferenceBundle.snapshot(context,setOf("settings"));assertFalse(bundle.sections.getValue("settings").toString().contains("条目 0"))
    }
    @Test fun defaultImeListenerRecordsNewCopiesWhileItsViewIsHiddenAndRejectsPrivateFields()=isolated {context->
        val selected=android.provider.Settings.Secure.getString(context.contentResolver,android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
        org.junit.Assume.assumeTrue(ComponentName.unflattenFromString(selected.orEmpty())?.packageName==context.packageName)
        val manager=context.getSystemService(ClipboardManager::class.java);var previous:ClipData?=null
        val service=object:ModularImeService(){
            var fieldType=android.text.InputType.TYPE_CLASS_TEXT
            override fun getCurrentInputEditorInfo()=EditorInfo().apply {inputType=fieldType;packageName=context.packageName}
        }
        fun field(name:String)=ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}
        val prefs=AppPrefs(context)
        lateinit var listener:ClipboardManager.OnPrimaryClipChangedListener
        instrumentation.runOnMainSync {
            ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",Context::class.java).apply {isAccessible=true}.invoke(service,context)
            field("prefs").set(service,prefs);field("active").set(service,false);field("viewVisible").set(service,false)
            listener=field("clipboardChanged").get(service) as ClipboardManager.OnPrimaryClipChangedListener
            previous=manager.primaryClip;manager.addPrimaryClipChangedListener(listener)
            manager.setPrimaryClip(ClipData.newPlainText("fixture","键盘收起后复制的测试条目"))
        }
        val worker=field("clipboardWorker").get(service) as ExecutorService
        try {
            val until=SystemClock.uptimeMillis()+5000
            while(SystemClock.uptimeMillis()<until&&ClipboardHistory(context).entries().isEmpty())SystemClock.sleep(20)
            val store=ClipboardHistory(context);assertEquals("键盘收起后复制的测试条目",store.text(store.entries().single().id))
            var privateToken=-1L
            instrumentation.runOnMainSync {
                service.fieldType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                prefs.put("clipboardHistory",false)
                manager.setPrimaryClip(ClipData.newPlainText("fixture","密码字段中不应记录"))
                privateToken=manager.primaryClipDescription?.timestamp?:throw AssertionError("The private fixture copy has no system event timestamp")
            }
            // ClipboardManager delivers a Binder notification before our listener posts its
            // main-thread work. Main-loop idle alone does not prove either delivery happened.
            val suppressionDeadline=SystemClock.uptimeMillis()+5000
            while(SystemClock.uptimeMillis()<suppressionDeadline&&prefs.raw.getLong("clipboardSuppressedToken",-1L)!=privateToken)SystemClock.sleep(10)
            assertEquals("The denied copy callback was not processed while the protected field was active",privateToken,prefs.raw.getLong("clipboardSuppressedToken",-1L))
            instrumentation.waitForIdleSync();worker.submit {}.get(3,TimeUnit.SECONDS)
            assertEquals(1,store.entries().size)
            instrumentation.runOnMainSync {
                service.fieldType=android.text.InputType.TYPE_CLASS_TEXT
                prefs.put("clipboardHistory",true)
                ModularImeService::class.java.getDeclaredMethod("recordClipboard",Boolean::class.javaPrimitiveType,Boolean::class.javaPrimitiveType).apply {isAccessible=true}.invoke(service,false,false)
            }
            worker.submit {}.get(3,TimeUnit.SECONDS)
            assertEquals("Private copy must not be imported after returning to a normal field",1,store.entries().size)
            instrumentation.runOnMainSync {
                service.fieldType=android.text.InputType.TYPE_CLASS_TEXT
                manager.setPrimaryClip(ClipData.newPlainText("fixture","系统敏感标记不应记录").apply {
                    description.extras=android.os.PersistableBundle().apply {putBoolean("android.content.extra.IS_SENSITIVE",true)}
                })
            }
            instrumentation.waitForIdleSync();worker.submit {}.get(3,TimeUnit.SECONDS)
            assertEquals(1,store.entries().size)
        }finally {
            instrumentation.runOnMainSync {field("serviceDestroyed").set(service,true);(field("main").get(service) as android.os.Handler).removeCallbacksAndMessages(null);manager.removePrimaryClipChangedListener(listener);previous?.let(manager::setPrimaryClip)?:manager.clearPrimaryClip()}
            worker.shutdown();assertTrue(worker.awaitTermination(3,TimeUnit.SECONDS))
            // This fixture never starts native/model services, so dispose only constructor-owned clients.
            for(name in listOf("completion","inlineCompletion"))(field(name).get(service) as me.djyx.modularime.ai.CompletionClient).close()
            @Suppress("UNCHECKED_CAST")
            (field("workClients").get(service) as List<me.djyx.modularime.ai.CompletionClient>).forEach {it.close()}
            (field("auxiliary").get(service) as me.djyx.modularime.engine.AuxiliaryLookup).close()
        }
    }
    @Test fun lateClipboardNotificationCannotImportCopiesAcrossPrivacyOrHistoryTransitions()=isolated {context->
        val selected=android.provider.Settings.Secure.getString(context.contentResolver,android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
        org.junit.Assume.assumeTrue(ComponentName.unflattenFromString(selected.orEmpty())?.packageName==context.packageName)
        val manager=context.getSystemService(ClipboardManager::class.java);var previous:ClipData?=null
        val service=object:ModularImeService(){
            var editor=EditorInfo().apply {inputType=android.text.InputType.TYPE_CLASS_TEXT;packageName=context.packageName}
            override fun getCurrentInputEditorInfo()=editor
        }
        fun field(name:String)=ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}
        val prefs=AppPrefs(context);val engine=RimeEngine(context);val speech=OfflineSpeech(context)
        lateinit var listener:ClipboardManager.OnPrimaryClipChangedListener
        var preferenceListener:SharedPreferences.OnSharedPreferenceChangeListener?=null
        val worker=field("clipboardWorker").get(service) as ExecutorService
        val store=ClipboardHistory(context)
        var deniedToken=-1L
        fun currentToken()=manager.primaryClipDescription?.timestamp?:throw AssertionError("No system clipboard event timestamp")
        fun assertSuppressed(label:String){
            assertEquals(label,deniedToken,prefs.raw.getLong("clipboardSuppressedToken",-1L))
            listener.onPrimaryClipChanged() // Intentionally deliver only after the real state transition.
        }
        try {
            instrumentation.runOnMainSync {
                ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",Context::class.java).apply {isAccessible=true}.invoke(service,context)
                prefs.raw.edit().putString("mode","EN26").putBoolean("clipboardHistory",true).putBoolean("private",false).apply()
                field("prefs").set(service,prefs);field("engine").set(service,engine);field("speech").set(service,speech)
                listener=field("clipboardChanged").get(service) as ClipboardManager.OnPrimaryClipChangedListener
                preferenceListener=(field("preferenceListener").get(service) as SharedPreferences.OnSharedPreferenceChangeListener)
                    .also {prefs.raw.registerOnSharedPreferenceChangeListener(it)}
                previous=manager.primaryClip
                service.onStartInput(service.editor,false)
                // Do not register the clip listener: this deterministically withholds its Binder
                // notification while real InputMethodService/preference transitions run.
                service.editor=EditorInfo().apply {inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD;packageName=context.packageName}
                service.onStartInput(service.editor,false)
                manager.setPrimaryClip(ClipData.newPlainText("fixture","延后通知的密码字段复制"));deniedToken=currentToken()
                service.editor=EditorInfo().apply {inputType=android.text.InputType.TYPE_CLASS_TEXT;packageName=context.packageName}
                service.onStartInput(service.editor,false)
                assertSuppressed("Leaving the actual password input lifecycle did not suppress its current event")
            }
            worker.submit {}.get(3,TimeUnit.SECONDS);assertTrue("A delayed password copy entered history",store.entries().isEmpty())
            instrumentation.runOnMainSync {
                prefs.put("clipboardHistory",false)
                manager.setPrimaryClip(ClipData.newPlainText("fixture","关闭历史期间的延后通知"));deniedToken=currentToken()
                prefs.put("clipboardHistory",true)
                assertSuppressed("Re-enabling history did not suppress the event copied while disabled")
            }
            worker.submit {}.get(3,TimeUnit.SECONDS);assertTrue("Re-enabling history imported a denied event",store.entries().isEmpty())
            instrumentation.runOnMainSync {
                prefs.put("private",true)
                manager.setPrimaryClip(ClipData.newPlainText("fixture","私密开关期间的延后通知"));deniedToken=currentToken()
                prefs.put("private",false)
                assertSuppressed("Leaving private mode did not suppress its unnotified current event")
            }
            worker.submit {}.get(3,TimeUnit.SECONDS);assertTrue("Leaving private mode imported a denied event",store.entries().isEmpty())
            // Ensure the positive case is a different system copy event, not a timestamp collision.
            val until=SystemClock.uptimeMillis()+3000
            while(SystemClock.uptimeMillis()<until&&System.currentTimeMillis()<=deniedToken)SystemClock.sleep(1)
            instrumentation.runOnMainSync {
                assertFalse(field("viewVisible").getBoolean(service))
                manager.setPrimaryClip(ClipData.newPlainText("fixture","普通字段收起键盘后的新复制"))
                assertTrue("The positive copy reused the denied system timestamp",currentToken()!=deniedToken)
                listener.onPrimaryClipChanged()
            }
            worker.submit {}.get(3,TimeUnit.SECONDS)
            assertEquals("普通字段收起键盘后的新复制",store.text(store.entries().single().id))
        }finally {
            instrumentation.runOnMainSync {
                field("serviceDestroyed").set(service,true)
                preferenceListener?.let {prefs.raw.unregisterOnSharedPreferenceChangeListener(it)}
                service.onFinishInput()
                (field("main").get(service) as android.os.Handler).removeCallbacksAndMessages(null)
                previous?.let(manager::setPrimaryClip)?:manager.clearPrimaryClip()
                (field("ink").get(service) as me.djyx.modularime.handwriting.InkProvider).close()
            }
            engine.close();speech.dispose();worker.shutdown();assertTrue(worker.awaitTermination(3,TimeUnit.SECONDS))
            for(name in listOf("completion","inlineCompletion"))(field(name).get(service) as me.djyx.modularime.ai.CompletionClient).close()
            @Suppress("UNCHECKED_CAST")
            (field("workClients").get(service) as List<me.djyx.modularime.ai.CompletionClient>).forEach {it.close()}
            (field("auxiliary").get(service) as me.djyx.modularime.engine.AuxiliaryLookup).close()
        }
    }
}
