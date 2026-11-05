package me.djyx.modularime

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inspector.WindowInspector
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.ui.KeyView
import me.djyx.modularime.ui.KeyboardRoot
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Opt-in fixed corpus only. Actual screen keys, pixels and real candidate metadata.
 * No production input logger, invented candidates, user data export or cloud request. */
@RunWith(AndroidJUnit4::class)
class CandidateOrganizationAuditTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private val automation get()=inst.uiAutomation
    private fun <T> main(block:()->T):T {if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())return block();val value=AtomicReference<T>();inst.runOnMainSync {value.set(block())};return value.get()}
    private fun views(v:View):Sequence<View> = sequence {yield(v);if(v is ViewGroup)for(i in 0 until v.childCount)yieldAll(views(v.getChildAt(i)))}
    private fun nodes(n:AccessibilityNodeInfo?):Sequence<AccessibilityNodeInfo> = sequence {if(n!=null){yield(n);for(i in 0 until n.childCount)yieldAll(nodes(n.getChild(i)))}}
    private fun editor():AccessibilityNodeInfo {
        val wins=automation.windows
        check(wins.any {it.isFocused&&it.root?.packageName?.toString()=="me.djyx.modularime.test"}){"Only the synthetic host is allowed"}
        return wins.mapNotNull {it.root}.filter {it.packageName?.toString()=="me.djyx.modularime.test"}.asSequence().flatMap(::nodes)
            .first {it.viewIdResourceName=="android:id/edit"&&it.isEditable}
    }
    private fun root()=main {WindowInspector.getGlobalWindowViews().asSequence().flatMap(::views).filterIsInstance<KeyboardRoot>().firstOrNull {it.isShown&&it.context is ModularImeService}}
    private fun service()=root()?.context as? ModularImeService
    private fun field(s:ModularImeService,name:String)=ModularImeService::class.java.getDeclaredField(name).apply {isAccessible=true}.get(s)
    private fun point(v:View)=IntArray(2).also(v::getLocationOnScreen).let {it[0]+v.width/2f to it[1]+v.height/2f}
    private val injection by lazy {android.app.UiAutomation::class.java.getDeclaredMethod("injectInputEvent",InputEvent::class.java,Boolean::class.javaPrimitiveType,Boolean::class.javaPrimitiveType)}
    private fun tap(x:Float,y:Float,sync:Boolean=true){
        val t=SystemClock.uptimeMillis()
        for(a in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            val e=MotionEvent.obtain(t,SystemClock.uptimeMillis(),a,x,y,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
            try {check(injection.invoke(automation,e,sync&&a==MotionEvent.ACTION_UP,false) as Boolean)}finally {e.recycle()}
            if(a==MotionEvent.ACTION_DOWN)SystemClock.sleep(12)
        }
    }
    private fun swipe(x:Float,y:Float,end:Float){
        val t=SystemClock.uptimeMillis()
        for(i in 0..12){val a=when(i){0->MotionEvent.ACTION_DOWN;12->MotionEvent.ACTION_UP;else->MotionEvent.ACTION_MOVE}
            val e=MotionEvent.obtain(t,SystemClock.uptimeMillis(),a,x,y+(end-y)*i/12,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
            try {check(injection.invoke(automation,e,true,false) as Boolean)}finally {e.recycle()};SystemClock.sleep(16)
        }
    }
    private fun key(action:String,sync:Boolean=true):Pair<Float,Float>{val p=main {
        val keys=views(root()!!).filterIsInstance<KeyView>().filter {it.isShown}.toList()
        point(checkNotNull(keys.firstOrNull {it.spec.action==action}){"Visible key $action absent: ${keys.map {it.spec.action}}"})
    };tap(p.first,p.second,sync);return p}
    private fun waitFor(label:String,timeout:Long=18000,block:()->Boolean){val end=SystemClock.uptimeMillis()+timeout;while(SystemClock.uptimeMillis()<end){if(block())return;SystemClock.sleep(60)};error(label)}
    private fun candidates(frame:EngineFrame?)=JSONArray(frame?.candidates.orEmpty().map {c->JSONObject().put("text",c.text).put("source",c.source.name).put("index",c.index).put("comment",c.comment)
        .put("consumedRaw",c.consumedRaw).put("exactMatch",c.exactMatch?:JSONObject.NULL).put("nativeAbsolute",c.nativeAbsolute)
        .put("edits",JSONArray(c.corrections.map {e->JSONObject().put("kind",e.kind.name).put("start",e.start).put("end",e.end).put("replacement",e.replacement)}))})
    private fun frame(name:String):JSONObject {
        val s=service()?:return JSONObject();return main {val f=field(s,name) as?EngineFrame;JSONObject().put("raw",f?.raw.orEmpty()).put("preedit",f?.preedit.orEmpty()).put("candidates",candidates(f))}
    }
    private fun native():JSONArray {
        val s=service()?:return JSONArray();val all=JSONArray()
        for(offset in listOf(0,64,128)){
            val done=CountDownLatch(1);var value:EngineFrame?=null
            main {(field(s,"engine") as RimeEngine).command((field(s,"gate") as SessionGate).stamp(),10,offset){r->value=r.getOrThrow();done.countDown()}}
            check(done.await(12,TimeUnit.SECONDS));val f=value?:error("Native batch absent")
            val batch=candidates(f);for(i in 0 until batch.length())all.put(batch.get(i));if(!f.hasNext)break
        };return all
    }
    private fun capture(dir:File,name:String):JSONObject {
        editor();val image=automation.takeScreenshot()?:error("Missing screenshot")
        try {check(image.width==1080&&image.height==2400){"Calibrated phone viewport required"}
            val crop=Bitmap.createBitmap(image,0,1250,1080,1102)
            try {File(dir,"$name.png").outputStream().use {check(crop.compress(Bitmap.CompressFormat.PNG,100,it))}}finally {crop.recycle()}
        }finally {image.recycle()}
        val observed=JSONArray()
        for(w in automation.windows)if(w.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD)for(n in nodes(w.root)){
            val text=n.text?.toString().orEmpty();if(text.isBlank())continue;val b=Rect();n.getBoundsInScreen(b)
            observed.put(JSONObject().put("text",text).put("description",n.contentDescription?.toString().orEmpty()).put("rect",JSONArray(listOf(b.left,b.top,b.right,b.bottom))))
        }
        return JSONObject().put("image","$name.png").put("crop",JSONArray(listOf(0,1250,1080,2352))).put("nodes",observed)
    }
    @Test fun collectFixedCandidateOrganization(){
        val args=InstrumentationRegistry.getArguments();assumeTrue("Explicit candidate organization audit only",args.getString("candidateAudit")=="true")
        val engine=args.getString("engine")!!;require(engine in setOf("ifly","lanxin"))
        val profile=args.getString("profile")!!;require(profile.matches(Regex("[a-z0-9_-]{1,40}")))
        val corpus=JSONObject(inst.context.assets.open("candidate-organization/cases.json").bufferedReader().use {it.readText()});check(corpus.getBoolean("syntheticOnly"))
        val cases=corpus.getJSONArray("cases");val chosen=args.getString("caseIds","").split(',').filter {it.isNotBlank()}.toSet()
        val start=args.getString("start","0").toInt();val limit=args.getString("limit",cases.length().toString()).toInt();require(start>=0&&limit in 1..cases.length())
        val pages=args.getString("pages","2").toInt();require(pages in 1..4)
        val prefs=AppPrefs(inst.targetContext);val saved=prefs.raw.all.filterKeys {it in setOf("mode","learning","aiConsent","aiWake","aiInputMode","aiInline","aiProofread","layout","screenPreeditLocation")}
        val dir=File(inst.targetContext.filesDir,"candidate-organization/$engine-$profile").apply {mkdirs()};val result=File(dir,"results-$start.jsonl");check(!result.exists())
        val info=automation.serviceInfo;info.flags=info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;automation.serviceInfo=info
        try {
            if(engine=="lanxin")main {prefs.raw.edit().putString("mode","ZH26").putBoolean("learning",args.getString("learning")=="true").putBoolean("aiConsent",false).putBoolean("aiWake",false)
                .putBoolean("aiInputMode",false).putBoolean("aiInline",false).putBoolean("aiProofread",false).putString("layout","full").putString("screenPreeditLocation","menu").commit()}
            inst.context.startActivity(Intent().setClassName("me.djyx.modularime.test","me.djyx.modularime.ImeHostActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("syntheticCorrectionAudit",true))
            val pkg=if(engine=="ifly")"com.iflytek.inputmethod"else"me.djyx.modularime";var lastTap=0L
            waitFor("Host or keyboard failed to bind"){
                val host=runCatching {editor()}.getOrNull();val ready=automation.windows.any {it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD&&it.root?.packageName?.toString()==pkg}
                if(host!=null&&!ready&&SystemClock.uptimeMillis()-lastTap>1200){val b=Rect();host.getBoundsInScreen(b);tap(b.centerX().toFloat(),b.centerY().toFloat());lastTap=SystemClock.uptimeMillis()};host!=null&&ready
            };SystemClock.sleep(2500)
            if(engine=="lanxin"){
                waitFor("Verified native engine and real supplementary assets not ready",180000){val s=service();s!=null&&main {field(s,"engineAvailable")==true&&field(s,"lexicalReady")==true}}
                // Headless AVDs can still report a virtual QWERTY device with hw.keyboard=no.
                // Use the service's real explicit software-keyboard request, not fabricated frames.
                main {val s=service()!!;s.onShowInputRequested(android.view.inputmethod.InputMethod.SHOW_FORCED,false);s.showWindow(true)}
                waitFor("Actual software letter keys not shown"){main {root()?.let {views(it).filterIsInstance<KeyView>().any {it.isShown&&it.spec.action=="a"}}==true}}
            }
            val points=mutableMapOf<Char,Pair<Float,Float>>()
            for((letters,xs,y)in listOf(Triple("qwertyuiop",listOf(60,168,274,380,486,593,699,805,913,1018),1696),Triple("asdfghjkl",listOf(115,222,327,433,541,646,751,858,965),1865),Triple("zxcvbnm",listOf(220,327,433,540,646,752,858),2028)))letters.forEachIndexed {i,c->points[c]=xs[i].toFloat() to y.toFloat()}
            points['\'']=80f to 2028f
            var count=0
            for(index in start until minOf(start+limit,cases.length())){
                val case=cases.getJSONObject(index);val id=case.getString("id");if(chosen.isNotEmpty()&&id !in chosen)continue
                val raw=case.getString("raw");val before=case.optString("before");val after=case.optString("after")
                val node=editor();check(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply {putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,before+after)}))
                node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION,Bundle().apply {putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT,before.length);putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT,before.length)})
                SystemClock.sleep(300)
                if(before.isNotEmpty()||after.isNotEmpty())waitFor("Synthetic context selection failed"){
                    val current=editor();if(current.textSelectionStart==before.length&&current.textSelectionEnd==before.length)true else {
                        current.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION,Bundle().apply {putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT,before.length);putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT,before.length)});false
                    }
                }
                if(engine=="lanxin"){
                    // ACTION_SET_TEXT can restart this editor and restore the AVD's peripheral
                    // presentation. Explicitly request the real software surface for this case.
                    main {val s=service()!!;s.onShowInputRequested(android.view.inputmethod.InputMethod.SHOW_FORCED,false);s.showWindow(true)}
                    waitFor("Software keys absent after synthetic editor reset"){main {root()?.let {views(it).filterIsInstance<KeyView>().any {it.isShown&&it.isLaidOut&&!it.isLayoutRequested&&it.width>20&&it.height>20&&it.spec.action=="a"}}==true}}
                    // This is an ordering audit, not a key-latency benchmark. Let the explicitly
                    // remounted surface draw before measuring actual fixed touch coordinates.
                    SystemClock.sleep(160)
                }
                val started=SystemClock.uptimeMillis()
                val touches=JSONArray()
                raw.forEachIndexed {i,c->val p=if(engine=="lanxin")key(if(c=='\'')"apostrophe"else c.toString(),i==raw.lastIndex)else points.getValue(c).also {tap(it.first,it.second,i==raw.lastIndex)}
                    touches.put(JSONObject().put("key",c.toString()).put("x",p.first.toDouble()).put("y",p.second.toDouble()));SystemClock.sleep(45)}
                val typed=SystemClock.uptimeMillis()
                SystemClock.sleep(1000)
                val row=JSONObject().put("case",case).put("engine",engine).put("profile",profile).put("touches",touches).put("learningEnabled",if(engine=="lanxin")args.getString("learning")=="true"else JSONObject.NULL).put("strip",capture(dir,"$id-strip"))
                if(engine=="lanxin"){row.put("frame",frame("frame"));row.put("native",native())}
                if(engine=="ifly")tap(994f,1515f)else key("candidates")
                SystemClock.sleep(400)
                val screens=JSONArray();repeat(pages){page->
                    if(page>0){if(engine=="ifly")tap(994f,2028f)else {val b=main {val a=IntArray(2);root()!!.getLocationOnScreen(a);a[1]};swipe(540f,b+650f,b+160f)};SystemClock.sleep(300)}
                    screens.put(capture(dir,"$id-page-$page"))
                };row.put("pages",screens)
                if(engine=="lanxin")row.put("expanded",frame("expandedFrame"))
                if(engine=="ifly")tap(994f,2190f)else key("back_panel")
                SystemClock.sleep(120)
                if(engine=="ifly")tap(994f,2190f)else key("enter")
                SystemClock.sleep(400)
                val host=editor();val text=if(host.isShowingHintText)""else host.text?.toString().orEmpty()
                row.put("returnedHost",text).put("rawVerified",text==before+raw+after||engine=="ifly"&&text==before+raw.replace("'","")+after).put("typedMs",typed-started).put("caseWallMs",SystemClock.uptimeMillis()-started)
                result.appendText(row.toString()+"\n");count++
                if(count%10==0)inst.sendStatus(2,Bundle().apply {putString("stream","CANDIDATE AUDIT $engine $profile count=$count last=$id\n")})
            }
            check(count>0);if(chosen.isNotEmpty())assertEquals(chosen.size,count)
        }finally {
            if(engine=="lanxin")main {prefs.raw.edit().apply {listOf("mode","learning","aiConsent","aiWake","aiInputMode","aiInline","aiProofread","layout","screenPreeditLocation").forEach(::remove);saved.forEach {(k,v)->when(v){is Boolean->putBoolean(k,v);is String->putString(k,v)}}}.commit()}
        }
    }

    /** Sample real prefix adoption after the untouched ordering matrix; physical positions are
     * recorded rather than pretending a long adaptive tile has a fixed candidate index. */
    @Test fun probeIflyPrefixConsumption(){
        val args=InstrumentationRegistry.getArguments()
        assumeTrue("Explicit synthetic IFLY prefix probe only",args.getString("prefixProbe")=="true")
        val profile=args.getString("profile")!!;require(profile.matches(Regex("[a-z0-9_-]{1,40}")))
        val chosen=args.getString("caseIds")!!.split(',').toSet()
        val corpus=JSONObject(inst.context.assets.open("candidate-organization/cases.json").bufferedReader().use {it.readText()})
        check(corpus.getBoolean("syntheticOnly"));val cases=corpus.getJSONArray("cases")
        val info=automation.serviceInfo;info.flags=info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;automation.serviceInfo=info
        val dir=File(inst.targetContext.filesDir,"candidate-organization/ifly-$profile").apply {mkdirs()}
        val result=File(dir,"prefix-probes.jsonl");check(!result.exists())
        inst.context.startActivity(Intent().setClassName("me.djyx.modularime.test","me.djyx.modularime.ImeHostActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("syntheticCorrectionAudit",true))
        waitFor("Synthetic host and IFLY keyboard absent") {runCatching {editor()}.isSuccess&&automation.windows.any {it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD&&it.root?.packageName?.toString()=="com.iflytek.inputmethod"}}
        SystemClock.sleep(1600)
        val keys=mutableMapOf<Char,Pair<Float,Float>>()
        for((letters,xs,y)in listOf(Triple("qwertyuiop",listOf(60,168,274,380,486,593,699,805,913,1018),1696),Triple("asdfghjkl",listOf(115,222,327,433,541,646,751,858,965),1865),Triple("zxcvbnm",listOf(220,327,433,540,646,752,858),2028)))letters.forEachIndexed {i,c->keys[c]=xs[i].toFloat() to y.toFloat()}
        keys['\'']=80f to 2028f
        fun text():String {val n=editor();return if(n.isShowingHintText)""else n.text?.toString().orEmpty()}
        var count=0
        for(i in 0 until cases.length()){
            val case=cases.getJSONObject(i);val id=case.getString("id");if(id !in chosen)continue
            for((sample,y)in listOf(1670f,1845f,2018f,2190f).withIndex()){
                editor().performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply {putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"")})
                SystemClock.sleep(300)
                val raw=case.getString("raw")
                raw.forEachIndexed {index,c->keys.getValue(c).let {tap(it.first,it.second,index==raw.lastIndex)};SystemClock.sleep(45)}
                SystemClock.sleep(900);tap(994f,1515f);SystemClock.sleep(350)
                val before=capture(dir,"$id-$sample-before")
                tap(100f,y);SystemClock.sleep(450)
                val after=capture(dir,"$id-$sample-after");val clicked=text()
                val screenshot=automation.takeScreenshot()!!
                val pixel=try {screenshot.getPixel(990,2220)}finally {screenshot.recycle()}
                val expanded=android.graphics.Color.blue(pixel)>170&&android.graphics.Color.red(pixel)<120
                if(expanded){tap(994f,2190f);SystemClock.sleep(150)}
                tap(994f,2190f);SystemClock.sleep(350)
                result.appendText(JSONObject().put("case",case).put("sampleRow",sample).put("selectionPoint",JSONArray(listOf(100,y.toInt())))
                    .put("before",before).put("after",after).put("hostAfterClick",clicked).put("expandedAfterClick",expanded).put("hostAfterRawEnter",text()).toString()+"\n")
                count++
            }
            inst.sendStatus(2,Bundle().apply {putString("stream","PREFIX PROBE count=$count last=$id\n")})
        }
        assertEquals(chosen.size*4,count)
    }
}
