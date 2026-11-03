package me.djyx.modularime.core

import kotlin.math.roundToInt

/** Spacing moves key centres; cap sizes always derive from the unexpanded reference. */
object KeySpacingGeometry {
    const val REFERENCE_DP=2
    data class Cell(val left:Float,val width:Float,val referenceLeft:Float,val referenceWidth:Float)
    fun deltaPx(gapDp:Int,density:Float)=((gapDp.coerceIn(0,8)-REFERENCE_DP)*density).roundToInt()
    fun steps(keys:List<KeySpec>)=keys.count {it.action!="spacer"}
    fun row(width:Int,keys:List<KeySpec>,splitAt:Int,splitGap:Int,delta:Int,bodyExtra:Int):List<Cell> {
        val reference=(width-bodyExtra).coerceAtLeast(1).toFloat()
        val outer=reference*5f/863;val usable=reference-outer*2
        val split=splitAt in 1 until keys.size
        val middle=if(split)usable*splitGap.coerceIn(0,40)/100f else 0f
        val half=(usable-middle)/2
        fun total(items:List<KeySpec>)=items.fold(0f){sum,key->sum+key.weight}
        val leftTotal=if(split)total(keys.take(splitAt))else total(keys)
        val rightTotal=if(split)total(keys.drop(splitAt))else 1f
        val origin=(bodyExtra-steps(keys)*delta)/2f
        var x=outer;var rank=0
        return keys.mapIndexed {i,key->
            if(split&&i==splitAt)x=outer+half+middle
            val size=if(split)half*key.weight/if(i<splitAt)leftTotal else rightTotal else usable*key.weight/leftTotal
            val extra=if(key.action=="spacer")0 else delta
            Cell(x+origin+rank*delta,size+extra,x,size).also {x+=size;if(key.action!="spacer")rank++}
        }
    }
}
