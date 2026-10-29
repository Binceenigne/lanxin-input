package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.PaletteUsage
import me.djyx.modularime.data.EncryptedTextFile
import me.djyx.modularime.data.PhraseStore
import me.djyx.modularime.data.PreferenceBundle
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Private test files only. No system clipboard access, user text, or supplied credential fixtures. */
@RunWith(AndroidJUnit4::class)
class PersonalStorageTest {
    private fun isolated(block:(Context)->Unit){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val prefix="personal-test-${UUID.randomUUID()}-";val names=mutableSetOf<String>()
        val directory=File(base.cacheDir,prefix).apply {check(mkdirs())}
        val context=object:ContextWrapper(base){
            override fun getFilesDir()=directory
            override fun getSharedPreferences(name:String,mode:Int)=base.getSharedPreferences(prefix+name,mode).also {names+=prefix+name}
        }
        try{block(context)}finally{names.forEach {base.deleteSharedPreferences(it)};check(directory.canonicalFile.parentFile==base.cacheDir.canonicalFile);directory.deleteRecursively()}
    }
    private fun corrupt(file:File){val bytes=file.readBytes();bytes[bytes.lastIndex]=(bytes.last().toInt() xor 1).toByte();file.writeBytes(bytes)}
    private fun mustFail(block:()->Unit){assertTrue("Operation unexpectedly succeeded",runCatching(block).isFailure)}
    private fun snapshot(context:Context)=PreferenceBundle.snapshot(context,setOf("phrases")).sections.getValue("phrases")

    @Test fun legacyPhrasesMigrateWithoutTrimmingAndNewlinesRemainInsideNewItems()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putString("phrases","第一条\n  原样空格  \n第三条").commit()
        val store=PhraseStore(context);assertTrue(store.hasSaved());assertEquals(listOf("第一条","  原样空格  ","第三条"),store.all())
        assertFalse(prefs.contains("phrases"));assertTrue(prefs.getInt("phrasesRevision",0)>0)
        store.update("  原样空格  ","  多行\n还是同一条  ")
        assertEquals(listOf("第一条","  多行\n还是同一条  ","第三条"),PhraseStore(context).all())
        store.remove("第三条");store.add("第一条");assertEquals(2,store.all().size)
    }

    @Test fun phraseLimitCountsUnicodeCodePointsAndNeverTruncatesOverlongInput()=isolated {context->
        val store=PhraseStore(context);val long="😀".repeat(10000)
        store.add(long);store.add("首行\n次行\n尾行")
        assertEquals(listOf(long,"首行\n次行\n尾行"),store.all())
        val file=File(context.filesDir,"phrases-v2.enc");val before=file.readBytes()
        mustFail {store.add("好".repeat(10001))};mustFail {store.add("\uD800")};mustFail {store.add("   ")}
        assertArrayEquals(before,file.readBytes());assertEquals(long,store.all().first())
    }

    @Test fun failedPhraseMigrationKeepsTheOriginalPreference()=isolated {context->
        val prefs=context.getSharedPreferences("preferences",0);prefs.edit().putString("phrases","尚未迁移的原文").commit()
        val blocked=File(context.filesDir,"phrases-v2.enc");check(blocked.mkdir());File(blocked,"keep").writeText("test obstruction")
        mustFail {PhraseStore(context).all()};assertEquals("尚未迁移的原文",prefs.getString("phrases",null))
    }

    @Test fun damagedPhraseFileCannotBeReplacedByAnAccidentalAdd()=isolated {context->
        val store=PhraseStore(context);store.replaceAll(listOf("原文\n保留"))
        val file=File(context.filesDir,"phrases-v2.enc");corrupt(file);val before=file.readBytes()
        mustFail {store.all()};mustFail {store.add("不应该覆盖")};assertArrayEquals(before,file.readBytes())
    }
    @Test fun versionTwoEncryptedPhrasesGainRankingWithoutLosingTextOrEditingOrder()=isolated {context->
        val values=listOf("  旧多行\n仍然一条  ","😀".repeat(10000))
        val file=EncryptedTextFile(context,File(context.filesDir,"phrases-v2.enc"),"phrases-v2")
        file.write(JSONObject().put("version",2).put("items",JSONArray(values)).toString())
        val store=PhraseStore(context);assertEquals(values,store.all());assertEquals(values,store.ranked())
        assertTrue(store.togglePin(values.last()));assertEquals(values.reversed(),store.ranked())
        assertEquals(values,store.all());assertEquals(3,JSONObject(file.read()).getInt("version"))
    }
    @Test fun frequencyRankingUsesTheExistingDecayAlgorithmAndPinningOverridesIt()=isolated {context->
        var time=0L;val store=PhraseStore(context,now={time});val defaults=listOf("默认","长期","临时")
        val reference=PaletteUsage(now={time});store.replaceAll(defaults)
        repeat(20){assertTrue(store.recordUse("长期",true));reference.record("长期",true)}
        time=7*24*60*60*1000L
        repeat(2){store.recordUse("临时",true);reference.record("临时",true)}
        assertEquals(reference.ranked(defaults,defaults.size),store.ranked());assertEquals("临时",store.ranked().first())
        assertEquals(defaults,store.all())
        time+=24*60*60*1000L
        val reloaded=PhraseStore(context,now={time});assertEquals(reference.ranked(defaults,defaults.size),reloaded.ranked());assertEquals("长期",reloaded.ranked().first())
        assertTrue(reloaded.togglePin("默认"));assertTrue(reloaded.isPinned("默认"))
        assertEquals(PhraseStore.Entry("默认",true),reloaded.rankedEntries().first());assertEquals(defaults,reloaded.all())
        assertFalse(reloaded.togglePin("默认"));assertEquals("长期",reloaded.ranked().first())
    }
    @Test fun disabledOrUnknownPhraseUsageDoesNotWriteStatistics()=isolated {context->
        val store=PhraseStore(context);store.add("明确保存的一条")
        val file=File(context.filesDir,"phrases-v2.enc");val before=file.readBytes()
        assertFalse(store.recordUse("明确保存的一条",false));assertFalse(store.recordUse("没有保存过",true));assertFalse(store.isPinned("没有保存过"))
        mustFail {store.togglePin("没有保存过")};assertArrayEquals(before,file.readBytes());assertEquals("",snapshot(context).getString("usage"))
    }
    @Test fun clearingLearningRemovesPermanentPhraseFloorsWithoutDeletingTextOrPins()=isolated {context->
        var time=0L;val store=PhraseStore(context,now={time});val phrases=listOf("保留原文\n第二行","手动置顶")
        store.replaceAll(phrases);store.togglePin(phrases.last())
        repeat(15){time=it*86_400_000L;store.recordUse(phrases.first(),true)}
        val usage=snapshot(context).getString("usage")
        assertTrue(usage.split('\t')[6].toDouble()>0)
        store.clearUsage()
        assertEquals("",snapshot(context).getString("usage"));assertEquals(phrases,store.all());assertTrue(store.isPinned(phrases.last()))
    }
    @Test fun renamingMergingAndDeletingKeepOnlyTheCorrespondingPhraseMetadata()=isolated {context->
        val store=PhraseStore(context,now={0L});store.replaceAll(listOf("第一条","已有条目","未使用"))
        repeat(2){store.recordUse("第一条",true)};repeat(3){store.recordUse("已有条目",true)};store.togglePin("第一条")
        store.update("第一条","改后\n还是一条")
        assertTrue(store.isPinned("改后\n还是一条"));assertFalse(store.isPinned("第一条"));assertEquals(listOf("改后\n还是一条","已有条目","未使用"),store.all())
        store.update("改后\n还是一条","已有条目")
        assertEquals(listOf("已有条目","未使用"),store.all());assertTrue(store.isPinned("已有条目"))
        val usage=snapshot(context).getString("usage").lines().single().split('\t');assertEquals("5",usage[0]);assertEquals("5.0",usage[1])
        store.remove("已有条目");assertEquals("",snapshot(context).getString("usage"));assertEquals(0,snapshot(context).getJSONArray("pinned").length())
        store.add("已有条目");assertFalse(store.isPinned("已有条目"));assertEquals(listOf("未使用","已有条目"),store.ranked())
    }
    @Test fun batchAddValidatesEverythingThenAppendsOnceKeepingExistingRankingMetadata()=isolated {context->
        val store=PhraseStore(context,now={0L});val original="已有\n原文"
        store.add(original);repeat(2){store.recordUse(original,true)};store.togglePin(original)
        val file=File(context.filesDir,"phrases-v2.enc");val before=file.readBytes();val metadata=snapshot(context)
        val prefs=context.getSharedPreferences("preferences",0);val revision=prefs.getInt("phrasesRevision",0)
        for(invalid in listOf("好".repeat(10001),"\uD800")){
            mustFail {store.addAll(listOf("本不该写入的有效条目",invalid))}
            assertArrayEquals(before,file.readBytes());assertEquals(listOf(original),store.all());assertEquals(revision,prefs.getInt("phrasesRevision",0))
        }
        val multiline="新第一行\n新第二行";val long="😀".repeat(10000)
        store.addAll(listOf(multiline,original,multiline,long))
        assertEquals(listOf(original,multiline,long),store.all());assertEquals(revision+1,prefs.getInt("phrasesRevision",0))
        assertTrue(store.isPinned(original));assertEquals(metadata.getString("usage"),snapshot(context).getString("usage"))
        assertEquals(metadata.getJSONArray("pinned").toString(),snapshot(context).getJSONArray("pinned").toString())
        val saved=file.readBytes();store.addAll(listOf(original,multiline));store.addAll(emptyList())
        assertArrayEquals(saved,file.readBytes());assertEquals(revision+1,prefs.getInt("phrasesRevision",0))
    }
    @Test fun batchPinSetsOneStateWithoutFlippingExistingPinsOrChangingFrequency()=isolated {context->
        val store=PhraseStore(context,now={0L});val values=listOf("已置顶","未置顶","未选择")
        store.addAll(values);store.recordUse(values[1],true);store.togglePin(values[0])
        val prefs=context.getSharedPreferences("preferences",0);val revision=prefs.getInt("phrasesRevision",0)
        val usage=snapshot(context).getString("usage")
        store.setPinned(listOf(values[0],values[1],values[1],"已删除的旧选择"),true)
        assertTrue(store.isPinned(values[0]));assertTrue(store.isPinned(values[1]));assertFalse(store.isPinned(values[2]))
        assertEquals(values,store.all());assertEquals(revision+1,prefs.getInt("phrasesRevision",0));assertEquals(usage,snapshot(context).getString("usage"))
        val file=File(context.filesDir,"phrases-v2.enc");val saved=file.readBytes()
        store.setPinned(values.take(2),true);store.setPinned(emptyList(),false);store.setPinned(listOf("不存在"),true)
        assertArrayEquals(saved,file.readBytes());assertEquals(revision+1,prefs.getInt("phrasesRevision",0))
        store.setPinned(values,false)
        assertTrue(values.none(store::isPinned));assertEquals(revision+2,prefs.getInt("phrasesRevision",0));assertEquals(usage,snapshot(context).getString("usage"))
    }
    @Test fun batchDeleteRemovesOnlySelectedPhrasesAndTheirPinAndUsageInOneWrite()=isolated {context->
        val store=PhraseStore(context,now={0L});val values=listOf("删除第一条","删除\n第二条","保留条目")
        store.addAll(values);values.forEach {store.recordUse(it,true)};store.setPinned(values,true)
        val expectedUsage=snapshot(context).getString("usage").lines().last()
        val prefs=context.getSharedPreferences("preferences",0);val revision=prefs.getInt("phrasesRevision",0)
        store.removeAll(listOf(values[0],values[1],values[0],"不存在"))
        assertEquals(listOf(values[2]),store.all());assertTrue(store.isPinned(values[2]));assertFalse(store.isPinned(values[0]));assertFalse(store.isPinned(values[1]))
        assertEquals(expectedUsage,snapshot(context).getString("usage"));assertEquals(1,snapshot(context).getJSONArray("pinned").length())
        assertEquals(revision+1,prefs.getInt("phrasesRevision",0))
        val file=File(context.filesDir,"phrases-v2.enc");val saved=file.readBytes()
        store.removeAll(emptySet());store.removeAll(listOf(values[0],"不存在"))
        assertArrayEquals(saved,file.readBytes());assertEquals(revision+1,prefs.getInt("phrasesRevision",0))
    }
}
