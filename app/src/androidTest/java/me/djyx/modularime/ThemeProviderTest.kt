package me.djyx.modularime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.SecretStore
import me.djyx.modularime.settings.ThemeGenerationClient
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Explicit opt-in, one synthetic intention, no host text/image or credential logging. */
@RunWith(AndroidJUnit4::class)
class ThemeProviderTest {
    @Test fun realFlashReturnsStrictNamedEightColorTheme(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("themeProvider")=="true")
        val inst=InstrumentationRegistry.getInstrumentation();val context=inst.targetContext
        val key=SecretStore(context).get("apiKey");assertTrue("Encrypted provider credential missing",key.isNotBlank())
        val prefs=AppPrefs(context);val result=AtomicReference<Result<JSONObject>>();val finished=CountDownLatch(1)
        lateinit var client:ThemeGenerationClient
        val start=System.nanoTime()
        inst.runOnMainSync {client=ThemeGenerationClient();client.generate(prefs.text("apiBase","https://nl.easyclin.cn/v1"),key,"深海"){value->result.set(value);finished.countDown()}}
        try {
            assertTrue("Theme provider timeout",finished.await(85,TimeUnit.SECONDS))
            assertTrue("Theme provider did not return a valid palette",result.get().isSuccess)
            val item=result.get().getOrThrow();assertEquals(8,item.getJSONObject("colors").length());assertTrue(item.getString("name").isNotBlank());assertTrue(item.get("dark") is Boolean)
            android.util.Log.i("ThemeProviderTest","colors=8 elapsedMs=${(System.nanoTime()-start)/1_000_000}")
        }finally {inst.runOnMainSync {client.close()}}
    }
}
