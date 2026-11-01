package me.djyx.modularime.ai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReasoningPolicyTest {
    private fun policy(host:String,model:String)=ReasoningPolicy.resolve("https://$host/v1",model)
    private fun fields(body:JSONObject)=body.keys().asSequence().toSet()
    private fun ids(policy:ReasoningPolicy.Policy)=policy.options.map {it.first}

    @Test fun passiveSuggestionsDefaultToOffOrTheLowestRealTierButRetainManualChoices(){
        val qwen=policy("dashscope.aliyuncs.com","qwen3.7-flash")
        assertEquals("disabled",qwen.passiveThinking());assertEquals("high",qwen.passiveThinking("high"))
        assertEquals("low",policy("api.openai.com","gpt-6.1-sol").passiveThinking())
        val minimal=ReasoningPolicy.Policy("fixture","fixture",listOf("high" to "高","minimal" to "最少","low" to "低"),"high","")
        assertEquals("minimal",minimal.passiveThinking())
        assertEquals("enabled",policy("api.moonshot.cn","kimi-k3").passiveThinking())
        assertEquals("default",policy("unknown.example","private-model").passiveThinking())
        val notOrdered=ReasoningPolicy.Policy("fixture","fixture",listOf("high" to "高","disabled" to "关","low" to "低"),"high","")
        assertEquals("disabled",notOrdered.passiveThinking())
    }

    @Test fun themesPreferMediumThenHighWithoutEscalatingToUltraTiers(){
        for(model in listOf("qwen3.7-flash","qwen3.8-flash")){
            val p=policy("dashscope.aliyuncs.com",model)
            assertEquals("medium",p.themeThinking());assertEquals(49152,p.themeLimit())
        }
        assertEquals("high",policy("api.deepseek.com","deepseek-flash").themeThinking())
        assertEquals("medium",policy("api.openai.com","gpt-6.1-sol").themeThinking())
        assertEquals("enabled",policy("api.moonshot.cn","kimi-k3").themeThinking())
        assertEquals("default",policy("unknown.example","private-model").themeThinking())
        val ultraOnly=ReasoningPolicy.Policy("fixture","fixture",listOf("xhigh" to "超高","max" to "最高"),"max","")
        assertThrows(IllegalStateException::class.java){ultraOnly.themeThinking()}
    }

    @Test fun unknownAndLookalikeHostsNeverInferParametersFromAModelName(){
        for(host in listOf("custom.example","api.openai.com.evil.invalid","dashscope.aliyuncs.com.evil.invalid","notdashscope.aliyuncs.com")){
            val p=policy(host,"gpt-6.1-sol")
            assertEquals(listOf("default"),ids(p));assertFalse(p.canDisable)
            assertEquals(setOf("max_tokens"),fields(p.apply(JSONObject(),"high",8192)))
        }
        assertEquals(listOf("default"),ids(policy("api.openai.com","future-model")))
    }

    @Test fun openAiAlwaysOnModelsHaveRealLevelsAndCompletionTokenParameter(){
        val p=policy("api.openai.com","gpt-6.1-sol")
        assertEquals(listOf("low","medium","high","xhigh","max"),ids(p));assertFalse(p.canDisable)
        val body=p.apply(JSONObject().put("thinking",JSONObject()).put("enable_thinking",false).put("max_tokens",5),"disabled",8192)
        assertEquals("low",body.getString("reasoning_effort"));assertEquals(8192,body.getInt("max_completion_tokens"))
        assertEquals(setOf("reasoning_effort","max_completion_tokens"),fields(body))
        assertEquals("none",policy("api.openai.com","gpt-6-sol").apply(JSONObject(),"disabled",128).getString("reasoning_effort"))
        assertFalse(ids(policy("api.openai.com","o3-mini")).contains("disabled"))
        assertFalse(ids(policy("api.openai.com","gpt-5.1")).contains("xhigh"))
    }

    @Test fun oneBailianEndpointResolvesQwenVersionsAndDeepSeekToDifferentFields(){
        val old=policy("dashscope.aliyuncs.com","qwen3.7-flash")
        val budget=old.apply(JSONObject(),"high",8192)
        assertTrue(budget.getBoolean("enable_thinking"));assertEquals(7168,budget.getInt("thinking_budget"))
        assertFalse(budget.has("thinking"));assertFalse(budget.has("reasoning_effort"))
        assertTrue(old.supportsJsonObject("high"));assertEquals("max_completion_tokens",fields(budget).first {it.startsWith("max_")})
        assertTrue(old.supportsJsonSchema("high"));assertTrue(old.supportsJsonSchema("disabled"))
        val newer=policy("dashscope.aliyuncs.com","qwen3.8-flash")
        assertEquals(listOf("disabled","low","medium","xhigh"),ids(newer))
        val effort=newer.apply(JSONObject().put("thinking_budget",10),"high",8192)
        assertEquals("xhigh",effort.getString("reasoning_effort"));assertFalse(effort.has("thinking_budget"))
        val newerOff=newer.apply(JSONObject(),"disabled",128)
        assertEquals(setOf("enable_thinking","max_completion_tokens"),fields(newerOff));assertFalse(newerOff.getBoolean("enable_thinking"))
        val deep=policy("dashscope.aliyuncs.com","deepseek-v4-pro")
        assertEquals(listOf("disabled","high","max"),ids(deep))
        assertEquals("high",deep.apply(JSONObject(),"low",8192).getString("reasoning_effort"))
        assertEquals(setOf("enable_thinking","max_completion_tokens"),fields(deep.apply(JSONObject(),"disabled",128)))
    }

    @Test fun bailianThirdPartyModelsKeepTheirOwnDocumentedRestrictions(){
        assertEquals(listOf("max"),ids(policy("dashscope.aliyuncs.com","kimi/kimi-k3.1-pro")))
        assertEquals(listOf("disabled","low","high","max"),ids(policy("dashscope.aliyuncs.com","kimi-k3")))
        assertEquals(listOf("low","high","max"),ids(policy("dashscope.aliyuncs.com","glm-5.3")))
        val qwen=policy("workspace.cn-beijing.maas.aliyuncs.com","qwen3.7-max-preview")
        assertFalse(qwen.canDisable);assertEquals("low",qwen.normalize("disabled"))
        assertFalse(policy("dashscope.aliyuncs.com","qwen3-coder-plus").controllable)
    }

    @Test fun streamingOnlyQwenIsPublishedWithoutClaimingThinkingJsonSupport(){
        for(m in listOf("qwen3.5-27b","qwen3.6-35b-a3b","qwen3-32b")){
            val p=policy("dashscope.aliyuncs.com",m)
            assertTrue(m,p.requiresStreaming);assertFalse(m,p.supportsJsonObject("high"))
        }
        assertFalse(policy("dashscope-intl.aliyuncs.com","qwen3.7-flash").requiresStreaming)
        assertFalse(policy("dashscope.aliyuncs.com","qwen3.5-plus").supportsJsonSchema("high"))
        assertTrue(policy("dashscope.aliyuncs.com","qwen3.8-flash").supportsJsonSchema("high"))
        assertFalse(policy("api.openai.com","gpt-6.1-sol").supportsJsonSchema("high"))
    }

    @Test fun deepSeekAndSiliconFlowSameFamilyUseDifferentSwitchesAndEffortLevels(){
        val ds=policy("api.deepseek.com","deepseek-v4-pro")
        val sf=policy("api.siliconflow.cn","Pro/deepseek-ai/DeepSeek-V4")
        assertEquals(listOf("disabled","low","high","max"),ids(ds));assertEquals(listOf("disabled","high","max"),ids(sf))
        val native=ds.apply(JSONObject(),"medium",8192);val gateway=sf.apply(JSONObject(),"medium",256)
        assertEquals("enabled",native.getJSONObject("thinking").getString("type"));assertFalse(native.has("enable_thinking"))
        val nativeOff=ds.apply(JSONObject(),"disabled",128)
        assertEquals(setOf("thinking","max_tokens"),fields(nativeOff));assertEquals("disabled",nativeOff.getJSONObject("thinking").getString("type"))
        assertTrue(gateway.getBoolean("enable_thinking"));assertFalse(gateway.has("thinking"))
        assertEquals("high",gateway.getString("reasoning_effort"));assertEquals(256,sf.completionLimit(256,"high"))
        val qwen=policy("api.siliconflow.cn","Qwen/Qwen3-32B").apply(JSONObject(),"high",256)
        assertEquals(8192,qwen.getInt("thinking_budget"));assertFalse(qwen.has("reasoning_effort"))
    }

    @Test fun zaiAndKimiRemoveObsoleteTogglesOnTheirAlwaysOnModels(){
        val old=policy("open.bigmodel.cn","glm-4.7");val new=policy("api.z.ai","glm-5.3")
        assertEquals(listOf("disabled","enabled"),ids(old));assertEquals(listOf("low","high","max"),ids(new))
        assertEquals(setOf("max_tokens","reasoning_effort"),fields(new.apply(JSONObject(),"disabled",8192)))
        val kimi=policy("api.moonshot.cn","kimi-k3.1-pro")
        assertEquals(listOf("low","high","max"),ids(kimi));assertFalse(kimi.apply(JSONObject(),"high",8192).has("thinking"))
        assertEquals("disabled",policy("api.moonshot.cn","kimi-k2.5").apply(JSONObject(),"disabled",128).getJSONObject("thinking").getString("type"))
    }

    @Test fun geminiCannotPretendItsProModelHasAnOffSwitch(){
        val flash=policy("generativelanguage.googleapis.com","gemini-2.5-flash")
        val pro=policy("generativelanguage.googleapis.com","gemini-2.5-pro")
        assertTrue(flash.canDisable);assertFalse(pro.canDisable)
        assertEquals("none",flash.apply(JSONObject(),"disabled",256).getString("reasoning_effort"))
        assertEquals("low",pro.apply(JSONObject(),"disabled",2048).getString("reasoning_effort"))
        assertFalse(policy("generativelanguage.googleapis.com","gemini-3.8-flash").canDisable)
        assertEquals(listOf("low","high"),ids(policy("generativelanguage.googleapis.com","gemini-3-pro-preview")))
        assertEquals(listOf("minimal","low","medium","high"),ids(policy("generativelanguage.googleapis.com","gemini-3.6-flash")))
    }

    @Test fun claudeCompatibilityOnlyExposesMeaningfulBudgetOrToggleAndOmitsJsonObject(){
        val manual=policy("api.anthropic.com","claude-sonnet-4-5")
        assertEquals(listOf("disabled","low","medium","high"),ids(manual));assertFalse(manual.supportsJsonObject("high"))
        val body=manual.apply(JSONObject(),"high",8192)
        assertEquals("enabled",body.getJSONObject("thinking").getString("type"))
        assertEquals(7168,body.getJSONObject("thinking").getInt("budget_tokens"))
        assertEquals(listOf("disabled","enabled"),ids(policy("api.anthropic.com","claude-sonnet-4-6")))
        assertEquals(listOf("enabled"),ids(policy("api.anthropic.com","claude-opus-5-5")))
    }

    @Test fun arkOpaqueDeploymentIdsStayUnknownRatherThanInventingAHostedModel(){
        val opaque=policy("ark.cn-beijing.volces.com","ep-202611010001")
        assertEquals(listOf("default"),ids(opaque))
        val seed=policy("ark.cn-beijing.volces.com","doubao-seed-2-1-pro-260915")
        assertEquals(listOf("disabled","low","medium","high"),ids(seed))
        val off=seed.apply(JSONObject(),"disabled",128)
        assertEquals("disabled",off.getJSONObject("thinking").getString("type"));assertFalse(off.has("reasoning_effort"))
        for(model in listOf("glm-5-2-260617","deepseek-v4-pro-260425","deepseek-v4-1-flash-261017")){
            val disabled=policy("ark.cn-beijing.volces.com",model).apply(JSONObject(),"disabled",128)
            assertEquals(setOf("thinking","max_completion_tokens"),fields(disabled))
            assertEquals("disabled",disabled.getJSONObject("thinking").getString("type"))
        }
        assertFalse(policy("ark.cn-beijing.volces.com","kimi-k3-1-pro-261024").canDisable)
    }

    @Test fun minimaxAlwaysSeparatesThoughtsAndDoesNotInventThreeDepthsForM3(){
        val m3=policy("api.minimaxi.com","MiniMax-M3")
        assertEquals(listOf("disabled","enabled"),ids(m3))
        val body=m3.apply(JSONObject(),"high",8192)
        assertEquals("adaptive",body.getJSONObject("thinking").getString("type"));assertTrue(body.getBoolean("reasoning_split"))
        assertFalse(body.has("reasoning_effort"))
        val m31=policy("api.minimax.io","MiniMax-M3.1-Flash")
        assertFalse(m31.canDisable);assertTrue(m31.apply(JSONObject(),"high",8192).getBoolean("reasoning_split"))
    }

    @Test fun openRouterUsesOneUnifiedObjectAndRetainsAlwaysOnRestrictions(){
        val p=policy("openrouter.ai","openai/gpt-6.1-sol")
        assertFalse(p.canDisable)
        val body=p.apply(JSONObject().put("reasoning_effort","bad").put("thinking",JSONObject()),"disabled",8192)
        assertEquals("low",body.getJSONObject("reasoning").getString("effort"));assertTrue(body.getJSONObject("reasoning").getBoolean("exclude"))
        assertEquals(setOf("max_tokens","reasoning"),fields(body))
        val toggle=policy("openrouter.ai","openai/gpt-6-sol").apply(JSONObject(),"disabled",128)
        assertFalse(toggle.getJSONObject("reasoning").getBoolean("enabled"))
    }

    @Test fun mistralAndXaiPublishTheirActualDistinctEffortScales(){
        assertEquals(listOf("disabled","high"),ids(policy("api.mistral.ai","mistral-small-2603")))
        assertEquals(listOf("low","high","max"),ids(policy("api.mistral.ai","zai-glm-5-3")))
        assertEquals(listOf("low","medium","high"),ids(policy("api.x.ai","grok-4.5")))
        assertEquals(listOf("low","medium","high","xhigh"),ids(policy("api.x.ai","grok-4.7")))
        assertEquals(listOf("enabled"),ids(policy("api.x.ai","grok-4")))
    }

    @Test fun manualGatewayFormatIsAnExplicitContractAndInvalidFormatsAreRejected(){
        val p=ReasoningPolicy.resolve("https://custom.example/v1","private-alias","enable_budget")
        assertEquals(setOf("max_tokens","enable_thinking","thinking_budget"),fields(p.apply(JSONObject(),"high",256)))
        assertEquals(listOf("low","medium","high"),ids(ReasoningPolicy.resolve("https://custom.example","alias","effort")))
        try{ReasoningPolicy.resolve("https://api.openai.com","gpt-6-sol","typo");fail("invalid format accepted")}catch(_:IllegalArgumentException){}
    }

    @Test fun reasoningBlocksNeverBecomeVisibleTextIncludingMixedMistralTransition(){
        val blocks=JSONArray().put(JSONObject().put("type","thinking").put("thinking",JSONArray().put(JSONObject().put("text","hidden fixture"))))
            .put(JSONObject().put("type","text").put("text","visible"))
        assertEquals("visible",ReasoningPolicy.visibleContent(blocks))
        assertTrue(ReasoningPolicy.hasReasoning(JSONObject().put("content",blocks)))
        assertTrue(ReasoningPolicy.hasReasoning(JSONObject().put("reasoning_details",JSONArray().put(JSONObject().put("text","hidden")))))
        assertFalse(ReasoningPolicy.hasReasoning(JSONObject().put("content","visible")))
        try{ReasoningPolicy.visibleContent(JSONArray().put(JSONObject().put("type","tool_call").put("text","must fail")));fail("nontext accepted")}catch(_:IllegalStateException){}
    }

    @Test fun fragmentedInlineThinkingTagsAreFilteredWithoutLeakingTheirPrefixes(){
        val filter=ReasoningPolicy.ThoughtTextFilter()
        val result=listOf("<th","ink>private", " thought</th", "ink>你好", "，继续").joinToString(""){filter.feed(it)}
        filter.finish();assertEquals("你好，继续",result);assertTrue(filter.sawReasoning)
        val incomplete=ReasoningPolicy.ThoughtTextFilter();assertEquals("",incomplete.feed("<think>hidden"))
        try{incomplete.finish();fail("unterminated thought accepted")}catch(_:IllegalStateException){}
        val plain=ReasoningPolicy.ThoughtTextFilter();assertEquals("a < b",plain.feed("a < b"));plain.finish()
        val trailing=ReasoningPolicy.ThoughtTextFilter();assertEquals("2 <th",trailing.feed("2 <th")+trailing.finish())
    }

    @Test fun alwaysThinkingQwenCannotBeUsedAsNonThinkingPartial(){
        assertFalse(AiTransport.supportsPartial(CompletionClient.Config("https://dashscope.aliyuncs.com/compatible-mode/v1","fixture","qwen3.7-max-preview")))
        assertTrue(AiTransport.supportsPartial(CompletionClient.Config("https://dashscope.aliyuncs.com/compatible-mode/v1","fixture","qwen3.7-flash")))
    }

    @Test fun impossibleHardLimitsRejectRatherThanEmittingInvalidThinkingBudgets(){
        val claude=policy("api.anthropic.com","claude-sonnet-4-5")
        try{claude.apply(JSONObject(),"low",1024);fail("sub-minimum Claude budget emitted")}catch(_:IllegalArgumentException){}
        val smallest=claude.apply(JSONObject(),"low",1025)
        assertEquals(1024,smallest.getJSONObject("thinking").getInt("budget_tokens"))
        val qwen=policy("dashscope.aliyuncs.com","qwen3.7-flash")
        try{qwen.apply(JSONObject(),"low",128);fail("budget exceeding hard limit emitted")}catch(_:IllegalArgumentException){}
        assertEquals(128,qwen.apply(JSONObject(),"low",129).getInt("thinking_budget"))
    }

    @Test fun currentTencentTokenHubUsesHySpecificLevelsWhileLegacyAndOpaqueIdsStayUnknown(){
        val hy3=policy("tokenhub.tencentmaas.com","hy3")
        assertEquals(listOf("disabled","low","high"),ids(hy3))
        val low=hy3.apply(JSONObject(),"medium",8192)
        assertEquals("high",low.getString("reasoning_effort"));assertEquals("enabled",low.getJSONObject("thinking").getString("type"))
        val off=hy3.apply(JSONObject(),"disabled",128)
        assertEquals(setOf("thinking","max_completion_tokens"),fields(off));assertEquals("disabled",off.getJSONObject("thinking").getString("type"))
        assertEquals(listOf("disabled","high"),ids(policy("tokenhub-intl.tencentcloudmaas.com","hy4-preview")))
        assertFalse(policy("tokenhub.tencentmaas.com","glm-5.3").canDisable)
        assertEquals(listOf("default"),ids(policy("api.hunyuan.cloud.tencent.com","hy3")))
        assertEquals(listOf("default"),ids(policy("tokenhub.tencentmaas.com","ep-private-model")))
        assertEquals(listOf("default"),ids(policy("tokenhub.tencentmaas.com.evil.invalid","hy3")))
    }

    @Test fun qianfanDoesNotReuseItsErnieSwitchOrBudgetOnHostedDeepSeekAndQwen(){
        val ernie=policy("qianfan.baidubce.com","ernie-5.0-thinking-preview")
        val budget=ernie.apply(JSONObject(),"medium",8192)
        assertTrue(budget.getBoolean("enable_thinking"));assertEquals(4096,budget.getInt("thinking_budget"))
        assertFalse(budget.has("thinking"));assertFalse(budget.has("reasoning_effort"))
        val deep=policy("qianfan.bj.baidubce.com","deepseek-v4-pro")
        assertEquals(listOf("disabled","high","max"),ids(deep))
        val max=deep.apply(JSONObject(),"max",8192)
        assertEquals("max",max.getString("reasoning_effort"));assertEquals("enabled",max.getJSONObject("thinking").getString("type"))
        assertFalse(max.has("enable_thinking"));assertFalse(max.has("thinking_budget"))
        val qwen=policy("qianfan.baidubce.com","qwen3-32b")
        assertEquals(listOf("disabled","enabled"),ids(qwen));assertFalse(qwen.apply(JSONObject(),"high",8192).has("thinking_budget"))
        assertFalse(policy("qianfan.baidubce.com","glm-5.3").canDisable)
        assertEquals(listOf("default"),ids(policy("qianfan.baidubce.com","unpublished-ernie")))
        assertEquals(listOf("default"),ids(policy("custom.example","ernie-5.0-thinking-preview")))
    }

    @Test fun stepFunUsesOnlyDocumentedEffortTiersAndRetainsSeparateReasoningResponseFields(){
        val current=policy("api.stepfun.com","step-5-preview")
        assertEquals(listOf("low","medium","high"),ids(current));assertFalse(current.canDisable)
        assertEquals(setOf("max_tokens","reasoning_effort"),fields(current.apply(JSONObject(),"high",8192)))
        assertEquals(listOf("low","medium","high"),ids(policy("api.stepfun.ai","step-3.7-flash")))
        assertEquals(listOf("low","high"),ids(policy("api.stepfun.com","step-3.5-flash-2603")))
        assertEquals(listOf("default"),ids(policy("api.stepfun.com","step-future-model")))
        assertTrue(ReasoningPolicy.hasReasoning(JSONObject().put("reasoning","private reasoning fixture")))
        assertEquals("visible",ReasoningPolicy.visibleContent("visible"))
    }

    @Test fun writingReservesVisibleTextAndThoughtTokensWhileKnownSmallerModelsStayWithinTheirCap(){
        val qwen=policy("dashscope.aliyuncs.com","qwen3.7-flash")
        assertEquals(131072,qwen.maxOutputTokens)
        assertEquals(65536,qwen.requestLimit(CompletionClient.Task.WRITE,32768,"high"))
        assertEquals(32768,qwen.requestLimit(CompletionClient.Task.WRITE,256,"disabled"))
        val older=policy("api.openai.com","gpt-4o")
        assertEquals(16384,older.requestLimit(CompletionClient.Task.WRITE,32768,"disabled"))
        assertEquals(32768,policy("api.openai.com","gpt-4.1").requestLimit(CompletionClient.Task.WRITE,32768,"disabled"))
        assertEquals(65536,policy("api.openai.com","gpt-6.1-sol").requestLimit(CompletionClient.Task.WRITE,32768,"max"))
    }

    @Test fun probesKeepTheirSmallExplicitBudgetInsteadOfNormalTaskFloors(){
        val qwen=policy("dashscope.aliyuncs.com","qwen3.7-flash")
        assertEquals(32,qwen.requestLimit(CompletionClient.Task.WRITE,32,"disabled",probe=true))
        assertEquals(8224,qwen.requestLimit(CompletionClient.Task.WRITE,32,"high",probe=true))
        assertEquals(65536,qwen.requestLimit(CompletionClient.Task.WRITE,32,"high"))
        val fixed=policy("api.openai.com","gpt-6.1-sol")
        assertEquals(1056,fixed.requestLimit(CompletionClient.Task.WRITE,32,"disabled",probe=true))
    }

    @Test fun theDocumentedGpt51AliasesKeepTheirLargeBudgetWithoutGuessingUnlistedSnapshots(){
        for(model in listOf("gpt-5.1","gpt-5.1-2025-11-13")){
            val known=policy("api.openai.com",model)
            assertEquals(128000,known.maxOutputTokens)
            assertEquals(65536,known.requestLimit(CompletionClient.Task.WRITE,32768,"high"))
            assertEquals(40960,known.requestLimit(CompletionClient.Task.WRITE,32768,"low"))
        }
        assertNull(policy("api.openai.com","gpt-5.1-unlisted").maxOutputTokens)
    }

    @Test fun unknownOutputCeilingsUseServerDefaultsForLargeRequestsButKeepFiniteClientBudgets(){
        val unknown=policy("gateway.example","private-model-alias")
        assertNull(unknown.maxOutputTokens);assertNull(unknown.requestLimit(CompletionClient.Task.WRITE,32768,"high"))
        val body=unknown.apply(JSONObject().put("max_tokens",12),"high",unknown.themeLimit())
        assertFalse(body.has("max_tokens"));assertFalse(body.has("max_completion_tokens"))
        assertEquals(4096,unknown.requestLimit(CompletionClient.Task.COMPLETE,128,"disabled"))
        assertEquals(32,unknown.requestLimit(CompletionClient.Task.WRITE,32,"disabled",probe=true))
        assertTrue(me.djyx.modularime.core.AiContracts.MAX_WRITE_CHARS>me.djyx.modularime.core.AiContracts.MAX_RESULT_CHARS)
        assertEquals(65536,me.djyx.modularime.core.AiContracts.MAX_REQUEST_TOKENS)
    }
}
