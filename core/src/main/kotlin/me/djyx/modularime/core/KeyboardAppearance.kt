package me.djyx.modularime.core

enum class KeyboardTexture(val id:String,val radiusDp:Float) {
    JELLY("jelly",7f),MATERIAL("material",8f),GLASS("glass",7f),LAN("lan",0f);
    companion object {fun get(id:String)=entries.firstOrNull {it.id==id}?:JELLY}
}

/** A split owns two independent half-widths; no touch target crosses the centre gap. */
data class SplitKeyRow(val left:List<KeySpec>,val right:List<KeySpec>) {
    val keys get()=left+right
}
object SplitKeyboard {
    fun row(mode:InputMode,index:Int,specs:List<KeySpec>):SplitKeyRow {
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
