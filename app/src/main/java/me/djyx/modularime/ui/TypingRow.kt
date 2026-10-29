package me.djyx.modularime.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import me.djyx.modularime.core.KeyCapGeometry

/** Reference key-cap geometry with generous, contiguous touch pitches for fast typing. */
internal class TypingRow(context:Context,private val weights:List<Float>,private val splitAt:Int=0,private val splitGap:Int=18,
                         private val capWidth:Int=100,private val capHeight:Int=100):ViewGroup(context) {
    init {isMotionEventSplittingEnabled=true;clipChildren=false}
    private fun cells(width:Int):List<Pair<Float,Float>> {
        val outer=width*5f/863;val usable=width-outer*2
        if(splitAt !in 1 until weights.size){
            val total=weights.sum();var x=outer
            return weights.map {weight->val cell=usable*weight/total;(x to cell).also {x+=cell}}
        }
        val gap=usable*splitGap.coerceIn(0,40)/100f;val half=(usable-gap)/2
        val leftTotal=weights.take(splitAt).sum();val rightTotal=weights.drop(splitAt).sum()
        var x=outer
        return weights.mapIndexed {index,weight->
            if(index==splitAt)x=outer+half+gap
            val cell=half*weight/if(index<splitAt)leftTotal else rightTotal
            (x to cell).also {x+=cell}
        }
    }
    override fun onMeasure(widthSpec:Int,heightSpec:Int){
        val width=MeasureSpec.getSize(widthSpec);val height=MeasureSpec.getSize(heightSpec)
        val positions=cells(width)
        for(i in 0 until childCount){
            val child=getChildAt(i);val (x,cell)=positions[i]
            val measured=(x+cell).toInt()-x.toInt()
            (child as? KeyView)?.setCapInsets(KeyCapGeometry.inset(measured.toFloat(),cell*.0695f,capWidth),KeyCapGeometry.inset(height.toFloat(),height*.09f,capHeight))
            child.measure(MeasureSpec.makeMeasureSpec(measured.coerceAtLeast(1),MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height.coerceAtLeast(1),MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(width,height)
    }
    override fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int){
        val positions=cells(width)
        for(i in 0 until childCount){val child=getChildAt(i);val x=positions[i].first.toInt()
            child.layout(x,0,x+child.measuredWidth,child.measuredHeight)
        }
    }
    override fun generateDefaultLayoutParams()=LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.MATCH_PARENT)
}
