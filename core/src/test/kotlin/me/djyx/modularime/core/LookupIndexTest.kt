package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class LookupIndexTest {
    @Test fun chineseSupplementalLookupDoesNotOfferUnknownRawAsAnEnglishWord(){
        val engine=EnglishEngine(listOf("hello","help","ship","shirt","world"))
        for(raw in listOf("nihao","woaini","xiaoxizhuang","wsmdx","sjsjksj","a".repeat(96))){
            assertTrue(engine.suggest(raw,includeUnknownRaw=false).isEmpty())
            assertEquals(raw,engine.suggest(raw).first())
            assertTrue(engine.suggest(raw,includeUnknownRaw=false).isEmpty())
        }
        assertEquals(emptyList<String>(),EnglishEngine(emptyList()).suggest("nihao",includeUnknownRaw=false))
    }
    @Test fun chineseSupplementalLookupRetainsRealEnglishExactPrefixAndTypoMatches(){
        val engine=EnglishEngine(listOf("hello","help","ship","shirt","the"))
        assertEquals("hello",engine.suggest("hello",includeUnknownRaw=false).first())
        assertEquals("Hello",engine.suggest("Hello",includeUnknownRaw=false).first())
        assertEquals(listOf("ship","shirt"),engine.suggest("shi",includeUnknownRaw=false))
        assertTrue("hello" in engine.suggest("helo",includeUnknownRaw=false))
        assertFalse("helo" in engine.suggest("helo",includeUnknownRaw=false))
        assertTrue("the" in engine.suggest("teh",includeUnknownRaw=false))
    }
    @Test fun supplementalLookupHonorsExplicitEnglishWordsWithoutChangingEnglishModeFallback(){
        val engine=EnglishEngine(listOf("hello"))
        assertEquals("myterm",engine.suggest("myterm",mapOf("myterm" to 3),includeUnknownRaw=false).first())
        assertEquals("myterm",engine.suggest("myterm").first())
        assertEquals(listOf("helo","hello"),engine.suggest("helo"))
        assertEquals(emptyList<String>(),engine.suggest("",includeUnknownRaw=false))
    }
    private fun englishReference(words:List<String>,raw:String,learned:Map<String,Int>):List<String> {
        if(raw.isBlank())return emptyList()
        val normalized=words.map {it.trim().lowercase(Locale.ROOT)}.filter {it.length in 1..32&&it.all {c->c in 'a'..'z'||c=='\''}}.distinct()
        val q=raw.lowercase(Locale.ROOT);val dictionary=(normalized.filter {it.first()==q.first()}+learned.keys).distinct()
        val exact=dictionary.filter {it.startsWith(q)}.sortedWith(compareByDescending<String>{learned[it]?:0}.thenBy {it.length})
        val corrections=if(q.length>=3)dictionary.filter {kotlin.math.abs(it.length-q.length)<=1&&EnglishEngine.distance(q,it)<=1}.sortedByDescending {learned[it]?:0}else emptyList()
        return (listOf(raw)+exact+corrections).distinctBy {it.lowercase(Locale.ROOT)}.take(12).map {if(raw.first().isUpperCase())it.replaceFirstChar(Char::uppercaseChar)else it}
    }
    @Test fun boundedDistanceAgreesWithFullMatrixForAllShortStrings(){
        fun strings(length:Int):List<String> = if(length==0)listOf("")else strings(length-1).flatMap {prefix->"abc".map {prefix+it}}
        val values=(0..4).flatMap(::strings)
        for(a in values)for(b in values)assertEquals(EnglishEngine.distance(a,b)<=1,EnglishEngine.withinOneEdit(a,b))
        assertFalse(EnglishEngine.withinOneEdit("a".repeat(32),"a".repeat(30)+"bb"))
    }

    @Test fun indexedEnglishPreservesRawRankingSourceOrderAndChangingLearnedCounts(){
        val words=listOf("jello","helper","hello","hallo","help","helmet","held","hero","the","there","their","world","word","can't","heal","healer","hello"," ","bad word")
        val engine=EnglishEngine(words)
        fun reference(raw:String,learned:Map<String,Int>)=englishReference(words,raw,learned)
        val learned=linkedMapOf("helium" to 8,"hero" to 3,"help" to 3,"helo" to 2,"whelp" to 1,"jello" to 0)
        for(raw in listOf("h","he","hel","Hel","hello","helo","hlep","teh","the","worl","can't","","  ")){
            assertEquals(reference(raw,learned),engine.suggest(raw,learned))
            learned["helmet"]=25;learned["helium"]=0
            assertEquals(reference(raw,learned),engine.suggest(raw,learned))
            assertEquals(reference(raw,emptyMap()),engine.suggest(raw))
        }
    }

    @Test fun largePrefixDoesNotProbeLearnedWeightsDuringAFullHotSort(){
        fun suffix(value:Int)=CharArray(4){position->('a'.code+value/(1 shl (position*4))%16).toChar()}.concatToString()
        val words=(0 until 4096).map {"he"+suffix(it)}.reversed()
        val backing=(0 until 512).associate {"custom"+suffix(it) to it%17}
        val learned=object:Map<String,Int> by backing {
            var probes=0
            override fun get(key:String):Int? {probes++;return backing[key]}
            override fun containsKey(key:String):Boolean {probes++;return backing.containsKey(key)}
        }
        val engine=EnglishEngine(words);engine.suggest("he",learned);learned.probes=0
        assertEquals(englishReference(words,"he",backing),engine.suggest("he",learned))
        assertTrue("The hot query must not repeatedly probe weights for thousands of prefix comparisons",learned.probes<128)
    }

    @Test fun topTwelveMergeMatchesFullSortWithCaseDuplicatesNegativeWeightsAndMutations(){
        val random=java.util.Random(7319)
        fun letters(count:Int)=CharArray(count){"heljorwabcd"[random.nextInt(10)]}.concatToString()
        val words=(listOf("jello","hallo","hello","held","help","helm","hero","hell","heal")+
            (0 until 180).map {"he"+letters(1+random.nextInt(5))}+(0 until 120).map {letters(2+random.nextInt(5))}).distinct()
        val engine=EnglishEngine(words)
        val learned=linkedMapOf<String,Int>()
        words.take(80).forEachIndexed {index,word->learned[word]=index%13-4}
        learned["hEllo"]=50;learned["hellO"]=60;learned["helium"]=70;learned["jello"]=0
        val queries=listOf("h","he","hel","He","Hel","hello","held","hell","hlep","jello","hero")+
            words.take(45).map {it.take(1+random.nextInt(it.length))}
        for(query in queries){
            assertEquals(englishReference(words,query,learned),engine.suggest(query,learned))
            learned["hello"]=(learned["hello"]?:0)+3
            learned.remove("hEllo");learned["hEllo"]=-9
            assertEquals(englishReference(words,query,learned),engine.suggest(query,learned))
            assertEquals(englishReference(words,query,emptyMap()),engine.suggest(query))
        }
    }

    @Test fun emojiIndexPreservesExactPrefixSubstringHanAndVariationSelectorOrder(){
        val lines=listOf("😀\thappy|a smile|开心","😄\tsmiles|ha ha|开心笑脸","😊\tsmile|xiaolian|笑脸",
            "☀️\tsun|sunshine|太阳","☀\tsun|solar","🌞\txsunx|bright sun|大太阳","👍\tthumbs up|dianzan|赞",
            "🧡\tbig_smile|喜欢|xihuan","👨‍👩‍👧\tfamily|家人|jiaren","bad line","⛅\txiaolian|笑脸天气")
        val entries=lines.mapNotNull {line->val parts=line.split('\t',limit=2);if(parts.size!=2)null else EmojiLexicon.Entry(parts[0],parts[1].split('|').map(EmojiLexicon::normalize).filter {it.isNotEmpty()}.distinct())}
        fun reference(raw:String,limit:Int):List<String> {
            val q=EmojiLexicon.normalize(raw);val han=q.any {it in '\u3400'..'\u9fff'}
            if(q.isEmpty()||q.length<2&&!han)return emptyList()
            return entries.mapNotNull {entry->val score=entry.aliases.minOfOrNull {when {it==q->0;it.startsWith(q)->1;it.contains(q)&&(q.length>=3||han)->2;else->99}}?:99;if(score<99)score to entry.emoji else null}
                .sortedWith(compareBy<Pair<Int,String>>{it.first}.thenBy {if(it.second=="😊")0 else 1}).distinctBy {it.second.replace("\uFE0F","")}.take(limit).map {it.second}
        }
        val lexicon=EmojiLexicon(lines)
        for(query in listOf("smile","sm","mile","il","sun","un","s","笑","笑脸","太阳","大太","脸天","xiao'lian","THUMBS_UP","ha-ha","喜欢","家人","人","missing",""))
            for(limit in listOf(0,1,2,8,500)){assertEquals(reference(query,limit),lexicon.search(query,limit));assertEquals(reference(query,limit),lexicon.search(query,limit))}
    }

    @Test fun queryCacheEvictsLeastRecentlyUsedAndStaysBounded(){
        val cache=BoundedQueryCache<String,Int>(2)
        cache.put("a",1);cache.put("b",2);assertEquals(1,cache.get("a"));cache.put("c",3)
        assertNull(cache.get("b"));assertEquals(1,cache.get("a"));assertEquals(2,cache.size())
        repeat(200){cache.put(it.toString(),it)};assertEquals(2,cache.size())
    }
}
