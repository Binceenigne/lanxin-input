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
    private val bottomItems=ui.prefs.actionList("bottomActions",listOf("ime","hide"),6).toMutableList()
    private var editingBottomBar=false
    private val items get()=if(editingBottomBar)bottomItems else middle
    private val limit get()=if(editingBottomBar)6 else ToolbarConfig.MAX_MIDDLE
    private data class DragAction(val owner:ToolbarEditor,val id:String,val sourceIndex:Int?,val editingBottomBar:Boolean)
    private var dropIndex=-1
    private val header=object:LinearLayout(context){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun dispatchDraw(canvas:Canvas){
            super.dispatchDraw(canvas)
            if(dropIndex>=0){
                val child=getChildAt((dropIndex+if(editingBottomBar)0 else 1).coerceAtMost(childCount-1))
                paint.color=ui.theme.accent.toInt();paint.strokeWidth=ui.dp(2).toFloat()
                canvas.drawLine(child.left.toFloat(),ui.dp(8).toFloat(),child.left.toFloat(),height-ui.dp(8).toFloat(),paint)
            }
        }
    }
    private val grid=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL}
    private val tabs=LinearLayout(context)
    private val hint=ui.label("",12f).apply {setTextColor(ui.theme.muted.toInt())}
    init {
        val box=ui.panel("","toolbar",(ui.resources.displayMetrics.heightPixels/ui.d*.68f).toInt().coerceAtMost(540))
        ui.customHeader(header)
        box.addView(tabs,LinearLayout.LayoutParams(-1,ui.dp(42)))
        box.addView(hint,LinearLayout.LayoutParams(-1,ui.dp(38)))
        box.addView(ScrollView(context).apply {isFillViewport=false;addView(grid)},LinearLayout.LayoutParams(-1,0,1f))
        val footer=LinearLayout(context).apply {setPadding(ui.dp(6),ui.dp(8),ui.dp(6),ui.dp(4))}
        footer.addView(ui.button("恢复默认"){save(if(editingBottomBar)listOf("ime","hide")else ToolbarConfig.defaultMiddle)},LinearLayout.LayoutParams(0,-1,1f))
        footer.addView(ui.button("完成"){done()}.apply {ui.surface(this,10)},LinearLayout.LayoutParams(0,-1,1f))
        box.addView(footer,LinearLayout.LayoutParams(-1,ui.dp(56)))
        header.setOnDragListener {_,event->
            val item=event.localState as? DragAction
            if(item==null||item.owner!==this||item.editingBottomBar!=editingBottomBar)false else when(event.action){
                DragEvent.ACTION_DRAG_STARTED->true
                DragEvent.ACTION_DRAG_LOCATION->{
                    dropIndex=items.indices.firstOrNull {event.x<header.getChildAt(it+if(editingBottomBar)0 else 1).let {v->v.left+v.width/2f}}?:items.size
                    header.invalidate();true
                }
                DragEvent.ACTION_DRAG_EXITED->{dropIndex=-1;header.invalidate();true}
                DragEvent.ACTION_DROP->{
                    val at=if(dropIndex>=0)dropIndex else items.size
                    place(item.id,at,item.sourceIndex);true
                }
                DragEvent.ACTION_DRAG_ENDED->{dropIndex=-1;header.invalidate();true}
                else->true
            }
        }
        render()
    }
    private fun chooseBottom(){
        fun apply(confirmed:Boolean){
            if(ui.prefs.setGesturePreference("bottomMode","accessory",confirmed)){editingBottomBar=true;dropIndex=-1;ui.renderAccessory();render()}
        }
        if(ui.prefs.gestureConflict("bottomMode","accessory")!=null)ui.confirmChange("启用底部工具栏？","当前配置包含中间工具，需要关闭底栏触摸板。","关闭触摸板并启用"){apply(true)}else apply(false)
    }
    private fun save(next:List<String>,deferRender:Boolean=false){
        val editingBottom=editingBottomBar
        fun apply(confirmed:Boolean){
            if(editingBottom){
                if(!ui.prefs.setGesturePreference("bottomActions",next.joinToString(","),confirmed))return
                bottomItems.clear();bottomItems.addAll(next);ui.renderAccessory()
            }else {middle.clear();middle.addAll(next);ui.prefs.put("toolbar",(listOf("menu")+middle+"hide").joinToString(","))}
            if(deferRender)header.post {dropIndex=-1;render()}else render()
        }
        if(editingBottom&&ui.prefs.gestureConflict("bottomActions",next.joinToString(","))!=null)
            ui.confirmChange("添加底栏工具？","中间工具与底栏触摸板不能同时使用。","关闭触摸板并添加"){apply(true)}
        else apply(false)
    }
    private fun place(id:String,index:Int,sourceIndex:Int?=null){
        val from=sourceIndex?:if(editingBottomBar)-1 else items.indexOf(id)
        if(from<0&&items.size>=limit){ui.notice(if(editingBottomBar)"底部最多放 6 个图标，请先移除一个"else"中间最多放 5 个图标，请先移除一个");return}
        val at=index-(if(from>=0&&from<index)1 else 0)
        val next=items.toMutableList();if(from>=0)next.removeAt(from)
        next.add(at.coerceIn(0,next.size),id);save(next,true);ui.feedback.tap(header,"candidate")
    }
    private fun drag(view:View,id:String,sourceIndex:Int?=null):Boolean {
        ui.feedback.tap(view,"ai_trigger")
        return view.startDragAndDrop(ClipData.newPlainText("toolbar-action",id),View.DragShadowBuilder(view),DragAction(this,id,sourceIndex,editingBottomBar),0)
    }
    private fun render(){
        header.removeAllViews();grid.removeAllViews();tabs.removeAllViews()
        listOf("顶部工具栏","底部工具栏").forEachIndexed {index,title->
            tabs.addView(ui.button(title){if(index==1)chooseBottom()else {editingBottomBar=false;dropIndex=-1;render()}}.apply {
                textSize=14f;isSelected=(index==1)==editingBottomBar;contentDescription=title+if(isSelected)"，正在编辑"else"，切换编辑"
                if(isSelected){setTextColor(ui.theme.accent.toInt());ui.surface(this,8)}
            },LinearLayout.LayoutParams(0,-1,1f))
        }
        hint.text=if(editingBottomBar)"上下可用同一工具 · 点按预览移除   ${items.size}/6"else"长按拖到上方 · 点按上方移除   ${items.size}/5"
        fun top(id:String,fixed:Boolean,index:Int=-1){
            header.addView(Icon(id,removable=!fixed).apply {
                contentDescription=if(fixed)(Layouts.actions[id]+"，固定位置")else("移除 "+Layouts.actions[id]+"，长按拖动排序")
                isClickable=!fixed;isFocusable=!fixed
                if(!fixed){setOnClickListener {
                    if(editingBottomBar&&items.size==1){ui.notice("底部至少保留一个工具");return@setOnClickListener}
                    ui.feedback.tap(this);save(items.filterIndexed {i,_->i!=index})
                };setOnLongClickListener {drag(this,id,index)}}
            },LinearLayout.LayoutParams(0,-1,1f))
        }
        if(!editingBottomBar)top("menu",true)
        if(items.isEmpty())header.addView(ui.label("拖到这里",13f).apply {gravity=Gravity.CENTER;setTextColor(ui.theme.muted.toInt())},LinearLayout.LayoutParams(0,-1,4f))
        items.forEachIndexed {index,id->top(id,false,index)};if(!editingBottomBar)top("hide",true)
        val actions=Layouts.actions.filterKeys {it!="toolbar"&&(editingBottomBar||it!="menu"&&it!="hide")}.toList()
        actions.chunked(4).forEach {chunk->
            val row=LinearLayout(context)
            chunk.forEach {(id,title)->
                val present=id in items
                val tile=LinearLayout(context).apply {
                    orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;isClickable=true;isFocusable=true
                    contentDescription=title+if(present&&editingBottomBar)"，已添加；点按可重复添加"else if(present)"，已添加；长按排序"else"，长按拖到工具栏，也可点按添加"
                    ui.surface(this,10);alpha=if(present).6f else 1f
                    setOnLongClickListener {drag(this,id)}
                    setOnClickListener {if(present&&!editingBottomBar)ui.notice("已在上方，点按上方图标可移除")else place(id,items.size)}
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
