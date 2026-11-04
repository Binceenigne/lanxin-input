package me.djyx.modularime.data

import android.content.Context
import android.content.SharedPreferences
import me.djyx.modularime.core.AiNoticePreferences
import me.djyx.modularime.core.HardwareCandidates
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.core.KeyboardTexture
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
    const val MAX_ARCHIVE_BYTES=64*1024*1024
    const val MAX_ENTRY_BYTES=48*1024*1024
    val groups=setOf("settings","phrases","usage","dictionaries")
    private val filenames=groups.associateWith {"$it.json"}
    private val booleans=mapOf("animations" to true,"clipboardHistory" to true,"haptic" to true,"hardwareEnglishWordMode" to false,"sound" to false,"flick" to true,"longPressHints" to true,"englishWordMode" to false,"aiCompatibility" to false,"speechLively" to false,"speechIndependentApi" to false,"aiInline" to false,"aiInputMode" to false,"aiProofread" to false,"aiWake" to false,"aiKeywordReview" to false,"vocabularyReviewReminder" to true,"backgroundEnabled" to true,"backgroundPaletteEnabled" to false,"swipeDeletePreedit" to true,"doubleSwipeDeleteAll" to false,"spaceTouchpad" to true,"spaceDoubleSwipeSelect" to true,"spaceHoldVoice" to true,"globalHandwriting" to true,"editTouchpad" to false,"touchpadEdgeRepeat" to false) + me.djyx.modularime.core.BackgroundCoverage.defaults + AiNoticePreferences.flags + me.djyx.modularime.core.StylusPreferences.flags
    private val ranges=mapOf("touchpadJoystickSpeed" to Triple(50,200,100),"rowHeight" to Triple(40,76,62),"keyboardWidth" to Triple(65,100,100),"keyboardOffset" to Triple(0,100,50),"keyFontSize" to Triple(14,25,20),"radiusDp" to Triple(0,24,8),"borderDp" to Triple(0,3,0),"gapDp" to Triple(0,8,2),"bottomMargin" to Triple(0,64,16),"bottomIconSize" to Triple(18,38,28),"bottomHeight" to Triple(42,96,54),"imageOpacity" to Triple(0,100,60),"vibrationMs" to Triple(0,40,0),"amplitude" to Triple(1,255,80),"volume" to Triple(0,100,25),"flickDp" to Triple(12,32,16),"aiDelay" to Triple(200,2000,500),"aiInlineDelay" to Triple(200,2000,500),"aiSpellDelay" to Triple(200,3000,1000),"aiWriteVariants" to Triple(1,3,1),"aiLength" to Triple(20,300,60),"aiVariants" to Triple(1,3,3)) + HardwareCandidates.ranges + AppearancePreferences.keyGapRanges + AiNoticePreferences.ranges + me.djyx.modularime.core.StylusPreferences.ranges
    private val appearanceRanges=mapOf("keyWidthPercent" to Triple(50,200,100),"keyHeightPercent" to Triple(50,200,100),"fontScale" to Triple(75,125,100),"splitGap" to Triple(0,40,18),"oneHandWidth" to Triple(55,90,75),"floatWidth" to Triple(45,90,70),"floatHeight" to Triple(65,125,100),"floatXFine" to Triple(0,10000,5000),"floatYFine" to Triple(0,10000,0),"floatX" to Triple(0,100,50),"floatY" to Triple(0,100,0),"imageScale" to Triple(100,200,100),"imageOffsetX" to Triple(0,100,50),"imageOffsetY" to Triple(0,100,50))
    private val choices=mapOf("speechExpressionEngine" to listOf("llm","bailian"),"speechExpressionStyle" to listOf("emoji","kaomoji"),"aiPreviewMode" to listOf("visual","composing"),"appTheme" to listOf("system","light","dark"),"colorMode" to listOf("custom","system","light","dark"),"texture" to KeyboardTexture.entries.map {it.id},"layout" to listOf("full","split","one-handed","floating"),"oneHandSide" to listOf("left","right"),"keyStyle" to listOf("bare","outline","filled"),"touchpadLocation" to listOf("space","bottom"),"touchpadMode" to listOf("follow","joystick"),"bottomMode" to listOf("system","accessory"),"vibrationPolicy" to listOf("follow_dnd","always"),"mode" to InputMode.values().map {it.name},"soundPreset" to listOf("system","soft","crisp","wood","glass","custom"),"speechLanguage" to listOf("keyboard","auto","zh","en"),"aiThinking" to AssistantPreferences.thinking) + HardwareCandidates.choices + AssistantPreferences.choices + AiPreferences.passiveThinkingChoices + AiNoticePreferences.choices
    private val strings=mapOf("speechExpressionEngine" to "llm","speechExpressionStyle" to "emoji","aiPreviewMode" to "composing","appTheme" to "system","colorMode" to "custom","theme" to "porcelain","themeLight" to "porcelain","themeDark" to "ink","texture" to "jelly","customThemes" to "[]","layout" to "full","oneHandSide" to "right","backgroundTextColor" to "auto","backgroundBarColor" to "auto","backgroundAverage" to "","backgroundBottomAverage" to "","keyStyle" to "bare","touchpadLocation" to "space","touchpadMode" to "follow","bottomMode" to "system","vibrationPolicy" to "follow_dnd","mode" to "ZH26","toolbar" to Layouts.defaultToolbar.joinToString(","),"bottomActions" to "ime,hide","flickMap" to "","flickMapEnglish" to "","soundPreset" to "system","speechLanguage" to "keyboard","inkColor" to "auto","aiThinking" to "low","aiWakeWord" to "小蓝","aiWakeRules" to AiPreferences.DEFAULT_WAKE_RULES,"aiKeywords" to "","aiScenarios" to "{}") + HardwareCandidates.strings + mapOf("model" to AiPreferences.DEFAULT_MODEL) + AssistantPreferences.texts + AiPreferences.passiveThinkingDefaults + SpeechApiPreferences.texts + AiNoticePreferences.texts
    private val colorPattern=Regex("color\\.(${ThemeTokens.allPresets.joinToString("|"){it.id}})\\.(${ThemeTokens.colorSlots.joinToString("|")})")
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
            key in appearanceRanges->{val r=appearanceRanges.getValue(key);require(value is Int && value in r.first..r.second)}
            key in strings->{
                require(value is String && value.length<=if(key=="customThemes")32768 else if(key=="aiPolishScenes")16384 else 8192)
                if(key in choices)require(value in choices.getValue(key))
                if(key in setOf("theme","themeLight","themeDark"))require(AppearancePreferences.validThemeId(value))
                if(key in AssistantPreferences.texts)AssistantPreferences.validate(key,value)
                if(key=="customThemes")return AppearancePreferences.validateCustomThemes(value)
                if(key in setOf("backgroundTextColor","backgroundBarColor"))require(value=="auto"||ThemeTokens.color(value)!=null)
                if(key in setOf("backgroundAverage","backgroundBottomAverage"))require(value.isEmpty()||ThemeTokens.color(value)!=null)
                if(key=="toolbar")return ToolbarConfig.normalizeForImport(value)
                if(key=="bottomActions"){val items=value.split(',');require(items.size in 1..6 && items.all {it in Layouts.actions})}
                if(key=="aiWakeWord")require(value.isNotBlank() && value.length<=24 && value.none {it.isISOControl()})
                if(key in setOf("hardwareLocalApps","hardwarePassthroughApps"))require(value.lineSequence().all {it.isBlank()||validPackage(it.trim())})
                if(key=="aiScenarios")validateScenarios(value)
                if(key=="aiWakeRules")AiPreferences.validateWakeRules(value)
                if(key=="aiKeywords")AiPreferences.validateKeywords(value)
                if(key==SpeechApiPreferences.BASE)return AiPreferences.validateBaseUrl(value,allowEmpty=true)
                if(key==SpeechApiPreferences.MODEL)return value.takeIf {it.isBlank()}?:me.djyx.modularime.speech.CloudSpeechProbe.validateModel(value)
                if(key=="model")return AiPreferences.validateModel(value,allowEmpty=true)
                if(key=="inkColor")require(value=="auto" || ThemeTokens.color(value)!=null)
            }
            colorPattern.matches(key)->require(value is String && (value.isEmpty() || ThemeTokens.color(value)!=null))
            else->error("Unsupported setting")
        }
        return value
    }
    private fun settingsSnapshot(prefs:SharedPreferences):JSONObject {
        val result=JSONObject()
        val current=prefs.getString("theme","porcelain").orEmpty()
        val currentIsDark=AppearancePreferences.customThemes(prefs.getString("customThemes","[]").orEmpty()).firstOrNull {it.id==current}?.dark?:ThemeTokens.get(current).dark
        (booleans+ranges.mapValues {it.value.third}+appearanceRanges.mapValues {it.value.third}+strings).forEach {(key,default)->
            val legacyDefault=when(key){
                "floatXFine"->prefs.getInt("floatX",50)*100
                "floatYFine"->prefs.getInt("floatY",0)*100
                in AppearancePreferences.keyGapRanges->AppearancePreferences.keyGapDp(key){k,d->prefs.getInt(k,d)}
                "themeLight"->if(currentIsDark)"porcelain"else current
                "themeDark"->if(prefs.contains("theme"))"dark"else"ink"
                else->default
            }
            val value=prefs.all[key]?:legacyDefault
            result.put(key,validateSetting(key,value))
        }
        ThemeTokens.allPresets.forEach {theme->for(color in ThemeTokens.colorSlots){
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
            val lexicon=PersonalLexicon(AppPrefs(context)).snapshot()
            result["dictionaries"]=JSONObject().put("englishCounts",JSONObject(counts)).put("aiWordMemory",AiWordMemory(context).snapshot()).put("correctionMemory",CorrectionMemory(context).snapshot())
                .put("personalWords",PersonalLexicon.validateJson(lexicon.getJSONArray("entries").toString())).put("personalLexicon",lexicon)
                .put("vocabularyReview",VocabularyReviewStore(context).exportBackup())
        }
        return Contents(result).also {validate(it)}
    }
    private fun validate(contents:Contents) {
        require(contents.sections.isNotEmpty() && contents.sections.keys.all {it in groups})
        contents.sections.forEach {(group,obj)->when(group){
            "settings"->{require(obj.length()<=320);obj.keys().forEach {validateSetting(it,obj.get(it))}}
            "phrases"->{PhraseStore.fromSnapshot(obj)}
            "usage"->{require(obj.length()==usageKeys.size && obj.keys().asSequence().toSet()==usageKeys);usageKeys.forEach {key->
                require(obj.get(key) is String);val value=obj.getString(key);require(value.length<=100000)
                // Parse bounded aggregate statistics; invalid individual entries never reach preferences.
                require(PaletteUsage(value).serialize()==value)
            }}
            "dictionaries"->{
                val keys=obj.keys().asSequence().toSet()
                require("englishCounts" in keys && keys.all {it in setOf("englishCounts","rimeUserDictionary","aiWordMemory","correctionMemory","personalWords","personalLexicon","vocabularyReview")})
                val words=obj.getJSONObject("englishCounts");require(words.length()<=5000)
                words.keys().forEach {word->require(word.matches(Regex("[a-z']{1,32}")));val count=words.get(word);require(count is Int && count in 1..100000)}
                if(obj.has("rimeUserDictionary")){require(obj.get("rimeUserDictionary") is String);RimeEngine.validateUserDictionary(obj.getString("rimeUserDictionary"))}
                if(obj.has("aiWordMemory"))AiWordMemory.validateSnapshot(obj.getJSONObject("aiWordMemory"))
                if(obj.has("correctionMemory")){require(obj.get("correctionMemory") is String);CorrectionMemory.validate(obj.getString("correctionMemory"))}
                if(obj.has("personalWords")){require(obj.get("personalWords") is String);PersonalLexicon.validateJson(obj.getString("personalWords"))}
                if(obj.has("personalLexicon")){
                    val lexicon=obj.getJSONObject("personalLexicon");PersonalLexicon.validateSnapshot(lexicon)
                    if(obj.has("personalWords"))require(PersonalLexicon.validateJson(obj.getString("personalWords"))==PersonalLexicon.validateJson(lexicon.getJSONArray("entries").toString())){"个人词库的新旧快照不一致"}
                }
                if(obj.has("vocabularyReview"))VocabularyReviewStore.validateBackup(obj.getJSONObject("vocabularyReview"))
            }
        }}
    }
    private fun digest(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
    private fun decode(bytes:ByteArray)=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    fun write(contents:Contents,output:OutputStream) {
        validate(contents)
        val entries=contents.sections.mapKeys {filenames.getValue(it.key)}.mapValues {it.value.toString().toByteArray(Charsets.UTF_8)}
        require(entries.values.all {it.size<=MAX_ENTRY_BYTES}){"单个备份分组最多48MiB，请整理后重试；不会截断数据"}
        val manifest=JSONObject().put("format","blueheart-bset").put("version",3).put("entries",JSONObject().also {obj->entries.forEach {(name,bytes)->obj.put(name,JSONObject().put("size",bytes.size).put("sha256",digest(bytes)))}}).toString().toByteArray(Charsets.UTF_8)
        require(entries.values.sumOf {it.size.toLong()}+manifest.size<=MAX_ARCHIVE_BYTES){"备份解压总量最多64MiB，请减少所选分组；不会截断数据"}
        val bounded=object:OutputStream(){
            var written=0L
            override fun write(value:Int){require(written+1<=MAX_ARCHIVE_BYTES){"备份文件最多64MiB"};output.write(value);written++}
            override fun write(bytes:ByteArray,offset:Int,length:Int){require(written+length<=MAX_ARCHIVE_BYTES){"备份文件最多64MiB"};output.write(bytes,offset,length);written+=length}
            override fun flush()=output.flush()
            override fun close()=output.close()
        }
        ZipOutputStream(bounded).use {zip->
            (mapOf("manifest.json" to manifest)+entries).forEach {(name,bytes)->zip.putNextEntry(ZipEntry(name));zip.write(bytes);zip.closeEntry()}
        }
    }
    fun read(input:InputStream):Contents {
        // Count compressed bytes while streaming; do not retain another full archive copy.
        val compressed=object:InputStream(){
            var consumed=0L
            override fun read():Int {val value=input.read();if(value>=0){consumed++;require(consumed<=MAX_ARCHIVE_BYTES){"备份文件最多64MiB"}};return value}
            override fun read(bytes:ByteArray,offset:Int,length:Int):Int {val count=input.read(bytes,offset,length);if(count>0){consumed+=count;require(consumed<=MAX_ARCHIVE_BYTES){"备份文件最多64MiB"}};return count}
            // The caller owns input; the remaining compressed tail is checked after ZIP parsing.
        }
        val entries=linkedMapOf<String,ByteArray>();var total=0
        ZipInputStream(compressed).use {zip->while(true){
            val entry=zip.nextEntry?:break
            require(!entry.isDirectory && entry.name in filenames.values+"manifest.json" && entry.name !in entries && entries.size<5)
            val bytes=readBounded(zip,if(entry.name=="manifest.json")16384 else MAX_ENTRY_BYTES)
            total+=bytes.size;require(total<=MAX_ARCHIVE_BYTES){"备份解压总量最多64MiB"};entries[entry.name]=bytes;zip.closeEntry()
        }}
        val tail=ByteArray(8192);while(compressed.read(tail)>=0){/* Count trailing bytes too. */}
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
        while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=limit){"备份条目超过允许大小"};out.write(buffer,0,n)}
        return out.toByteArray()
    }
    /** Validate every section first. Writes only selected groups; never imports a secret or consent. */
    fun restore(context:Context,contents:Contents,selected:Set<String>):Set<String> {
        require(selected.isNotEmpty() && selected.all {it in groups});validate(contents)
        val restored=contents.sections.keys.intersect(selected);require(restored.isNotEmpty())
        val prefs=context.getSharedPreferences("preferences",Context.MODE_PRIVATE)
        val changes=linkedMapOf<String,Any>()
        restored.filter {it!="dictionaries" && it!="phrases"}.forEach {group->contents.sections.getValue(group).let {obj->obj.keys().forEach {key->changes[key]=if(group=="settings")validateSetting(key,obj.get(key))else obj.get(key)}}}
        if("settings" in restored){
            val old=contents.sections.getValue("settings")
            if(old.has("gapDp"))AppearancePreferences.keyGapRanges.keys.filterNot(old::has).forEach {changes[it]=old.getInt("gapDp")}
        }
        // Restoring automatic AI modes must require a new deliberate global authorization.
        if("settings" in restored)for(key in listOf("floatX","floatY")){
            if(key in changes&&key+"Fine" !in changes)changes[key+"Fine"]=(changes.getValue(key) as Int)*100
        }
        if("settings" in restored){changes["aiConsent"]=false;changes["aiApps"]="";changes["aiPartialMode"]=false}
        if("usage" in restored)changes["paletteLearningReset"]=prefs.getInt("resetLearning",0)
        val dictionary=if("dictionaries" in restored)contents.sections.getValue("dictionaries")else null
        val lexicon=when{
            dictionary?.has("personalLexicon")==true->dictionary.getJSONObject("personalLexicon")
            dictionary?.has("personalWords")==true->JSONObject().put("version",2).put("entries",JSONArray(PersonalLexicon.validateJson(dictionary.getString("personalWords")))).put("sources",JSONObject())
            else->null
        }
        if(lexicon!=null)changes["personalWords"]=PersonalLexicon.validateJson(lexicon.getJSONArray("entries").toString())
        val personal=context.getSharedPreferences("personal",Context.MODE_PRIVATE)
        val oldSettings=changes.keys.associateWith {prefs.all[it]}
        val oldWords=personal.all.filterKeys {it.startsWith("en.") || it==AiWordMemory.PREF_KEY || it==CorrectionMemory.PREF_KEY}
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
        fun writeWithPhrases()=if("phrases" in restored)PhraseStore(context).replaceForRestore(PhraseStore.fromSnapshot(contents.sections.getValue("phrases")),::writeLocalGroups)else writeLocalGroups()
        fun writeWithLexicon()=if(lexicon!=null)PersonalLexicon(AppPrefs(context)).replaceForRestore(lexicon,::writeWithPhrases)else writeWithPhrases()
        return if(dictionary?.has("vocabularyReview")==true)VocabularyReviewStore(context).replaceForRestore(dictionary.getJSONObject("vocabularyReview"),::writeWithLexicon)else writeWithLexicon()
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
