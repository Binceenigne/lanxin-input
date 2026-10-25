package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class EmojiSkinToneTest {
    @Test fun everySkinModifierIsExcludedFromSearchAndCategories(){
        val variants=(0x1f3fb..0x1f3ff).map {String(Character.toChars(it))}
        val rows=listOf("👍\tthumbs up|dianzan|点赞")+
            variants.flatMap {tone->listOf("👍$tone\tthumbs up|dianzan|点赞", "$tone\tskin tone|肤色")}
        val lexicon=EmojiLexicon(rows)
        assertEquals(listOf("👍"),lexicon.all())
        for(query in listOf("thumbs up","dianzan","点赞"))assertEquals(listOf("👍"),lexicon.search(query,100))
        assertTrue(lexicon.search("skin tone",100).isEmpty())
        assertTrue(lexicon.search("肤色",100).isEmpty())
    }

    @Test fun complexSequencesUseOnlyExistingDefaultVariants(){
        val lexicon=EmojiLexicon(listOf(
            "👩‍⚕️\tdoctor|yisheng|医生", "👩🏽‍⚕️\tdoctor|yisheng|医生",
            "🧑‍🤝‍🧑\tholding hands|牵手", "🧑🏻‍🤝‍🧑🏿\tholding hands|牵手",
            // No unmodified counterpart exists in this fixture: don't invent one.
            "👨🏾‍🚀\tastronaut|宇航员"
        ))
        assertEquals(listOf("👩‍⚕️","🧑‍🤝‍🧑"),lexicon.all())
        assertEquals(listOf("👩‍⚕️"),lexicon.search("yisheng"))
        assertEquals(listOf("🧑‍🤝‍🧑"),lexicon.search("牵手"))
        assertTrue(lexicon.search("astronaut").isEmpty())
    }

    @Test fun naturalObjectColorsAndYellowFacesRemainAvailable(){
        val values=listOf("😊","😈","❤️","💙","🧡","🐈‍⬛","👩‍🦰","☀️","☀")
        val lexicon=EmojiLexicon(values.map {"$it\tcolor|颜色"})
        assertEquals(values,lexicon.all())
        assertEquals(values.dropLast(1),lexicon.search("颜色",100))
    }
}
