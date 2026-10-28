package me.djyx.modularime
import android.graphics.*
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ui.InkCanvas
import android.text.SpannableStringBuilder
import android.view.View
import android.view.inputmethod.BaseInputConnection
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ime.HandwritingSession
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InkFadeTest {
    @Test fun writingPausesAllInkAndIdleEnvelopeIs660ms(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        lateinit var canvas:InkCanvas
        fun event(action:Int,x:Float,y:Float){val t=SystemClock.uptimeMillis();val event=MotionEvent.obtain(t,t,action,x,y,0);canvas.onTouchEvent(event);event.recycle()}
        fun pixel(y:Int):Int{var color=0;instrumentation.runOnMainSync {val bitmap=Bitmap.createBitmap(240,120,Bitmap.Config.ARGB_8888);canvas.draw(Canvas(bitmap));color=bitmap.getPixel(80,y);bitmap.recycle()};return color}
        instrumentation.runOnMainSync {canvas=InkCanvas(instrumentation.targetContext,0xff009688.toInt()){};canvas.layout(0,0,240,120);event(MotionEvent.ACTION_DOWN,20f,30f);event(MotionEvent.ACTION_MOVE,200f,30f);event(MotionEvent.ACTION_UP,200f,30f)}
        assertEquals(0xff009688.toInt(),pixel(30))
        Thread.sleep(150)
        instrumentation.runOnMainSync {event(MotionEvent.ACTION_DOWN,20f,70f);event(MotionEvent.ACTION_MOVE,200f,70f)}
        val paused=Color.alpha(pixel(30));Thread.sleep(1100)
        assertTrue("Ink did not begin fading after the new 50ms delay",paused in 1..254)
        assertEquals("Older ink faded while writing",paused,Color.alpha(pixel(30)))
        instrumentation.runOnMainSync {event(MotionEvent.ACTION_UP,200f,70f)}
        Thread.sleep(300)
        assertTrue("Earlier stroke did not fade before the later one",Color.alpha(pixel(30))<Color.alpha(pixel(70)))
        Thread.sleep(420)
        assertEquals(0,Color.alpha(pixel(30)));assertEquals(0,Color.alpha(pixel(70)))
        instrumentation.runOnMainSync {assertEquals("Fading erased recognition data",2,canvas.snapshot().size);canvas.clearSilently()}
    }

    @Test fun nextCharacterFinalizesPreviewAndStartsFreshStrokes(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val text=SpannableStringBuilder("前文")
            val connection=object:BaseInputConnection(View(instrumentation.targetContext),true){override fun getEditable()=text}
            connection.setSelection(text.length,text.length)
            val writer=CommitController {connection}
            var starts=0
            var captured=emptyList<List<me.djyx.modularime.handwriting.InkProvider.Point>>()
            val canvas=InkCanvas(instrumentation.targetContext,0xff009688.toInt(),{starts++;writer.finish()}) {captured=it}
            fun stroke(x:Float){
                val t=SystemClock.uptimeMillis()
                for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                    val event=MotionEvent.obtain(t,t,action,x,30f,0);canvas.onTouchEvent(event);event.recycle()
                }
            }
            stroke(20f);assertEquals(1,captured.size)
            // Model results enter through CommitController; visual fading does not commit them.
            writer.compose("甲");canvas.stageNext()
            assertEquals("甲",writer.composing)
            stroke(80f)
            assertEquals(1,starts)
            assertEquals("前文甲",text.toString())
            assertEquals("",writer.composing)
            assertEquals("Old character strokes leaked into the next recognition request",1,captured.size)
            assertEquals(80f,captured.first().first().x,0f)
            writer.compose("鱼");assertEquals("前文甲鱼",text.toString())
            writer.compose("渔");assertEquals("前文甲渔",text.toString())
            canvas.clearSilently();writer.finish()
        }
    }

    @Test fun continuousCharactersDeleteOnePerPressWithoutHiddenStrokeUndo(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            for(explicitChoice in listOf(false,true)){
                val text=SpannableStringBuilder("前")
                val connection=object:BaseInputConnection(View(instrumentation.targetContext),true){override fun getEditable()=text}
                connection.setSelection(text.length,text.length)
                val writer=CommitController {connection};var cancelled=0
                lateinit var session:HandwritingSession
                val canvas=InkCanvas(instrumentation.targetContext,0xff009688.toInt(),{session.finishCurrent()}){}
                session=HandwritingSession(writer,canvas){cancelled++}
                fun stroke(x:Float){
                    val t=SystemClock.uptimeMillis()
                    for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                        val e=MotionEvent.obtain(t,t,action,x,30f,0);canvas.onTouchEvent(e);e.recycle()
                    }
                }
                // Real lifecycle with test recognition results: different stroke counts per character.
                for((index,word) in listOf("甲","鱼","好").withIndex()){
                    repeat(index+4){stroke(20f+it*10)}
                    session.preview(word)
                    if(explicitChoice){session.choose(word);assertTrue(canvas.snapshot().isEmpty())}
                }
                assertEquals("前甲鱼好",text.toString())
                for(expected in listOf("前甲鱼","前甲","前","")){
                    session.backspace();assertEquals("A backspace was consumed by stale ink",expected,text.toString())
                    assertTrue(canvas.snapshot().isEmpty());assertFalse(canvas.hasPreview)
                }
                assertTrue(cancelled>=6)
                stroke(80f);session.preview("新");assertEquals("新",text.toString())
                session.backspace();assertEquals("",text.toString());canvas.clearSilently()
            }
        }
    }
}
