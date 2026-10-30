package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class SpeechExpressionTest {
    @Test fun actualEmotionTagsAndNeutralContentProduceOnlyOneYellowDefaultEmoji(){
        val expected=mapOf("happy" to "😊","sad" to "🥺","angry" to "😤","disgusted" to "😒","surprised" to "😯","fearful" to "😟")
        expected.forEach {(tag,face)->
            val decorated=SpeechExpression.decorateSentence("刚听见这个消息。",tag)
            assertEquals("刚听见这个消息。"+face,decorated)
            assertEquals(decorated,SpeechExpression.decorateSentence(decorated,tag))
            assertFalse(decorated.codePoints().anyMatch {it in 0x1F3FB..0x1F3FF})
        }
        assertEquals("谢谢你！🙏",SpeechExpression.decorateSentence("谢谢你！","neutral"))
        assertEquals("刚听见这个消息。",SpeechExpression.decorateSentence("刚听见这个消息。","neutral"))
        assertEquals("刚听见这个消息。",SpeechExpression.decorateSentence("刚听见这个消息。","invented"))
    }
    @Test fun negativeAndSeriousTextCannotReceiveAnInappropriateHappyFace(){
        assertEquals("今天不开心。🥺",SpeechExpression.decorateSentence("今天不开心。","happy"))
        assertEquals("别生气，没事了。😌",SpeechExpression.decorateSentence("别生气，没事了。","angry"))
        for(text in listOf("他今天去世了。","请报警。","This is an emergency."))
            assertEquals(text,SpeechExpression.decorateSentence(text,"happy"))
    }
    @Test fun existingFacesWhitespaceAndUnknownLabelsArePreserved(){
        assertEquals("谢谢😊",SpeechExpression.decorateSentence("谢谢😊","happy"))
        assertEquals("Thank you! 🙏  ",SpeechExpression.decorateSentence("Thank you!  ",null))
        assertEquals("好消息 (＾▽＾)",SpeechExpression.decorateSentence("好消息","happy","kaomoji"))
        val face=SpeechExpression.decorateSentence("今天开心！","happy","kaomoji")
        assertEquals(face,SpeechExpression.decorateSentence(face,"happy","kaomoji"))
        assertEquals("  ",SpeechExpression.decorateSentence("  ","happy"))
        assertEquals("一".repeat(4097),SpeechExpression.decorateSentence("一".repeat(4097),"happy"))
    }
}
