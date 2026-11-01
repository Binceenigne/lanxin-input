package me.djyx.modularime.data

import org.json.JSONArray
import org.json.JSONObject

/** Bounded user-authored AI configuration. It contains no captured input history. */
object AiPreferences {
    const val DEFAULT_MODEL = ""
    const val DEFAULT_COMPLETION_MODE="chat"
    const val DEFAULT_REASONING_FORMAT="auto"
    val passiveThinkingDefaults=mapOf("aiCompletionThinking" to "disabled","aiSpellingThinking" to "disabled","aiAssociationThinking" to "disabled")
    val passiveThinkingChoices=passiveThinkingDefaults.mapValues {me.djyx.modularime.ai.ReasoningPolicy.thinkingValues}
    fun validatePassiveThinking(key:String,value:String)=value.also {require(it in passiveThinkingChoices.getValue(key)){"请选择当前支持的思考深度"}}
    val reasoningFormats=me.djyx.modularime.ai.ReasoningPolicy.formats.map {it.first}
    fun validateReasoningFormat(value:String)=me.djyx.modularime.ai.ReasoningPolicy.validateFormat(value)
    val completionModes=setOf("chat","fim","partial")
    fun validateCompletionMode(value:String)=value.also {require(it in completionModes){"请选择 Chat、FIM 或百炼前缀续写"}}
    const val MAX_MODEL_CHARS = 160
    fun validateBaseUrl(value:String,allowEmpty:Boolean=false):String {
        val base=value.trim().trimEnd('/')
        if(allowEmpty&&base.isEmpty())return ""
        require(base.length in 1..2048&&base.none {it.isWhitespace()||it.isISOControl()||it=='\uFEFF'}) {"服务地址需为不含账号、查询参数或片段的 HTTPS 地址"}
        val uri=runCatching {java.net.URI(base)}.getOrElse {throw IllegalArgumentException("服务地址需为有效 HTTPS 地址")}
        require(uri.scheme=="https"&&!uri.host.isNullOrBlank()&&uri.userInfo==null&&uri.query==null&&uri.fragment==null) {"服务地址需为不含账号、查询参数或片段的 HTTPS 地址"}
        return base
    }
    fun serviceConfigured(base:String,model:String,keyConfigured:Boolean)=keyConfigured&&runCatching {
        validateBaseUrl(base);validateModel(model);true
    }.getOrDefault(false)
    fun validateModel(value:String,allowEmpty:Boolean=false):String {
        val model=value.trim()
        if(allowEmpty&&model.isEmpty())return ""
        require(model.length in 1..MAX_MODEL_CHARS&&model.none {it.isWhitespace()||it.isISOControl()||it=='\uFEFF'}) {
            "模型 ID 需为1至160个字符，不能包含空白或控制字符"
        }
        return model
    }
    const val DEFAULT_WAKE_RULES = "[{\"word\":\"小蓝\",\"action\":\"panel\",\"enabled\":true},{\"word\":\"小兰\",\"action\":\"panel\",\"enabled\":true},{\"word\":\"写作\",\"action\":\"write\",\"enabled\":true},{\"word\":\"回复\",\"action\":\"reply\",\"enabled\":true}]"
    val wakeActions = setOf("panel", "reply", "write", "proofread", "translate")
    data class WakeRule(val word: String, val action: String, val enabled: Boolean)

    fun wakeRules(value: String): List<WakeRule> {
        require(value.length <= 4096)
        val source = JSONArray(value)
        require(source.length() <= 16)
        val rules = (0 until source.length()).map { index ->
            val item = source.getJSONObject(index)
            require(item.keys().asSequence().toSet() == setOf("word", "action", "enabled"))
            require(item.get("word") is String && item.get("action") is String && item.get("enabled") is Boolean)
            val word = item.getString("word")
            val action = item.getString("action")
            require(word.isNotBlank() && word == word.trim() && word.length <= 24 && word.none { it.isISOControl() })
            require(action in wakeActions)
            WakeRule(word, action, item.getBoolean("enabled"))
        }
        require(rules.map { it.word.lowercase() }.distinct().size == rules.size)
        return rules
    }

    fun serializeWakeRules(rules: List<WakeRule>): String = JSONArray(rules.map { rule ->
        JSONObject().put("word", rule.word).put("action", rule.action).put("enabled", rule.enabled)
    }).toString().also { wakeRules(it) }

    fun validateWakeRules(value: String): String = serializeWakeRules(wakeRules(value))

    fun validateKeywords(value: String): String {
        require(value.length <= 512 && value.none { it.isISOControl() && it != '\n' })
        return value
    }
}
