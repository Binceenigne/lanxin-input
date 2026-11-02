package me.djyx.modularime.data

import org.json.JSONArray
import org.json.JSONObject

/** User-authored active assistant settings; never contains captured editor text. */
object AssistantPreferences {
    data class Reply(val instruction:String,val thinking:String)
    data class Scene(val id:String,val name:String,val instruction:String,val thinking:String)
    val thinking=me.djyx.modularime.ai.ReasoningPolicy.thinkingValues
    val languages=linkedMapOf("en" to "英语","zh" to "简体中文","zh-Hant" to "繁体中文","ja" to "日语","ko" to "韩语", "fr" to "法语","de" to "德语","es" to "西班牙语","ru" to "俄语","pt" to "葡萄牙语","it" to "意大利语","ar" to "阿拉伯语","th" to "泰语","vi" to "越南语","id" to "印度尼西亚语","hi" to "印地语","mn" to "蒙古语","ug" to "维吾尔语","bo" to "藏语","lzh" to "文言文")
    val defaultReplies=listOf(Reply("自然得体、简洁有礼", "disabled"),Reply("热情洋溢、真诚友好","low"),Reply("思考周全、有分寸","medium"))
    val defaultScenes=listOf(Scene("natural","自然润色","保留原意，让表达清晰、自然、流畅","low"),
        Scene("kind","高情商","有礼貌、得体，不令人尴尬，保留原意","low"),Scene("concise","精简表达","删去冗余，简洁直接，保留全部关键信息","low"))
    fun encodeReplies(items:List<Reply>)=JSONArray(items.map {JSONObject().put("instruction",it.instruction).put("thinking",it.thinking)}).toString()
    fun encodeScenes(items:List<Scene>)=JSONArray(items.map {JSONObject().put("id",it.id).put("name",it.name).put("instruction",it.instruction).put("thinking",it.thinking)}).toString()
    val texts=mapOf("aiReplyProfiles" to encodeReplies(defaultReplies),"aiPolishScenes" to encodeScenes(defaultScenes),
        "aiWriteThinking" to "low","aiWriteOutput" to "host","aiPolishOutput" to "preview","aiTranslateOutput" to "preview","aiTranslateThinking" to "low","aiTranslateLanguage" to "en","aiTranslateLanguages" to "")
    val choices=mapOf("aiWriteThinking" to thinking,"aiTranslateThinking" to thinking,"aiWriteOutput" to listOf("host","preview"),
        "aiPolishOutput" to listOf("host","preview"),"aiTranslateOutput" to listOf("host","preview"),"aiTranslateLanguage" to languages.keys.toList())
    private fun prompt(value:String):String=value.also {require(it.isNotBlank()&&it==it.trim()&&it.codePointCount(0,it.length)<=1000&&it.none {c->c.isISOControl()&&c!='\n'}){"请填写1至1000字的要求"}}
    fun replies(raw:String):List<Reply>{
        require(raw.length<=8192);val array=JSONArray(raw);require(array.length() in 1..3)
        return (0 until array.length()).map {index->val item=array.getJSONObject(index)
            require(item.keys().asSequence().toSet()==setOf("instruction","thinking"));require(item.get("instruction") is String&&item.get("thinking") is String)
            Reply(prompt(item.getString("instruction")),item.getString("thinking").also {require(it in thinking)})}
    }
    fun scenes(raw:String):List<Scene>{
        require(raw.length<=16384);val array=JSONArray(raw);require(array.length() in 1..12)
        val result=(0 until array.length()).map {index->val item=array.getJSONObject(index)
            require(item.keys().asSequence().toSet()==setOf("id","name","instruction","thinking"))
            require(listOf("id","name","instruction","thinking").all {item.get(it) is String})
            val name=item.getString("name");require(name==name.trim()&&name.codePointCount(0,name.length) in 1..5&&name.none(Char::isISOControl)){"场景名称最多5个字"}
            Scene(item.getString("id").also {require(it.matches(Regex("[A-Za-z0-9_-]{1,40}")))},name,prompt(item.getString("instruction")),item.getString("thinking").also {require(it in thinking)})}
        require(result.map {it.id}.distinct().size==result.size);return result
    }
    fun languageOrder(raw:String):List<String>{
        require(raw.length<=2048);val array=JSONArray(raw);require(array.length() in 1..languages.size)
        val ids=(0 until array.length()).map {require(array.get(it) is String);array.getString(it).also {id->require(id in languages)}}
        require(ids.distinct().size==ids.size)
        return ids+languages.keys.filter {it !in ids}
    }
    fun orderedLanguages(prefs:AppPrefs):LinkedHashMap<String,String>{
        val raw=prefs.text("aiTranslateLanguages")
        val ids=if(raw.isNotBlank())runCatching {languageOrder(raw)}.getOrDefault(languages.keys.toList())else {
            val old=prefs.text("aiTranslateLanguage","en").takeIf {it in languages}?:"en"
            listOf(old)+languages.keys.filter {it!=old}
        }
        return ids.associateWithTo(linkedMapOf()){languages.getValue(it)}
    }
    fun defaultLanguage(prefs:AppPrefs)=orderedLanguages(prefs).keys.first()
    fun validate(key:String,value:String){when(key){"aiReplyProfiles"->replies(value);"aiPolishScenes"->scenes(value);"aiTranslateLanguages"->if(value.isNotBlank())languageOrder(value);else->if(key in choices)require(value in choices.getValue(key))}}
    fun reply(prefs:AppPrefs,index:Int)=runCatching {replies(prefs.text("aiReplyProfiles",texts.getValue("aiReplyProfiles"))).getOrElse(index){defaultReplies[index]}}.getOrElse {defaultReplies[index]}
    fun scenes(prefs:AppPrefs)=runCatching {scenes(prefs.text("aiPolishScenes",texts.getValue("aiPolishScenes")))}.getOrDefault(defaultScenes)
}
