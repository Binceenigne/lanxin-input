package me.djyx.modularime.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import me.djyx.modularime.core.KeyCapGeometry
import me.djyx.modularime.core.KeySpacingGeometry
import me.djyx.modularime.core.KeySpec

/** Reference key-cap geometry with generous, contiguous touch pitches for fast typing. */
internal class TypingRow(context:Context,private val keys:List<KeySpec>,private val splitAt:Int=0,private val splitGap:Int=18,
                         private val capWidth:Int=100,private val capHeight:Int=100,
                         private val spacing:Int=0,private val bodyExtra:Int=0):ViewGroup(context) {
    init {isMotionEventSplittingEnabled=true;clipChildren=false}
    private var positions=emptyList<KeySpacingGeometry.Cell>()
    override fun onMeasure(widthSpec:Int,heightSpec:Int){
        val width=MeasureSpec.getSize(widthSpec);val height=MeasureSpec.getSize(heightSpec)
        positions=KeySpacingGeometry.row(width,keys,splitAt,splitGap,spacing,bodyExtra)
        for(i in 0 until childCount){
            val child=getChildAt(i);val cell=positions[i]
            val reference=(cell.referenceLeft+cell.referenceWidth).toInt()-cell.referenceLeft.toInt()
            val measured=(reference+if(keys[i].action=="spacer")0 else spacing).coerceAtLeast(1)
            (child as? KeyView)?.setCapInsets(KeyCapGeometry.inset(reference.toFloat(),cell.referenceWidth*.0695f,capWidth)+(measured-reference)/2f,KeyCapGeometry.inset(height.toFloat(),height*.09f,capHeight))
            child.measure(MeasureSpec.makeMeasureSpec(measured.coerceAtLeast(1),MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height.coerceAtLeast(1),MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(width,height)
    }
    override fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int){
        for(i in 0 until childCount){val child=getChildAt(i);val x=positions[i].left.toInt()
            child.layout(x,0,x+child.measuredWidth,child.measuredHeight)
        }
    }
    override fun generateDefaultLayoutParams()=LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.MATCH_PARENT)
}
