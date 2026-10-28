package me.djyx.modularime
import android.text.Editable
import android.text.SpannableStringBuilder
import android.view.View
import android.view.inputmethod.BaseInputConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ime.CommitController
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CompositionTest {
    @Test fun revisionsReplaceOnlyCurrentSegment(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val text=SpannableStringBuilder()
            val connection=object:BaseInputConnection(View(instrumentation.targetContext),true){
                override fun getEditable():Editable=text
            }
            val writer=CommitController {connection}
            writer.commit("前文")
            writer.compose("甲");assertEquals("前文甲",text.toString())
            writer.compose("申");assertEquals("前文申",text.toString())
            writer.finish();writer.compose("鱼")
            assertEquals("前文申鱼",text.toString())
            writer.compose("语音初稿");writer.compose("语音修订")
            assertEquals("前文申语音修订",text.toString())
            writer.finish();writer.compose("下一段");writer.commit("最后一段")
            assertEquals("前文申语音修订最后一段",text.toString())
        }
    }
    @Test fun selectionKeepsAnchorAndCanReverseAcrossEmoji(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val editor=android.widget.EditText(instrumentation.targetContext)
            editor.setText("甲😊乙\n第二行");editor.setSelection(4)
            val connection=editor.onCreateInputConnection(android.view.inputmethod.EditorInfo())!!
            val writer=CommitController {connection};writer.selectionMode(true)
            writer.move(android.view.KeyEvent.KEYCODE_DPAD_LEFT,true)
            assertEquals(4,editor.selectionStart);assertEquals(3,editor.selectionEnd)
            writer.move(android.view.KeyEvent.KEYCODE_DPAD_LEFT,true)
            assertEquals(4,editor.selectionStart);assertEquals(1,editor.selectionEnd)
            writer.move(android.view.KeyEvent.KEYCODE_DPAD_RIGHT,true)
            assertEquals(4,editor.selectionStart);assertEquals(3,editor.selectionEnd)
            writer.selectionMode(false);writer.move(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals(3,editor.selectionStart);assertEquals(3,editor.selectionEnd)
        }
    }
}
