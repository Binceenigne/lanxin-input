package me.djyx.modularime.core

import kotlin.math.pow

/** Eight editable colours. Contrast adjustments affect rendering, never the saved palette. */
data class ThemeTokens(val id:String,val title:String,val canvas:Long,val candidate:Long,val label:Long,val muted:Long,val accent:Long,val accent2:Long,val fill:Long,val border:Long,val dark:Boolean=false) {
    fun readable():ThemeTokens {
        val surfaces=listOf(canvas)
        return copy(label=ThemeContrast.readable(label,surfaces,4.5),muted=ThemeContrast.readable(muted,surfaces,3.0),accent=ThemeContrast.readable(accent,listOf(canvas,candidate),3.0),accent2=ThemeContrast.readable(accent2,listOf(canvas,candidate),3.0))
    }
    companion object {
        val colorSlots=listOf("canvas","candidate","label","muted","accent","accent2","fill","border")
        val presets=listOf(
            ThemeTokens("porcelain","月白",0xffeff1f5,0xffe6e9ef,0xff353b4b,0xff687082,0xff274a7e,0xff7b91b5,0xffffffff,0xffd8dce5),
            ThemeTokens("rose","初樱",0xfff5eeee,0xffeedfe2,0xff483b43,0xff7c6b74,0xff85516a,0xffb28b9b,0xfffffafa,0xffe5d5da),
            ThemeTokens("sage","竹青",0xffeef2ed,0xffe1e9df,0xff35483e,0xff69786e,0xff426651,0xff8ba08f,0xfffbfdf9,0xffd5dfd2),
            ThemeTokens("sky","晴空",0xffedf2f6,0xffdfeaf0,0xff344652,0xff657a88,0xff396b85,0xff84aabd,0xfffbfdff,0xffd3e0e8),
            ThemeTokens("ink","墨夜",0xff282c34,0xff353b46,0xffe2e5ec,0xffa5adbb,0xff94b7ed,0xff8f9daf,0xff2f343e,0xff424957,true),
            ThemeTokens("iris","暮蓝",0xff252936,0xff353c51,0xffe2e5f0,0xffa8b0c6,0xffadb7f2,0xff8d9dc6,0xff2d3343,0xff424b63,true),
            ThemeTokens("ember","炉火",0xff302c2c,0xff443c3b,0xffeee3dc,0xffbcb0a7,0xffe4b28b,0xffbf8f79,0xff393334,0xff514744,true),
            ThemeTokens("forest","苔原",0xff26312e,0xff35463d,0xffe0e9e1,0xffa5b8ab,0xffa9c9ad,0xff7ca594,0xff2d3b35,0xff41564a,true)
        )
        // Existing installations and v1–v3 .bset files keep their original colours.
        val legacyPresets=listOf(
            ThemeTokens("blue","原色蓝",0xff066cf7,0xff0863e5,0xffffffff,0xff9cc5ff,0xffffffff,0xffffd48b,0xff247df7,0xff539cff),
            ThemeTokens("light","云白",0xfff5f7fb,0xffeef2f8,0xff243347,0xff6d7e94,0xff1769d2,0xffe47843,0xffffffff,0xffd3deed),
            ThemeTokens("mint","薄荷",0xffe5f7f0,0xffd6eee4,0xff183930,0xff567e6c,0xff06765e,0xff8757c5,0xfff6fffb,0xffa6d2bf),
            ThemeTokens("lavender","蓝莓",0xfff3f0ff,0xffe6e1ff,0xff292544,0xff746a96,0xff6556c5,0xffdc607e,0xfffdfaff,0xffc8c2ee),
            ThemeTokens("coral","珊瑚",0xfffff0e8,0xffffdacb,0xff3b231d,0xff9b7160,0xffd85232,0xff7b56b8,0xfffff8f3,0xfff1b7a4),
            ThemeTokens("cream","奶油",0xfffff8e8,0xfff8e6c8,0xff3c3029,0xff8b7860,0xffaf5a35,0xff5b5ed6,0xfffffefa,0xffdbc4a1),
            ThemeTokens("dark","极夜",0xff171923,0xff232636,0xfff4f2ff,0xffa4a7ba,0xffb8a6ff,0xff64d9c5,0xff303548,0xff454a60,true),
            ThemeTokens("amber","黑曜",0xff181b1f,0xff26282d,0xfff9f5eb,0xffaaa69f,0xffffcb72,0xff72c8e0,0xff35363b,0xff4f5056,true)
        )
        val allPresets get()=presets+legacyPresets
        fun get(id:String)=allPresets.firstOrNull {it.id==id}?:presets.first()
        fun color(value:String):Long? = value.trim().removePrefix("#").let { raw ->
            val h=if(raw.length==3)raw.map {"$it$it"}.joinToString("")else raw
            if(!h.matches(Regex("[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")))null else if(h.length==6)h.toLong(16).or(0xff000000)else h.toLong(16)
        }
    }
}

object ThemeContrast {
    fun luminance(color:Long):Double {
        fun channel(shift:Int):Double {val c=((color shr shift) and 255)/255.0;return if(c<=.04045)c/12.92 else ((c+.055)/1.055).pow(2.4)}
        return channel(16)*.2126+channel(8)*.7152+channel(0)*.0722
    }
    fun ratio(a:Long,b:Long):Double {val x=luminance(a);val y=luminance(b);return (maxOf(x,y)+.05)/(minOf(x,y)+.05)}
    fun textOn(background:Long)=if(ratio(0xffffffff,background)>=ratio(0xff000000,background))0xffffffffL else 0xff000000L
    fun readable(color:Long,backgrounds:List<Long>,minimum:Double):Long {
        if(backgrounds.all {ratio(color,it)>=minimum})return color
        val target=listOf(0xff000000L,0xffffffffL).maxBy {candidate->backgrounds.minOf {ratio(candidate,it)}}
        if(backgrounds.any {ratio(target,it)<minimum})return target
        // Keep the chosen hue whenever a small move toward black/white is sufficient.
        var lower=0f;var upper=1f
        repeat(10){val middle=(lower+upper)/2;val mixed=mix(color,target,middle)
            if(backgrounds.all {ratio(mixed,it)>=minimum})upper=middle else lower=middle
        }
        return mix(color,target,upper)
    }
    fun mix(a:Long,b:Long,amount:Float):Long {
        val t=amount.coerceIn(0f,1f)
        fun channel(shift:Int)=((((a shr shift) and 255)*(1f-t)+((b shr shift) and 255)*t).toInt().toLong() shl shift)
        return 0xff000000L or channel(16) or channel(8) or channel(0)
    }
}
