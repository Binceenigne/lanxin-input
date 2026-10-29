package me.djyx.modularime.core

import kotlin.math.abs

/** Relative pointer displacement; retains sub-cell motion without runaway event queues. */
class TouchpadMotion(private val horizontal:Float=13f,private val vertical:Float=22f) {
    private var x=0f
    private var y=0f
    fun reset(){x=0f;y=0f}
    fun move(dx:Float,dy:Float):Pair<Int,Int>{
        if(!dx.isFinite()||!dy.isFinite())return 0 to 0
        x=(x+dx).coerceIn(-horizontal*8,horizontal*8)
        y=(y+dy).coerceIn(-vertical*5,vertical*5)
        val columns=(x/horizontal).toInt();val rows=(y/vertical).toInt()
        x-=columns*horizontal;y-=rows*vertical
        return columns to rows
    }
    companion object {
        /** Crossing keys horizontally is ink; a single key's upward flick stays a symbol. */
        fun startsInk(width:Float,height:Float,length:Float,elapsed:Long,keyPitch:Float):Boolean =
            elapsed in 30..950 && length>=maxOf(38f,keyPitch*.9f) &&
                (width>=maxOf(30f,keyPitch*.85f) || height>100f&&width>18f)
        fun edge(position:Float,size:Float,band:Float=20f):Int = when {
            size<=band*2->0
            position<band->-1
            position>size-band->1
            else->0
        }
        fun deleteSwipe(dx:Float,dy:Float)=dx<=-44f&&abs(dy)<abs(dx)*.75f
    }
}
