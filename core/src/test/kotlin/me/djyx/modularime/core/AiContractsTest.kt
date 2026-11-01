package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class AiContractsTest {
    @org.junit.Test fun extendedWritingRaisesOnlyItsOwnUnicodeOutputBudget(){
        val long="甲".repeat(AiContracts.MAX_RESULT_CHARS+1)
        org.junit.Assert.assertNull(AiContracts.boundedText(long,AiContracts.MAX_WRITE_CHARS))
        org.junit.Assert.assertEquals(long,AiContracts.boundedText(long,AiContracts.MAX_WRITE_CHARS,true))
        org.junit.Assert.assertNull(AiContracts.boundedText("甲".repeat(6001),6000,true))
        org.junit.Assert.assertNull(AiContracts.boundedText("甲\uD83D",6000,true))
    }
    @Test fun broadWritingStillRejectsOverflowAndMalformedUnicodeRatherThanTruncating(){
        val long="😀".repeat(AiContracts.MAX_WRITE_CHARS)
        assertEquals(long,AiContracts.boundedText(long,AiContracts.MAX_WRITE_CHARS,true))
        assertNull(AiContracts.boundedText(long+"甲",AiContracts.MAX_WRITE_CHARS,true))
        assertNull(AiContracts.boundedText("甲",AiContracts.MAX_WRITE_CHARS+1,true))
        assertNull(AiContracts.boundedText("甲\uD83D",AiContracts.MAX_WRITE_CHARS,true))
        assertEquals(32768,AiContracts.DEFAULT_WRITE_TOKENS)
    }
    @Test fun wakePrefixAcceptsBothNamesAndKeepsOrdinaryDictation() {
        assertEquals("你好小蓝", AiContracts.wakePrefix(" 你好小蓝，帮我回复"))
        assertEquals("帮我回复", AiContracts.removeWakePrefix(" 你好小兰：帮我回复"))
        assertEquals("写一句问候", AiContracts.removeWakePrefix("小蓝写一句问候"))
        assertEquals("", AiContracts.removeWakePrefix("小兰！"))
        assertNull(AiContracts.removeWakePrefix("今天小蓝会来"))
        assertNull(AiContracts.removeWakePrefix("普通语音文字"))
    }

    @Test fun pinyinTriggerRequiresWholeComposition() {
        assertTrue(AiContracts.isPinyinTrigger("xiaolan"))
        assertTrue(AiContracts.isPinyinTrigger("NI'HAO'XIAO'LAN"))
        assertTrue(AiContracts.isPinyinTrigger("ni hao xiao lan"))
        assertFalse(AiContracts.isPinyinTrigger("xiaolantian"))
        assertFalse(AiContracts.isPinyinTrigger("aixiaolan"))
        assertFalse(AiContracts.isPinyinTrigger("xiao"))
    }

    @Test fun wakeGreetingAcceptsDictationSpacingAndCommaOnlyAtThePrefix() {
        assertEquals("你好，小蓝",AiContracts.wakePrefix(" 你好，小蓝，帮我写"))
        assertEquals("帮我写",AiContracts.removeWakePrefix("你好, 小兰：帮我写"))
        assertEquals("帮我写",AiContracts.removeWakePrefix("你好　 小蓝，帮我写"))
        assertEquals("转述你好，小兰",AiContracts.removeWakePrefix("你好，小蓝，转述你好，小兰"))
        assertNull(AiContracts.removeWakePrefix("他说你好，小蓝，帮我写"))
        assertNull(AiContracts.removeWakePrefix("你好，世界小蓝"))
    }

    @Test fun packageDefaultUsesExactKnownChatPackages() {
        assertEquals(AiContracts.Scenario.REPLY, AiContracts.defaultScenario("com.tencent.mm"))
        assertEquals(AiContracts.Scenario.REPLY, AiContracts.defaultScenario("com.tencent.mobileqq"))
        assertEquals(AiContracts.Scenario.WRITE, AiContracts.defaultScenario("com.tencent.mm.fake"))
        assertEquals(AiContracts.Scenario.WRITE, AiContracts.defaultScenario("com.example.editor"))
        assertEquals(AiContracts.Scenario.WRITE, AiContracts.defaultScenario(""))
    }

    @Test fun outputLimitCountsUnicodeWithoutTruncating() {
        assertEquals("😀界", AiContracts.boundedText(" 😀界 \n", 2))
        assertNull(AiContracts.boundedText("😀界甲", 2))
        assertEquals("甲\n乙", AiContracts.boundedText("甲\n乙", 3))
        assertNull(AiContracts.boundedText("甲", 0))
        assertNull(AiContracts.boundedText("甲", AiContracts.MAX_RESULT_CHARS + 1))
    }

    @Test fun outputRejectsIncompleteUtf16AndEmptyResults() {
        assertNull(AiContracts.boundedText("甲\uD83D", 10))
        assertNull(AiContracts.boundedText("甲\uDC00乙", 10))
        assertNull(AiContracts.boundedText(" \t\n", 10))
        assertEquals("甲乙", AiContracts.boundedText("甲\u0000乙", 10))
        assertEquals("👨‍💻", AiContracts.boundedText("👨‍💻", 3))
    }

    @Test fun jpegContainerRequiresBoundedCompleteEnvelope() {
        assertTrue(AiContracts.isBoundedJpeg(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xd9.toByte())))
        assertFalse(AiContracts.isBoundedJpeg(byteArrayOf()))
        assertFalse(AiContracts.isBoundedJpeg(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0x00, 0x00)))
        val large = ByteArray(AiContracts.MAX_IMAGE_BYTES + 1)
        large[0] = 0xff.toByte(); large[1] = 0xd8.toByte()
        large[large.lastIndex - 1] = 0xff.toByte(); large[large.lastIndex] = 0xd9.toByte()
        assertFalse(AiContracts.isBoundedJpeg(large))
    }
}
