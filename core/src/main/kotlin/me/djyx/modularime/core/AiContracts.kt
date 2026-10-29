package me.djyx.modularime.core

import java.util.Locale

/** Android-free contracts shared by AI entry points and their tests. No text is persisted here. */
object AiContracts {
    enum class Scenario { REPLY, WRITE }
    const val MAX_RESULT_CHARS = 2000
    const val MAX_VOICE_WRITE_CHARS = 6000
    const val MAX_VOICE_WRITE_TOKENS = 8192
    const val MAX_IMAGE_BYTES = 4 * 1024 * 1024
    const val MAX_DOMAIN_KEYWORD_CHARS = 1000
    const val MAX_RAW_SPELLING_CHARS = 4000
    val wakeWords: List<String> = listOf("你好小蓝", "你好小兰", "小蓝", "小兰")
    private val wakePattern=Regex("^(?:你好[\\s\\p{Zs}，,]*)?小[蓝兰]")
    private val replyPackages = setOf("com.tencent.mm", "com.tencent.mobileqq", "com.tencent.tim", "com.tencent.qqlite", "com.tencent.mobileqqi")

    /** Recognize only an initial wake phrase, including punctuation inserted by dictation. */
    fun wakePrefix(text: String): String? {
        val start = text.trimStart()
        return wakePattern.find(start)?.value
    }

    /** null means this is ordinary dictation; an empty string means wake-only dictation. */
    fun removeWakePrefix(text: String): String? {
        val prefix = wakePrefix(text) ?: return null
        return text.trimStart().removePrefix(prefix).trimStart { it.isWhitespace() || it in "，,。.!！?？:：、" }
    }

    fun isPinyinTrigger(raw: String): Boolean {
        val normalized = raw.lowercase(Locale.ROOT).filterNot { it.isWhitespace() || it == '\'' || it == '’' }
        return normalized == "xiaolan" || normalized == "nihaoxiaolan"
    }

    /** Match actual package names, never a substring or a display name supplied by another app. */
    fun defaultScenario(packageName: String): Scenario = if (packageName in replyPackages) Scenario.REPLY else Scenario.WRITE

    /** Reject overflow and malformed Unicode; never silently accept a truncated model answer. */
    fun boundedText(text: String, maxChars: Int, extendedWriting:Boolean=false): String? {
        if (maxChars !in 1..(if(extendedWriting)MAX_VOICE_WRITE_CHARS else MAX_RESULT_CHARS)) return null
        val clean = TextSafety.safeDelta(text).trim()
        if (clean.isEmpty() || clean.codePointCount(0, clean.length) > maxChars) return null
        var index = 0
        while (index < clean.length) {
            val character = clean[index]
            if (Character.isHighSurrogate(character)) {
                if (index + 1 >= clean.length || !Character.isLowSurrogate(clean[index + 1])) return null
                index += 2
            } else {
                if (Character.isLowSurrogate(character)) return null
                index++
            }
        }
        return clean
    }

    /** Container guard; the image picker must separately decode and re-encode actual image pixels. */
    fun isBoundedJpeg(bytes: ByteArray): Boolean = bytes.size in 4..MAX_IMAGE_BYTES &&
        bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() &&
        bytes[bytes.lastIndex - 1] == 0xff.toByte() && bytes.last() == 0xd9.toByte()
}
