package me.djyx.modularime.ai

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import me.djyx.modularime.core.AiContracts

/** Chat Completions parameters only. A provider profile never changes the saved transport,
 * endpoint, origin or credential. The closed model rules are documented, not a live capability
 * claim; unknown models use server defaults until the user explicitly probes a manual profile. */
object ReasoningPolicy {
    val formats = listOf(
        "auto" to "自动识别平台与模型", "none" to "跟随服务默认（不传思考参数）",
        "openai" to "OpenAI · reasoning_effort", "gemini" to "Gemini · OpenAI 兼容",
        "anthropic" to "Claude · OpenAI 兼容", "openrouter" to "OpenRouter · reasoning",
        "xai" to "xAI · reasoning_effort", "mistral" to "Mistral · reasoning_effort",
        "dashscope" to "百炼 · 按模型选择", "deepseek" to "DeepSeek · thinking / effort",
        "siliconflow" to "硅基流动 · 按模型选择", "zai" to "智谱 · thinking / effort",
        "kimi" to "Kimi · 按模型选择", "ark" to "火山方舟 · 按模型选择",
        "minimax" to "MiniMax · 独立思考字段",
        "tokenhub" to "腾讯混元 / TokenHub · 按模型选择",
        "qianfan" to "百度千帆 · 按模型选择",
        "stepfun" to "阶跃星辰 · reasoning_effort",
        "effort" to "自定义 · reasoning_effort（低/中/高）",
        "thinking" to "自定义 · thinking.type 开关",
        "enable_budget" to "自定义 · enable_thinking + thinking_budget",
        "enable" to "自定义 · enable_thinking 开关",
        "thinking_budget" to "自定义 · thinking.budget_tokens"
    )
    val thinkingValues = listOf("default", "disabled", "enabled", "minimal", "low", "medium", "high", "xhigh", "max")
    private val labels = mapOf("default" to "跟随模型", "disabled" to "不思考", "enabled" to "开启思考",
        "minimal" to "最少思考", "low" to "轻思考", "medium" to "适中", "high" to "深度思考", "xhigh" to "更深思考", "max" to "最高思考")
    private val budget = mapOf("minimal" to 512, "low" to 1024, "medium" to 4096, "high" to 8192, "xhigh" to 12288, "max" to 16384)
    enum class Encoding { DEFAULT, EFFORT, THINKING, ENABLE, BUDGET, THINKING_BUDGET, ROUTER, MINIMAX }

    class Policy internal constructor(
        val id: String, val title: String, val options: List<Pair<String, String>>,
        val defaultThinking: String, val detail: String,
        private val encoding: Encoding = Encoding.DEFAULT,
        private val switch: String = "", private val offEffort: String = "none",
        private val tokenField: String = "max_tokens", private val totalLimit: Boolean = true,
        private val jsonMode: Boolean = false, private val jsonWhileThinking: Boolean = jsonMode,
        private val splitReasoning: Boolean = false,
        val requiresStreaming: Boolean = false,
        private val jsonSchema: Boolean = false,
        val maxOutputTokens: Int? = null
    ) {
        val canDisable get() = options.any { it.first == "disabled" }
        val controllable get() = options.size > 1

        /** Passive suggestions prioritize latency: off when possible, otherwise the lowest
         * documented level. Explicit user choices still use the normal model mapping. */
        fun passiveThinking(preference:String="disabled"):String =
            if(preference=="disabled")listOf("disabled","minimal","low","medium","high","enabled","default","xhigh","max")
                .first { level->options.any {it.first==level} } else normalize(preference)

        /** Theme generation prefers medium, then high, and must never normalize high into
         * an ultra tier (e.g. Qwen3.8 xhigh). Binary/fixed/unknown models keep honest controls. */
        fun themeThinking():String = listOf("medium","high","low","minimal","enabled","default","disabled")
            .firstOrNull { level->options.any {it.first==level} }
            ?:error("当前模型只提供超高思考档位，不能用于主题生成")

        /** Preserve older saved preferences without inventing a distinct unsupported level. */
        fun normalize(value: String): String {
            val ids = options.map { it.first }
            if (value in ids) return value
            if (ids.size == 1) return ids.first()
            if (value == "default" || value == "enabled") return defaultThinking
            if (value == "disabled") return ids.firstOrNull { it != "disabled" } ?: defaultThinking
            if (value == "minimal" && "low" in ids) return "low"
            if (value in setOf("low", "medium") && "high" in ids) return "high"
            if (value in setOf("high", "max") && "xhigh" in ids) return "xhigh"
            if (value in setOf("xhigh", "max") && "max" in ids) return "max"
            if (value in setOf("xhigh", "max") && "high" in ids) return "high"
            if ("enabled" in ids) return "enabled"
            return defaultThinking
        }

        fun supportsJsonObject(thinking: String) = if (normalize(thinking) == "disabled") jsonMode else jsonWhileThinking
        fun supportsJsonSchema(thinking: String) = jsonSchema && normalize(thinking) in thinkingValues

        /** Work.maxTokens is the existing visible-text budget. Add a bounded thought allowance
         * for APIs whose completion limit also counts hidden reasoning. Theme generation can
         * instead pass its explicit hard limit directly to apply(). */
        fun completionLimit(visibleTokens: Int, thinking: String, probe:Boolean=false): Int {
            val level = normalize(thinking)
            return if (!totalLimit || level in setOf("disabled", "default")) visibleTokens
            else (visibleTokens + (if(probe)budget[level] ?: 4096 else when(level){
                "minimal"->2048;"low"->8192;"medium","enabled"->16384;else->32768
            })).coerceAtMost(AiContracts.MAX_REQUEST_TOKENS)
        }

        /** Requested tokens describe visible output, independently from the bounded editor text.
         * Unknown model limits are never fabricated: large requests omit the max parameter and
         * remain constrained by response bytes, result characters and the call deadline. */
        fun requestLimit(task:CompletionClient.Task,requestedTokens:Int,thinking:String,probe:Boolean=false):Int? {
            require(requestedTokens in 1..AiContracts.MAX_REQUEST_TOKENS)
            val desired=if(probe)requestedTokens else maxOf(requestedTokens,when(task){
                CompletionClient.Task.WRITE->AiContracts.DEFAULT_WRITE_TOKENS
                CompletionClient.Task.PROOFREAD,CompletionClient.Task.TRANSLATE->16384
                CompletionClient.Task.REPLY->8192
                else->4096
            })
            val combined=completionLimit(desired,thinking,probe)
            return when {
                maxOutputTokens!=null->combined.coerceAtMost(maxOutputTokens)
                probe||combined<=8192->combined
                else->null
            }
        }

        internal fun withCapacity(limit:Int?)=Policy(id,title,options,defaultThinking,detail,encoding,switch,offEffort,
            tokenField,totalLimit,jsonMode,jsonWhileThinking,splitReasoning,requiresStreaming,jsonSchema,limit)

        /** Theme output stays tiny, but the model may reason before producing its JSON. */
        fun themeLimit()=requestLimit(CompletionClient.Task.WRITE,AiContracts.DEFAULT_WRITE_TOKENS,themeThinking())

        /** Mutates only the request-local JSON; removes mutually exclusive parameter families. */
        fun apply(body: JSONObject, thinking: String, maxTokens: Int?): JSONObject {
            require(maxTokens==null||maxTokens in 1..AiContracts.MAX_REQUEST_TOKENS)
            val level = normalize(thinking)
            val enabled = level != "disabled"
            if(enabled&&encoding==Encoding.THINKING_BUDGET&&maxTokens!=null)require(maxTokens>=1025){"思考预算需至少1024 Token，且小于总输出上限"}
            if(enabled&&encoding==Encoding.BUDGET&&totalLimit&&maxTokens!=null)require(maxTokens>=129){"思考预算需小于总输出上限"}
            listOf("thinking", "enable_thinking", "thinking_budget", "reasoning_effort", "reasoning", "reasoning_split",
                "max_tokens", "max_completion_tokens").forEach(body::remove)
            if(maxTokens!=null)body.put(tokenField, maxTokens)
            fun putSwitch(name: String) {
                if (name == "thinking") body.put("thinking", JSONObject().put("type", if (enabled) "enabled" else "disabled"))
                else if (name == "enable_thinking") body.put("enable_thinking", enabled)
            }
            when (encoding) {
                Encoding.DEFAULT -> Unit
                // Dedicated switches disable their own platform; do not invent effort="none"
                // on APIs whose only allowed effort values are e.g. low/high/max.
                Encoding.EFFORT -> if (enabled || switch.isEmpty()) body.put("reasoning_effort", if (enabled) level else offEffort)
                Encoding.THINKING -> putSwitch("thinking")
                Encoding.ENABLE -> putSwitch("enable_thinking")
                Encoding.BUDGET -> {
                    if (switch.isNotEmpty()) putSwitch(switch)
                    if (enabled) {
                        val requested = budget[level] ?: 4096
                        body.put("thinking_budget", if(totalLimit && maxTokens!=null && requested>=maxTokens)
                            (maxTokens-minOf(1024,maxTokens-128)).coerceAtLeast(128) else requested)
                    }
                }
                Encoding.THINKING_BUDGET -> {
                    body.put("thinking", JSONObject().put("type", if (enabled) "enabled" else "disabled").apply {
                        if (enabled) put("budget_tokens", (budget[level] ?: 4096).coerceAtLeast(1024).let {
                            if(maxTokens==null)it else it.coerceAtMost(maxTokens-minOf(1024,maxTokens-1024))
                        })
                    })
                }
                Encoding.ROUTER -> body.put("reasoning", JSONObject().apply {
                    if (enabled) put("effort", level) else put("enabled", false)
                    put("exclude", true)
                })
                Encoding.MINIMAX -> body.put("thinking", JSONObject().put("type", if (enabled) "adaptive" else "disabled"))
            }
            if (encoding == Encoding.EFFORT && switch.isNotEmpty()) putSwitch(switch)
            if (splitReasoning) body.put("reasoning_split", true)
            return body
        }

        fun toJson() = JSONObject().put("id", id).put("title", title).put("detail", detail)
            .put("options", JSONArray(options.map { JSONArray(listOf(it.first, it.second)) }))
            .put("defaultThinking", defaultThinking).put("canDisable", canDisable).put("controllable", controllable).put("requiresStreaming", requiresStreaming)
            .put("maxOutputTokens",maxOutputTokens?:JSONObject.NULL)
    }

    fun validateFormat(value: String) = value.also { require(formats.any { it.first == value }) { "请选择受支持的思考参数格式" } }
    private fun levels(ids: List<String>) = ids.map { it to labels.getValue(it) }
    private fun policy(id: String, title: String, ids: List<String>, encoding: Encoding, switch: String = "",
        token: String = "max_tokens", total: Boolean = true, json: Boolean = false, thinkingJson: Boolean = json,
        split: Boolean = false, detail: String = "按当前平台与模型的文档配置；实际可用性以连接测试为准。", off: String = "none", streamOnly: Boolean = false, schema: Boolean = false) =
        Policy(id, title, levels(ids), ids.firstOrNull { it != "disabled" } ?: ids.first(), detail,
            encoding, switch, off, token, total, json, thinkingJson, split, streamOnly, schema)
    private fun unknown(title: String = "未识别思考能力") = policy("default", title, listOf("default"), Encoding.DEFAULT,
        detail = "跟随服务默认，不发送未经确认的思考字段。自定义网关可在高级设置中选择参数格式并测试。")
    private fun fixed(title: String, token: String = "max_tokens", split: Boolean = false) =
        policy("fixed", title, listOf("enabled"), Encoding.DEFAULT, token = token, split = split,
            detail = "此模型始终思考，未公开独立深度档位；不发送关闭或虚构的力度参数。")
    private fun nonReasoning(title: String) = policy("no-reasoning", title, listOf("disabled"), Encoding.DEFAULT,
        detail = "此模型没有已确认的思考控制，不发送思考参数。")
    private fun String.family(value: String) = this == value || startsWith("$value-")

    fun resolve(baseUrl: String, model: String, format: String = "auto"): Policy {
        validateFormat(format)
        val host = baseUrl.trim().toHttpUrlOrNull()?.host.orEmpty()
        val selected = if (format != "auto") format else when {
            host == "api.openai.com" -> "openai"
            host == "generativelanguage.googleapis.com" -> "gemini"
            host == "api.anthropic.com" -> "anthropic"
            host == "openrouter.ai" -> "openrouter"
            host == "api.x.ai" -> "xai"
            host == "api.mistral.ai" -> "mistral"
            host in setOf("dashscope.aliyuncs.com", "dashscope-intl.aliyuncs.com", "dashscope-us.aliyuncs.com") || host.endsWith(".maas.aliyuncs.com") -> "dashscope"
            host == "api.deepseek.com" -> "deepseek"
            host in setOf("api.siliconflow.cn", "api.siliconflow.com") -> "siliconflow"
            host in setOf("api.z.ai", "open.bigmodel.cn") -> "zai"
            host in setOf("api.moonshot.cn", "api.moonshot.ai", "api.kimi.com") -> "kimi"
            host == "ark.cn-beijing.volces.com" || host == "ark.ap-southeast.bytepluses.com" -> "ark"
            host in setOf("api.minimax.io", "api.minimaxi.com", "api.minimax.chat") -> "minimax"
            host in setOf("tokenhub.tencentmaas.com", "tokenhub-intl.tencentcloudmaas.com") -> "tokenhub"
            host in setOf("qianfan.baidubce.com", "qianfan.bj.baidubce.com") -> "qianfan"
            host in setOf("api.stepfun.com", "api.stepfun.ai") -> "stepfun"
            else -> "none"
        }
        val m = model.trim().lowercase(Locale.ROOT)
        val result=when (selected) {
            "openai" -> openai(m)
            "gemini" -> gemini(m)
            "anthropic" -> anthropic(m)
            "xai" -> xai(m)
            "mistral" -> mistral(m)
            "dashscope" -> dashscope(m)
            "deepseek" -> deepseek(m)
            "siliconflow" -> siliconflow(m)
            "zai" -> zai(m)
            "kimi" -> kimi(m)
            "ark" -> ark(m)
            "minimax" -> minimax(m)
            "tokenhub" -> tokenhub(m)
            "qianfan" -> qianfan(m)
            "stepfun" -> stepfun(m)
            "openrouter" -> router(m)
            "effort" -> policy("manual-effort", "自定义 · 推理力度", listOf("low", "medium", "high"), Encoding.EFFORT,
                detail = "按网关文档显式选择的三档 reasoning_effort；不推断关闭参数。")
            "thinking" -> policy("manual-thinking", "自定义 · 思考开关", listOf("disabled", "enabled"), Encoding.THINKING)
            "enable_budget" -> policy("manual-budget", "自定义 · 思考预算", listOf("disabled", "low", "medium", "high"), Encoding.BUDGET, switch = "enable_thinking", total = false)
            "enable" -> policy("manual-enable", "自定义 · 思考开关", listOf("disabled", "enabled"), Encoding.ENABLE)
            "thinking_budget" -> policy("manual-thinking-budget", "自定义 · 思考预算", listOf("disabled", "low", "medium", "high"), Encoding.THINKING_BUDGET)
            else -> unknown(if (format == "none") "服务默认参数" else "未识别平台或模型")
        }
        return result.withCapacity(knownOutputLimit(selected,m))
    }

    /** Conservative output ceilings from primary model/API docs, not context-window sizes.
     * Unlisted snapshots/hosted variants deliberately retain server-default output limits. */
    private fun knownOutputLimit(provider:String,m:String):Int? = when(provider){
        "openai"->when {
            listOf("gpt-6.1-sol","gpt-6-astra","gpt-6-sol","gpt-6-luna").any {m.family(it)}->128000
            m=="gpt-5.1"||m=="gpt-5.1-2025-11-13"->128000
            m=="gpt-4.1"||m=="gpt-4.1-2025-04-14"->32768
            m=="gpt-4o"||m=="gpt-4o-2024-08-06"||m=="gpt-4o-2024-11-20"->16384
            else->null
        }
        "dashscope"->if(listOf("qwen3.7-max","qwen3.7-plus","qwen3.7-flash","qwen3.8-flash").any {m.family(it)})131072 else null
        "deepseek"->if(m=="deepseek-flash"||m=="deepseek-v4-pro")393216 else null
        "zai"->if(listOf("glm-5.3","glm-5.2","glm-5.1","glm-5","glm-4.7","glm-4.6").any {m.family(it)})131072 else null
        "gemini"->if(m=="gemini-3.8-flash")65536 else null
        "anthropic"->if(m=="claude-sonnet-4-5"||m=="claude-sonnet-4-5-20250929")64000 else null
        else->null
    }

    private fun openai(m: String): Policy {
        if("codex" in m || m.endsWith("-pro") || m.startsWith("o1-preview") || m.startsWith("o1-mini"))return unknown("OpenAI · 请确认当前模型的 Chat 支持")
        if (listOf("gpt-6-astra", "gpt-6.1-sol").any {m.family(it)}) return policy("openai-always", "OpenAI · 始终推理", listOf("low", "medium", "high", "xhigh", "max"), Encoding.EFFORT, token = "max_completion_tokens", json = true)
        if (listOf("gpt-6-sol", "gpt-6-luna").any {m.family(it)}) return policy("openai-gpt6", "OpenAI · GPT-6", listOf("disabled", "low", "medium", "high", "xhigh", "max"), Encoding.EFFORT, token = "max_completion_tokens", json = true)
        if (m.family("gpt-5-pro") || m.family("o3-pro")) return unknown("OpenAI · 请确认 Chat 接口支持")
        if ("chat" in m && m.startsWith("gpt-5")) return nonReasoning("OpenAI · Chat 型号默认参数")
        if (m.family("gpt-5.1")) return policy("openai-gpt51", "OpenAI · GPT-5.1", listOf("disabled", "low", "medium", "high"), Encoding.EFFORT, token = "max_completion_tokens", json = true)
        if (m.family("gpt-5.2") || m.family("gpt-5.4") || m.family("gpt-5.5")) return policy("openai-gpt5-new", "OpenAI · GPT-5", listOf("disabled", "low", "medium", "high", "xhigh"), Encoding.EFFORT, token = "max_completion_tokens", json = true)
        if (m.family("gpt-5")) return policy("openai-gpt5", "OpenAI · GPT-5", listOf("minimal", "low", "medium", "high"), Encoding.EFFORT, token = "max_completion_tokens", json = true)
        if (Regex("o[134](?:-.*)?").matches(m)) return policy("openai-o", "OpenAI · o 系列", listOf("low", "medium", "high"), Encoding.EFFORT, token = "max_completion_tokens", json = !m.startsWith("o1-preview"))
        return if (m.startsWith("gpt-4") || m.startsWith("gpt-3.5")) nonReasoning("OpenAI · 非推理模型") else unknown("OpenAI · 未识别模型能力")
    }

    private fun gemini(m: String): Policy {
        if (m.startsWith("gemini-2.5")) return policy("gemini25", "Gemini 2.5 · OpenAI 兼容", (if ("pro" in m) emptyList() else listOf("disabled")) + listOf("low", "medium", "high"), Encoding.EFFORT, json = true)
        if (m.family("gemini-3-pro") && "image" !in m) return policy("gemini3pro", "Gemini 3 Pro · 始终推理", listOf("low", "high"), Encoding.EFFORT, json = true)
        if (listOf("gemini-3-flash", "gemini-3.1-flash-lite", "gemini-3.5-flash-lite", "gemini-3.6-flash").any {m.family(it)} && "image" !in m) return policy("gemini3flash", "Gemini Flash · 始终推理", listOf("minimal", "low", "medium", "high"), Encoding.EFFORT, json = true)
        if (listOf("gemini-3.1-pro", "gemini-3.8-flash", "gemini-4-argon").any {m.family(it)} && "image" !in m) return policy("gemini3", "Gemini · 始终推理", listOf("low", "medium", "high"), Encoding.EFFORT, json = true)
        return unknown("Gemini · 未识别模型能力")
    }

    private fun anthropic(m: String): Policy = when {
        m.startsWith("claude-") && (Regex(".*(?:opus|sonnet|haiku)-5.*").matches(m) || "mythos" in m) -> fixed("Claude · 兼容层默认思考")
        listOf("claude-sonnet-4-6", "claude-opus-4-6", "claude-opus-4-7", "claude-sonnet-4-7").any {m.family(it)} -> policy("claude-adaptive", "Claude · 兼容层自适应", listOf("disabled", "enabled"), Encoding.THINKING_BUDGET,
            detail = "OpenAI 兼容层将开启思考转换为自适应；此类模型忽略预算，只有开关。原生 Messages 接口未接入。")
        m.startsWith("claude-") && ("3-7" in m || Regex(".*(?:opus|sonnet|haiku)-4(?:-[015])?(?:-.*)?").matches(m)) -> policy("claude-budget", "Claude · 兼容层思考预算", listOf("disabled", "low", "medium", "high"), Encoding.THINKING_BUDGET,
            detail = "兼容层使用 1024 / 4096 / 8192 Token 预算；只支持 Chat Completions，不代表原生 Messages 接入。")
        else -> unknown("Claude · 未识别兼容层能力")
    }

    private fun deepseek(m: String): Policy = when {
        m == "deepseek-flash" || m.startsWith("deepseek-v4") -> policy("deepseek-effort", "DeepSeek · 开关与推理力度", listOf("disabled", "low", "high", "max"), Encoding.EFFORT, switch = "thinking", json = true)
        m == "deepseek-reasoner" || m.startsWith("deepseek-r1") -> fixed("DeepSeek · 固定推理模型")
        m == "deepseek-chat" || m.startsWith("deepseek-v3") -> policy("deepseek-switch", "DeepSeek · 思考开关", listOf("disabled", "enabled"), Encoding.THINKING, json = true)
        else -> unknown("DeepSeek · 未识别模型能力")
    }

    private fun dashscope(m: String): Policy {
        val directToken = if (listOf("qwen3.8-max", "qwen3.8-flash", "qwen3.7-max", "qwen3.7-plus", "qwen3.7-flash", "qwen3.6-plus", "qwen3.6-flash", "qwen3.5-plus", "qwen3.5-flash", "kimi-k", "glm-5", "deepseek-v4", "minimax-m2").any { m.startsWith(it) }) "max_completion_tokens" else "max_tokens"
        if (m.startsWith("minimax/")) return minimax(m.substringAfter('/'))
        if (m.startsWith("kimi/")) return when {
            m.startsWith("kimi/kimi-k3") -> policy("bailian-kimi3", "百炼 · Kimi 直供固定力度", listOf("max"), Encoding.EFFORT)
            m.startsWith("kimi/kimi-k2.7") -> fixed("百炼 · Kimi 固定思考")
            m.startsWith("kimi/kimi-k2.5") || m.startsWith("kimi/kimi-k2.6") -> policy("bailian-kimi-switch", "百炼 · Kimi 思考开关", listOf("disabled", "enabled"), Encoding.ENABLE)
            else -> unknown("百炼 · 未识别 Kimi 直供型号")
        }
        if (m.startsWith("zhipu/")) return if (m.substringAfter('/').startsWith("glm-5.3")) policy("bailian-zai53", "百炼 · GLM 始终推理", listOf("low", "high", "max"), Encoding.EFFORT, token = "max_completion_tokens") else unknown("百炼 · 未识别智谱直供型号")
        if (m.startsWith("siliconflow/") || m.startsWith("vanchin/")) return when {
            "deepseek-r1" in m -> fixed("百炼 · DeepSeek 固定思考")
            "deepseek-v3.1" in m || "deepseek-v3.2" in m -> policy("bailian-third-switch", "百炼 · DeepSeek 直供思考开关", listOf("disabled", "enabled"), Encoding.ENABLE)
            else -> unknown("百炼 · 未识别三方模型能力")
        }
        if (m.startsWith("glm-5.3")) return policy("bailian-glm53", "百炼 · GLM 始终推理", listOf("low", "high", "max"), Encoding.EFFORT, token = directToken)
        if (m.startsWith("glm-5")) return policy("bailian-glm", "百炼 · GLM 开关与力度", listOf("disabled", "high", "max"), Encoding.EFFORT, switch = "enable_thinking", token = directToken)
        if (m == "kimi-k3") return policy("bailian-kimi3", "百炼 · Kimi K3", listOf("disabled", "low", "high", "max"), Encoding.EFFORT, switch = "enable_thinking", token = directToken)
        if (m.startsWith("kimi-k2.7")) return fixed("百炼 · Kimi 固定思考", directToken)
        if (m.startsWith("kimi-k2.5") || m.startsWith("kimi-k2.6")) return policy("bailian-kimi-budget", "百炼 · Kimi 思考预算", listOf("disabled", "low", "medium", "high"), Encoding.BUDGET, switch = "enable_thinking", token = directToken)
        if (m.startsWith("deepseek-v4.1") || m == "deepseek-v4-pro-0813" || m == "deepseek-v4-flash-0731") return policy("bailian-ds41", "百炼 · DeepSeek 开关与力度", listOf("disabled", "low", "high", "max"), Encoding.EFFORT, switch = "enable_thinking", token = directToken, json = true)
        if (m.family("deepseek-v4-pro")) return policy("bailian-ds4", "百炼 · DeepSeek 开关与力度", listOf("disabled", "high", "max"), Encoding.EFFORT, switch = "enable_thinking", token = directToken, json = true)
        if (m.startsWith("deepseek-r1") || m.startsWith("minimax-m2") || m.startsWith("stepfun/")) return fixed("百炼 · 固定思考模型", directToken)
        val qwen38 = listOf("qwen3.8-max", "qwen3.8-flash", "qwen3.8-27b", "qwen3.8-omni-flash").any {m.family(it)} || m == "qwen3.8-2.4t-a95b"
        if (qwen38) return policy("bailian-qwen38", "百炼 · Qwen3.8 推理力度", (if (m == "qwen3.8-2.4t-a95b") emptyList() else listOf("disabled")) + listOf("low", "medium", "xhigh"), Encoding.EFFORT,
            switch = if (m == "qwen3.8-2.4t-a95b") "" else "enable_thinking", token = directToken, json = m.startsWith("qwen3.8-max") || m.startsWith("qwen3.8-flash"),
            streamOnly = m == "qwen3.8-2.4t-a95b" || m == "qwen3.8-27b", schema = m.startsWith("qwen3.8-max") || m.startsWith("qwen3.8-flash"))
        val always = "thinking" in m || m == "qwen3.7-max-preview" || m == "qwen3.7-max-2026-05-17" || m.startsWith("qwq-") || m.startsWith("qvq-")
        if (always && (m.startsWith("qwen3") || m.startsWith("qwq-") || m.startsWith("qvq-"))) return if (m.startsWith("qwen3")) policy("bailian-qwen-budget-fixed", "百炼 · Qwen 始终思考", listOf("low", "medium", "high"), Encoding.BUDGET, token = directToken, total = directToken == "max_completion_tokens",
            streamOnly = Regex("qwen3(?:\\.[56])?-[0-9].*").matches(m)) else fixed("百炼 · 固定思考模型")
        val hybrid = Regex("qwen3\\.[567]-.*").matches(m) || Regex("qwen3-[0-9].*").matches(m) || m.family("qwen-plus") || m.family("qwen-flash") || m.family("qwen3-vl-plus") || m.family("qwen3-vl-flash")
        if (hybrid && "coder" !in m && "instruct" !in m) return policy("bailian-qwen-budget", "百炼 · Qwen 思考预算", listOf("disabled", "low", "medium", "high"), Encoding.BUDGET, switch = "enable_thinking", token = directToken, total = directToken == "max_completion_tokens", json = true, thinkingJson = m.startsWith("qwen3.7-"),
            streamOnly = Regex("qwen3(?:\\.[56])?-[0-9].*").matches(m),
            schema = listOf("qwen3.7-max","qwen3.7-plus","qwen3.7-flash").any {m.family(it)},
            detail = "思考预算为 1024 / 4096 / 8192 Token；仅发送 enable_thinking 与 thinking_budget，不混用其他平台字段。")
        if (m.startsWith("qwen") && ("coder" in m || "instruct" in m || m.family("qwen-max") || m.startsWith("qwen2.5"))) return nonReasoning("百炼 · 非思考型号")
        return unknown("百炼 · 未识别模型能力")
    }

    private fun siliconflow(m: String): Policy = when {
        "deepseek-v4" in m || "glm-5.2" in m -> policy("siliconflow-effort", "硅基流动 · 推理力度", listOf("disabled", "high", "max"), Encoding.EFFORT, switch = "enable_thinking", total = false, json = true)
        "deepseek-r1" in m || "qwq" in m -> fixed("硅基流动 · 固定思考模型")
        "qwen3" in m && "instruct" !in m && "coder" !in m || "deepseek-v3.1" in m || "deepseek-v3.2" in m -> policy("siliconflow-budget", "硅基流动 · 思考预算", listOf("disabled", "low", "medium", "high"), Encoding.BUDGET, switch = "enable_thinking", total = false, json = true)
        else -> unknown("硅基流动 · 未识别模型能力")
    }

    private fun zai(m: String): Policy = when {
        m.startsWith("glm-5.3") -> policy("zai53", "智谱 · 始终推理", listOf("low", "high", "max"), Encoding.EFFORT)
        m.startsWith("glm-5.2") -> policy("zai52", "智谱 · 思考开关与力度", listOf("disabled", "high", "max"), Encoding.EFFORT, switch = "thinking")
        m.startsWith("glm-5") || m.startsWith("glm-4.6") || m.startsWith("glm-4.7") -> policy("zai-switch", "智谱 · 思考开关", listOf("disabled", "enabled"), Encoding.THINKING)
        else -> unknown("智谱 · 未识别模型能力")
    }

    private fun kimi(m: String): Policy = when {
        m.startsWith("kimi-k3.1-pro") -> policy("kimi31", "Kimi K3.1 · 始终推理", listOf("low", "high", "max"), Encoding.EFFORT, json = true)
        m.startsWith("kimi-k3") || m.startsWith("kimi-k2.7") || "thinking" in m -> fixed("Kimi · 固定思考模型")
        m.startsWith("kimi-k2.5") || m.startsWith("kimi-k2.6") -> policy("kimi-switch", "Kimi · 思考开关", listOf("disabled", "enabled"), Encoding.THINKING, json = true)
        m.startsWith("moonshot-") || m.family("kimi-k2") -> nonReasoning("Kimi · 非思考型号")
        else -> unknown("Kimi · 未识别模型能力")
    }

    private fun ark(m: String): Policy = when {
        m.startsWith("ep-") -> unknown("火山方舟 · 接入点型号不可见")
        m.startsWith("kimi-k3-1-pro") -> policy("ark-kimi31", "方舟 · Kimi 始终推理", listOf("low", "high", "max"), Encoding.EFFORT, token = "max_completion_tokens")
        m.startsWith("glm-5-3") -> policy("ark-glm53", "方舟 · GLM 始终推理", listOf("low", "high", "max"), Encoding.EFFORT, token = "max_completion_tokens")
        m.startsWith("glm-5-2") -> policy("ark-glm52", "方舟 · GLM 推理力度", listOf("disabled", "high", "max"), Encoding.EFFORT, switch = "thinking", token = "max_completion_tokens")
        m.startsWith("deepseek-v4") -> policy("ark-deepseek4", "方舟 · DeepSeek 推理力度", listOf("disabled", "low", "high", "max"), Encoding.EFFORT, switch = "thinking", token = "max_completion_tokens")
        m.startsWith("doubao-seed-2-") || m.startsWith("doubao-seed-2.") || m == "doubao-seed-evolving" -> policy("ark-seed", "方舟 · 豆包推理力度", listOf("disabled", "low", "medium", "high"), Encoding.EFFORT, switch = "thinking", token = "max_completion_tokens")
        m.startsWith("doubao-seed-1-") || m.startsWith("doubao-seed-1.") || m.startsWith("doubao-1-5") -> policy("ark-switch", "方舟 · 豆包思考开关", listOf("disabled", "enabled"), Encoding.THINKING)
        else -> unknown("方舟 · 未识别模型能力")
    }

    private fun minimax(m: String): Policy = when {
        m.startsWith("minimax-m3.1-flash") -> policy("minimax31", "MiniMax · 始终推理", listOf("low", "medium", "high", "xhigh", "max"), Encoding.EFFORT, token = "max_completion_tokens", split = true)
        m.family("minimax-m3") -> policy("minimax3", "MiniMax · 自适应思考", listOf("disabled", "enabled"), Encoding.MINIMAX, token = "max_completion_tokens", split = true)
        m.startsWith("minimax-m2") -> fixed("MiniMax · 固定思考模型", split = true)
        else -> unknown("MiniMax · 未识别模型能力")
    }

    private fun xai(m: String): Policy = when {
        m.family("grok-4.6") || m.family("grok-4.7") -> policy("xai47", "xAI · 始终推理", listOf("low", "medium", "high", "xhigh"), Encoding.EFFORT, json = true)
        m.family("grok-4.5") -> policy("xai45", "xAI · 始终推理", listOf("low", "medium", "high"), Encoding.EFFORT, json = true)
        m.family("grok-3-mini") -> policy("xai3mini", "xAI · 推理力度", listOf("low", "high"), Encoding.EFFORT, json = true)
        m == "grok-4" || m.startsWith("grok-4-0709") -> fixed("xAI · 固定推理模型")
        else -> unknown("xAI · 未识别模型能力")
    }

    private fun mistral(m: String): Policy = when {
        m.family("mistral-large-4-0") -> policy("mistral-large", "Mistral · 始终推理", listOf("low", "medium", "high"), Encoding.EFFORT, json = true)
        m == "zai-glm-5-3" -> policy("mistral-glm", "Mistral · GLM 始终推理", listOf("low", "high", "max"), Encoding.EFFORT)
        m.family("mistral-small-2603") || m.family("mistral-medium-3-5") -> policy("mistral-switch", "Mistral · 思考开关", listOf("disabled", "high"), Encoding.EFFORT, json = true,
            detail = "none 为最少推理并隐藏思考块，high 返回思考块；该接口没有独立的低、中档位。")
        else -> unknown("Mistral · 未识别模型能力")
    }

    /** Current TokenHub Chat guide, not Tencent's retired native Hunyuan API.
     * Public model IDs only: ep-* deployments and legacy hunyuan-* remain unknown. */
    private fun tokenhub(m:String):Policy = when(m){
        "hy3" -> policy("tokenhub-hy3", "腾讯混元 Hy3 · 两档思考", listOf("disabled","low","high"), Encoding.EFFORT,
            switch="thinking",token="max_completion_tokens")
        "hy4-preview" -> policy("tokenhub-hy4", "腾讯混元 Hy4 · 思考开关", listOf("disabled","high"), Encoding.EFFORT,
            switch="thinking",token="max_completion_tokens")
        "deepseek-v4-pro","deepseek-v4-flash" -> policy("tokenhub-deepseek", "TokenHub · DeepSeek 推理力度", listOf("disabled","low","high","max"), Encoding.EFFORT,
            switch="thinking",token="max_completion_tokens")
        "glm-5.3","glm-5.3-flash","glm-5.3-flashx","kimi-k3" -> policy("tokenhub-fixed-effort", "TokenHub · 始终推理", listOf("low","high","max"), Encoding.EFFORT,
            token="max_completion_tokens")
        "glm-5.2","glm-5v-turbo","kimi-k2.5","kimi-k2.6","qwen3.5-plus","qwen3.5-flash" -> policy("tokenhub-switch", "TokenHub · 思考开关", listOf("disabled","enabled"), Encoding.THINKING,
            token="max_completion_tokens")
        "minimax-m2.5","minimax-m2.7","kimi-k2.7-code","kimi-k2.7-code-highspeed" -> fixed("TokenHub · 固定思考模型", "max_completion_tokens")
        else -> unknown("TokenHub · 未识别模型能力")
    }

    /** Qianfan's own model list uses different switches even on the same /v2 endpoint.
     * Only the published budget allowlist gets depth choices; ordinary toggles stay binary. */
    private fun qianfan(m:String):Policy = when(m){
        "deepseek-v4-pro","deepseek-v4-flash" -> policy("qianfan-deepseek4", "千帆 · DeepSeek 推理力度", listOf("disabled","high","max"), Encoding.EFFORT,switch="thinking")
        "deepseek-v3.2","kimi-k2.5","glm-5.2-fast","glm-5.2","glm-5.1","glm-5" -> policy("qianfan-thinking", "千帆 · 思考开关", listOf("disabled","enabled"), Encoding.THINKING)
        "glm-5.3","glm-5.3-flash" -> fixed("千帆 · GLM 始终思考")
        "ernie-5.0-thinking-preview" -> policy("qianfan-ernie-budget", "千帆 · 文心思考预算", listOf("disabled","low","medium","high"), Encoding.BUDGET,switch="enable_thinking")
        "ernie-5.1","deepseek-v3.2-think" -> policy("qianfan-budget", "千帆 · 思考预算", listOf("low","medium","high"), Encoding.BUDGET,
            detail="此型号文档公开 thinking_budget 控制；未确认关闭开关，不发送关闭参数。预算为 1024 / 4096 / 8192 Token。")
        "qwen3-32b","qwen3-14b","qwen3-8b","ernie-4.5-turbo-vl-preview","ernie-4.5-turbo-vl-32k-preview","ernie-4.5-vl-28b-a3b" -> policy("qianfan-enable", "千帆 · 思考开关", listOf("disabled","enabled"), Encoding.ENABLE)
        else -> unknown("千帆 · 未识别模型能力")
    }

    /** Step's documented Chat API returns reasoning separately; no new transport is needed.
     * The 2603 snapshot only accepts low/high, unlike the current three-tier models. */
    private fun stepfun(m:String):Policy = when(m){
        "step-5-preview","step-3.7-flash" -> policy("step-effort", "阶跃星辰 · 三档推理", listOf("low","medium","high"), Encoding.EFFORT,json=true)
        "step-3.5-flash-2603" -> policy("step-effort-2603", "阶跃星辰 · 两档推理", listOf("low","high"), Encoding.EFFORT,json=true)
        else -> unknown("阶跃星辰 · 未识别模型能力")
    }

    private fun router(m: String): Policy {
        val served = m.substringAfter('/').substringBefore(':')
        val base = when (m.substringBefore('/')) {
            "openai" -> openai(served)
            "google" -> gemini(served)
            "anthropic" -> anthropic(served)
            "deepseek" -> deepseek(served)
            "moonshotai" -> kimi(served)
            "z-ai" -> zai(served)
            "x-ai" -> xai(served)
            "minimax" -> minimax(served)
            else -> return unknown("OpenRouter · 未识别模型能力")
        }
        if (base.options.singleOrNull()?.first in setOf("default", "disabled", "enabled")) return unknown("OpenRouter · 未确认可调力度")
        val ids = base.options.map { it.first }.filter { it != "enabled" }
        return policy("openrouter", "OpenRouter · 统一推理参数", ids, Encoding.ROUTER,
            detail = "只发送 reasoning 对象，按模型保留可用档位；服务商路由可能进一步限制，连接测试不证明力度效果。")
    }

    /** Presence only. Never return, retain or log the raw reasoning payload. */
    fun hasReasoning(delta: JSONObject?): Boolean = delta != null &&
        (listOf("reasoning_content", "reasoning").any { (delta.opt(it) as? String).orEmpty().isNotBlank() } ||
            (delta.optJSONArray("reasoning_details")?.length() ?: 0) > 0 ||
            delta.optJSONArray("content")?.let { parts -> (0 until parts.length()).any { parts.optJSONObject(it)?.optString("type") in setOf("thinking", "reasoning") } } == true)

    /** Mistral's documented stream mixes thinking and visible text blocks. Unknown block types
     * stay errors, so tool/refusal/non-text objects cannot accidentally become host text. */
    fun visibleContent(value: Any?): String? = when (value) {
        null, JSONObject.NULL -> null
        is String -> value
        is JSONArray -> buildString {
            for (index in 0 until value.length()) {
                val part = value.optJSONObject(index) ?: error("non-text block")
                when (part.optString("type")) {
                    "thinking", "reasoning" -> Unit
                    "text" -> append(part.get("text") as? String ?: error("non-text block"))
                    else -> error("unsupported block")
                }
            }
        }
        else -> error("non-text content")
    }

    /** Some compatible gateways ignore reasoning_split and embed tagged thoughts in content.
     * Keep at most a tag prefix in memory; discard thought bytes as they arrive, including
     * tags split across SSE frames. An unterminated thought cannot be accepted as a result. */
    class ThoughtTextFilter {
        private val opening=listOf("<think>","<thinking>","<analysis>")
        private val pending=StringBuilder()
        private var closing=""
        var sawReasoning=false
            private set
        fun feed(text:String):String=buildString {
            for(char in text){
                pending.append(char)
                while(pending.isNotEmpty()){
                    val value=pending.toString().lowercase(Locale.ROOT)
                    val tags=if(closing.isEmpty())opening else listOf(closing)
                    val match=tags.firstOrNull {it==value}
                    if(match!=null){
                        closing=if(closing.isEmpty())"</"+match.drop(1)else ""
                        sawReasoning=true;pending.setLength(0);break
                    }
                    if(tags.any {it.startsWith(value)})break
                    if(closing.isEmpty())append(pending[0])
                    pending.deleteCharAt(0)
                }
            }
        }
        fun finish():String {
            check(closing.isEmpty()){"incomplete reasoning tag"}
            // A literal trailing '<' or '<th' never opened a thought; preserve ordinary text.
            return pending.toString().also {pending.setLength(0)}
        }
    }
}
