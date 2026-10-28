package me.djyx.modularime.core

/** SSE is event-framed, not JSON-per-TCP-packet. Feed UTF-8 decoded lines. */
class SseDecoder(private val maxEventChars:Int = 65536, private val emit:(String)->Unit) {
    private val data=StringBuilder()
    private var first=true
    fun line(value:String) {
        val line=if(first) value.removePrefix("\uFEFF").also { first=false } else value
        when {
            line.isEmpty() -> flush()
            line.startsWith(":") -> Unit
            line=="data" || line.startsWith("data:") -> {
                val payload=if(line=="data") "" else line.substring(5).removePrefix(" ")
                require(data.length+payload.length+1<=maxEventChars) { "SSE event too large" }
                data.append(payload).append('\n')
            }
        }
    }
    fun finish() = flush()
    private fun flush() { if(data.isNotEmpty()) { val event=data.toString().dropLast(1); data.setLength(0); emit(event) } }
}
object TextSafety {
    fun tailCodePoints(s:String, n:Int):String {
        require(n>=0)
        val count=s.codePointCount(0,s.length)
        return if(count<=n) s else s.substring(s.offsetByCodePoints(0,count-n))
    }
    fun headCodePoints(s:String,n:Int):String {
        require(n>=0)
        val count=s.codePointCount(0,s.length)
        return if(count<=n) s else s.substring(0,s.offsetByCodePoints(0,n))
    }
    fun safeDelta(s:String) = s.filter { it=='\n' || it=='\t' || it.code>=32 }.replace("\u0000", "")
    /** Hold an unfinished surrogate / ZWJ sequence until the next network delta. */
    fun stablePrefix(s:String, done:Boolean):String {
        if(done || s.isEmpty()) return s
        var end=s.length
        if(Character.isHighSurrogate(s[end-1])) end--
        if(end>0 && s[end-1]=='\u200d') {
            end--
            if(end>0) end=s.offsetByCodePoints(end,-1)
        }
        return s.substring(0,end)
    }
    fun looksSecret(s:String):Boolean = Regex("(?i)(sk-[a-z0-9_-]{12,}|bearer\\s+\\S+|-----BEGIN .*PRIVATE KEY|password\\s*[:=]|密码\\s*[:：=]|验证码|verification code|one.time.password)").containsMatchIn(s) || Regex("^\\s*\\d{4,8}\\s*$").matches(s)
}
