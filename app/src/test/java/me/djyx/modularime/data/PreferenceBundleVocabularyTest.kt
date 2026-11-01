package me.djyx.modularime.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.SequenceInputStream

class PreferenceBundleVocabularyTest {
    private fun word(index: Int) = JSONObject().put("id", "word_$index").put("word", "完整词语$index").put("code", "wanzheng ciyu $index").put("language", "zh").put("frequency", 1)
    private fun dictionary(count: Int = 1): JSONObject {
        val entries = JSONArray((0 until count).map(::word)); val sources = JSONObject().also { source -> repeat(count) { source.put("word_$it", "ai") } }
        return JSONObject().put("englishCounts", JSONObject()).put("personalWords", entries.toString())
            .put("personalLexicon", JSONObject().put("version", 2).put("entries", entries).put("sources", sources))
    }
    private fun archive(dictionary: JSONObject) = ByteArrayOutputStream().also { PreferenceBundle.write(PreferenceBundle.Contents(mapOf("dictionaries" to dictionary)), it) }.toByteArray()
    private fun review() = JSONObject().put("version", 1).put("periodDays", 7).put("current", JSONObject().put("id", "fixture_period")
        .put("startAt", 0).put("endAt", 604800000).put("words", JSONArray()).put("reviewedAt", 0).put("overflowCount", 0))
        .put("archives", JSONArray()).put("scenes", JSONArray()).put("expanded", JSONArray()).put("checkpoint", JSONObject.NULL).put("snoozedUntil", 0)

    @Test fun canonicalAndLegacyWordsWithSourcesRoundTripAboveTheOldEntryLimit() {
        val source = dictionary(5000)
        assertTrue(source.toString().toByteArray(Charsets.UTF_8).size > 1024 * 1024)
        val restored = PreferenceBundle.read(archive(source).inputStream()).sections.getValue("dictionaries")
        assertEquals(5000, restored.getJSONObject("personalLexicon").getJSONArray("entries").length())
        assertEquals("ai", restored.getJSONObject("personalLexicon").getJSONObject("sources").getString("word_4999"))
        assertEquals(PersonalLexicon.validateJson(restored.getString("personalWords")), PersonalLexicon.validateJson(restored.getJSONObject("personalLexicon").getJSONArray("entries").toString()))
    }
    @Test fun mismatchedRepresentationsOrUnknownMetadataRejectBeforeWritingAnyBytes() {
        val mismatch = dictionary().put("personalWords", "[]")
        val orphan = dictionary().also { it.getJSONObject("personalLexicon").put("sources", JSONObject().put("orphan", "manual")) }
        for (source in listOf(mismatch, orphan)) {
            val output = ByteArrayOutputStream()
            assertThrows(IllegalArgumentException::class.java) { PreferenceBundle.write(PreferenceBundle.Contents(mapOf("dictionaries" to source)), output) }
            assertEquals(0, output.size())
        }
    }
    @Test fun reviewBackupAcceptsOnlyTheCredentialFreeStrictSchema() {
        val valid = dictionary().put("vocabularyReview", review())
        assertEquals(7, PreferenceBundle.read(archive(valid).inputStream()).sections.getValue("dictionaries").getJSONObject("vocabularyReview").getInt("periodDays"))
        for (invalid in listOf(review().put("apiKey", "private"), review().also { it.getJSONObject("current").put("aiApps", "com.example.allowed") }, review().put("periodDays", "7"))) {
            assertThrows(IllegalArgumentException::class.java) { archive(dictionary().put("vocabularyReview", invalid)) }
        }
    }
    @Test fun compressedTailCannotBypassTheTotalArchiveBound() {
        val encoded = archive(dictionary())
        val tail = object : InputStream() {
            var remaining = PreferenceBundle.MAX_ARCHIVE_BYTES
            override fun read(): Int = if (remaining-- > 0) 0 else -1
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                if (remaining <= 0) return -1
                val count = minOf(remaining, length); java.util.Arrays.fill(bytes, offset, offset + count, 0.toByte()); remaining -= count; return count
            }
        }
        assertThrows(IllegalArgumentException::class.java) { PreferenceBundle.read(SequenceInputStream(encoded.inputStream(), tail)) }
    }
    @Test fun independentGapFieldsAreAllowlistedAndAnInvalidAxisFailsTheWholeWrite() {
        val settings = JSONObject().put("keyGapHorizontalDp", 0).put("keyGapVerticalDp", 7)
        val output = ByteArrayOutputStream(); PreferenceBundle.write(PreferenceBundle.Contents(mapOf("settings" to settings)), output)
        val decoded = PreferenceBundle.read(output.toByteArray().inputStream()).sections.getValue("settings")
        assertEquals(0, decoded.getInt("keyGapHorizontalDp")); assertEquals(7, decoded.getInt("keyGapVerticalDp"))
        val untouched = ByteArrayOutputStream()
        assertThrows(IllegalArgumentException::class.java) { PreferenceBundle.write(PreferenceBundle.Contents(mapOf("settings" to JSONObject(settings.toString()).put("keyGapVerticalDp", 9), "dictionaries" to dictionary())), untouched) }
        assertEquals(0, untouched.size())
    }
}
