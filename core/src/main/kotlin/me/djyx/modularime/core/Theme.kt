package me.djyx.modularime.core

data class ThemeTokens(val id:String,val title:String,val canvas:Long,val candidate:Long,val label:Long,val muted:Long,val accent:Long,val accent2:Long,val fill:Long,val border:Long) {
    companion object {
        val presets=listOf(
            ThemeTokens("blue","原色蓝",0xff066cf7,0xff0863e5,0xffffffff,0xff9cc5ff,0xffffffff,0xffffd48b,0xff247df7,0xff539cff),
            ThemeTokens("light","云白",0xfff5f7fb,0xffeef2f8,0xff243347,0xff6d7e94,0xff1769d2,0xffe47843,0xffffffff,0xffd3deed),
            ThemeTokens("mint","薄荷",0xffe5f7f0,0xffd6eee4,0xff183930,0xff567e6c,0xff06765e,0xff8757c5,0xfff6fffb,0xffa6d2bf),
            ThemeTokens("lavender","蓝莓",0xfff3f0ff,0xffe6e1ff,0xff292544,0xff746a96,0xff6556c5,0xffdc607e,0xfffdfaff,0xffc8c2ee),
            ThemeTokens("coral","珊瑚",0xfffff0e8,0xffffdacb,0xff3b231d,0xff9b7160,0xffd85232,0xff7b56b8,0xfffff8f3,0xfff1b7a4),
            ThemeTokens("cream","奶油",0xfffff8e8,0xfff8e6c8,0xff3c3029,0xff8b7860,0xffaf5a35,0xff5b5ed6,0xfffffefa,0xffdbc4a1),
            ThemeTokens("dark","极夜",0xff171923,0xff232636,0xfff4f2ff,0xffa4a7ba,0xffb8a6ff,0xff64d9c5,0xff303548,0xff454a60),
            ThemeTokens("amber","黑曜",0xff181b1f,0xff26282d,0xfff9f5eb,0xffaaa69f,0xffffcb72,0xff72c8e0,0xff35363b,0xff4f5056)
        )
        fun get(id:String)=presets.firstOrNull {it.id==id}?:presets.first()
        fun color(value:String):Long? = value.trim().removePrefix("#").let { h -> if(!h.matches(Regex("[0-9a-fA-F]{6}([0-9a-fA-F]{2})?"))) null else if(h.length==6) h.toLong(16).or(0xff000000) else h.toLong(16) }
    }
}
