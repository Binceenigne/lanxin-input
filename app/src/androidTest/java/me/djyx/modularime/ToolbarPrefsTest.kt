package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.ToolbarConfig
import me.djyx.modularime.data.AppPrefs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ToolbarPrefsTest {
    private fun isolated(block:(Context)->Unit){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val name="toolbar-test-${UUID.randomUUID()}"
        val context=object:ContextWrapper(base){override fun getSharedPreferences(ignored:String,mode:Int)=base.getSharedPreferences(name,mode)}
        try{block(context)}finally{base.deleteSharedPreferences(name)}
    }
    @Test fun defaultLegacyToolbarMigratesAndCustomAiSurvives()=isolated {context->
        val raw=context.getSharedPreferences("preferences",0)
        raw.edit().putString("toolbar","menu,clipboard,emoji,edit,voice,ai_mode").commit()
        assertEquals(ToolbarConfig.defaultItems,AppPrefs(context).toolbarItems())
        assertEquals(ToolbarConfig.defaultItems.joinToString(","),raw.getString("toolbar",null))
        raw.edit().putString("toolbar","ai_mode,menu,voice").commit()
        assertEquals(listOf("menu","ai_mode","voice","hide"),AppPrefs(context).toolbarItems())
    }
    @Test fun emptyMiddleSurvivesReloadAndResetRestoresFourDefaults()=isolated {context->
        val prefs=AppPrefs(context);prefs.put("toolbar","")
        assertEquals(listOf("menu","hide"),AppPrefs(context).toolbarItems())
        prefs.put("toolbar","voice,ai,edit,emoji,clipboard,ink,menu,hide")
        assertEquals(listOf("menu","voice","ai","edit","emoji","clipboard","hide"),prefs.toolbarItems())
        prefs.resetToolbar();assertEquals(ToolbarConfig.defaultItems,prefs.toolbarItems());assertEquals("ime,hide",prefs.text("bottomActions"))
    }
    @Test fun repeatedBottomActionsSurviveReloadWithoutRepeatingMainToolbar()=isolated {context->
        val prefs=AppPrefs(context);prefs.put("bottomActions","clipboard,hide,clipboard")
        assertEquals(listOf("clipboard","hide","clipboard"),AppPrefs(context).actionList("bottomActions",listOf("ime","hide"),6))
        prefs.put("toolbar","menu,clipboard,clipboard,hide")
        assertEquals(listOf("menu","clipboard","hide"),prefs.toolbarItems())
    }
    @Test fun touchpadConflictsRequireConfirmationAndApplyAtomically()=isolated {context->
        val prefs=AppPrefs(context);prefs.put("bottomActions","ime,clipboard,emoji,hide")
        assertEquals("center_tools",prefs.gestureConflict("touchpadLocation","bottom"))
        assertFalse(prefs.setGesturePreference("touchpadLocation","bottom"))
        assertEquals("system",prefs.text("bottomMode","system"));assertEquals("space",prefs.text("touchpadLocation","space"))
        assertEquals("ime,clipboard,emoji,hide",prefs.text("bottomActions"))
        assertTrue(prefs.setGesturePreference("touchpadLocation","bottom",true))
        assertEquals("ime,hide",prefs.text("bottomActions"));assertTrue(prefs.bottomTouchpad());assertFalse(prefs.spaceTouchpad())
        assertFalse(prefs.setGesturePreference("bottomActions","ime,clipboard,hide"))
        assertEquals("ime,hide",prefs.text("bottomActions"));assertTrue(prefs.bottomTouchpad())
        assertTrue(prefs.setGesturePreference("bottomActions","ime,clipboard,hide",true))
        assertFalse(prefs.flag("spaceTouchpad",true));assertEquals("ime,clipboard,hide",prefs.text("bottomActions"))
        assertFalse(prefs.setGesturePreference("spaceTouchpad",true))
        assertTrue(prefs.setGesturePreference("spaceTouchpad",true,true));assertTrue(prefs.bottomTouchpad())
        assertTrue(prefs.setGesturePreference("touchpadLocation","space"));assertTrue(prefs.spaceTouchpad());assertFalse(prefs.bottomTouchpad())
    }
    @Test fun conflictingRestoredPreferencesCannotCoverToolsAndLocationSurvivesBundle()=isolated {context->
        val prefs=AppPrefs(context)
        prefs.raw.edit().putBoolean("spaceTouchpad",true).putString("touchpadLocation","bottom").putString("bottomMode","accessory").putString("bottomActions","ime,clipboard,hide").commit()
        assertFalse(prefs.bottomTouchpad());assertFalse(prefs.spaceTouchpad())
        assertEquals("bottom",me.djyx.modularime.data.PreferenceBundle.snapshot(context,setOf("settings")).sections.getValue("settings").getString("touchpadLocation"))
    }
}
