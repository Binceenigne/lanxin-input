package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.ModularImeService
import me.djyx.modularime.settings.ResourcePreparation
import me.djyx.modularime.speech.SpeechModel
import me.djyx.modularime.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Readiness UI contracts only; no microphone or recognition result is fabricated. */
@RunWith(AndroidJUnit4::class)
class VoiceReadinessTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun views(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap {views(view.getChildAt(it))}else emptyList()
    @Test fun cachedDetachedVoiceToolbarRefreshesBeforeItIsMountedAgain(){
        val base=instrumentation.targetContext;val name="voice-ready-${UUID.randomUUID()}"
        val context=object:ContextWrapper(base){override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)}
        instrumentation.runOnMainSync {
            val prefs=AppPrefs(context).apply {put("animations",false);put("haptic",false);put("sound",false);put("backgroundEnabled",false)}
            val feedback=Feedback(context,prefs);val root=KeyboardRoot(context,prefs,feedback){}
            var ready=false;root.featureAvailability={it!="voice"||ready}
            try {
                root.keyboard(InputMode.EN26);root.frame(EngineFrame())
                assertFalse(views(root).filterIsInstance<KeyView>().single {it.spec.action=="voice"}.isEnabled)
                root.frame(EngineFrame(raw="a",candidates=listOf(Candidate("a"))))
                assertTrue(views(root).filterIsInstance<KeyView>().none {it.spec.action=="voice"})
                ready=true;root.refreshAvailability();root.frame(EngineFrame())
                val voice=views(root).filterIsInstance<KeyView>().single {it.spec.action=="voice"}
                assertTrue(voice.isEnabled);assertEquals(1f,voice.alpha,0f)
            }finally {root.dispose();feedback.close();base.deleteSharedPreferences(name)}
        }
    }
    @Test fun loadedSpeechModelEnablesVoiceBeforePreparationAggregateCatchesUp(){
        val base=instrumentation.targetContext;val name="voice-flags-${UUID.randomUUID()}"
        val context=object:ContextWrapper(base){override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)}
        val oldAggregate=ResourcePreparation.speech;val oldModel=SpeechModel.ready
        val aggregate=ResourcePreparation::class.java.getDeclaredField("speech").apply {isAccessible=true}
        val publish=SpeechModel::class.java.getDeclaredMethod("publishReady",Boolean::class.javaPrimitiveType!!).apply {isAccessible=true}
        var callbacks=0;val listener:()->Unit={callbacks++}
        SpeechModel.listen(listener)
        try {
            instrumentation.runOnMainSync {
                val service=object:ModularImeService(){override fun getCurrentInputEditorInfo()=EditorInfo().apply {packageName=base.packageName;inputType=InputType.TYPE_CLASS_TEXT}}
                ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",Context::class.java).apply {isAccessible=true}.invoke(service,context)
                val prefs=AppPrefs(context)
                ModularImeService::class.java.getDeclaredField("prefs").apply {isAccessible=true}.set(service,prefs)
                val feature=ModularImeService::class.java.getDeclaredMethod("featureAvailable",String::class.java).apply {isAccessible=true}
                aggregate.setBoolean(ResourcePreparation,false);publish.invoke(SpeechModel,false)
                assertEquals(false,feature.invoke(service,"voice"))
                publish.invoke(SpeechModel,true)
                assertEquals(true,feature.invoke(service,"voice"));assertFalse(ResourcePreparation.speech)
                prefs.put("private",true);assertEquals(false,feature.invoke(service,"voice"))
            }
            instrumentation.waitForIdleSync();assertTrue("Model readiness did not notify the UI",callbacks>0)
        }finally {
            SpeechModel.remove(listener)
            instrumentation.runOnMainSync {aggregate.setBoolean(ResourcePreparation,oldAggregate);publish.invoke(SpeechModel,oldModel);base.deleteSharedPreferences(name)}
        }
    }
}
