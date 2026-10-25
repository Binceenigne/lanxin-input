package me.djyx.modularime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.EmojiLexicon
import me.djyx.modularime.core.EnglishEngine
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/** The pre-optimization algorithms are independent recall/order oracles for real bundled data. */
@RunWith(AndroidJUnit4::class)
class LookupIndexIntegrationTest {
    @Test fun realEnglishIndexMatchesPreviousAlgorithmAcrossPrefixesTyposAndLearningChanges(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val words=context.assets.open("english.txt").bufferedReader().use {it.readLines()}.map {it.trim().lowercase(Locale.ROOT)}
            .filter {it.length in 1..32&&it.all {c->c in 'a'..'z'||c=='\''}}.distinct()
        val byInitial=words.groupBy {it.first()};val engine=EnglishEngine(words)
        val queries=listOf("he","hel","hello","helo","teh","smile","xiaolian","thumbsup","zhongguo","qwerty","can't","work","a","inter","modular","phone","Phon","recieve","speling","acommodate","zoo","yes","world","worlds")
        val learned=words.take(512).mapIndexed {index,word->word to index%31+1}.toMap()+linkedMapOf("helium" to 100,"workflow" to 99,"mycustomword" to 80)
        fun reference(raw:String,counts:Map<String,Int>):List<String> {
            val q=raw.lowercase(Locale.ROOT);val dictionary=(byInitial[q.first()].orEmpty()+counts.keys).distinct()
            val exact=dictionary.filter {it.startsWith(q)}.sortedWith(compareByDescending<String>{counts[it]?:0}.thenBy {it.length})
            val corrections=if(q.length>=3)dictionary.filter {kotlin.math.abs(it.length-q.length)<=1&&EnglishEngine.distance(q,it)<=1}.sortedByDescending {counts[it]?:0}else emptyList()
            return (listOf(raw)+exact+corrections).distinctBy {it.lowercase(Locale.ROOT)}.take(12).map {if(raw.first().isUpperCase())it.replaceFirstChar(Char::uppercaseChar)else it}
        }
        for(query in queries)for(counts in listOf(emptyMap(),learned,learned+("hello" to 500))){
            assertTrue("Real English recall/order changed",reference(query,counts)==engine.suggest(query,counts))
        }
    }
    @Test fun realEmojiIndexMatchesPreviousAlgorithmForDefaultToneCorpus(){
        val lines=InstrumentationRegistry.getInstrumentation().targetContext.assets.open("emoji.tsv").bufferedReader().use {it.readLines()}
        val entries=lines.mapNotNull {line->val parts=line.split('\t',limit=2);if(parts.size!=2||parts[0].codePoints().anyMatch {it in 0x1f3fb..0x1f3ff})null else EmojiLexicon.Entry(parts[0],parts[1].split('|').map(EmojiLexicon::normalize).filter {it.isNotEmpty()}.distinct())}
        val lexicon=EmojiLexicon(lines)
        assertTrue("Bundled corpus must exercise skin-tone filtering",entries.size<lines.size)
        assertTrue("Skin-tone variants leaked into category data",lexicon.all().all {emoji->emoji.codePoints().noneMatch {it in 0x1f3fb..0x1f3ff}})
        assertTrue("Default yellow gesture disappeared",lexicon.all().contains("👍"))
        val queries=listOf("he","hel","hello","helo","teh","smile","xiaolian","thumbsup","zhongguo","qwerty","can't","work","笑","笑脸","开心","心","太阳","手","家","中国","花","猫","xiao'lian","dianzan","hongxin","thumbs_up","mile","ing","ha","sun","not-a-match")
        for(query in queries){
            val q=EmojiLexicon.normalize(query);val han=q.any {it in '\u3400'..'\u9fff'}
            val reference=entries.mapNotNull {entry->val score=entry.aliases.minOfOrNull {when {it==q->0;it.startsWith(q)->1;it.contains(q)&&(q.length>=3||han)->2;else->99}}?:99;if(score<99)score to entry.emoji else null}
                .sortedWith(compareBy<Pair<Int,String>>{it.first}.thenBy {if(it.second=="😊")0 else 1}).distinctBy {it.second.replace("\uFE0F","")}.map {it.second}
            for(limit in listOf(0,1,3,8,500))assertTrue("Real Emoji recall/order changed",reference.take(limit)==lexicon.search(query,limit))
        }
    }
}
