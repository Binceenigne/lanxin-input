package me.djyx.modularime.data

import android.content.Context
import android.content.SharedPreferences
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.core.Layouts
import me.djyx.modularime.core.PaletteUsage
import me.djyx.modularime.core.ThemeTokens
import me.djyx.modularime.core.ToolbarConfig
import me.djyx.modularime.engine.RimeEngine
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A portable, allowlisted preference bundle. No raw app directories or live Rime databases. */
object PreferenceBundle {
    const val MAX_ARCHIVE_BYTES=2*1024*1024
    private const val MAX_ENTRY_BYTES=1024*1024
    val groups=setOf("settings","phrases","usage","dictionaries")
    private val filenames=groups.associateWith {"$it.json"}
    private val booleans=mapOf("animations" to true,"clipboardHistory" to true,"haptic" to true,"sound" to false,"flick" to true,"longPressHints" to true,"englishWordMode" to false,"aiInline" to false,"aiInputMode" to false,"aiProofread" to false,"aiWake" to false,"aiKeywordReview" to false)
    private val ranges=mapOf("rowHeight" to Triple(40,76,62),"keyboardWidth" to Triple(65,100,100),"keyboardOffset" to Triple(0,100,50),"keyFontSize" to Triple(14,25,20),"radiusDp" to Triple(0,24,8),"borderDp" to Triple(0,3,0),"gapDp" to Triple(0,8,2),"bottomMargin" to Triple(0,64,16),"bottomIconSize" to Triple(18,38,28),"bottomHeight" to Triple(42,96,54),"imageOpacity" to Triple(0,100,60),"vibrationMs" to Triple(0,40,0),"amplitude" to Triple(1,255,80),"volume" to Triple(0,100,25),"flickDp" to Triple(12,32,16),"aiDelay" to Triple(200,2000,500),"aiInlineDelay" to Triple(200,2000,500),"aiSpellDelay" to Triple(200,3000,1000),"aiWriteVariants" to Triple(1,3,1),"aiLength" to Triple(20,300,60),"aiVariants" to Triple(1,3,3))
    private val choices=mapOf("aiPreviewMode" to listOf("visual","composing"),"appTheme" to listOf("system","light","dark"),"colorMode" to listOf("custom","system","light","dark"),"theme" to ThemeTokens.presets.map {it.id},"keyStyle" to listOf("bare","outline","filled"),"bottomMode" to listOf("system","accessory"),"vibrationPolicy" to listOf("follow_dnd","always"),"mode" to InputMode.values().map {it.name},"soundPreset" to listOf("system","soft","crisp","wood","glass","custom"),"speechLanguage" to listOf("keyboard","auto","zh","en"),"aiThinking" to listOf("disabled","low","medium","high"))
    private val strings=mapOf("aiPreviewMode" to "composing","appTheme" to "system","colorMode" to "custom","theme" to "blue","keyStyle" to "bare","bottomMode" to "system","vibrationPolicy" to "follow_dnd","mode" to "ZH26","toolbar" to Layouts.defaultToolbar.joinToString(","),"bottomActions" to "ime,hide","flickMap" to "","soundPreset" to "system","speechLanguage" to "keyboard","inkColor" to "auto","aiThinking" to "low","aiWakeWord" to "小蓝","aiWakeRules" to AiPreferences.DEFAULT_WAKE_RULES,"aiKeywords" to "","aiScenarios" to "{}")
    private val colorPattern=Regex("color\\.(blue|light|mint|lavender|coral|cream|dark|amber)\\.(canvas|candidate|label|muted|accent|accent2|fill|border)")
    private val packagePattern=Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")
    private val scenarios=setOf("reply","write","proofread","translate")
    private val usageKeys=setOf("expressionUsage","symbolUsage")
    data class Contents(val sections:Map<String,JSONObject>)

    fun selection(items:JSONArray):Set<String> {
        require(items.length() in 1..groups.size)
        return (0 until items.length()).map {items.getString(it)}.toSet().also {require(it.size==items.length() && it.all {group->group in groups})}
    }
    fun validPackage(value:String)=value.length<=255 && packagePattern.matches(value)
    fun validateScenarios(value:String):String {
        require(value.length<=8192)
        val obj=JSONObject(value);require(obj.length()<=128)
        obj.keys().forEach {key->require(validPackage(key) && obj.get(key) is String && obj.getString(key) in scenarios)}
        return obj.toString()
    }
    private fun validateSetting(key:String,value:Any):Any {
        when {
            key in booleans->require(value is Boolean)
            key in ranges->{val r=ranges.getValue(key);require(value is Int && value in r.first..r.second)}
            key in strings->{
                require(value is String && value.length<=8192)
                if(key in choices)require(value in choices.getValue(key))
                if(key=="toolbar")return ToolbarConfig.normalizeForImport(value)
                if(key=="bottomActions"){val items=value.split(',');require(items.size in 1..6 && items.all {it in Layouts.actions})}
                if(key=="aiWakeWord")require(value.isNotBlank() && value.length<=24 && value.none {it.isISOControl()})
                if(key=="aiScenarios")validateScenarios(value)
                if(key=="aiWakeRules")AiPreferences.validateWakeRules(value)
                if(key=="aiKeywords")AiPreferences.validateKeywords(value)
                if(key=="inkColor")require(value=="auto" || ThemeTokens.color(value)!=null)
            }
            colorPattern.matches(key)->require(value is String && (value.isEmpty() || ThemeTokens.color(value)!=null))
            else->error("Unsupported setting")
        }
        return value
    }
    private fun settingsSnapshot(prefs:SharedPreferences):JSONObject {
        val result=JSONObject()
        (booleans+ ranges.mapValues {it.value.third}+strings).forEach {(key,default)->
            val value=prefs.all[key]?:default
            result.put(key,validateSetting(key,value))
        }
        ThemeTokens.presets.forEach {theme->for(color in listOf("canvas","candidate","label","muted","accent","accent2","fill","border")){
            val key="color.${theme.id}.$color";result.put(key,validateSetting(key,prefs.getString(key,"").orEmpty()))
        }}
        return result
    }
    fun snapshot(context:Context,selected:Set<String>):Contents {
        require(selected.isNotEmpty() && selected.all {it in groups})
        val prefs=context.getSharedPreferences("preferences",Context.MODE_PRIVATE)
        val result=linkedMapOf<String,JSONObject>()
        if("settings" in selected)result["settings"]=settingsSnapshot(prefs)
        if("phrases" in selected)result["phrases"]=PhraseStore(context).snapshot()
        if("usage" in selected)result["usage"]=JSONObject().also {obj->usageKeys.forEach {obj.put(it,PaletteUsage(prefs.getString(it,"").orEmpty()).serialize())}}
        if("dictionaries" in selected){
            val counts=LocalStore(context).englishCounts();require(counts.size<=5000)
            result["dictionaries"]=JSONObject().put("englishCounts",JSONObject(counts)).put("aiWordMemory",AiWordMemory(context).snapshot()).put("correctionMemory",CorrectionMemory(context).snapshot())
        }
        return Contents(result).also {validate(it)}
    }
    private fun validate(contents:Contents) {
        require(contents.sections.isNotEmpty() && contents.sections.keys.all {it in groups})
        contents.sections.forEach {(group,obj)->when(group){
            "settings"->{require(obj.length()<=160);obj.keys().forEach {validateSetting(it,obj.get(it))}}
            "phrases"->{PhraseStore.fromSnapshot(obj)}
            "usage"->{require(obj.length()==usageKeys.size && obj.keys().asSequence().toSet()==usageKeys);usageKeys.forEach {key->
                require(obj.get(key) is String);val value=obj.getString(key);require(value.length<=100000)
                // Parse bounded aggregate statistics; invalid individual entries never reach preferences.
                require(PaletteUsage(value).serialize()==value)
            }}
            "dictionaries"->{
                val keys=obj.keys().asSequence().toSet()
                require("englishCounts" in keys && keys.all {it in setOf("englishCounts","rimeUserDictionary","aiWordMemory","correctionMemory")})
                val words=obj.getJSONObject("englishCounts");require(words.length()<=5000)
                words.keys().forEach {word->require(word.matches(Regex("[a-z']{1,32}")));val count=words.get(word);require(count is Int && count in 1..100000)}
                if(obj.has("rimeUserDictionary")){require(obj.get("rimeUserDictionary") is String);RimeEngine.validateUserDictionary(obj.getString("rimeUserDictionary"))}
                if(obj.has("aiWordMemory"))AiWordMemory.validateSnapshot(obj.getJSONObject("aiWordMemory"))
                if(obj.has("correctionMemory")){require(obj.get("correctionMemory") is String);CorrectionMemory.validate(obj.getString("correctionMemory"))}
            }
        }}
    }
    private fun digest(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
    private fun decode(bytes:ByteArray)=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    fun write(contents:Contents,output:OutputStream) {
        validate(contents)
        val entries=contents.sections.mapKeys {filenames.getValue(it.key)}.mapValues {it.value.toString().toByteArray(Charsets.UTF_8)}
        require(entries.values.all {it.size<=MAX_ENTRY_BYTES} && entries.values.sumOf {it.size}<=MAX_ARCHIVE_BYTES)
        val manifest=JSONObject().put("format","blueheart-bset").put("version",3).put("entries",JSONObject().also {obj->entries.forEach {(name,bytes)->obj.put(name,JSONObject().put("size",bytes.size).put("sha256",digest(bytes)))}})
        ZipOutputStream(output).use {zip->
            (mapOf("manifest.json" to manifest.toString().toByteArray(Charsets.UTF_8))+entries).forEach {(name,bytes)->zip.putNextEntry(ZipEntry(name));zip.write(bytes);zip.closeEntry()}
        }
    }
    fun read(input:InputStream):Contents {
        // Bound compressed bytes too, before ZipInputStream can expand anything.
        val compressed=readBounded(input,MAX_ARCHIVE_BYTES)
        val entries=linkedMapOf<String,ByteArray>();var total=0
        ZipInputStream(compressed.inputStream()).use {zip->while(true){
            val entry=zip.nextEntry?:break
            require(!entry.isDirectory && entry.name in filenames.values+"manifest.json" && entry.name !in entries && entries.size<5)
            val bytes=readBounded(zip,if(entry.name=="manifest.json")16384 else MAX_ENTRY_BYTES)
            total+=bytes.size;require(total<=MAX_ARCHIVE_BYTES);entries[entry.name]=bytes;zip.closeEntry()
        }}
        val manifest=JSONObject(decode(entries.remove("manifest.json")?:error("Missing manifest")))
        require(manifest.getString("format")=="blueheart-bset" && manifest.get("version") in setOf(1,2,3))
        val checks=manifest.getJSONObject("entries");require(checks.keys().asSequence().toSet()==entries.keys)
        val sections=linkedMapOf<String,JSONObject>()
        entries.forEach {(name,bytes)->
            val check=checks.getJSONObject(name)
            require(check.get("size")==bytes.size && check.getString("sha256")==digest(bytes))
            val group=filenames.entries.single {it.value==name}.key
            sections[group]=JSONObject(decode(bytes))
        }
        return Contents(sections).also {validate(it)}
    }
    private fun readBounded(input:InputStream,limit:Int):ByteArray {
        val out=ByteArrayOutputStream();val buffer=ByteArray(8192);var total=0
        while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=limit);out.write(buffer,0,n)}
        return out.toByteArray()
    }
    /** Validate every section first. Writes only selected groups; never imports a secret or consent. */
    fun restore(context:Context,contents:Contents,selected:Set<String>):Set<String> {
        require(selected.isNotEmpty() && selected.all {it in groups});validate(contents)
        val restored=contents.sections.keys.intersect(selected);require(restored.isNotEmpty())
        val prefs=context.getSharedPreferences("preferences",Context.MODE_PRIVATE)
        val changes=linkedMapOf<String,Any>()
        restored.filter {it!="dictionaries" && it!="phrases"}.forEach {group->contents.sections.getValue(group).let {obj->obj.keys().forEach {key->changes[key]=if(group=="settings")validateSetting(key,obj.get(key))else obj.get(key)}}}
        // Restoring automatic AI modes must require a new deliberate global authorization.
        if("settings" in restored){changes["aiConsent"]=false;changes["aiApps"]=""}
        if("usage" in restored)changes["paletteLearningReset"]=prefs.getInt("resetLearning",0)
        val personal=context.getSharedPreferences("personal",Context.MODE_PRIVATE)
        val oldSettings=changes.keys.associateWith {prefs.all[it]}
        val oldWords=personal.all.filterKeys {it.startsWith("en.") || it==AiWordMemory.PREF_KEY || it==CorrectionMemory.PREF_KEY}
        val dictionary=if("dictionaries" in restored)contents.sections.getValue("dictionaries")else null
        val words=dictionary?.getJSONObject("englishCounts")
        val wordChanges:Map<String,Any?> = if(words==null)emptyMap()else
            (oldWords.keys+words.keys().asSequence().map {"en.$it"}.toSet()+AiWordMemory.PREF_KEY+CorrectionMemory.PREF_KEY).associateWith {key->
                if(key==AiWordMemory.PREF_KEY)dictionary?.optJSONObject("aiWordMemory")?.toString()
                else if(key==CorrectionMemory.PREF_KEY)dictionary?.optString("correctionMemory")?.takeIf {dictionary.has("correctionMemory")}
                else if(words.has(key.removePrefix("en.")))words.getInt(key.removePrefix("en."))else null
            }
        fun writeLocalGroups():Set<String>{
            var wordsAttempted=false;var settingsAttempted=false
            try{
                if(words!=null){wordsAttempted=true;putValues(personal,wordChanges)}
                if(changes.isNotEmpty()){settingsAttempted=true;putValues(prefs,changes)}
                return restored
            }catch(error:Throwable){
                // Best-effort recovery for local write failures; not a Rime or crash transaction.
                if(settingsAttempted)runCatching {putValues(prefs,oldSettings)}.exceptionOrNull()?.let {error.addSuppressed(it)}
                if(wordsAttempted)runCatching {putValues(personal,wordChanges.keys.associateWith {oldWords[it]})}.exceptionOrNull()?.let {error.addSuppressed(it)}
                throw error
            }
        }
        return if("phrases" in restored)PhraseStore(context).replaceForRestore(PhraseStore.fromSnapshot(contents.sections.getValue("phrases")),::writeLocalGroups)else writeLocalGroups()
    }
    private fun putValues(prefs:SharedPreferences,values:Map<String,Any?>){
        val edit=prefs.edit()
        values.forEach {(key,value)->when(value){
            null->edit.remove(key);is Boolean->edit.putBoolean(key,value);is Int->edit.putInt(key,value);is String->edit.putString(key,value)
            is Long->edit.putLong(key,value);is Float->edit.putFloat(key,value)
            is Set<*>->{require(value.all {it is String});edit.putStringSet(key,value.filterIsInstance<String>().toSet())}
            else->error("Unsupported preference value")
        }}
        check(edit.commit()){"本地备份分组保存失败"}
    }
}
