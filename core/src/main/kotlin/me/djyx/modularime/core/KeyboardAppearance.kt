package me.djyx.modularime.core

enum class KeyboardTexture(val id:String,val radiusDp:Float) {
    JELLY("jelly",7f),MATERIAL("material",8f),GLASS("glass",7f),LAN("lan",0f),TRIGGER("trigger",9f),FLAT("flat",4f);
    companion object {fun get(id:String)=entries.firstOrNull {it.id==id}?:JELLY}
}

/** Paint-only surfaces; hit pitch, cap dimensions and saved palette values do not change. */
object TextureKeyColors {
    data class Colors(val face:Long,val ink:Long,val hint:Long,val pressedFace:Long,val pressedInk:Long,val pressedHint:Long)
    /** Shared palette roles for opaque caps; texture must not reinterpret accent colors. */
    fun baseFace(theme:ThemeTokens,function:Boolean,accept:Boolean):Long=when {
        accept->theme.accent
        function->ThemeContrast.mix(theme.fill,theme.accent2,.15f)
        else->theme.fill
    }
    fun resolve(texture:KeyboardTexture,theme:ThemeTokens,function:Boolean,accept:Boolean,selected:Boolean):Colors {
        require(texture==KeyboardTexture.TRIGGER||texture==KeyboardTexture.FLAT)
        val flat=texture==KeyboardTexture.FLAT
        val neutral=ThemeContrast.mix(theme.canvas,theme.fill,.30f)
        val face=when {
            flat->baseFace(theme,function,accept)
            accept->theme.accent
            function->ThemeContrast.mix(neutral,theme.accent2,.08f)
            else->neutral
        }
        val pressed=if(flat)ThemeContrast.mix(face,theme.label,.15f)else face
        fun ink(background:Long)=if(accept)ThemeContrast.textOn(background)
            else ThemeContrast.readable(if(selected)theme.accent else theme.label,listOf(background),4.5)
        return Colors(face,ink(face),ThemeContrast.readable(theme.muted,listOf(face),3.0),pressed,ink(pressed),ThemeContrast.readable(theme.muted,listOf(pressed),3.0))
    }
}

/** A split owns two independent half-widths; no touch target crosses the centre gap. */
data class SplitKeyRow(val left:List<KeySpec>,val right:List<KeySpec>) {
    val keys get()=left+right
}
object SplitKeyboard {
    fun row(mode:InputMode,index:Int,specs:List<KeySpec>):SplitKeyRow {
        // Keep each three-column keypad intact on both sides. Splitting its middle
        // column across the hinge makes nine-key spelling and numbers unusable.
        if(mode in setOf(InputMode.ZH9,InputMode.NUMBERS)&&index<3&&specs.size==5){
            val pad=specs.subList(1,4)
            val leftPad=if(mode==InputMode.ZH9)pad.mapIndexed {column,key->
                val digit=(index*3+column+1).toString();key.copy(label=digit,action="literal:$digit",hint="")
            }else pad
            return SplitKeyRow(listOf(specs.first())+leftPad,pad+specs.last())
        }
        val space=specs.indexOfFirst {it.action=="space"}
        if(space>=0){val half=specs[space].copy(weight=specs[space].weight/2);return SplitKeyRow(specs.take(space)+half,listOf(half)+specs.drop(space+1))}
        if(mode in setOf(InputMode.ZH26,InputMode.EN26)){
            if(index==0)return SplitKeyRow(specs.take(5),specs.drop(5))
            if(index==1){val g=specs.indexOfFirst {it.action=="g"};return SplitKeyRow(specs.take(g+1),listOf(specs[g])+specs.drop(g+1))}
            if(index==2){val v=specs.indexOfFirst {it.action=="v"};return SplitKeyRow(specs.take(v+1),listOf(specs[v])+specs.drop(v+1))}
        }
        val target=specs.sumOf {it.weight.toDouble()}/2
        var used=0.0;var boundary=1
        for(i in 0 until specs.lastIndex){used+=specs[i].weight;if(used<=target)boundary=i+1 else break}
        return SplitKeyRow(specs.take(boundary),specs.drop(boundary))
    }
}

/** The cap changes independently from its contiguous touch pitch. */
object KeyCapGeometry {
    fun inset(pitch:Float,baseInset:Float,percent:Int):Float=(pitch-(pitch-baseInset*2)*percent.coerceIn(50,200)/100f)/2f
    /** Keep a visible surface on narrow caps while allowing deliberately enlarged caps. */
    fun surfaceInset(pitch:Float,capInset:Float,gap:Float):Float=minOf(capInset+gap.coerceAtLeast(0f),(pitch-1f).coerceAtLeast(0f)/2f)
}
