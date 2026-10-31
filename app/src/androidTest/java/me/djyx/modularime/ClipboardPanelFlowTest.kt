package me.djyx.modularime

import android.content.*
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.data.*
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class ClipboardPanelFlowTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {val value=AtomicReference<T>();instrumentation.runOnMainSync {value.set(block())};return value.get()}
    private fun views(view:View):List<View> = if(view.visibility!=View.VISIBLE)emptyList()else listOf(view)+(if(view is ViewGroup)(0 until view.childCount).flatMap {views(view.getChildAt(it))}else emptyList())
    @Test fun localHistoryMultiSelectCopyPhrasePromotionPinAndDeletionUseTheStoredEntries(){
        val base=instrumentation.targetContext;val prefix="clipboard-panel-${java.util.UUID.randomUUID()}-";val names=mutableSetOf<String>()
        val directory=File(base.cacheDir,prefix).apply {check(mkdirs())}
        val context=object:ContextWrapper(base){override fun getFilesDir()=directory;override fun getSharedPreferences(name:String,mode:Int)=base.getSharedPreferences(prefix+name,mode).also {names+=prefix+name}}
        val store=ClipboardHistory(context);store.record(listOf("面板测试甲","面板测试乙","长".repeat(10001)),1,true)
        lateinit var root:KeyboardRoot;lateinit var feedback:Feedback;lateinit var service:ModularImeService
        fun field(name:String)=ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}
        fun act(id:String)=ModularImeService::class.java.getDeclaredMethod("act",String::class.java).apply {isAccessible=true}.invoke(service,id)
        fun layout(){root.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}
        fun waitFor(check:()->Boolean){val until=android.os.SystemClock.uptimeMillis()+5000;while(android.os.SystemClock.uptimeMillis()<until){if(main {layout();views(root).filterIsInstance<ListView>().singleOrNull()?.adapter!=null&&check()})return;android.os.SystemClock.sleep(10)};fail("Clipboard UI did not settle")}
        fun label(text:String)=views(root).filterIsInstance<TextView>().first {it.text==text}
        fun tile(prefix:String)=views(root).first {it.isClickable&&it.contentDescription?.startsWith(prefix)==true}
        fun selectionTiles()=views(root).filter {it.isClickable && (it.contentDescription?.endsWith("，已勾选")==true || it.contentDescription?.endsWith("，未勾选")==true)}
        val clipboard=base.getSystemService(ClipboardManager::class.java);val previous=main {clipboard.primaryClip}
        main {
            val editor=EditText(context);val connection=editor.onCreateInputConnection(EditorInfo())!!
            service=object:ModularImeService(){override fun getCurrentInputConnection()=connection;override fun getCurrentInputEditorInfo()=EditorInfo().apply {inputType=android.text.InputType.TYPE_CLASS_TEXT;packageName=base.packageName}}
            ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",Context::class.java).apply {isAccessible=true}.invoke(service,context)
            val prefs=AppPrefs(context);prefs.put("clipboardHistory",false);prefs.put("animations",false);prefs.put("haptic",false);prefs.put("learning",false)
            feedback=Feedback(context,prefs);root=KeyboardRoot(context,prefs,feedback){act(it)}
            field("prefs").set(service,prefs);field("root").set(service,root);field("feedback").set(service,feedback);field("local").set(service,LocalStore(context))
            field("aiWords").set(service,AiWordMemory(context));field("mode").set(service,InputMode.EN26);field("active").set(service,true);field("viewVisible").set(service,true)
            act("clipboard")
        }
        val global=AppPrefs(base);val globalHistory=global.raw.all["clipboardHistory"]
        try {
            main {global.put("clipboardHistory",false)}
            waitFor {views(root).any {it.contentDescription?.startsWith("面板测试甲，")==true}}
            main {assertFalse(views(root).filterIsInstance<TextView>().any {it.text=="删除条目"});tile("面板测试甲，").performLongClick()}
            waitFor {selectionTiles().size==3&&views(root).none {it is CheckBox}&&selectionTiles().count {it.isSelected}==1}
            main {tile("面板测试乙，").performClick();label("添加常用语").performClick()}
            waitFor {PhraseStore(context).all().size==2&&selectionTiles().isEmpty()}
            main {tile("面板测试甲，").performLongClick()};waitFor {selectionTiles().isNotEmpty()}
            main {tile("面板测试乙，").performClick();label("复制").performClick()}
            waitFor {clipboard.primaryClip?.getItemAt(0)?.text=="面板测试甲\n面板测试乙"&&selectionTiles().isEmpty()}
            main {tile("长长长").performLongClick()};waitFor {selectionTiles().isNotEmpty()}
            main {label("添加常用语").performClick()}
            waitFor {selectionTiles().isEmpty()}
            assertEquals(2,PhraseStore(context).all().size) // Overlong promotion is rejected, never truncated.
            main {tile("面板测试甲，").performLongClick()};waitFor {selectionTiles().isNotEmpty()}
            main {label("删除条目").performClick()};waitFor {store.entries().size==2&&selectionTiles().isEmpty()}
            assertEquals("面板测试甲\n面板测试乙",main {clipboard.primaryClip!!.getItemAt(0).text.toString()})
            main {label("常用语").performClick()};waitFor {views(root).any {it.contentDescription?.startsWith("面板测试乙，")==true}}
            main {tile("面板测试乙，").performLongClick()};waitFor {selectionTiles().isNotEmpty()}
            main {assertNotNull(label("编辑"));label("置顶").performClick()}
            waitFor {PhraseStore(context).isPinned("面板测试乙")&&selectionTiles().isEmpty()}
            assertEquals("面板测试乙",PhraseStore(context).ranked().first())
        }finally {
            main {
                field("serviceDestroyed").set(service,true);field("active").set(service,false);field("viewVisible").set(service,false)
                (field("main").get(service) as android.os.Handler).removeCallbacksAndMessages(null)
                for(name in listOf("completion","inlineCompletion"))(field(name).get(service) as me.djyx.modularime.ai.CompletionClient).close()
                @Suppress("UNCHECKED_CAST")
                (field("workClients").get(service) as List<me.djyx.modularime.ai.CompletionClient>).forEach {it.close()}
                (field("auxiliary").get(service) as me.djyx.modularime.engine.AuxiliaryLookup).close()
                root.dispose();feedback.close();(field("local").get(service) as LocalStore).close()
                previous?.let(clipboard::setPrimaryClip)?:clipboard.clearPrimaryClip()
                val restore=global.raw.edit();if(globalHistory==null)restore.remove("clipboardHistory")else restore.putBoolean("clipboardHistory",globalHistory as Boolean);restore.commit()
            }
            (field("clipboardWorker").get(service) as ExecutorService).let {it.shutdown();it.awaitTermination(3,java.util.concurrent.TimeUnit.SECONDS)}
            names.forEach {base.deleteSharedPreferences(it)};check(directory.canonicalFile.parentFile==base.cacheDir.canonicalFile);directory.deleteRecursively()
        }
    }
}
