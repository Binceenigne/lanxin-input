package me.djyx.modularime.core

/** Independent profiles; colors always come from the active screen-keyboard palette. */
object HardwareCandidates {
    const val PREVIEW_EDITOR_OPTIONS="lanxin.settings.hardware"
    val choices=mapOf("hardwareIdleIndicator" to listOf("always","hidden"),"hardwareLayout" to listOf("strip","card"),"hardwareStripPreeditLocation" to listOf("host","menu"),"hardwareCardPreeditLocation" to listOf("host","menu"),"screenPreeditLocation" to listOf("host","menu"))
    val strings=mapOf("hardwareIdleIndicator" to "always","hardwareLocalApps" to "com.termux\ncom.termux.x11","hardwarePassthroughApps" to "","hardwareLayout" to "strip","hardwareStripPreeditLocation" to "host","hardwareCardPreeditLocation" to "menu","screenPreeditLocation" to "menu")
    /** A raw-key client normally owns physical events. Selected terminals can instead
     * accept local IME commits, without granting learning or network permissions. */
    fun handlesEditor(connected:Boolean,type:Int,pkg:String,localApps:String,rawApps:String):Boolean {
        if(!connected||pkg.isBlank())return false
        fun contains(apps:String)=apps.lineSequence().any {it.trim()==pkg}
        if(contains(rawApps))return false
        return type and 15!=0||contains(localApps)
    }
    fun showIdle(value:String)=value!="hidden"
    val ranges=buildMap<String,Triple<Int,Int,Int>> {
        for(card in listOf(false,true)){
            val p=if(card)"hardwareCard"else"hardwareStrip"
            put(p+"Candidates",Triple(1,9,if(card)5 else 7));put(p+"FontSize",Triple(12,28,if(card)18 else 16))
            put(p+"PreeditSize",Triple(12,28,if(card)18 else 16));put(p+"RowHeight",Triple(28,64,if(card)44 else 40))
            put(p+"MaxWidth",Triple(240,960,if(card)360 else 480));put(p+"Radius",Triple(0,24,if(card)12 else 8))
            put(p+"MaxLength",Triple(8,120,if(card)40 else 60))
        }
    }
    data class Profile(val card:Boolean,val count:Int,val font:Int,val preeditFont:Int,val rowHeight:Int,val maxWidth:Int,val radius:Int,val maxLength:Int,val hostPreedit:Boolean)
    fun profile(text:(String,String)->String,number:(String,Int)->Int):Profile {
        val card=text("hardwareLayout","strip")=="card";val p=if(card)"hardwareCard"else"hardwareStrip"
        fun n(s:String)=ranges.getValue(p+s).let {number(p+s,it.third).coerceIn(it.first,it.second)}
        return Profile(card,n("Candidates"),n("FontSize"),n("PreeditSize"),n("RowHeight"),n("MaxWidth"),n("Radius"),n("MaxLength"),text(p+"PreeditLocation",if(card)"menu"else"host")=="host")
    }
    data class Placement(val x:Int,val y:Int)
    /** Caret is in the usable viewport's coordinates, excluding bars/cutouts. A
     * horizontally clipped caret still anchors vertically, with the menu clamped. */
    fun place(width:Int,height:Int,menuWidth:Int,menuHeight:Int,x:Float,top:Float,bottom:Float,margin:Int,gap:Int):Placement {
        val minX=margin.coerceAtMost((width-menuWidth).coerceAtLeast(0));val minY=margin.coerceAtMost((height-menuHeight).coerceAtLeast(0))
        val maxX=(width-menuWidth-margin).coerceAtLeast(minX);val maxY=(height-menuHeight-margin).coerceAtLeast(minY)
        val valid=x.isFinite()&&top.isFinite()&&bottom.isFinite()&&bottom>=top&&bottom>=0&&top<=height
        if(!valid)return Placement(minX,maxY)
        val below=bottom.toInt()+gap;val above=top.toInt()-menuHeight-gap
        val y=if(below+menuHeight<=height-margin)below else if(above>=margin)above else if(top>height-bottom)above else below
        return Placement(x.toInt().coerceIn(minX,maxX),y.coerceIn(minY,maxY))
    }
    fun displayPreedit(text:String,maxLength:Int):String {
        val count=text.codePointCount(0,text.length);return if(count<=maxLength)text else "…"+text.substring(text.offsetByCodePoints(0,count-maxLength))
    }
}
