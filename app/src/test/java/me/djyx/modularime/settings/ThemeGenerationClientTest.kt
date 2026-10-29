package me.djyx.modularime.settings

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ThemeGenerationClientTest {
    private fun palette()=JSONObject().put("name","深海").put("dark",true).put("colors",JSONObject().apply {
        mapOf("canvas" to "#102235","candidate" to "#163047","label" to "#F0F6FA","muted" to "#A8C5D8","accent" to "#8AD1E8","accent2" to "#94B8E3","fill" to "#1E3B51","border" to "#47647B").forEach {key,value->put(key,value)}
    })
    private fun envelope(item:JSONObject=palette(),finish:String="stop")=JSONObject().put("choices",JSONArray().put(JSONObject().put("finish_reason",finish).put("message",JSONObject().put("content",item.toString())))).toString()
    private fun rejects(text:String){assertThrows(Exception::class.java){ThemeGenerationClient.parseEnvelope(text)}}
    @Test fun acceptsCompleteNamedEightColorPalette(){val parsed=ThemeGenerationClient.parseEnvelope(envelope());assertTrue(parsed.getBoolean("dark"));assertEquals(8,parsed.getJSONObject("colors").length());assertEquals("深海",parsed.getString("name"))}
    @Test fun rejectsUnknownPaletteOrColorFields(){rejects(envelope(palette().put("explanation","extra")));val item=palette();item.getJSONObject("colors").put("ninth","#123456");rejects(envelope(item))}
    @Test fun rejectsIncompleteGenerationAndMissingColors(){rejects(envelope(finish="length"));val item=palette();item.getJSONObject("colors").remove("fill");rejects(envelope(item))}
    @Test fun rejectsOversizedEnvelopeAndPaletteName(){rejects(envelope()+" ".repeat(65537));rejects(envelope(palette().put("name","甲".repeat(41))))}
    @Test fun rejectsNonBooleanDarkAndNonStringContent(){rejects(envelope(palette().put("dark","true")));rejects(envelope(palette().put("dark",1)));val e=JSONObject(envelope());e.getJSONArray("choices").getJSONObject(0).getJSONObject("message").put("content",JSONObject());rejects(e.toString())}
    @Test fun rejectsInvalidHexAndNonStringColor(){for(value in listOf<Any>("red","#abc","#12345678",123456)){val item=palette();item.getJSONObject("colors").put("accent",value);rejects(envelope(item))}}
    @Test fun rejectsTrailingTextMarkdownAndToolCalls(){rejects(envelope()+" trailing");val e=JSONObject(envelope());val message=e.getJSONArray("choices").getJSONObject(0).getJSONObject("message");message.put("content","```json\n${palette()}\n```");rejects(e.toString());message.put("content",palette().toString()).put("tool_calls",JSONArray());rejects(e.toString())}
}
