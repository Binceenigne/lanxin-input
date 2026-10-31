package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class SpeechExpressionTest {
    private fun decorate(text:String,emotion:String?,style:String="emoji")=SpeechExpression.decorateSentence(text,emotion,style){0}

    @Test fun actualEmotionTagsAndNeutralContentProduceOnlyOneYellowDefaultEmoji(){
        val expected=mapOf("happy" to "😊","sad" to "🥺","angry" to "😤","disgusted" to "😒","surprised" to "😯","fearful" to "😟")
        expected.forEach {(tag,face)->
            val decorated=decorate("刚听见这个消息。",tag)
            assertEquals("刚听见这个消息。"+face,decorated)
            assertEquals(decorated,decorate(decorated,tag))
            assertFalse(decorated.codePoints().anyMatch {it in 0x1F3FB..0x1F3FF})
        }
        assertEquals("谢谢你！🙏",decorate("谢谢你！","neutral"))
        assertEquals("刚听见这个消息。",decorate("刚听见这个消息。","neutral"))
        assertEquals("刚听见这个消息。",decorate("刚听见这个消息。","invented"))
    }
    @Test fun negativeAndSeriousTextCannotReceiveAnInappropriateHappyFace(){
        assertEquals("今天不开心。🥺",decorate("今天不开心。","happy"))
        assertEquals("别生气，没事了。😌",decorate("别生气，没事了。","angry"))
        for(text in listOf("他今天去世了。","请报警。","This is an emergency."))
            assertEquals(text,decorate(text,"happy"))
    }
    @Test fun existingFacesWhitespaceAndUnknownLabelsArePreserved(){
        assertEquals("谢谢😊",decorate("谢谢😊","happy"))
        assertEquals("Thank you! 🙏  ",decorate("Thank you!  ",null))
        assertEquals("好消息 (＾▽＾)",decorate("好消息","happy","kaomoji"))
        val face=decorate("今天开心！","happy","kaomoji")
        assertEquals(face,decorate(face,"happy","kaomoji"))
        assertEquals("  ",decorate("  ","happy"))
        assertEquals("一".repeat(4097),decorate("一".repeat(4097),"happy"))
    }
}
