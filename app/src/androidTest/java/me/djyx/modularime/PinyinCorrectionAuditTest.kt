package me.djyx.modularime

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.input.InputManager
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.data.AppPrefs
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Opt-in synthetic corpus only. Types through the actual screen keys, never injects pinyin text. */
@RunWith(AndroidJUnit4::class)
class PinyinCorrectionAuditTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private val automation get()=inst.uiAutomation
    // Android's two-argument test API waits for window animations on every key.
    // The platform test overload avoids changing the intended synthetic cadence.
    private val directInjection by lazy {runCatching {android.app.UiAutomation::class.java.getDeclaredMethod("injectInputEvent",InputEvent::class.java,Boolean::class.javaPrimitiveType,Boolean::class.javaPrimitiveType)}.getOrNull()}
    private var asynchronous=false
    private var holdMs=6L
    private val inputManager get()=inst.targetContext.getSystemService(InputManager::class.java)
    private val managerInjection by lazy {runCatching {InputManager::class.java.getMethod("injectInputEvent",InputEvent::class.java,Int::class.javaPrimitiveType)}.getOrNull()}
    private fun nodes(root:AccessibilityNodeInfo?):Sequence<AccessibilityNodeInfo> = sequence {
        if(root!=null){yield(root);for(i in 0 until root.childCount)yieldAll(nodes(root.getChild(i)))}
    }
    private fun editor():AccessibilityNodeInfo {
        val windows=automation.windows
        check(windows.any {it.isFocused&&it.root?.packageName?.toString()=="me.djyx.modularime.test"}){"Only the dedicated synthetic host may be foreground"}
        return windows.asSequence().mapNotNull {it.root}
            .filter {it.packageName?.toString()=="me.djyx.modularime.test"}.flatMap(::nodes)
            .firstOrNull {it.viewIdResourceName=="android:id/edit"&&it.isEditable}?:error("Synthetic audit editor is not the foreground host")
    }
    private fun tap(x:Float,y:Float,gap:Long,barrier:Boolean=false){
        val now=SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            val event=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,x,y,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
            try{
                val injected=if(asynchronous&&managerInjection!=null)managerInjection!!.invoke(inputManager,event,if(barrier&&action==MotionEvent.ACTION_UP)2 else 0) as Boolean
                    else directInjection?.invoke(automation,event,!asynchronous||barrier,false) as? Boolean ?: automation.injectInputEvent(event,!asynchronous||barrier)
                check(injected)
            }finally{event.recycle()}
            if(action==MotionEvent.ACTION_DOWN)SystemClock.sleep(holdMs)
        }
        if(gap>holdMs)SystemClock.sleep(gap-holdMs)
    }
    private fun snapshot(folder:File,name:String,top:Int,bottom:Int){
        val screenshot=automation.takeScreenshot()?:error("No native audit capture")
        try{
            require(top>=0&&bottom<=screenshot.height&&bottom>top)
            val crop=Bitmap.createBitmap(screenshot,0,top,screenshot.width,bottom-top)
            try{File(folder,name+".png").outputStream().use {check(crop.compress(Bitmap.CompressFormat.PNG,100,it))}}finally{crop.recycle()}
        }finally{screenshot.recycle()}
    }
    @Test fun measureSyntheticPinyinCorpus(){
        val args=InstrumentationRegistry.getArguments()
        assumeTrue("Explicit synthetic screen-keyboard audit only",args.getString("correctionAudit")=="true")
        val engine=args.getString("engine")?:error("Missing engine")
        require(engine in setOf("ifly","lanxin"))
        val declaredMode=args.getString("mode","ZH26");require(declaredMode in setOf("ZH26","ZH9","EN26"))
        val profile=args.getString("profile","offline");require(profile.matches(Regex("[a-z0-9_-]{1,40}")))
        val info=automation.serviceInfo
        info.flags=info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        automation.serviceInfo=info
        // Starting instrumentation restarts its target process, including our own IME.
        // Recreate only the known test host inside the running test so Android rebinds it.
        if(engine=="lanxin"||args.getString("relaunchHost")=="true"){
            if(engine=="lanxin"){
                // Configuration only, through the same preferences as the native picker.
                // Candidate generation and screen-key actions remain production code.
                val testPrefs=AppPrefs(inst.targetContext);testPrefs.mode=InputMode.valueOf(declaredMode)
                args.getString("englishWordMode")?.let {require(it in setOf("true","false"));testPrefs.put("englishWordMode",it=="true")}
            }
            val launch=Intent().setClassName("me.djyx.modularime.test","me.djyx.modularime.ImeHostActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            val inputKind=args.getString("auditInputKind","text")
            require(inputKind in setOf("text","password","email","url","number","no-learning"))
            launch.putExtra("syntheticCorrectionAudit",true).putExtra("auditInputKind",inputKind)
            if(inputKind=="password")launch.putExtra("password",true)
            inst.context.startActivity(launch)
        }
        val expectedIme=if(engine=="ifly")"com.iflytek.inputmethod"else"me.djyx.modularime"
        val readyDeadline=SystemClock.uptimeMillis()+15000
        var lastReadyTap=SystemClock.uptimeMillis();var readinessTapCount=0
        while(true){
            val hostReady=runCatching {editor()}.isSuccess
            val imeReady=automation.windows.any {it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD&&it.root?.packageName?.toString()==expectedIme}
            if(hostReady&&imeReady)break
            check(SystemClock.uptimeMillis()<readyDeadline){"Synthetic host/IME did not become ready"}
            if(hostReady&&!imeReady&&SystemClock.uptimeMillis()-lastReadyTap>800){
                // Instrumentation has just restarted its own IME process. The
                // host's initial showSoftInput may precede Android's rebind.
                // Re-tap only the guarded empty audit editor, as a user would.
                val bounds=Rect();editor().getBoundsInScreen(bounds)
                tap(bounds.centerX().toFloat(),bounds.centerY().toFloat(),50,true)
                lastReadyTap=SystemClock.uptimeMillis();readinessTapCount++
            }
            SystemClock.sleep(100)
        }
        SystemClock.sleep(args.getString("warmupMs",if(engine=="lanxin")"2000"else"200").toLong().also {require(it in 0..15000)})
        val corpusName=args.getString("corpus","cases");require(corpusName in setOf("cases","interactions"))
        val corpus=inst.context.assets.open("correction-audit/$corpusName.json").bufferedReader().use {JSONObject(it.readText())}
        require(corpus.getBoolean("syntheticOnly"))
        val cases=corpus.getJSONArray("cases");val start=args.getString("start","0").toInt();val limit=args.getString("limit","20").toInt()
        require(start in 0 until cases.length()&&limit in 1..cases.length())
        val interval=args.getString("intervalMs","35").toLong().also {require(it in 8..250)}
        holdMs=args.getString("holdMs","6").toLong().also {require(it in 6..80)}
        val settle=args.getString("settleMs","400").toLong().also {require(it in 100..4000)}
        val resetWait=args.getString("resetWaitMs","60").toLong().also {require(it in 60..2000)}
        asynchronous=args.getString("asyncInjection")=="true"
        if(asynchronous)automation.adoptShellPermissionIdentity("android.permission.INJECT_EVENTS")
        val captureSteps=args.getString("captureSteps")=="true"
        val perturbAt=args.getString("perturbAt","-1").toInt().also {require(it in -1..511)}
        val selected=args.getString("caseIds","").split(',').filter {it.isNotEmpty()}.toSet()
        require(selected.all {it.matches(Regex("[0-9]{4}"))})
        val dx=args.getString("dx","0").toFloat();val dy=args.getString("dy","0").toFloat()
        val qy=args.getString("qy","1696").toFloat();val ay=args.getString("ay","1865").toFloat();val zy=args.getString("zy","2028").toFloat()
        val xs=args.getString("xs","60,168,274,380,486,593,699,805,913,1018").split(',').map {it.toFloat()}
        val ax=args.getString("ax","115,222,327,433,541,646,751,858,965").split(',').map {it.toFloat()}
        val zx=args.getString("zx","220,327,433,540,646,752,858").split(',').map {it.toFloat()}
        require(xs.size==10&&ax.size==9&&zx.size==7)
        val keys=mutableMapOf<Char,Pair<Float,Float>>()
        for((letters,positions,y) in listOf(Triple("qwertyuiop",xs,qy),Triple("asdfghjkl",ax,ay),Triple("zxcvbnm",zx,zy)))letters.forEachIndexed {i,c->keys[c]=positions[i]+dx to y+dy}
        keys['\'']=args.getString("apostropheX","80").toFloat()+dx to zy+dy
        if(declaredMode=="ZH9")for(n in 1..9){keys[('0'.code+n).toChar()]=listOf(300f,540f,780f)[(n-1)%3]+dx to listOf(qy,ay,zy)[(n-1)/3]+dy}
        val back=args.getString("backX","994").toFloat()+dx to args.getString("backY",zy.toString()).toFloat()+dy
        val accept=args.getString("acceptWith","none");require(accept in setOf("none","candidate","space","enter"))
        val acceptX=args.getString("acceptX",when(accept){"space"->"540";"enter"->"994";else->"80"}).toFloat()
        val acceptY=args.getString("acceptY",if(accept=="candidate")"1545"else"2190").toFloat()
        val top=args.getString("cropTop","1350").toInt();val bottom=args.getString("cropBottom","1630").toInt()
        val folder=File(inst.targetContext.filesDir,"pinyin-correction-audit/$engine-$profile").apply {mkdirs()}
        val results=File(folder,"results-$start.jsonl")
        require(!results.exists()){ "Refusing to overwrite an earlier audit batch" }
        editor() // Never collect screenshots or enter test strings in another application.
        var previousLength=args.getString("initialClearLength","0").toInt().also {require(it in 0..200)}
        var completed=0
        for(index in start until minOf(cases.length(),start+limit)){
            if(selected.isNotEmpty()&&cases.getJSONObject(index).getString("id") !in selected)continue
            val phaseStart=SystemClock.uptimeMillis()
            val case=cases.getJSONObject(index);val raw=case.getString("raw")
            require(case.getString("mode")==declaredMode)
            require(raw.all {it in keys})
            val field=editor()
            // An accepted composition has no pending spelling to erase. Sending a
            // redundant burst here can reach the asynchronously seeded context later.
            if(accept=="none"&&previousLength>0){
                repeat(previousLength+2){tap(back.first,back.second,8,it==previousLength+1)}
                SystemClock.sleep(resetWait)
            }
            val before=case.optString("before");val after=case.optString("after")
            check(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply {putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,before+after)}))
            if(before.isNotEmpty()||after.isNotEmpty()){
                // Accessibility text/selection acknowledgements can race each other.
                // Judge the fresh editor state, not the Boolean of a now-no-op action.
                val selectionDeadline=SystemClock.uptimeMillis()+1500
                while(true){
                    val current=editor().apply {refresh()}
                    if(current.textSelectionStart==before.length&&current.textSelectionEnd==before.length)break
                    check(SystemClock.uptimeMillis()<selectionDeadline){"Synthetic context selection did not settle"}
                    current.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION,Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT,before.length)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT,before.length)
                    })
                    SystemClock.sleep(50)
                }
            }
            SystemClock.sleep(resetWait)
            val began=SystemClock.uptimeMillis()
            raw.forEachIndexed {i,letter->
                val normal=keys.getValue(letter)
                val point=if(i==perturbAt)args.getString("perturbX",normal.first.toString()).toFloat() to args.getString("perturbY",normal.second.toString()).toFloat() else normal
                tap(point.first,point.second,interval,i==raw.lastIndex)
                if(captureSteps){SystemClock.sleep(settle);snapshot(folder,case.getString("id")+"-step-"+(i+1),top,bottom)}
            }
            val typed=SystemClock.uptimeMillis();SystemClock.sleep(settle)
            field.refresh();val host=field;val observed=JSONArray()
            val expectedPackage=if(engine=="ifly")"com.iflytek.inputmethod"else"me.djyx.modularime"
            if(engine=="lanxin")for(window in automation.windows){val root=window.root?:continue;if(root.packageName?.toString()!=expectedPackage)continue
                for(node in nodes(root)){val bounds=Rect();node.getBoundsInScreen(bounds)
                    if(bounds.centerY() !in top..bottom)continue
                    val text=node.text?.toString().orEmpty();val description=node.contentDescription?.toString().orEmpty()
                    if(text.isNotEmpty()||description.isNotEmpty())observed.put(JSONObject().put("text",text).put("description",description).put("bounds",bounds.flattenToString())
                        .put("class",node.className?.toString()).put("enabled",node.isEnabled).put("clickable",node.isClickable))
                }
            }
            val captureStart=SystemClock.uptimeMillis()
            snapshot(folder,case.getString("id"),top,bottom)
            val row=JSONObject().put("case",case).put("engine",engine).put("profile",profile).put("typedMs",typed-began)
                .put("readinessTapCount",readinessTapCount)
                .put("settleMs",settle).put("intervalMs",interval).put("cropTop",top).put("cropBottom",bottom).put("a11y",observed)
                .put("holdMs",holdMs).put("resetWaitMs",resetWait)
                .put("asynchronousInjection",asynchronous).put("platformInjectionOverload",directInjection!=null)
                .put("directInputManager",asynchronous&&managerInjection!=null)
                .put("capturedSteps",captureSteps)
                .put("perturbAt",perturbAt).put("perturbX",args.getString("perturbX")).put("perturbY",args.getString("perturbY"))
                .put("resetMs",began-phaseStart).put("readMs",captureStart-typed-settle).put("captureMs",SystemClock.uptimeMillis()-captureStart)
                .put("hostText",if(host.isShowingHintText)""else host.text?.toString().orEmpty())
            if(accept!="none"){
                tap(acceptX,acceptY,50,true);SystemClock.sleep(settle)
                val after=editor();row.put("acceptedWith",accept).put("afterHostText",if(after.isShowingHintText)""else after.text?.toString().orEmpty())
                snapshot(folder,case.getString("id")+"-accepted",top,bottom)
            }
            results.appendText(row.toString()+"\n")
            previousLength=raw.length
            completed++
            if(completed%20==0)inst.sendStatus(2,Bundle().apply {putString("stream","AUDIT $engine $profile completed=$completed last=${case.getString("id")}\n")})
        }
        // Only a non-accepting batch can still have an unconfirmed composition.
        if(accept=="none"&&args.getString("keepComposition")!="true")repeat(previousLength+2){tap(back.first,back.second,8,it==previousLength+1)}
        assertTrue(results.isFile)
        if(selected.isNotEmpty())assertEquals("Some requested synthetic cases were not exercised",selected.size,completed)
        if(asynchronous)automation.dropShellPermissionIdentity()
    }
}
