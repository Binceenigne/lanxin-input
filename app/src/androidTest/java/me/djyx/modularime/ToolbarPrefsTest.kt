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
}
