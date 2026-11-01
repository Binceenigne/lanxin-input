package me.djyx.modularime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.PersonalLexicon
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PersonalLexiconTest {
    @Test fun repeatedSuggestionsAtCapacityStayConsistentAndInvalidateAfterExternalRestore(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val prefs=AppPrefs(context);val saved=prefs.text("personalWords","[]");val savedSnapshot=PersonalLexicon(prefs).snapshot();val learning=prefs.flag("learning",true);val privateMode=prefs.flag("private")
        val array=JSONArray((0 until 300).map {i->JSONObject().put("id","fixture_$i").put("word","词语$i").put("code","ceshi$i").put("language","zh").put("frequency",i+1)})
        try {
            prefs.put("personalWords",PersonalLexicon.validateJson(array.toString()));prefs.put("private",false);prefs.put("learning",true)
            val lexicon=PersonalLexicon(prefs);lexicon.warmUp();val expected=lexicon.suggest("ce shi 299","zh")
            assertEquals("词语299",expected.single().word)
            repeat(250){assertEquals(expected,lexicon.suggest("ce'shi299","zh"))}
            // Another instance represents a settings import/restore while the service retains its cache.
            val external=PersonalLexicon(prefs);external.remove("fixture_299")
            assertTrue(lexicon.suggest("ceshi299","zh").isEmpty())
            external.upsert(JSONObject().put("id","fixture_replacement").put("word","替换词").put("code","ceshi299").put("language","zh").put("frequency",5))
            assertEquals("替换词",lexicon.suggest("ceshi299","zh").single().word)
            prefs.put("private",true);assertTrue(lexicon.suggest("ceshi299","zh").isEmpty())
            prefs.put("private",false);prefs.put("learning",false);assertTrue(lexicon.suggest("ceshi299","zh").isEmpty())
            prefs.put("learning",true);external.clear();assertTrue(lexicon.items().isEmpty())
        }finally {prefs.put("personalWords",saved);PersonalLexicon(prefs).restoreSnapshot(savedSnapshot);prefs.put("learning",learning);prefs.put("private",privateMode)}
    }
}
