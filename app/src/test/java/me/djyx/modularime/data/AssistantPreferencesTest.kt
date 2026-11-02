package me.djyx.modularime.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AssistantPreferencesTest {
    private fun reject(block:()->Unit)=assertTrue(runCatching(block).isFailure)
    @Test fun independentRepliesRoundTripTheirOwnRequirementsAndDepth(){
        val items=listOf(AssistantPreferences.Reply("高情商、简单得体","disabled"),AssistantPreferences.Reply("思考周全","high"))
        val raw=AssistantPreferences.encodeReplies(items);assertEquals(items,AssistantPreferences.replies(raw))
        AssistantPreferences.validate("aiReplyProfiles",raw)
        reject {AssistantPreferences.replies("[]")};reject {AssistantPreferences.replies(AssistantPreferences.encodeReplies(List(4){items[0]}))}
        reject {AssistantPreferences.replies("[{\"instruction\":\"回复\",\"thinking\":\"unbounded\"}]")}
    }
    @Test fun sceneOrderPersistsItsDefaultAndNamesAreLimitedByCharacters(){
        val originals=AssistantPreferences.defaultScenes;val items=listOf(originals[2],originals[0],originals[1])
        assertEquals(items,AssistantPreferences.scenes(AssistantPreferences.encodeScenes(items)))
        reject {AssistantPreferences.scenes(AssistantPreferences.encodeScenes(listOf(originals[0],originals[0])))}
        reject {AssistantPreferences.scenes(AssistantPreferences.encodeScenes(listOf(originals[0].copy(name="这是六个汉字"))))}
        reject {AssistantPreferences.scenes(AssistantPreferences.encodeScenes(listOf(originals[0].copy(instruction=""))))}
        val extra=JSONArray(AssistantPreferences.encodeScenes(originals));extra.getJSONObject(0).put("unexpected",true)
        reject {AssistantPreferences.scenes(extra.toString())}
    }
    @Test fun supportedLanguagesAndOutputLocationsAreStrictAndSharedWithTheDefaults(){
        for(key in listOf("aiWriteOutput","aiPolishOutput","aiTranslateOutput")){
            AssistantPreferences.validate(key,"host");AssistantPreferences.validate(key,"preview");reject {AssistantPreferences.validate(key,"both")}
        }
        for(key in listOf("en","ja","mn","ug","lzh")){assertTrue(key in AssistantPreferences.languages);AssistantPreferences.validate("aiTranslateLanguage",key)}
        reject {AssistantPreferences.validate("aiTranslateLanguage","invented")}
        AssistantPreferences.texts.forEach {(key,value)->AssistantPreferences.validate(key,value)}
    }
    @Test fun languageOrderKeepsTheFirstChoiceAndValidatesImportedIds(){
        val order=AssistantPreferences.languageOrder("[\"ja\",\"fr\",\"en\"]")
        assertEquals(listOf("ja","fr","en"),order.take(3));assertEquals(AssistantPreferences.languages.size,order.size);assertEquals(order.size,order.distinct().size)
        AssistantPreferences.validate("aiTranslateLanguages",JSONArray(order).toString())
        reject {AssistantPreferences.languageOrder("[]")};reject {AssistantPreferences.languageOrder("[\"en\",\"en\"]")};reject {AssistantPreferences.languageOrder("[\"invented\"]")};reject {AssistantPreferences.languageOrder("[1]")}
    }
}
