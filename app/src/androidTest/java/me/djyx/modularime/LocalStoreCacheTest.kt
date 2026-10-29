package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.LocalStore
import me.djyx.modularime.data.PreferenceBundle
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LocalStoreCacheTest {
    @Test fun otherInstanceResetAndBackupRestoreInvalidateCachedEnglishCounts(){
        val instrumentation=InstrumentationRegistry.getInstrumentation();val base=instrumentation.targetContext
        val prefix="lookup-cache-test-${UUID.randomUUID()}-";val names=mutableSetOf<String>()
        val context=object:ContextWrapper(base){override fun getSharedPreferences(name:String,mode:Int)=base.getSharedPreferences(prefix+name,mode).also {names.add(prefix+name)}}
        val first=LocalStore(context);val second=LocalStore(context)
        try {
            assertTrue(first.englishCounts().isEmpty())
            instrumentation.runOnMainSync {second.learnEnglish("hello")}
            assertEquals(1,first.englishCounts()["hello"])
            instrumentation.runOnMainSync {second.learnEnglish("hello")}
            assertEquals(2,first.englishCounts()["hello"])
            instrumentation.runOnMainSync {second.clearEnglish()}
            assertTrue(first.englishCounts().isEmpty())
            instrumentation.runOnMainSync {PreferenceBundle.restore(context,PreferenceBundle.Contents(mapOf("dictionaries" to JSONObject().put("englishCounts",JSONObject().put("restored",7)))),setOf("dictionaries"))}
            assertEquals(mapOf("restored" to 7),first.englishCounts())
            instrumentation.runOnMainSync {context.getSharedPreferences("personal",0).edit().putString("aiWordMemory","unrelated test metadata").apply()}
            assertEquals(mapOf("restored" to 7),first.englishCounts())
        }finally {first.close();second.close();names.forEach {base.deleteSharedPreferences(it)}}
    }
}
