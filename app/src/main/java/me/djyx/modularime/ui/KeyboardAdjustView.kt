package me.djyx.modularime.ui

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import me.djyx.modularime.core.ThemeTokens
import me.djyx.modularime.data.AppPrefs

/** Drag coordinates use raw screen position, independent from the changing keyboard width. */
class KeyboardAdjustView(context:Context,private val theme:ThemeTokens,
    private val update:(String,Int)->Unit,private val defaults:()->Unit,private val done:()->Unit,private val prefs:AppPrefs):View(context){
    private val d=resources.displayMetrics.density
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private var handle="";private var x=0f;private var y=0f
    private var startHeight=54;private var startWidth=100;private var startOffset=50
    init{isClickable=true;contentDescription="键盘调节：拖动顶部改变高度，左右改变宽度，中心移动；底部默认或完成"}
    override fun onDraw(c:Canvas){
        p.color=0xb3ffffff.toInt();c.drawRect(0f,0f,width.toFloat(),height.toFloat(),p)
        p.color=theme.accent.toInt();p.textAlign=Paint.Align.CENTER;p.typeface=Typeface.DEFAULT
        for((cx,cy,id) in listOf(Triple(width/2f,12*d,"up"),Triple(14*d,height/2f,"left"),Triple(width-14*d,height/2f,"right"),Triple(width/2f,height/2f,"resize"))){p.style=Paint.Style.FILL;p.color=theme.accent.toInt();LucideIcons.draw(context,c,p,id,cx,cy,22*d);p.color=theme.accent.toInt()}
        for((cx,text) in listOf(width*.32f to "默认",width*.68f to "完成")){p.color=theme.accent.toInt();p.textSize=14*d;c.drawText(text,cx,height-27*d,p)}
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{x=e.rawX;y=e.rawY;startHeight=prefs.number("rowHeight",54);startWidth=prefs.number("keyboardWidth",100);startOffset=prefs.number("keyboardOffset",50);handle=when{e.y>height-58*d->if(e.x<width/2)"default"else"done";e.y<36*d->"height";e.x<35*d||e.x>width-35*d->"width";else->"offset"};parent.requestDisallowInterceptTouchEvent(true);return true}
            MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP->{
                val dx=e.rawX-x;val dy=e.rawY-y
                when(handle){
                    "default"->if(e.actionMasked==MotionEvent.ACTION_UP)defaults();"done"->if(e.actionMasked==MotionEvent.ACTION_UP)done()
                    "height"->update("height",(startHeight-dy/d/4).toInt().coerceIn(40,76))
                    "width"->{val direction=if(x<resources.displayMetrics.widthPixels/2) -1 else 1;update("width",(startWidth+direction*dx/resources.displayMetrics.widthPixels*100).toInt().coerceIn(65,100))}
                    "offset"->{val remaining=resources.displayMetrics.widthPixels*(100-startWidth)/100f;if(remaining>0)update("offset",(startOffset+dx/remaining*100).toInt().coerceIn(0,100))}
                };if(e.actionMasked==MotionEvent.ACTION_UP)performClick();return true
            }
        };return true
    }
    override fun performClick():Boolean{super.performClick();return true}
}
