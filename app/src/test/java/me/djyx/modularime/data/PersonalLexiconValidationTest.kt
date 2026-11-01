package me.djyx.modularime.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PersonalLexiconValidationTest {
    private fun entry(id: String = "a", word: String = "蓝心", code: String = "lan xin") = JSONObject().put("id", id).put("word", word).put("code", code).put("language", "zh").put("frequency", 1)
    @Test fun oldFiveFieldBackupsRemainValidBeyondThreeHundredAndPendingReadingsAreHonest() {
        val array = JSONArray((0 until 401).map { entry("word_$it", "词语$it", if (it == 0) "" else "ceshi$it") })
        val result = JSONArray(PersonalLexicon.validateJson(array.toString()))
        assertEquals(401, result.length()); assertEquals("", result.getJSONObject(0).getString("code"))
        assertEquals(setOf("id", "word", "code", "language", "frequency"), result.getJSONObject(0).keys().asSequence().toSet())
    }
    @Test fun longMultilineTextIsPreservedAndOversizedOrMalformedEntriesFail() {
        val text = "原文\n" + "长片段".repeat(3000)
        val restored = JSONArray(PersonalLexicon.validateJson(JSONArray(listOf(entry(word = text, code = ""))).toString())).getJSONObject(0)
        assertEquals(text, restored.getString("word"))
        for (invalid in listOf(entry(word = "长".repeat(10001)), entry(word = "bad\u0000"), entry(word = "\ud800"), entry(code = "a".repeat(201)), entry().put("source", "manual"), entry().put("frequency", 1.5))) {
            assertThrows(IllegalArgumentException::class.java) { PersonalLexicon.validateJson(JSONArray(listOf(invalid)).toString()) }
        }
    }
    @Test fun sourceMetadataIsSeparateAndRejectsOrphansOrUnknownSources() {
        val valid = JSONObject().put("version", 2).put("entries", JSONArray(listOf(entry()))).put("sources", JSONObject().put("a", "learned"))
        PersonalLexicon.validateSnapshot(valid)
        assertThrows(IllegalArgumentException::class.java) { PersonalLexicon.validateSnapshot(JSONObject(valid.toString()).put("sources", JSONObject().put("missing", "manual"))) }
        assertThrows(IllegalArgumentException::class.java) { PersonalLexicon.validateSnapshot(JSONObject(valid.toString()).put("sources", JSONObject().put("a", "input-log"))) }
        assertThrows(IllegalArgumentException::class.java) { PersonalLexicon.validateJson(JSONArray(listOf(entry(), entry())).toString()) }
    }
}
