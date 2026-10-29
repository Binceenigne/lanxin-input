package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class WakeTriggersTest {
    @org.junit.Test fun voiceNamesAlwaysWriteWhileTextRulesKeepTheirConfiguredActions(){
        val text=listOf(WakeTriggers.Rule("小蓝","reply"),WakeTriggers.Rule("小兰","translate"),WakeTriggers.Rule("回复","reply"))
        val voice=WakeTriggers.voiceRules(text)
        org.junit.Assert.assertEquals(listOf(WakeTriggers.Rule("小蓝","write"),WakeTriggers.Rule("小兰","write")),voice)
        org.junit.Assert.assertEquals("write",WakeTriggers.voice("小蓝，帮我回复朋友",voice)?.rule?.action)
        org.junit.Assert.assertNull(WakeTriggers.voice("回复朋友",voice))
        org.junit.Assert.assertEquals("reply",WakeTriggers.text("xiaolan",emptyList(),text)?.rule?.action)
        org.junit.Assert.assertEquals("translate",text[1].action)
    }
    private val rules=listOf(WakeTriggers.Rule("小蓝","panel"),WakeTriggers.Rule("小兰","panel"))
    @Test fun voiceExtractsOnlyThePromptAndUnderstandsTheGreeting(){
        for(text in listOf("小兰，我要约朋友周三吃炸鸡。","你好，小蓝：我要约朋友周三吃炸鸡。","小 兰 我要约朋友周三吃炸鸡。")){
            assertEquals("我要约朋友周三吃炸鸡。",WakeTriggers.voice(text,rules)!!.prompt)
        }
        assertNull(WakeTriggers.voice("我的朋友叫小兰",rules));assertNull(WakeTriggers.voice("小蓝，写点东西",emptyList()))
    }
    @Test fun partialPrefixIsBufferedAndWakeFeedbackOccursOnce(){
        val session=WakeTriggers.VoiceSession(rules)
        assertEquals(WakeTriggers.Route.Wait,session.update("你好小",false,true))
        assertTrue((session.update("你好小蓝，帮我",false,true) as WakeTriggers.Route.Prompt).first)
        val final=session.update("你好小蓝，帮我写邀请",true,true) as WakeTriggers.Route.Prompt
        assertFalse(final.first);assertTrue(final.done);assertEquals("帮我写邀请",final.match.prompt)
    }
    @Test fun finalRevisionWithoutWakeWordAndDisabledConsentUseOrdinaryTranscription(){
        val session=WakeTriggers.VoiceSession(rules);session.update("小蓝",false,true)
        assertEquals(WakeTriggers.Route.Transcribe("小明今天来"),session.update("小明今天来",true,true))
        assertEquals(WakeTriggers.Route.Transcribe("小蓝帮我写"),session.update("小蓝帮我写",false,false))
        assertEquals(WakeTriggers.Route.Transcribe("小"),WakeTriggers.VoiceSession(rules).update("小",true,true))
    }
    @Test fun typedFullPhraseInitialEntryAndHandwrittenSuffixRemainManual(){
        assertEquals("panel",WakeTriggers.text("nihaoxiaolan",emptyList(),rules)!!.rule.action)
        assertEquals("小蓝",WakeTriggers.text("",listOf("你好小蓝"),rules)!!.rule.word)
        val ink=WakeTriggers.text("",listOf("兰"),rules,"之前的内容你好小")!!
        assertEquals("你好小",ink.eraseTail);assertEquals("小兰",ink.rule.word)
        assertNull(WakeTriggers.text("nihaoxiaolanwoyao",emptyList(),rules))
    }
}
