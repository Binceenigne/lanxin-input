package me.djyx.modularime.core

/** Screen pixels only; never stores editor text or mutates a selection. */
object AiNoticePlacement {
    data class Bounds(val left:Int,val top:Int,val right:Int,val bottom:Int) {
        val width get()=(right-left).coerceAtLeast(0)
        val height get()=(bottom-top).coerceAtLeast(0)
    }
    data class Position(val x:Int,val y:Int,val atCaret:Boolean)
    fun place(viewport:Bounds,lane:Bounds,hostBottom:Int,caret:Bounds?,width:Int,height:Int,margin:Int,gap:Int,
              mode:AiNoticePreferences.Position=AiNoticePreferences.Position.CARET):Position {
        val maxX=(viewport.right-width).coerceAtLeast(viewport.left)
        val maxY=(viewport.bottom-height).coerceAtLeast(viewport.top)
        val valid=caret!=null&&caret.height>0&&caret.left in viewport.left..viewport.right&&
            caret.top>=viewport.top&&caret.bottom<=minOf(viewport.bottom,hostBottom)
        if(mode==AiNoticePreferences.Position.CARET&&valid){
            val cursor=caret!!;val below=cursor.bottom+gap;val above=cursor.top-height-gap
            val top=when {
                below+height<=minOf(viewport.bottom,hostBottom)-gap->below
                above>=viewport.top+margin->above
                else->null
            }
            if(top!=null)return Position((cursor.left+gap).coerceIn(viewport.left,maxX),top.coerceIn(viewport.top,maxY),true)
        }
        val corner=if(mode==AiNoticePreferences.Position.RIGHT)lane.right-width-margin else lane.left+margin
        return Position(corner.coerceIn(viewport.left,maxX),(lane.bottom-height).coerceIn(viewport.top,maxY),false)
    }
}
