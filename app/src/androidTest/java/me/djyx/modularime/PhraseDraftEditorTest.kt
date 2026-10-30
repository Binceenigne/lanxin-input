package me.djyx.modularime

import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.KeyboardRoot
import me.djyx.modularime.ui.PhraseDraftEditor
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhraseDraftEditorTest {
    @Test fun localCompositionReplacementNewlinesAndUnicodeLimitUseTheSameEditor(){
        val i=InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val context=i.targetContext;val prefs=AppPrefs(context);val feedback=Feedback(context,prefs)
            val root=KeyboardRoot(context,prefs,feedback){}
            try {
                val draft=PhraseDraftEditor(root,null,{},{},{})
                val writer=CommitController {draft.connection}
                assertFalse(draft.findViewWithTag<View>("phrase_draft_save").isEnabled)
                writer.compose("hello");writer.commit("Hello");writer.enter(null);writer.commit("😊")
                assertEquals("Hello\n😊",draft.value);writer.delete();assertEquals("Hello\n",draft.value)
                draft.editor.setText("😊".repeat(10000));draft.editor.setSelection(draft.editor.length())
                assertTrue(draft.findViewWithTag<View>("phrase_draft_save").isEnabled)
                writer.commit("x");assertFalse(draft.findViewWithTag<View>("phrase_draft_save").isEnabled)
                assertEquals(20001,draft.editor.length()) // Never silently truncate a user's draft.
                writer.delete();assertTrue(draft.findViewWithTag<View>("phrase_draft_save").isEnabled)
                draft.busy=true;assertFalse(draft.editor.isEnabled);assertFalse(draft.findViewWithTag<View>("phrase_draft_save").isEnabled)
                draft.busy=false;assertTrue(draft.editor.isEnabled)
            }finally{root.dispose();feedback.close()}
        }
    }
}
