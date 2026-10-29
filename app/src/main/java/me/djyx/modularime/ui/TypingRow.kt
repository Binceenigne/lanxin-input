package me.djyx.modularime.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup

/** Reference key-cap geometry with generous, contiguous touch pitches for fast typing. */
internal class TypingRow(context:Context,private val weights:List<Float>):ViewGroup(context) {
    init {isMotionEventSplittingEnabled=true;clipChildren=false}
    override fun onMeasure(widthSpec:Int,heightSpec:Int){
        val width=MeasureSpec.getSize(widthSpec);val height=MeasureSpec.getSize(heightSpec)
        val outer=width*5f/863;val usable=width-outer*2;val total=weights.sum()
        val insetX=width*6f/863;val insetY=height*.09f
        for(i in 0 until childCount){
            val child=getChildAt(i);val cell=usable*weights[i]/total
            (child as? KeyView)?.setCapInsets(insetX,insetY)
            child.measure(MeasureSpec.makeMeasureSpec(cell.toInt().coerceAtLeast(1),MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height.coerceAtLeast(1),MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(width,height)
    }
    override fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int){
        val outer=width*5f/863;val usable=width-outer*2;val total=weights.sum()
        var x=outer
        for(i in 0 until childCount){val child=getChildAt(i);val cell=usable*weights[i]/total
            child.layout(x.toInt(),0,x.toInt()+child.measuredWidth,child.measuredHeight);x+=cell
        }
    }
    override fun generateDefaultLayoutParams()=LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.MATCH_PARENT)
}
