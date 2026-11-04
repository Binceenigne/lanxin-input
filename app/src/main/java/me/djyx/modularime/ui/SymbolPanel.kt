package me.djyx.modularime.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import me.djyx.modularime.core.ThemeContrast

/** One flat palette surface, independent of individual keyboard keycap textures. */
class SymbolPanel(private val ui:KeyboardRoot,category:String,locked:Boolean,categories:List<String>,items:List<Pair<String,String>>,
    categoryOffset:Int,gridOffset:Int,categoryScrolled:(Int)->Unit,gridScrolled:(Int)->Unit):LinearLayout(ui.context) {
    private val rules=maxOf(1,(ui.d*.5f).toInt())
    private val gridRows=mutableListOf<LinearLayout>()
    private val categoryRows=mutableListOf<TextView>()
    private val gridColor=ui.theme.fill
    private val railColor=ui.theme.candidate
    private val lineColor=ThemeContrast.mix(gridColor,ui.theme.border,.45f)
    private fun plate(color:Long)=GradientDrawable().apply {
        setColor(color.toInt());cornerRadius=ui.dp(6).toFloat();setStroke(rules,ThemeContrast.mix(color,ui.theme.border,.65f).toInt())
    }
    private fun divider()=GradientDrawable().apply {setColor(lineColor.toInt());setSize(rules,rules)}
    private fun flatButton(text:String,id:String,color:Long,size:Float,selected:Boolean=false,checkable:Boolean=false)=ui.button(text){ui.action(id)}.apply {
        tag=id;gravity=Gravity.CENTER;minHeight=0;maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END;setPadding(ui.dp(3),0,ui.dp(3),0);textSize=size
        setTextColor(ThemeContrast.readable(if(selected)ui.theme.accent else ui.theme.label,listOf(color),4.5).toInt())
        isSelected=selected
        background=RippleDrawable(ColorStateList.valueOf((ui.theme.accent.toInt() and 0xffffff) or 0x22000000),
            ColorDrawable(if(selected)ThemeContrast.mix(color,ui.theme.accent,.13f).toInt()else Color.TRANSPARENT),ColorDrawable(Color.WHITE))
        contentDescription=if(checkable)"$text，符号分类"else text
        accessibilityDelegate=object:View.AccessibilityDelegate(){override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo){
            super.onInitializeAccessibilityNodeInfo(host,info);info.className="android.widget.Button";info.isCheckable=checkable;info.isChecked=selected
        }}
    }
    init {
        orientation=HORIZONTAL;tag="symbol_panel"
        val side=LinearLayout(context).apply {orientation=VERTICAL;tag="symbol_side"}
        addView(side,LayoutParams(ui.dp(58),-1).apply {marginEnd=ui.dp(4)})
        val categoryList=LinearLayout(context).apply {orientation=VERTICAL;dividerDrawable=divider();showDividers=SHOW_DIVIDER_MIDDLE}
        val categoryScroll=ScrollView(context).apply {
            tag="symbol_category_scroll";isVerticalScrollBarEnabled=false;background=plate(railColor);clipToOutline=true
            setPadding(rules,rules,rules,rules)
            addView(categoryList);setOnScrollChangeListener {_,_,y,_,_->categoryScrolled(y)}
        }
        side.addView(categoryScroll,LayoutParams(-1,0,3f))
        categories.forEach {name->
            val button=flatButton(name,"symbol_tab:$name",railColor,14f,name==category,true)
            categoryRows.add(button);categoryList.addView(button,LayoutParams(-1,ui.dp(44)))
        }
        categoryScroll.post {categoryScroll.scrollTo(0,categoryOffset)}
        val lock=FrameLayout(context).apply {background=plate(railColor);clipToOutline=true}
        lock.addView(ui.actionKey(if(locked)"删除"else"锁定",if(locked)"panel_delete"else"symbol_lock",if(locked)"backspace"else"lock").apply {
            contentDescription=if(locked)"连续输入中，删除"else"锁定符号面板，连续输入"
        },FrameLayout.LayoutParams(-1,-1))
        side.addView(lock,LayoutParams(-1,0,1f).apply {topMargin=ui.dp(4)})
        val back=flatButton("返回","back_panel",railColor,14f).apply {background=RippleDrawable(ColorStateList.valueOf((ui.theme.accent.toInt() and 0xffffff) or 0x22000000),plate(railColor),plate(Color.WHITE.toLong()))}
        side.addView(back,LayoutParams(-1,0,1f).apply {topMargin=ui.dp(4)})

        val scroll=ScrollView(context).apply {
            tag="symbol_grid_scroll";isFillViewport=true;isVerticalScrollBarEnabled=false;background=plate(gridColor);clipToOutline=true
            setPadding(rules,rules,rules,rules);setOnScrollChangeListener {_,_,y,_,_->gridScrolled(y)}
        }
        val grid=LinearLayout(context).apply {orientation=VERTICAL;dividerDrawable=divider();showDividers=SHOW_DIVIDER_MIDDLE;tag="symbol_grid"}
        scroll.addView(grid,FrameLayout.LayoutParams(-1,-2));addView(scroll,LayoutParams(0,-1,1f))
        repeat(maxOf(5,(items.size+3)/4)){row->
            val line=if(ui.splitLayout)SplitPanelRow(ui,4)else LinearLayout(context).apply {dividerDrawable=divider();showDividers=SHOW_DIVIDER_MIDDLE}
            repeat(4){column->
                val item=items.getOrNull(row*4+column)
                val cell=if(item==null)Space(context)else flatButton(item.first,item.second,gridColor,21f).apply {
                    setAutoSizeTextTypeUniformWithConfiguration(11,21,1,android.util.TypedValue.COMPLEX_UNIT_SP)
                }
                if(line is SplitPanelRow)line.cell(cell)else line.addView(cell,LayoutParams(0,-1,1f))
            }
            gridRows.add(line);grid.addView(line,LayoutParams(-1,ui.dp(44)))
        }
        scroll.post {scroll.scrollTo(0,gridOffset)}
    }
    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int){
        val viewport=View.MeasureSpec.getSize(heightMeasureSpec)
        if(viewport>0){
            val height=((viewport-2*rules-4*rules)/5).coerceIn(ui.dp(36),ui.dp(72))
            gridRows.forEach {it.layoutParams.height=height}
            val categoryHeight=(((viewport-ui.dp(8))*3/5-4*rules)/3).coerceAtLeast(ui.dp(32))
            categoryRows.forEach {it.layoutParams.height=categoryHeight}
        }
        super.onMeasure(widthMeasureSpec,heightMeasureSpec)
    }
}
