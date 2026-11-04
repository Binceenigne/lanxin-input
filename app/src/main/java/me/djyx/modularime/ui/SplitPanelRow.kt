package me.djyx.modularime.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.Space

/** Panel cells retain two independent thumb regions, including their empty cells. */
internal class SplitPanelRow(private val ui:KeyboardRoot,private val units:Int):LinearLayout(ui.context) {
    private val left=LinearLayout(context)
    private val gap=Space(context)
    private val right=LinearLayout(context)
    private var filled=0
    init {
        tag="split_panel_row"
        addView(left,LayoutParams(0,-1,1f));addView(gap,LayoutParams(0,-1));addView(right,LayoutParams(0,-1,1f))
    }
    fun cell(view:View,span:Int=1){
        val side=if(filled<units/2)left else right
        side.addView(view,LayoutParams(0,-1,span.toFloat()));filled+=span
    }
    fun finish(){while(filled<units)cell(Space(context))}
    override fun onMeasure(widthSpec:Int,heightSpec:Int){
        gap.layoutParams.width=MeasureSpec.getSize(widthSpec)*ui.prefs.number("splitGap",18).coerceIn(0,40)/100
        super.onMeasure(widthSpec,heightSpec)
    }
}
