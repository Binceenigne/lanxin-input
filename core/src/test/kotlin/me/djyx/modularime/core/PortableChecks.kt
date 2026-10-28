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
        test("secret detector common tokens"){for(s in listOf("sk-abcdefghijklmnopqrstuvwxyz","Bearer tokenvalue","密码：hello","验证码1234"," 123456 ","-----BEGIN RSA PRIVATE KEY"))check(TextSafety.looksSecret(s));check(!TextSafety.looksSecret("明天下午开会"))}
        test("control characters removed"){eq("ab\n",TextSafety.safeDelta("a\u0000\u0001b\n"))}
        test("English adjacent typo"){eq(1,EnglishEngine.distance("teh","the"));eq(1,EnglishEngine.distance("helo","hello"));eq(0,EnglishEngine.distance("hello","hello"))}
        test("English preserves raw and offers correction"){val e=EnglishEngine(listOf("hello","help","world","the"));val results=e.suggest("helo");eq("helo",results.first());check("hello" in results);check("the" in e.suggest("teh"))}
        test("English learns explicit custom words"){val e=EnglishEngine(listOf("help","hello"));check("helium" in e.suggest("hel",mapOf("helium" to 9)));eq("Hel",e.suggest("Hel").first());eq(emptyList<String>(),e.suggest(""))}
        test("theme eight presets and blue default"){eq(8,ThemeTokens.presets.size);eq("blue",ThemeTokens.get("unknown").id);eq(0xff066cf7L,ThemeTokens.get("blue").canvas)}
        test("theme accepts RGB ARGB"){eq(0xff112233L,ThemeTokens.color("#112233"));eq(0x66112233L,ThemeTokens.color("66112233"));eq(0xffffffffL,ThemeTokens.color("#FFFFFF"))}
        test("theme invalid hex rejected"){for(v in listOf("#12345","#123456789","#GGHHII","-12345","","0x1234","123456;"))eq(null,ThemeTokens.color(v))}
        println("RESULT: $count checks passed")
        return count
    }
    @JvmStatic fun main(args:Array<String>){runAll()}
}
