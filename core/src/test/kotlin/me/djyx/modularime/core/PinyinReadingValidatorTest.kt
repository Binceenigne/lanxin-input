package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class PinyinReadingValidatorTest {
    @Test fun preparedRepairMatchesTheOriginalNeighborAndTranspositionEnumeration(){
        val positions=listOf("qwertyuiop","asdfghjkl","zxcvbnm").flatMapIndexed {row,keys->
            keys.mapIndexed {column,key->key to (column+listOf(0.0,.5,1.5)[row] to row.toDouble())}
        }.toMap()
        val neighbors=positions.mapValues {(key,p)->positions.filter {(k,q)->k!=key&&kotlin.math.abs(p.first-q.first)<=1&&kotlin.math.abs(p.second-q.second)<=1}.keys}
        fun reference(raw:String,word:String):Boolean {
            if(validator.matches(raw,word))return true
            if(raw.length !in 4..48||word.codePointCount(0,word.length) !in 2..16||raw.none {it in "aeiouv"})return false
            for(i in raw.indices){
                if(raw[i]=='\'')continue
                for(key in neighbors[raw[i]].orEmpty())if(validator.matches(raw.substring(0,i)+key+raw.substring(i+1),word))return true
                if(i+1<raw.length&&raw[i+1]!='\''&&raw[i]!=raw[i+1]&&validator.matches(raw.substring(0,i)+raw[i+1]+raw[i]+raw.substring(i+2),word))return true
            }
            return false
        }
        val raw=listOf("jinjianceng","jinianceng","jinjiancneg","jin'jian'ceng","jijianceng","jinlinceng","jjc","jjianceng","lvse","luse","zhongguo","zhonggou","zg","chongxin","cx","xian","xi'an","jixiang","z".repeat(40)+"a")
        for(word in listOf("金渐层","近邻层","中国","重新","西安","𠮷祥"))for(spelling in raw)
            assertEquals("$spelling / $word",reference(spelling,word),validator.matchesWithSingleKeyRepair(spelling,word))
    }
    @Test fun cancelledPhysicalRepairNeverPublishesAMatch(){
        assertFalse(validator.matchesWithSingleKeyRepair("jinjiancneg","金渐层",cancelled={true}))
        assertTrue(validator.matchesWithSingleKeyRepair("jinjiancneg","金渐层"))
    }
    @Test fun aiRepairAllowsOneNeighborOrSwapWithoutWeakeningTheExactMatcher() {
        val typing = PinyinReadingValidator.fromChars(mapOf(
            '生' to listOf("sheng"), '气' to listOf("qi"),
            '怎' to listOf("zen"), '么' to listOf("me"), '了' to listOf("le"),
            '路' to listOf("lu"), '色' to listOf("se"), '绿' to listOf("lv")
        ))
        assertTrue(typing.matchesWithSingleKeyRepair("shebgqi", "生气"))
        assertTrue(typing.matchesWithSingleKeyRepair("zne'me'le", "怎么了"))
        assertFalse(typing.matches("shebgqi", "生气"))
        assertFalse(typing.matches("znemele", "怎么了"))
        assertFalse(typing.matchesWithSingleKeyRepair("shabgqi", "生气")) // Two mistakes.
        assertFalse(typing.matchesWithSingleKeyRepair("shegqi", "生气")) // Missing letter.
        assertFalse(typing.matchesWithSingleKeyRepair("z'ne'me'le", "怎么了")) // Hard boundaries.
        assertFalse(typing.matchesWithSingleKeyRepair("luse", "绿色")) // No broad u/v conversion.
        assertFalse(typing.matchesWithSingleKeyRepair("lvse", "路色"))
        assertTrue(typing.matchesWithSingleKeyRepair("sq", "生气")) // Exact initials stay valid.
        assertFalse(typing.matchesWithSingleKeyRepair("bq", "生气"))
    }
    private val validator = PinyinReadingValidator(mapOf(
        "金" to listOf("jin1"), "渐" to listOf("jiàn", "jiān"), "层" to listOf("ceng2"),
        "近" to listOf("jin4"), "邻" to listOf("lin2"), "坚" to listOf("jian1"),
        "西" to listOf("xi1"), "安" to listOf("an1"), "先" to listOf("xian1"),
        "中" to listOf("zhong1"), "国" to listOf("guo2"), "重" to listOf("zhong4", "chong2"),
        "新" to listOf("xin1"), "女" to listOf("nǚ"), "略" to listOf("lüè"),
        "居" to listOf("ju1"), "绿" to listOf("lv4"), "路" to listOf("lu4"),
        "𠮷" to listOf("ji2"), "祥" to listOf("xiang2")
    ))

    @Test fun rawFullInitialAndMixedSpellingAllReachTheSameCandidate() {
        for (raw in listOf("jinjianceng", "jjianceng", "jjc", "jinjc", "jjianc", "JINJIANCENG")) {
            assertTrue(raw, validator.matches(raw, "金渐层"))
        }
    }

    @Test fun incompatibleInitialsAndFullSoundsNeverBecomeNearNeighborCorrections() {
        for (raw in listOf("jinjianceng", "jjianceng", "jjc")) {
            assertFalse(raw, validator.matches(raw, "近邻层"))
            assertFalse(raw, validator.matchesWithSingleKeyRepair(raw, "近邻层"))
        }
        assertTrue(validator.matches("jinlinceng", "近邻层"))
        for (raw in listOf("jinlianceng", "jijianceng", "jingjianceng", "jinjiancengg", "jianceng")) {
            assertFalse(raw, validator.matches(raw, "金渐层"))
        }
    }

    @Test fun explicitApostrophesAreHardSyllableBoundariesWithoutTrustingAutoSegmentation() {
        for (raw in listOf("jin'jian'ceng", "jin'jianceng", "j'jianceng", "j'j'c", "jj'ceng", "jin jian ceng", "jin ’ jian ’ ceng")) {
            assertTrue(raw, validator.matches(raw, "金渐层"))
        }
        for (raw in listOf("ji'njianceng", "jinji'anceng", "jinj'ianceng", "'jinjianceng", "jinjianceng'", "jin''jianceng")) {
            assertFalse(raw, validator.matches(raw, "金渐层"))
        }
        assertTrue(validator.matches("xian", "西安"))
        assertTrue(validator.matches("xian", "先"))
        assertTrue(validator.matches("xi'an", "西安"))
        assertFalse(validator.matches("xi'an", "先"))
    }

    @Test fun digraphInitialsAndPolyphonicReadingsMatchWithoutFuzzySounds() {
        for (raw in listOf("zhongguo", "zhguo", "zguo", "zhg", "zg")) {
            assertTrue(raw, validator.matches(raw, "中国"))
        }
        assertTrue(validator.matches("chongxin", "重新"))
        assertTrue(validator.matches("cx", "重新"))
        assertTrue(validator.matches("zhongxin", "重新"))
        assertFalse(validator.matches("zongguo", "中国"))
        assertFalse(validator.matches("congxin", "重新"))
    }

    @Test fun umlautAliasesFollowTheExistingRimeSchemaWithoutMergingLuAndLv() {
        for (raw in listOf("nv", "nü", "nǚ", "nu:")) assertTrue(raw, validator.matches(raw, "女"))
        for (raw in listOf("lve", "lue", "lüe")) assertTrue(raw, validator.matches(raw, "略"))
        assertTrue(validator.matches("jv", "居"))
        assertTrue(validator.matches("ju", "居"))
        assertTrue(validator.matches("lv", "绿"))
        assertFalse(validator.matches("lu", "绿"))
        assertFalse(validator.matches("lv", "路"))
    }

    @Test fun unknownCharactersInvalidRawAndIncompleteCandidatesFailClosed() {
        assertFalse(validator.matches("jinjianceng", "金渐层啊"))
        assertFalse(validator.matches("jinjianceng", "金渐"))
        assertFalse(validator.matches("jinjianceng", "金渐层。"))
        assertFalse(validator.matches("jin1jianceng", "金渐层"))
        assertFalse(validator.matches("jin-jianceng", "金渐层"))
        assertFalse(validator.matches("", "金渐层"))
        assertFalse(validator.matches("jjc", ""))
        assertFalse(PinyinReadingValidator(emptyMap()).matches("jjc", "金渐层"))
        assertTrue(validator.matches("jixiang", "𠮷祥"))
        assertTrue(PinyinReadingValidator.fromChars(mapOf('金' to listOf("jin"))).matches("j", "金"))
    }
}
