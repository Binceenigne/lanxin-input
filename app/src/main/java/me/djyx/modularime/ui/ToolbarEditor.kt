package me.djyx.modularime.ui

import android.content.ClipData
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import me.djyx.modularime.core.Layouts
import me.djyx.modularime.core.ToolbarConfig

/** Local drag payloads never read or replace the system clipboard. */
class ToolbarEditor(private val ui:KeyboardRoot,private val done:()->Unit) {
    private val context=ui.context
    private val middle=ui.prefs.toolbarItems().drop(1).dropLast(1).toMutableList()
    private data class DragAction(val owner:ToolbarEditor,val id:String)
    private var dropIndex=-1
    private val header=object:LinearLayout(context){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun dispatchDraw(canvas:Canvas){
            super.dispatchDraw(canvas)
            if(dropIndex>=0){
                val child=getChildAt((dropIndex+1).coerceAtMost(childCount-1))
                paint.color=ui.theme.accent.toInt();paint.strokeWidth=ui.dp(2).toFloat()
                canvas.drawLine(child.left.toFloat(),ui.dp(8).toFloat(),child.left.toFloat(),height-ui.dp(8).toFloat(),paint)
            }
        }
    }
    private val grid=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL}
    private val hint=ui.label("",12f).apply {setTextColor(ui.theme.muted.toInt())}
    init {
        val box=ui.panel("","toolbar",(ui.resources.displayMetrics.heightPixels/ui.d*.68f).toInt().coerceAtMost(540))
        ui.customHeader(header)
        box.addView(hint,LinearLayout.LayoutParams(-1,ui.dp(38)))
        box.addView(ScrollView(context).apply {isFillViewport=false;addView(grid)},LinearLayout.LayoutParams(-1,0,1f))
        val footer=LinearLayout(context).apply {setPadding(ui.dp(6),ui.dp(8),ui.dp(6),ui.dp(4))}
        footer.addView(ui.button("恢复默认"){middle.clear();middle.addAll(ToolbarConfig.defaultMiddle);save();render()},LinearLayout.LayoutParams(0,-1,1f))
        footer.addView(ui.button("完成"){done()}.apply {ui.surface(this,10)},LinearLayout.LayoutParams(0,-1,1f))
        box.addView(footer,LinearLayout.LayoutParams(-1,ui.dp(56)))
        header.setOnDragListener {_,event->
            val item=event.localState as? DragAction
            if(item==null||item.owner!==this)false else when(event.action){
                DragEvent.ACTION_DRAG_STARTED->true
                DragEvent.ACTION_DRAG_LOCATION->{
                    dropIndex=(0 until middle.size).firstOrNull {event.x<header.getChildAt(it+1).let {v->v.left+v.width/2f}}?:middle.size
                    header.invalidate();true
                }
                DragEvent.ACTION_DRAG_EXITED->{dropIndex=-1;header.invalidate();true}
                DragEvent.ACTION_DROP->{
                    val at=if(dropIndex>=0)dropIndex else middle.size
                    place(item.id,at);true
                }
                DragEvent.ACTION_DRAG_ENDED->{dropIndex=-1;header.invalidate();true}
                else->true
            }
        }
        render()
    }
    private fun save(){ui.prefs.put("toolbar",(listOf("menu")+middle+"hide").joinToString(","))}
    private fun place(id:String,index:Int){
        val from=middle.indexOf(id)
        if(from<0&&middle.size>=ToolbarConfig.MAX_MIDDLE){ui.notice("中间最多放 5 个图标，请先移除一个");return}
        val at=index-(if(from>=0&&from<index)1 else 0)
        if(from>=0)middle.removeAt(from)
        middle.add(at.coerceIn(0,middle.size),id);save();ui.feedback.tap(header,"candidate")
        header.post {dropIndex=-1;render()}
    }
    private fun drag(view:View,id:String):Boolean {
        ui.feedback.tap(view,"ai_trigger")
        return view.startDragAndDrop(ClipData.newPlainText("toolbar-action",id),View.DragShadowBuilder(view),DragAction(this,id),0)
    }
    private fun render(){
        header.removeAllViews();grid.removeAllViews()
        hint.text="长按拖到上方 · 点按上方移除   ${middle.size}/5"
        fun top(id:String,fixed:Boolean){
            header.addView(Icon(id,removable=!fixed).apply {
                contentDescription=if(fixed)(Layouts.actions[id]+"，固定位置")else("移除 "+Layouts.actions[id]+"，长按拖动排序")
                isClickable=!fixed;isFocusable=!fixed
                if(!fixed){setOnClickListener {ui.feedback.tap(this);middle.remove(id);save();render()};setOnLongClickListener {drag(this,id)}}
            },LinearLayout.LayoutParams(0,-1,1f))
        }
        top("menu",true)
        if(middle.isEmpty())header.addView(ui.label("拖到这里",13f).apply {gravity=Gravity.CENTER;setTextColor(ui.theme.muted.toInt())},LinearLayout.LayoutParams(0,-1,4f))
        middle.forEach {top(it,false)};top("hide",true)
        val actions=Layouts.actions.filterKeys {it!="menu"&&it!="hide"&&it!="toolbar"}.toList()
        actions.chunked(4).forEach {chunk->
            val row=LinearLayout(context)
            chunk.forEach {(id,title)->
                val present=id in middle
                val tile=LinearLayout(context).apply {
                    orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;isClickable=true;isFocusable=true
                    contentDescription=title+if(present)"，已添加；长按排序"else"，长按拖到工具栏，也可点按添加"
                    ui.surface(this,10);alpha=if(present).6f else 1f
                    setOnLongClickListener {drag(this,id)}
                    setOnClickListener {if(present)ui.notice("已在上方，点按上方图标可移除")else place(id,middle.size)}
                }
                tile.addView(Icon(id,added=present).apply {importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(-1,ui.dp(44)))
                tile.addView(ui.label(title,12f).apply {gravity=Gravity.CENTER;setPadding(0,0,0,0);maxLines=1;setAutoSizeTextTypeUniformWithConfiguration(10,12,1,android.util.TypedValue.COMPLEX_UNIT_SP)},LinearLayout.LayoutParams(-1,ui.dp(24)))
                row.addView(tile,LinearLayout.LayoutParams(0,ui.dp(82),1f).apply {setMargins(ui.dp(5),ui.dp(6),ui.dp(5),ui.dp(6))})
            }
            repeat(4-chunk.size){row.addView(Space(context),LinearLayout.LayoutParams(0,ui.dp(82),1f))}
            grid.addView(row)
        }
    }
    private inner class Icon(private val id:String,private val removable:Boolean=false,private val added:Boolean=false):View(context){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas:Canvas){
            val d=ui.d;val cy=height/2f;val selected=ui.toggleState(id)==true
            if(removable||selected){paint.color=(ui.theme.accent.toInt() and 0xffffff) or (if(selected)0x30000000 else 0x16000000);canvas.drawRoundRect(RectF(width/2f-19*d,4*d,width/2f+19*d,height-4*d),8*d,8*d,paint)}
            paint.color=ui.theme.label.toInt();paint.alpha=if(id=="menu"||id=="hide")130 else 255
            LucideIcons.draw(context,canvas,paint,id,width/2f,cy,if(removable)23*d else 28*d)
            if(removable||added){paint.color=ui.theme.candidate.toInt();canvas.drawCircle(width/2f+16*d,9*d,7*d,paint);paint.color=ui.theme.label.toInt();LucideIcons.draw(context,canvas,paint,if(removable)"collapse_preedit"else"check",width/2f+16*d,9*d,12*d)}
            if(selected){paint.color=ui.theme.accent.toInt();canvas.drawCircle(width/2f,cy+15*d,1.5f*d,paint)}
        }
    }
}
