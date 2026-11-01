package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.SecretStore
import me.djyx.modularime.settings.MainActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

/** Isolated configuration only. No Activity window, HTTP request or real credentials. */
@RunWith(AndroidJUnit4::class)
class SelfAiConfigurationTest {
    private fun fixture(block:(Context,AppPrefs,(Boolean)->Unit)->Unit){
        val context=ResourceTestFixtures.isolatedContext("self-ai-default")
        try {
            val prefs=AppPrefs(context);val activity=AtomicReference<MainActivity>()
            val inst=InstrumentationRegistry.getInstrumentation()
            inst.runOnMainSync {
                activity.set(MainActivity())
                ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",Context::class.java)
                    .apply {isAccessible=true}.invoke(activity.get(),context)
                MainActivity::class.java.getDeclaredField("prefs").apply {isAccessible=true}.set(activity.get(),prefs)
            }
            val applyDefault=MainActivity::class.java.getDeclaredMethod("ensureSelfAiDefault",Boolean::class.javaPrimitiveType!!)
                .apply {isAccessible=true}
            block(context,prefs){force->inst.runOnMainSync {applyDefault.invoke(activity.get(),force)}}
        }finally {ResourceTestFixtures.cleanup(context)}
    }
    private fun configure(context:Context,prefs:AppPrefs){
        prefs.raw.edit().putString("apiBase","https://fixture.invalid/v1").putString("model","fixture-model").commit()
        SecretStore(context).put("apiKey","offline-fixture-credential")
    }
    @Test fun validConfigurationDefaultsOnlyOwnGrantWithoutEnablingNetwork()=fixture {context,prefs,apply->
        prefs.raw.edit().putString("aiApps","com.example.other").putString("excludedApps",context.packageName)
            .putBoolean("aiConsent",false).putBoolean("private",true).commit()
        configure(context,prefs);apply(false)
        assertTrue(prefs.text("aiApps").lineSequence().any {it==context.packageName})
        assertTrue(prefs.text("aiApps").contains("com.example.other"))
        assertFalse(prefs.flag("aiConsent"));assertTrue(prefs.flag("private"));assertTrue(prefs.excluded(context.packageName))
    }
    @Test fun manualRevocationRemainsUntilConfigurationIsSavedAgain()=fixture {context,prefs,apply->
        configure(context,prefs);apply(false)
        prefs.put("aiApps","");apply(false)
        assertEquals("",prefs.text("aiApps"))
        apply(true)
        assertEquals(context.packageName,prefs.text("aiApps"));assertFalse(prefs.flag("aiConsent"))
    }
    @Test fun freshInstallDefaultsOwnGrantBeforeBindingAndKeepsExplicitRevocation()=fixture {context,prefs,_->
        assertEquals(context.packageName,prefs.text("aiApps"));assertFalse(prefs.flag("aiConsent"))
        prefs.put("aiApps","")
        assertEquals("",AppPrefs(context).text("aiApps"));assertFalse(prefs.flag("aiConsent"))
    }
    @Test fun incompleteConfigurationDoesNotEnableNetworkOrChangeTheDefaultGrant()=fixture {context,prefs,apply->
        prefs.put("apiBase","https://fixture.invalid/v1");prefs.put("model","fixture-model")
        apply(false);assertEquals(context.packageName,prefs.text("aiApps"))
        configure(context,prefs);prefs.put("apiBase","http://fixture.invalid/v1")
        apply(false);assertEquals(context.packageName,prefs.text("aiApps"));assertFalse(prefs.flag("selfAiDefaultInitialized"));assertFalse(prefs.flag("aiConsent"))
    }
}
