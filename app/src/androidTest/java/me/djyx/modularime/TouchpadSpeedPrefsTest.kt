package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.PreferenceBundle
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class TouchpadSpeedPrefsTest {
    private fun isolated(block:(Context)->Unit){
        val base=InstrumentationRegistry.getInstrumentation().targetContext;val prefix="touchpad-speed-${UUID.randomUUID()}-";val names=mutableSetOf<String>()
        val context=object:ContextWrapper(base){override fun getSharedPreferences(name:String,mode:Int)=base.getSharedPreferences(prefix+name,mode).also {names+=prefix+name}}
        try{block(context)}finally{names.forEach {base.deleteSharedPreferences(it)}}
    }
    @Test fun newSpeedDefaultsToOneHundredAndValidEndpointsSurvivePortableBackup()=isolated {context->
        val prefs=AppPrefs(context)
        assertEquals(100,prefs.touchpadJoystickSpeed())
        assertEquals(100,PreferenceBundle.snapshot(context,setOf("settings")).sections.getValue("settings").getInt("touchpadJoystickSpeed"))
        for(speed in listOf(50,200)){
            prefs.put("touchpadJoystickSpeed",speed)
            val bytes=ByteArrayOutputStream().also {PreferenceBundle.write(PreferenceBundle.snapshot(context,setOf("settings")),it)}.toByteArray()
            prefs.put("touchpadJoystickSpeed",100)
            PreferenceBundle.restore(context,PreferenceBundle.read(bytes.inputStream()),setOf("settings"))
            assertEquals(speed,prefs.touchpadJoystickSpeed())
        }
    }
    @Test fun invalidBackupsCannotPartiallyChangeOtherSettingsAndRuntimeValuesStayBounded()=isolated {context->
        val prefs=AppPrefs(context);prefs.put("touchpadJoystickSpeed",100);prefs.put("rowHeight",54)
        for(speed in listOf<Any>(49,201,"100",100.5)){
            val invalid=PreferenceBundle.Contents(mapOf("settings" to JSONObject().put("touchpadJoystickSpeed",speed).put("rowHeight",70)))
            try{PreferenceBundle.restore(context,invalid,setOf("settings"));fail("Invalid joystick speed restored")}catch(expected:IllegalArgumentException){}
            assertEquals(100,prefs.touchpadJoystickSpeed());assertEquals(54,prefs.number("rowHeight",0))
        }
        prefs.put("touchpadJoystickSpeed",-1);assertEquals(50,prefs.touchpadJoystickSpeed())
        prefs.put("touchpadJoystickSpeed",300);assertEquals(200,prefs.touchpadJoystickSpeed())
    }
}
