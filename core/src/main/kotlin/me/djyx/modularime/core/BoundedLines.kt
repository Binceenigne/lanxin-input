package me.djyx.modularime.core
import java.io.Reader

/** A hostile/misconfigured endpoint cannot allocate an unbounded SSE line through readLine(). */
class BoundedLines(private val reader:Reader,private val maxChars:Int=65536) {
    private var pending=-2
    init {require(maxChars>0)}
    private fun next():Int {if(pending!=-2){val value=pending;pending=-2;return value};return reader.read()}
    fun nextLine():String? {
        val line=StringBuilder()
        while(true){
            val value=next()
            if(value<0)return if(line.isEmpty())null else line.toString()
            if(value==10)return line.toString()
            if(value==13){val following=reader.read();if(following!=10)pending=following;return line.toString()}
            require(line.length<maxChars){"SSE line too large"};line.append(value.toChar())
        }
    }
}
