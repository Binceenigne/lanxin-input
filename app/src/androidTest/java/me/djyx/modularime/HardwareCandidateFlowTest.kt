package me.djyx.modularime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.KeyboardRoot
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Real Rime and native Views, with only synthetic input in a dedicated private test context.
 * PNGs are native View renders, not screenshots of another app or visual timing evidence. */
@RunWith(AndroidJUnit4::class)
class HardwareCandidateFlowTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {
        val value=AtomicReference<T>();instrumentation.runOnMainSync {value.set(block())};return value.get()
    }
    private fun <T> result(start:((Result<T>)->Unit)->Unit):T {
        val done=CountDownLatch(1);val value=AtomicReference<Result<T>>()
        start {value.set(it);done.countDown()}
        assertTrue("Isolated native operation timed out",done.await(180,TimeUnit.SECONDS))
        return value.get().getOrThrow()
    }
    private fun reset(context:ResourceTestFixtures.IsolatedContext){
        result<Unit> {RimeEngine.withIsolatedRuntimeForTest(context,{Unit},it)}
    }
    private fun native(block:(ResourceTestFixtures.IsolatedContext,RimeEngine,SessionStamp)->Unit){
        val context=ResourceTestFixtures.isolatedContext("hardware-flow")
        var engine:RimeEngine?=null
        try {
            ResourceTestFixtures.seedDictionaries(context);reset(context)
            val current=RimeEngine(context);engine=current
            val stamp=SessionStamp(1,0)
            result<EngineFrame> {current.start(stamp,InputMode.ZH26,false,result=it)}
            block(context,current,stamp)
        }finally {
            try {engine?.let {it.close();reset(context)}}finally {ResourceTestFixtures.cleanup(context)}
        }
    }
    private fun command(engine:RimeEngine,stamp:SessionStamp,op:Int,value:Int=0)=
        result<EngineFrame> {engine.command(stamp,op,value,it)}
    private fun spelling(engine:RimeEngine,stamp:SessionStamp,raw:String):EngineFrame {
        command(engine,stamp,4)
        var frame=EngineFrame()
        raw.forEach {frame=command(engine,stamp,1,it.code)}
        assertEquals("The engine did not retain the synthetic input",raw,frame.raw)
        return frame
    }

    @Test fun declinedPhysicalConfirmationAndTheNextLetterStayOnTheSameNativeQueue()=native {_,engine,stamp->
        // Find a real unhandled digit in the empty schema; op12 must commit it itself.
        val digit=('1'..'9').firstOrNull {
            command(engine,stamp,4)
            val probe=command(engine,stamp,1,it.code)
            !probe.handled&&probe.commit.isEmpty()&&probe.raw.isEmpty()
        }
        assertNotNull("The real schema supplied no unhandled confirmation fixture",digit)
        command(engine,stamp,4)
        val done=CountDownLatch(2);val frames=mutableListOf<EngineFrame>()
        val failure=AtomicReference<Throwable?>()
        fun receive(value:Result<EngineFrame>){
            value.onSuccess {frames.add(it)}.onFailure {failure.set(it)};done.countDown()
        }
        engine.command(stamp,12,digit!!.code,::receive)
        engine.command(stamp,1,'n'.code,::receive)
        assertTrue("The two ordered commands did not complete",done.await(30,TimeUnit.SECONDS))
        failure.get()?.let {throw it}
        assertEquals(2,frames.size)
        assertEquals(digit.toString(),frames[0].commit);assertEquals("",frames[0].raw)
        assertEquals("",frames[1].commit);assertEquals("n",frames[1].raw)
        assertEquals("n",command(engine,stamp,7).commit)
    }

    @Test fun iteratorCandidatesKeepAbsoluteSelectionAfterNativeMenuPaging()=native {_,engine,stamp->
        val first=spelling(engine,stamp,"ni")
        assertTrue(first.hasNext)
        val next=command(engine,stamp,5)
        assertTrue("The real native menu did not move",next.page>0)
        val offset=next.candidates.size+3
        val expanded=command(engine,stamp,10,offset)
        assertTrue("The real iterator did not supply a later page",expanded.candidates.isNotEmpty())
        val chosen=expanded.candidates.first()
        assertEquals(offset,chosen.index)
        val selected=command(engine,stamp,11,chosen.index)
        assertEquals("An absolute iterator index selected a different menu item",chosen.text,selected.commit)
        assertEquals("",selected.raw)
    }

    @Test fun realRimeStripAndCardRenderWithTransientPointerHighlightAndIndependentPreedit()=native {context,engine,stamp->
        val frame=spelling(engine,stamp,"nihao").copy(candidateVersion=1)
        assertTrue(frame.candidates.size>=3)
        val evidence=JSONArray()
        main {
            val prefs=AppPrefs(context)
            prefs.raw.edit().putBoolean("animations",false).putBoolean("haptic",false).putBoolean("sound",false)
                .putBoolean("aiConsent",false).putBoolean("learning",false).putBoolean("backgroundEnabled",false)
                .putString("theme","porcelain").putString("themeLight","porcelain").putString("colorMode","light").commit()
            val feedback=Feedback(context,prefs)
            val actions=mutableListOf<String>()
            val root=KeyboardRoot(context,prefs,feedback){actions.add(it)}
            val scene=FrameLayout(context)
            val editor=EditText(context).apply {setSingleLine();textSize=18f;setPadding(root.dp(12),root.dp(10),root.dp(12),root.dp(10));setText("固定测试输入：");setSelection(length())}
            val connection=editor.onCreateInputConnection(EditorInfo())!!
            val writer=CommitController {connection}
            val width=root.dp(720);val height=root.dp(400)
            scene.setBackgroundColor(root.theme.canvas.toInt())
            scene.addView(editor,FrameLayout.LayoutParams(-1,root.dp(64)).apply {leftMargin=root.dp(24);rightMargin=root.dp(24);topMargin=root.dp(54)})
            scene.addView(root,FrameLayout.LayoutParams(-1,-1))
            root.keyboard(InputMode.ZH26);root.hardwareMode=true;root.setFloatingViewportHeight(height)
            val directory=File(instrumentation.targetContext.cacheDir,"peripheral-review").apply {check(isDirectory||mkdirs())}
            try {
                for(style in listOf("strip","card")){
                    prefs.put("hardwareLayout",style)
                    val profile=HardwareCandidates.profile(prefs::text,prefs::number)
                    writer.compose(if(profile.hostPreedit)frame.preedit.ifEmpty {frame.raw}else "")
                    root.frame(frame);root.hardwareCandidates(frame,selected=0,next=true)
                    root.hardwareAnchor(CursorAnchorInfo.Builder().setMatrix(Matrix())
                        .setInsertionMarkerLocation(root.dp(36).toFloat(),root.dp(120).toFloat(),root.dp(140).toFloat(),root.dp(148).toFloat(),CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION).build())
                    scene.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
                    scene.layout(0,0,width,height)
                    val slot=root.getChildAt(1)
                    assertEquals(root.dp(profile.rowHeight*(if(profile.card||!profile.hostPreedit)2 else 1)+if(profile.card||!profile.hostPreedit)1 else 0),slot.height)
                    assertTrue(slot.left>=0&&slot.right<=width&&slot.top>=0&&slot.bottom<=height)
                    val items=descendants(root).filterIsInstance<TextView>().filter {it.tag?.toString()?.startsWith("hardware_candidate_")==true}
                    assertEquals(minOf(frame.candidates.size,profile.count),items.size)
                    assertEquals("1 ${frame.candidates[0].text}",items[0].text.toString())
                    assertTrue(items[0].isSelected);assertFalse(items[1].isSelected)
                    pointer(items[1],MotionEvent.ACTION_HOVER_ENTER)
                    assertFalse(items[0].isSelected);assertTrue(items[1].isSelected)
                    pointer(items[1],MotionEvent.ACTION_HOVER_EXIT)
                    assertTrue(items[0].isSelected);assertFalse(items[1].isSelected)
                    pointer(items[2],MotionEvent.ACTION_DOWN)
                    assertFalse(items[0].isSelected);assertTrue(items[2].isSelected)
                    pointer(items[2],MotionEvent.ACTION_CANCEL)
                    assertTrue(items[0].isSelected);assertFalse(items[2].isSelected)
                    assertTrue(items[1].performClick())
                    assertEquals("candidate:${frame.candidateVersion}:${frame.candidates[1].index}",actions.last())
                    val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
                    try {
                        scene.draw(Canvas(bitmap))
                        File(directory,"hardware-$style.png").outputStream().use {assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
                    }finally {bitmap.recycle()}
                    evidence.put(JSONObject().put("file","hardware-$style.png").put("width",width).put("height",height)
                        .put("style",style).put("hostPreedit",profile.hostPreedit).put("candidateCount",items.size))
                }
                File(directory,"hardware-evidence.json").writeText(JSONObject().put("format",1).put("syntheticInput",true)
                    .put("realRime",true).put("captureType","native-view-render").put("images",evidence).toString(2))
            }finally {writer.finish();root.dispose();feedback.close()}
        }
    }
    private fun descendants(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap {descendants(view.getChildAt(it))}else emptyList()
    private fun pointer(view:View,action:Int){
        val now=SystemClock.uptimeMillis();val event=MotionEvent.obtain(now,now,action,view.width/2f,view.height/2f,0)
        val hover=action==MotionEvent.ACTION_HOVER_ENTER||action==MotionEvent.ACTION_HOVER_EXIT
        event.source=if(hover)InputDevice.SOURCE_MOUSE else InputDevice.SOURCE_TOUCHSCREEN
        try {if(hover)view.dispatchGenericMotionEvent(event)else view.dispatchTouchEvent(event)}finally {event.recycle()}
    }
}
