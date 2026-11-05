package me.djyx.modularime

import android.content.Intent
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Rect
import android.os.SystemClock
import android.os.Bundle
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inspector.WindowInspector
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.EngineFrame
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.KeyView
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject
import org.json.JSONArray
import me.djyx.modularime.core.SessionGate
import me.djyx.modularime.engine.RimeEngine

/** Fresh instrumentation process; actual IME window, live key bounds, synthetic host only. */
@RunWith(AndroidJUnit4::class)
class ColdKeyWindowTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {val result=AtomicReference<T>();inst.runOnMainSync {result.set(block())};return result.get()}
    private fun views(view:View):Sequence<View> = sequence {yield(view);if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(views(view.getChildAt(i)))}
    private fun root()=WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<KeyboardRoot>().firstOrNull {it.isShown&&it.context is ModularImeService}
    private val trace=mutableListOf<JSONObject>()
    private var ordinal=0
    private var expected=""
    private val tracing get()=InstrumentationRegistry.getArguments().getString("traceColdWindow")=="true"
    private fun selectedIme()=android.provider.Settings.Secure.getString(inst.targetContext.contentResolver,android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
    private fun selectIme(){android.os.ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(
        "ime set me.djyx.modularime/.ime.ModularImeService")).use {it.readBytes()}}
    private fun mark(phase:String):JSONObject {
        val value=JSONObject().put("phase",phase).put("ordinal",ordinal).put("at",SystemClock.uptimeMillis())
        root()?.let {r->
            val s=r.context as ModularImeService
            value.put("rootId",System.identityHashCode(r)).put("active",field<Boolean>(s,"active")).put("visible",field<Boolean>(s,"viewVisible"))
                .put("ready",field<Boolean>(s,"engineAvailable")).put("busy",field<RimeEngine>(s,"engine").busy)
                .put("epoch",field<SessionGate>(s,"gate").stamp().epoch).put("pending",field<Int>(s,"nativePending"))
                .put("rawLength",field<EngineFrame>(s,"frame").raw.length)
        }
        return value
    }
    @Suppress("UNCHECKED_CAST") private fun <T> field(service:ModularImeService,name:String)=ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.get(service) as T
    private fun waitFor(label:String,check:()->Boolean){val end=SystemClock.uptimeMillis()+30000;while(SystemClock.uptimeMillis()<end){if(main(check))return;SystemClock.sleep(5)};fail(label)}
    private fun nodes(node:AccessibilityNodeInfo?):Sequence<AccessibilityNodeInfo> = sequence {if(node!=null){yield(node);for(i in 0 until node.childCount)yieldAll(nodes(node.getChild(i)))}}
    private fun readyWindow(expectedField:Int=android.R.id.edit){
        val end=SystemClock.uptimeMillis()+30000;var last=SystemClock.uptimeMillis()
        while(SystemClock.uptimeMillis()<end){
            // Some headless AVDs expose a virtual QWERTY even with hw.keyboard=no.
            // Explicitly request the real software surface when this diagnostic is
            // opted in, without waiting for engine readiness or fabricating input.
            if(InstrumentationRegistry.getArguments().getString("softwareWindow")=="true")main {
                root()?.let {r->
                    val s=r.context as ModularImeService
                    if(s.currentInputEditorInfo?.fieldId==expectedField&&!field<Boolean>(s,"hardwareScreenRequested")){
                        s.onShowInputRequested(android.view.inputmethod.InputMethod.SHOW_FORCED,false);s.showWindow(true)
                    }
                }
            }
            if(main {root()?.let {r->
                val position=IntArray(2).also(r::getLocationOnScreen)
                // The initial attached layout is still at (0,0) before WindowManager
                // places the IME. A coordinate injected there is not a visible key tap.
                position[1]+r.height>=r.resources.displayMetrics.heightPixels*.9f&&
                    (r.context as ModularImeService).currentInputEditorInfo?.let {it.packageName==inst.context.packageName&&it.fieldId==expectedField}==true&&
                    views(r).filterIsInstance<KeyView>().any {it.spec.action=="w"&&it.width>0&&it.height>0}
            }==true})return
            if(SystemClock.uptimeMillis()-last>=800){
                // A late system fallback after the instrumentation process restart
                // may arrive after the first selection, before a window exists.
                if(selectedIme()!="me.djyx.modularime/.ime.ModularImeService")selectIme()
                val host=inst.uiAutomation.windows.firstOrNull {it.isFocused&&it.root?.packageName==inst.context.packageName}
                val editor=nodes(host?.root).firstOrNull {it.isEditable&&(expectedField!=android.R.id.edit||it.viewIdResourceName=="android:id/edit")}
                if(editor!=null){val rect=Rect();editor.getBoundsInScreen(rect);tapPoint(rect.exactCenterX(),rect.exactCenterY())}
                last=SystemClock.uptimeMillis()
            }
            SystemClock.sleep(5)
        }
        fail("Native synthetic-editor keyboard not shown; selected IME="+selectedIme())
    }
    private fun tap(action:String){
        val point=main {
            val root=checkNotNull(root());check((root.context as ModularImeService).currentInputEditorInfo?.packageName==inst.context.packageName)
            expected=action
            if(tracing)views(root).filterIsInstance<KeyView>().forEach {view->view.setOnTouchListener {_,event->
                if((root.context as ModularImeService).currentInputEditorInfo?.packageName==inst.context.packageName)
                    trace.add(JSONObject().put("phase","touch").put("ordinal",ordinal).put("at",SystemClock.uptimeMillis())
                        .put("matched",view.spec.action==expected).put("event",event.actionMasked).put("viewId",System.identityHashCode(view))
                        .put("x",event.x).put("y",event.y).put("rawX",event.rawX).put("rawY",event.rawY))
                false
            }}
            val key=views(root).filterIsInstance<KeyView>().first {it.spec.action==action&&it.isShown&&it.width>0}
            IntArray(2).also(key::getLocationOnScreen).let {
                if(tracing)trace.add(mark("before").put("viewId",System.identityHashCode(key)).put("left",it[0]).put("top",it[1]).put("width",key.width).put("height",key.height))
                it[0]+key.width/2f to it[1]+key.height/2f
            }
        }
        tapPoint(point.first,point.second)
        if(tracing)main {trace.add(mark("after"))}
        ordinal++
    }
    private fun visibleFrame(){
        val shown=java.util.concurrent.CountDownLatch(1)
        main {
            val view=checkNotNull(root())
            if(android.os.Build.VERSION.SDK_INT>=29&&view.isHardwareAccelerated)
                view.viewTreeObserver.registerFrameCommitCallback {shown.countDown()}
            else {
                val listener=object:android.view.ViewTreeObserver.OnDrawListener {override fun onDraw(){view.post {if(view.viewTreeObserver.isAlive)view.viewTreeObserver.removeOnDrawListener(this);shown.countDown()}}}
                view.viewTreeObserver.addOnDrawListener(listener)
            }
            view.invalidate()
        }
        assertTrue("The native key surface was never drawn",shown.await(5,java.util.concurrent.TimeUnit.SECONDS))
        inst.waitForIdleSync()
        inst.uiAutomation.javaClass.getDeclaredMethod("syncInputTransactions").invoke(inst.uiAutomation)
    }
    private fun tapPoint(x:Float,y:Float){
        val injection=android.app.UiAutomation::class.java.getDeclaredMethod("injectInputEvent",InputEvent::class.java,Boolean::class.javaPrimitiveType,Boolean::class.javaPrimitiveType)
        val down=SystemClock.uptimeMillis()
        for(kind in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),kind,x,y,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
            try {assertEquals(true,injection.invoke(inst.uiAutomation,event,true,false))}finally{event.recycle()}
            if(kind==MotionEvent.ACTION_DOWN)SystemClock.sleep(12)
        }
    }
    @Test fun actualColdWindowKeepsFirstKeyWithoutEngineWarmup(){
        assumeTrue("Explicit isolated synthetic-host window replay",InstrumentationRegistry.getArguments().getString("coldWindow")=="true")
        // Instrumentation restarts its target package. Android can switch a stopped
        // default IME back to Latin during that restart; select after this process exists.
        selectIme()
        assertEquals("Isolated replay requires Lanxin selected after any package force-stop",
            "me.djyx.modularime/.ime.ModularImeService",
            selectedIme())
        // Final key bounds cannot be replayed into a surface still translated by the
        // system IME animation. Diagnostic mode deliberately permits this separately.
        if(!tracing)for(key in listOf("window_animation_scale","transition_animation_scale","animator_duration_scale"))
            assertEquals("Coordinate replay requires an externally controlled system animation scale: $key",0f,
                android.provider.Settings.Global.getFloat(inst.targetContext.contentResolver,key,1f),0f)
        val prefs=AppPrefs(inst.targetContext)
        val serviceInfo=inst.uiAutomation.serviceInfo
        serviceInfo.flags=serviceInfo.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        inst.uiAutomation.serviceInfo=serviceInfo
        val settings=mapOf<String,Any>("mode" to "ZH26","animations" to false,"haptic" to false,"sound" to false,"aiConsent" to false,"settingsAppearancePinned" to false,"settingsPreviewTour" to false)
        val saved=prefs.raw.all.filterKeys {it in settings}
        try {
            prefs.raw.edit().apply {settings.forEach {(key,value)->when(value){is Boolean->putBoolean(key,value);is String->putString(key,value)}}}.commit()
            inst.context.startActivity(Intent().setClassName(inst.context.packageName,"me.djyx.modularime.ImeHostActivity")
                .putExtra("syntheticCorrectionAudit",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            // Layout readiness only. There is deliberately no sleep for dictionary/engine readiness.
            readyWindow()
            visibleFrame()
            "woaini".forEach {tap(it.toString())}
            waitFor("Native commands did not drain"){root()?.let {field<Int>(it.context as ModularImeService,"nativePending")==0}==true}
            main {assertEquals("woaini",field<EngineFrame>(root()!!.context as ModularImeService,"frame").raw)}
            tap("enter")
            waitFor("Raw Enter did not reach the synthetic host"){
                root()?.let {field<CommitController>(it.context as ModularImeService,"writer").context(40)=="woaini"}==true
            }
        }finally{
            if(tracing)inst.sendStatus(2,Bundle().apply {putString("stream","SYNTHETIC_COLD_WINDOW "+main {JSONArray(trace.toList()).toString()}+"\n")})
            prefs.raw.edit().apply {settings.keys.forEach(::remove);saved.forEach {(key,value)->when(value){is Boolean->putBoolean(key,value);is String->putString(key,value)}}}.commit()
        }
    }
    @Test fun actualChromiumEditorsKeepSuffixAcrossFrameworkRestart(){
        assumeTrue("Explicit local Chromium protocol replay",InstrumentationRegistry.getArguments().getString("browserWindow")=="true")
        selectIme()
        val prefs=AppPrefs(inst.targetContext)
        val settings=mapOf<String,Any>("mode" to "ZH26","private" to false,"learning" to false,"aiConsent" to false,
            "settingsAppearancePinned" to false,"settingsPreviewTour" to false,"screenPreeditLocation" to "menu")
        val saved=prefs.raw.all.filterKeys {it in settings}
        val serviceInfo=inst.uiAutomation.serviceInfo
        val savedFlags=serviceInfo.flags
        serviceInfo.flags=serviceInfo.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        inst.uiAutomation.serviceInfo=serviceInfo
        try {
            prefs.raw.edit().apply {settings.forEach {(key,value)->when(value){is Boolean->putBoolean(key,value);is String->putString(key,value)}}}.commit()
            val fieldBase=0x00aa0000+(SystemClock.uptimeMillis().toInt() and 0xffff)
            for((index,item) in listOf("textarea" to false,"editable" to false,"url" to false,"textarea" to true).withIndex()){
                val (kind,host)=item;val fieldId=fieldBase+index
                prefs.put("screenPreeditLocation",if(host)"host"else"menu")
                inst.context.startActivity(Intent().setClassName(inst.context.packageName,"me.djyx.modularime.BrowserHostActivity")
                    .putExtra("editorKind",kind).putExtra("fixtureFieldId",fieldId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                readyWindow(fieldId);visibleFrame()
                "woaini".forEach {id->main {root()!!.action(id.toString())}}
                waitFor("Chromium $kind did not retain the real spelling") {root()?.let {val s=it.context as ModularImeService;field<Int>(s,"nativePending")==0&&field<EngineFrame>(s,"frame").raw=="woaini"}==true}
                val epoch=main {field<SessionGate>(root()!!.context as ModularImeService,"gate").epoch}
                val identity=main {field<Any?>(root()!!.context as ModularImeService,"nativeEditorIdentity").toString()}
                main {root()!!.action("candidates")}
                var picked=false
                repeat(16){
                    if(!picked){
                        waitFor("Chromium candidate iterator did not finish"){root()?.let {!field<Boolean>(it.context as ModularImeService,"candidateLoading")}==true}
                        picked=main {val r=root()!!;val s=r.context as ModularImeService;val f=field<EngineFrame>(s,"expandedFrame");val c=f.candidates.firstOrNull {it.text=="我"}
                            if(c==null){r.action("candidate_load");false}else {r.action("candidate:${f.candidateVersion}:${c.index}");true}}
                    }
                }
                assertTrue("The real Chromium candidate menu had no prefix",picked)
                val requestedUntil=SystemClock.uptimeMillis()+10000
                var requested=false
                while(!requested&&SystemClock.uptimeMillis()<requestedUntil){
                    requested=inst.uiAutomation.windows.filter {it.root?.packageName==inst.context.packageName}.any {window->nodes(window.root).any {it.text?.toString()=="已请求浏览器输入重连"}}
                    if(!requested)SystemClock.sleep(20)
                }
                assertTrue("The real Chromium editor never requested restartInput",requested)
                SystemClock.sleep(400) // Let the real asynchronous framework restart arrive.
                main {
                    val s=root()!!.context as ModularImeService
                    val c=s.currentInputConnection
                    val e=c?.getExtractedText(android.view.inputmethod.ExtractedTextRequest(),0)
                    val meta=JSONObject().put("offset",e?.startOffset).put("length",e?.text?.length).put("selStart",e?.selectionStart).put("selEnd",e?.selectionEnd)
                        .put("partialStart",e?.partialStartOffset).put("partialEnd",e?.partialEndOffset)
                        .put("beforeLength",c?.getTextBeforeCursor(64,0)?.length).put("afterLength",c?.getTextAfterCursor(64,0)?.length)
                        .put("beforeCodepoints",c?.getTextBeforeCursor(8,0)?.toString()?.codePoints()?.toArray()?.joinToString(","))
                    assertEquals("Framework restart erased $kind (host=$host); before=$identity after="+field<Any?>(s,"nativeEditorIdentity")+
                        " start="+field<String>(s,"nativeStartDisposition")+" selection="+field<String>(s,"nativeSelectionDisposition")+" metadata="+meta,"aini",field<EngineFrame>(s,"frame").raw)
                    assertEquals(epoch,field<SessionGate>(s,"gate").epoch)
                    root()!!.action("enter")
                }
                waitFor("Chromium $kind lost or duplicated its committed prefix/tail") {root()?.let {val s=it.context as ModularImeService;field<Int>(s,"nativePending")==0&&field<CommitController>(s,"writer").context(40)=="我aini"}==true}
            }
        }finally {
            prefs.raw.edit().apply {settings.keys.forEach(::remove);saved.forEach {(key,value)->when(value){is Boolean->putBoolean(key,value);is String->putString(key,value)}}}.commit()
            serviceInfo.flags=savedFlags;inst.uiAutomation.serviceInfo=serviceInfo
        }
    }
}
