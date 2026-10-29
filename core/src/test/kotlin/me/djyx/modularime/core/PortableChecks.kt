package me.djyx.modularime.core
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.StringReader
import java.nio.charset.StandardCharsets

object PortableChecks {
    private var count=0
    private fun test(name:String,check:()->Unit){try{check();count++;println("PASS $name")}catch(t:Throwable){throw AssertionError("FAIL $name",t)}}
    private fun eq(expected:Any?,actual:Any?){check(expected==actual){"Expected <$expected>, got <$actual>"}}
    private fun fails(block:()->Unit){check(runCatching(block).isFailure){"Expected rejection"}}
    fun runAll():Int {
        count=0
        test("session stale revision rejected"){val g=SessionGate();val first=g.newSession();check(g.accepts(first));g.edit();check(!g.accepts(first));check(g.sameEditor(first))}
        test("session changed editor rejects prior commits"){val g=SessionGate();val first=g.newSession();g.newSession();check(!g.sameEditor(first))}
        test("privacy default denies network"){val p=PrivacyPolicy.evaluate(1,0,false,false,true);check(p.learn);check(!p.network)}
        test("privacy explicit whitelist only"){check(PrivacyPolicy.evaluate(1,0,false,true,true).network);check(!PrivacyPolicy.evaluate(1,0,false,true,false).network)}
        test("privacy text password variants"){for(v in listOf(0x80,0x90,0xe0)){val p=PrivacyPolicy.evaluate(1 or v,0,false,true,true);check(p.sensitive&&!p.network&&!p.learn)}}
        test("privacy numeric password"){val p=PrivacyPolicy.evaluate(2 or 0x10,0,false,true,true);check(p.sensitive&&!p.network&&!p.learn)}
        test("privacy potential OTP numeric fields"){for(t in listOf(0,2,3)){check(!PrivacyPolicy.evaluate(t,0,false,true,true).network)}}
        test("privacy no personalized learning"){val p=PrivacyPolicy.evaluate(1,0x1000000,false,true,true);check(!p.learn&&!p.network)}
        test("privacy private mode"){val p=PrivacyPolicy.evaluate(1,0,true,true,true);check(!p.learn&&!p.network)}
        test("26 key geometry no duplicates"){for(mode in listOf(InputMode.ZH26,InputMode.EN26)){val letters=Layouts.rows(mode,false,"完成").flatten().filter {it.action.length==1 && it.action[0] in 'a'..'z'};eq(26,letters.size);eq(26,letters.map {it.action}.distinct().size)}}
        test("all modes four rows and valid weights"){for(mode in InputMode.values()){val rows=Layouts.rows(mode,false,"完成");eq(4,rows.size);check(rows.all {it.isNotEmpty()&&it.all {key->key.weight>0}})}}
        test("T9 digit keys 2 through 9"){val keys=Layouts.rows(InputMode.ZH9,false,"完成").flatten().map {it.action};eq(('2'..'9').map {it.toString()},keys.filter {it.length==1&&it[0] in '2'..'9'})}
        test("T9 pinyin mapping"){eq("64426",GestureRules.t9("nihao"));eq("94664486",GestureRules.t9("zhongguo"));eq("27'9",GestureRules.t9("as'z"))}
        test("hint mapping covers 26 letters"){eq(26,Layouts.letters.length);eq(26,Layouts.hints.length);eq(26,Layouts.hints("").size)}
        test("top row flicks ASCII digits"){eq("1234567890","qwertyuiop".map {Layouts.hints("")[it]}.joinToString(""))}
        test("hint override rejects unknown keys"){val hints=Layouts.hints("q=¥\na=<\nx=>>\nunknown=evil\n💥=x\nz=0123456789");eq("¥",hints['q']);eq(">>",hints['x']);eq("(",hints['z']);eq(26,hints.size)}
        test("English shift changes labels only"){eq("q",Layouts.rows(InputMode.EN26,false,"Done")[0][0].label);eq("Q",Layouts.rows(InputMode.EN26,true,"Done")[0][0].label);eq("q",Layouts.rows(InputMode.EN26,true,"Done")[0][0].action)}
        test("flick requires dominant upward direction"){eq(TouchResult.FLICK_UP,GestureRules.classify(2f,-20f,16f,true));eq(TouchResult.TAP,GestureRules.classify(15f,-17f,16f,true))}
        test("flick requires hint"){eq(TouchResult.CANCEL,GestureRules.classify(0f,-90f,16f,false));eq(TouchResult.TAP,GestureRules.classify(0f,0f,16f,true))}
        test("horizontal swipe cancellation"){eq(TouchResult.CANCEL,GestureRules.classify(100f,1f,16f,true))}
        test("toolbar ids registered"){check(Layouts.defaultToolbar.all {it in Layouts.actions});check("hide" in Layouts.actions&&"menu" in Layouts.actions)}
        test("SSE multiline event framing"){val events=mutableListOf<String>();val s=SseDecoder {events.add(it)};listOf(": keepalive","event: chunk","data: first","data: second","","data: [DONE]","").forEach(s::line);eq(listOf("first\nsecond","[DONE]"),events)}
        test("SSE BOM and optional space"){val events=mutableListOf<String>();val s=SseDecoder {events.add(it)};s.line("\uFEFFdata:甲");s.line("");eq(listOf("甲"),events)}
        test("SSE flush incomplete final event"){val e=mutableListOf<String>();val s=SseDecoder {e.add(it)};s.line("data: hello");s.finish();s.finish();eq(listOf("hello"),e)}
        test("SSE event memory cap"){val s=SseDecoder(8){};s.line("data: 1234567");fails {s.line("data: x")}}
        test("bounded line LF CR CRLF"){val r=BoundedLines(StringReader("a\r\nb\nc\rd"));eq("a",r.nextLine());eq("b",r.nextLine());eq("c",r.nextLine());eq("d",r.nextLine());eq(null,r.nextLine())}
        test("bounded line rejects oversized input"){fails {BoundedLines(StringReader("x".repeat(101)),100).nextLine()}}
        test("UTF8 single-byte network fragmentation"){val value="data: 你好👨‍💻\r\n\r\ndata: [DONE]\n\n";val bytes=value.toByteArray(StandardCharsets.UTF_8);var offset=0
            val input=object:InputStream(){override fun read()=if(offset<bytes.size)bytes[offset++].toInt() and 255 else -1;override fun read(b:ByteArray,off:Int,len:Int):Int{if(len==0)return 0;val value=read();if(value<0)return -1;b[off]=value.toByte();return 1}}
            val reader=BoundedLines(InputStreamReader(input,StandardCharsets.UTF_8).buffered());val events=mutableListOf<String>();val parser=SseDecoder {events.add(it)};while(true){val line=reader.nextLine()?:break;parser.line(line)};eq(listOf("你好👨‍💻","[DONE]"),events)
        }
        test("unicode context limit preserves codepoints"){eq("😀界",TextSafety.tailCodePoints("你好😀界",2));eq("你好😀",TextSafety.headCodePoints("你好😀界",3));eq("",TextSafety.tailCodePoints("你好",0))}
        test("partial surrogate withheld"){eq("a",TextSafety.stablePrefix("a\uD83D",false));eq("a😀",TextSafety.stablePrefix("a😀",false))}
        test("partial ZWJ withheld"){eq("a",TextSafety.stablePrefix("a👨\u200d",false));eq("a👨‍💻",TextSafety.stablePrefix("a👨‍💻",true))}
        test("secret detector common tokens"){for(s in listOf(("sk-"+('a'..'z').joinToString("")),"Bearer tokenvalue","密码：hello","验证码1234"," 123456 ","-----BEGIN RSA PRIVATE KEY"))check(TextSafety.looksSecret(s));check(!TextSafety.looksSecret("明天下午开会"))}
        test("control characters removed"){eq("ab\n",TextSafety.safeDelta("a\u0000\u0001b\n"))}
        test("English adjacent typo"){eq(1,EnglishEngine.distance("teh","the"));eq(1,EnglishEngine.distance("helo","hello"));eq(0,EnglishEngine.distance("hello","hello"))}
        test("English preserves raw and offers correction"){val e=EnglishEngine(listOf("hello","help","world","the"));val results=e.suggest("helo");eq("helo",results.first());check("hello" in results);check("the" in e.suggest("teh"))}
        test("English learns explicit custom words"){val e=EnglishEngine(listOf("help","hello"));check("helium" in e.suggest("hel",mapOf("helium" to 9)));eq("Hel",e.suggest("Hel").first());eq(emptyList<String>(),e.suggest(""))}
        test("theme eight presets four light four dark and legacy compatibility"){eq(8,ThemeTokens.presets.size);eq(4,ThemeTokens.presets.count {it.dark});eq("porcelain",ThemeTokens.get("unknown").id);eq(0xff066cf7L,ThemeTokens.get("blue").canvas)}
        test("theme accepts RGB ARGB"){eq(0xff112233L,ThemeTokens.color("#112233"));eq(0x66112233L,ThemeTokens.color("66112233"));eq(0xffffffffL,ThemeTokens.color("#FFFFFF"))}
        test("theme invalid hex rejected"){for(v in listOf("#12345","#123456789","#GGHHII","-12345","","0x1234","123456;"))eq(null,ThemeTokens.color(v))}
        test("Emoji aliases match English Chinese and pinyin"){
            val lexicon=EmojiLexicon(listOf("😊\tsmile|xiaolian|笑脸","👍\tthumbs up|dianzan"))
            eq(listOf("😊"),lexicon.search("smile"));eq(listOf("😊"),lexicon.search("xiao'lian"));eq(listOf("😊"),lexicon.search("笑脸"))
            eq(listOf("👍"),lexicon.search("thumbs_up"));eq(emptyList<String>(),lexicon.search("no-such-match"));eq(emptyList<String>(),lexicon.search(""))
        }
        test("Chinese Enter is a real icon and bottom row stays bounded"){
            val row=Layouts.rows(InputMode.ZH26,false,"↵").last()
            eq("enter",row.last().icon);eq("enter",row.last().action);check(row.sumOf {it.weight.toDouble()} in 9.9..10.1)
        }
        test("palette common ranks repeated use and persists Unicode"){
            val usage=PaletteUsage();repeat(3){usage.record("😊",true)};usage.record("(｡･ω･｡)",true);repeat(2){usage.record("（）",true)}
            eq(listOf("😊","（）","(｡･ω･｡)","#"),PaletteUsage(usage.serialize()).ranked(listOf("#","😊")))
        }
        test("palette learning gate preserves counts and stable ties"){
            val usage=PaletteUsage();usage.record("a",true);usage.record("b",true);val before=usage.serialize()
            repeat(5){check(!usage.record("b",false))};eq(before,usage.serialize());eq(listOf("a","b"),usage.ranked(emptyList()))
            check(!usage.record("input\ntext",true))
        }
        test("palette bounded storage and corrupt records"){
            val usage=PaletteUsage("bad\ttext\n-1\tno\n2\t6.0\t0\t😊",2,now={0L});usage.record("!",true);usage.record("?",true)
            eq(listOf("😊","?"),usage.ranked(emptyList()));eq(2,usage.serialize().lines().size)
        }
        test("palette short burst rises then decays back to long-term habit"){
            var time=0L;val usage=PaletteUsage(now={time});repeat(100){usage.record("习惯",true)}
            time=7*24*60*60*1000L;repeat(2){usage.record("临时",true)}
            eq("临时",usage.ranked(emptyList()).first())
            time+=24*60*60*1000L
            eq("习惯",PaletteUsage(usage.serialize(),now={time}).ranked(emptyList()).first())
        }
        test("palette clock rollback finite heat and invalid serialized heat"){
            val usage=PaletteUsage("5\t6.0\t100\t😊\n3\tNaN\t0\tbad",now={0L});usage.record("😊",true)
            eq(listOf("😊"),usage.ranked(emptyList()));check(!usage.serialize().contains("NaN"))
        }
        test("palette rename merges frequency and decayed heat without overflow"){
            val usage=PaletteUsage("9223372036854775807\t6.0\t0\told\n2\t2.0\t12\tnew",now={12*1_800_000L})
            check(usage.rename("old","new"));eq("9223372036854775807\t5.0\t12\tnew",usage.serialize())
            check(!usage.rename("missing","new"));check(!usage.rename("new","bad\nkey"))
            usage.retainKeys(emptySet());eq("",usage.serialize())
        }
        test("reference Chinese and English flick punctuation"){
            eq("~!@#%\"\"*?","asdfghjkl".map {Layouts.hints("")[it]}.joinToString(""))
            eq("~!@#%\\&*?","asdfghjkl".map {Layouts.hints("",InputMode.EN26)[it]}.joinToString(""))
            eq("()-_:;/","zxcvbnm".map {Layouts.hints("")[it]}.joinToString(""))
            val row=Layouts.rows(InputMode.EN26,false,"↵").last();eq("english_word",row[2].action);eq(".",row[4].label);eq(",",row[4].hint)
        }
        test("preedit caret maps converted prefix and umlaut"){
            eq(listOf(3..4 to 7),PreeditMapping.syllables(EngineFrame(raw="nihaolv",preedit="你好'lü" )))
            eq(listOf(3..7 to 10,9..11 to 13),PreeditMapping.syllables(EngineFrame(raw="nihaozhongguo",preedit="你好'zhong'guo" )).map { (range,offset)->range to offset })
        }
        test("association prefers longer real prefix and does not fabricate"){
            val lexicon=AssociationLexicon(sequenceOf("中国\t人\t话","国\t家\t人","你好\t吗"))
            eq(listOf("人","话","家"),lexicon.suggest("我爱中国"));eq(listOf("吗"),lexicon.suggest("你好"));eq(emptyList<String>(),lexicon.suggest("没有匹配"))
        }
        test("correction markers use real reading differences, excluding abbreviations and umlaut aliases"){
            fun frame(input:String,reading:String)=EngineFrame(raw=input,preedit=input,selectionEnd=input.length,candidates=listOf(Candidate("词",reading)))
            eq(listOf(1..1),PreeditMapping.correctedRanges(frame("zhon","zong")))
            eq(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("zh","zhong")))
            eq(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("nüe","nue")))
            eq(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("ni'hao","")))
            eq(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("ni'hao","ni hao")))
        }
        test("correction markers never flag consonant shorthand or exact readings"){
            fun frame(raw:String,display:String,reading:String)=EngineFrame(raw=raw,preedit=display,selectionEnd=display.length,candidates=listOf(Candidate("词",reading)))
            for((input,reading) in listOf("n" to "en","b" to "bi","nb" to "ni","zh" to "zong","nh" to "ni")){
                eq(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame(input,input,reading)))
            }
            eq(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("n","en","na")))
            eq(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("nhao","en'hao","ni hao")))
            eq(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("nihao","ni'hao","ni hao")))
            eq(listOf(4..4),PreeditMapping.correctedRanges(frame("nizhon","ni'zhon","ni zong")))
        }
        test("v is restricted to compatible pinyin initials"){
            listOf("v","va","vu","vnihao","love","nvv").forEach {check(PreeditMapping.hasInvalidUmlautInput(it))}
            listOf("nv","lv","nve","lve","jv","qv","xv","yv","nvhai","nihaolv").forEach {check(!PreeditMapping.hasInvalidUmlautInput(it))}
        }
        test("adjacent order waves stay on swapped letters and preserve exact segmentation"){
            fun frame(raw:String,display:String,reading:String)=EngineFrame(raw=raw,preedit=display,selectionEnd=display.length,candidates=listOf(Candidate("词",reading)))
            eq(listOf(1..2),PreeditMapping.correctedRanges(frame("znemele","zne'me'le","zen'me'le")))
            eq(listOf(1..2),PreeditMapping.correctedRanges(frame("zne'me'le","zne'me'le","zen'me'le")))
            eq(listOf(2..3),PreeditMapping.correctedRanges(frame("shnegqi","shneg'qi","sheng'qi")))
            eq(listOf(3..3),PreeditMapping.correctedRanges(frame("shebgqi","shebg'qi","sheng'qi")))
            eq(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("shia","shi'a","shi'a")))
            eq(emptyList<IntRange>(),PreeditMapping.correctedRanges(frame("z'ne'me'le","z'ne'me'le","zi'ne'me'le")))
        }
        println("RESULT: $count checks passed")
        return count
    }
    @JvmStatic fun main(args:Array<String>){runAll()}
}
