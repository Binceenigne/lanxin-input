package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class EditorContextTest {
    @Test fun capturesBothSidesAndCompleteFieldWithoutTreatingPreeditAsCommittedText() {
        val context = EditorContext.capture("讨论计划nihao，明天继续。", 0, 9, 9, true, "nihao")!!
        assertEquals("讨论计划", context.before)
        assertEquals("，明天继续。", context.after)
        assertEquals("讨论计划，明天继续。", context.document)
        assertEquals(4, context.caret)
        assertEquals(context, EditorContext.capture("讨论计划，明天继续。", 0, 4, 4, true))
    }

    @Test fun contextBoundsKeepCodePointsAndOverviewIncludesDistantFieldContent() {
        val text = "项目：海上风电\n" + "甲😀".repeat(2400) + "\n结论：周五复核"
        val caret = text.length / 2
        val safeCaret = if (Character.isLowSurrogate(text[caret])) caret + 1 else caret
        val context = EditorContext.capture(text, 0, safeCaret, safeCaret, true)!!
        assertEquals(EditorContext.BEFORE_POINTS, context.before.codePointCount(0, context.before.length))
        assertEquals(EditorContext.AFTER_POINTS, context.after.codePointCount(0, context.after.length))
        assertTrue(context.document.startsWith("项目：海上风电"))
        assertTrue(context.document.endsWith("结论：周五复核"))
        assertTrue(context.document.codePointCount(0, context.document.length) <= EditorContext.DOCUMENT_POINTS)
        assertFalse(Character.isLowSurrogate(context.before.first()))
        assertFalse(Character.isHighSurrogate(context.after.last()))
    }

    @Test fun scansSecretsOutsideTheClippedWindowsAndInsideRemovedPreedit() {
        val text = "password=private\n" + "普通正文".repeat(1200)
        assertNull(EditorContext.capture(text, 0, text.length, text.length, true))
        assertNull(EditorContext.capture("正文验证码", 0, 5, 5, true, "验证码"))
    }

    @Test fun partialOrLargeFieldsNeverPretendToHaveACompleteOverview() {
        assertEquals("", EditorContext.capture("前后", 50, 1, 1, false)!!.document)
        val large = "甲".repeat(EditorContext.COMPLETE_FIELD_UNITS + 1)
        assertEquals("", EditorContext.capture(large, 0, 5000, 5000, true)!!.document)
        assertNull(EditorContext.capture("前后", -1, 1, 1, false))
        assertNull(EditorContext.capture("前后", 0, 0, 1, true))
    }

    @Test fun identityIncludesRightSideCaretAndDistantSmallFieldEdits() {
        val field = "开头" + "甲".repeat(6000) + "中间后文"
        val first = EditorContext.capture(field, 0, 3000, 3000, true)!!
        assertNotEquals(first, EditorContext.capture(field.replace("后文", "右文"), 0, 3000, 3000, true))
        assertNotEquals(first, EditorContext.capture("改头" + field.drop(2), 0, 3000, 3000, true))
        assertNotEquals(first, EditorContext.capture(field, 0, 3001, 3001, true))
        val distant = EditorContext.capture(field.replaceRange(4500, 4501, "乙"), 0, 3000, 3000, true)!!
        assertEquals(first.before, distant.before); assertEquals(first.after, distant.after); assertEquals(first.document, distant.document)
        assertFalse(first.matches(distant)) // The changed byte was outside every transmitted excerpt.
    }

    @Test fun insertionSuppressesExistingSuffixWithoutSplittingSurrogatesOrLatinWords() {
        val context = EditorContext.capture("hello world!", 0, 6, 6, true)!!
        assertEquals("beautiful ", context.insertion("beautiful world"))
        assertEquals("", context.insertion("world!"))
        val chinese = EditorContext.capture("你好。", 0, 2, 2, true)!!
        assertEquals("，再见", chinese.insertion("，再见。"))
        val latin = EditorContext.capture("tomorrow", 0, 0, 0, true)!!
        assertEquals("report", latin.insertion("report"))
        val emoji = EditorContext.capture("😀结束", 0, 0, 0, true)!!
        assertEquals("开始", emoji.insertion("开始😀"))
    }
}
