package me.djyx.modularime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
import kotlin.math.abs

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

    @Test fun selectingOnlyTheFirstSyllableCommitsItAndKeepsTheRealSuffix()=native {_,engine,stamp->
        for(raw in listOf("woaini","wo'aini")){
            spelling(engine,stamp,raw)
            val first=command(engine,stamp,10)
            val choice=first.candidates.firstOrNull {it.text=="我"}
                ?:throw AssertionError("Real Rime supplied no first-syllable candidate in its first 64 items")
            val selected=command(engine,stamp,11,choice.index)
            assertEquals("我",selected.commit)
            assertEquals("aini",selected.raw)
            assertTrue(selected.candidates.isNotEmpty())
            val next=command(engine,stamp,11,0)
            assertEquals("爱你",next.commit)
            assertEquals("",next.raw)
        }
    }

    @Test fun idleEnglishControlsAndShortRealCandidatePagesMeasureToContent()=native {context,engine,stamp->
        val frame=spelling(engine,stamp,"ni").copy(candidateVersion=2)
        assertTrue(frame.candidates.size>=2)
        main {
            val prefs=AppPrefs(context)
            prefs.raw.edit().putBoolean("animations",false).putBoolean("haptic",false).putBoolean("sound",false)
                .putBoolean("backgroundEnabled",false).putString("screenPreeditLocation","host").commit()
            val feedback=Feedback(context,prefs);val actions=mutableListOf<String>()
            val root=KeyboardRoot(context,prefs,feedback){actions.add(it)}
            val width=root.dp(720);val height=root.dp(400)
            fun layout(){
                repeat(2){root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));root.layout(0,0,width,height)}
            }
            try {
                for(style in listOf("strip","card")){
                    prefs.put("hardwareLayout",style);prefs.put(if(style=="card")"hardwareCardMaxWidth"else"hardwareStripMaxWidth",960)
                    root.keyboard(InputMode.EN26);root.hardwareMode=true;root.frame(EngineFrame());layout()
                    val slot=root.getChildAt(1);val menu=descendants(slot).single {it.tag=="hardware_candidate_menu"}
                    assertEquals("Idle English tools were hidden",View.VISIBLE,slot.visibility)
                    assertEquals("Idle English menu kept a blank candidate row",root.dp(HardwareCandidates.profile(prefs::text,prefs::number).rowHeight),menu.height)
                    assertTrue("Idle English menu filled its maximum width ($style menu=${menu.width}, slot=${slot.width}, cap=${width-root.dp(16)})",menu.width in 1 until width-root.dp(16))
                    val language=descendants(menu).filterIsInstance<TextView>().single {it.contentDescription=="切换中英文；长按打开屏幕键盘"}
                    assertEquals("英",language.text.toString());assertEquals(root.dp(32),language.width)
                    assertTrue(language.performClick());assertEquals("hardware_language",actions.last())
                    root.keyboard(InputMode.ZH26)
                    root.frame(frame.copy(candidates=frame.candidates.take(1),hasNext=false));layout()
                    assertTrue("A one-word real page retained blank maximum-width space ($style menu=${menu.width}, slot=${slot.width}, cap=${width-root.dp(16)})",menu.width in 1 until width-root.dp(16))
                    val oneWidth=menu.width
                    root.frame(frame.copy(candidates=frame.candidates.take(2),hasNext=false));layout()
                    assertTrue(menu.width>=oneWidth)
                    val profile=HardwareCandidates.profile(prefs::text,prefs::number)
                    assertEquals(style=="strip",profile.hostPreedit)
                    assertEquals("host",prefs.text("screenPreeditLocation"))
                    if(style=="card")assertTrue(descendants(menu).filterIsInstance<TextView>().any {it.text.toString()==frame.preedit.ifEmpty {frame.raw}})
                }
            }finally {root.dispose();feedback.close()}
        }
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
                    val initiallyOffscreen=items.any {textOutsideViewport(it)}
                    settleCapture(scene,width,height)
                    items.forEach {assertVisibleTextLayout(it)}
                    assertTrue(items[0].isSelected);assertFalse(items[1].isSelected)
                    val backgrounds=items.map {it.background}
                    pointer(items[1],MotionEvent.ACTION_HOVER_ENTER)
                    assertFalse(items[0].isSelected);assertTrue(items[1].isSelected)
                    pointer(items[1],MotionEvent.ACTION_HOVER_EXIT)
                    assertTrue(items[0].isSelected);assertFalse(items[1].isSelected)
                    pointer(items[2],MotionEvent.ACTION_DOWN)
                    assertFalse(items[0].isSelected);assertTrue(items[2].isSelected)
                    pointer(items[2],MotionEvent.ACTION_CANCEL)
                    assertTrue(items[0].isSelected);assertFalse(items[2].isSelected)
                    items.forEachIndexed {index,item->assertSame("Pointer highlighting replaced a candidate background",backgrounds[index],item.background)}
                    assertTrue(items[1].performClick())
                    assertEquals("candidate:${frame.candidateVersion}:${frame.candidates[1].index}",actions.last())
                    val capturePasses=settleCapture(scene,width,height)
                    items.forEach {assertVisibleTextLayout(it)}
                    val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
                    var selectedGlyphs=0;var ordinaryGlyphs=0
                    try {
                        scene.draw(Canvas(bitmap))
                        selectedGlyphs=textPixels(bitmap,scene,items[0])
                        ordinaryGlyphs=textPixels(bitmap,scene,items[1])
                        assertTrue("The blue selected candidate rendered no visible text",selectedGlyphs>=12)
                        assertTrue("The unselected candidate rendered no visible text",ordinaryGlyphs>=12)
                        File(directory,"hardware-$style.png").outputStream().use {assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
                    }finally {bitmap.recycle()}
                    evidence.put(JSONObject().put("file","hardware-$style.png").put("width",width).put("height",height)
                        .put("style",style).put("hostPreedit",profile.hostPreedit).put("candidateCount",items.size)
                        .put("neededPreDrawScroll",initiallyOffscreen).put("capturePasses",capturePasses)
                        .put("selectedGlyphPixels",selectedGlyphs).put("ordinaryGlyphPixels",ordinaryGlyphs))
                }
                File(directory,"hardware-evidence.json").writeText(JSONObject().put("format",1).put("syntheticInput",true)
                    .put("realRime",true).put("captureType","native-view-render").put("images",evidence).toString(2))
            }finally {writer.finish();root.dispose();feedback.close()}
        }
    }
    private fun descendants(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap {descendants(view.getChildAt(it))}else emptyList()
    /** An unattached tree has no ViewRootImpl traversal. TextView's single-line CENTER
     * layout scrolls into view in onPreDraw, so measure/layout/draw alone omits its glyphs.
     * Detached descendants may each own an observer; dispatch every measured observer. */
    private fun settleCapture(scene:View,width:Int,height:Int):Int {
        for(pass in 1..3){
            scene.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            scene.layout(0,0,width,height)
            var cancelled=false
            descendants(scene).filter {it.visibility==View.VISIBLE&&it.width>0&&it.height>0}
                .map {it.viewTreeObserver}.distinct().forEach {if(it.dispatchOnPreDraw())cancelled=true}
            if(!cancelled&&!scene.isLayoutRequested)return pass
        }
        throw AssertionError("Native capture did not settle within three traversals")
    }
    private fun textOutsideViewport(view:TextView):Boolean {
        val layout=view.layout?:return true
        val left=layout.getLineLeft(0)+view.compoundPaddingLeft-view.scrollX
        val right=layout.getLineRight(0)+view.compoundPaddingLeft-view.scrollX
        return right<=0||left>=view.width
    }
    private fun assertVisibleTextLayout(view:TextView){
        assertTrue("Candidate text has no measured line",view.lineCount>0)
        assertFalse("Candidate glyphs remain outside their actual cell",textOutsideViewport(view))
        assertTrue("Candidate baseline is outside its row",view.baseline-view.scrollY in 1 until view.height)
    }
    /** Count foreground ink in real scene pixels, excluding rounded edges and adjacent cells.
     * A colored empty background cannot satisfy either selected/unselected text assertion. */
    private fun textPixels(bitmap:Bitmap,scene:View,view:TextView):Int {
        var child:View=view;var x=0;var y=0
        while(child!==scene){
            x+=child.left;y+=child.top
            val parent=child.parent as? View?:throw AssertionError("Candidate is outside the captured tree")
            x-=parent.scrollX;y-=parent.scrollY;child=parent
        }
        val left=maxOf(0,x+view.compoundPaddingLeft+2);val right=minOf(bitmap.width,x+view.width-view.compoundPaddingRight-2)
        val top=maxOf(0,y+2);val bottom=minOf(bitmap.height,y+view.height-2)
        val foreground=view.currentTextColor;var count=0
        for(py in top until bottom)for(px in left until right){
            val pixel=bitmap.getPixel(px,py)
            if(Color.alpha(pixel)>200&&abs(Color.red(pixel)-Color.red(foreground))<=24&&
                abs(Color.green(pixel)-Color.green(foreground))<=24&&abs(Color.blue(pixel)-Color.blue(foreground))<=24)count++
        }
        return count
    }
    private fun pointer(view:View,action:Int){
        val now=SystemClock.uptimeMillis();val event=MotionEvent.obtain(now,now,action,view.width/2f,view.height/2f,0)
        val hover=action==MotionEvent.ACTION_HOVER_ENTER||action==MotionEvent.ACTION_HOVER_EXIT
        event.source=if(hover)InputDevice.SOURCE_MOUSE else InputDevice.SOURCE_TOUCHSCREEN
        try {if(hover)view.dispatchGenericMotionEvent(event)else view.dispatchTouchEvent(event)}finally {event.recycle()}
    }
}
