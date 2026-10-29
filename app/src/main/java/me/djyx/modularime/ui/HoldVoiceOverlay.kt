package me.djyx.modularime.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.sin

/** Visual-only overlay: keeps the original space key's pointer alive until release. */
class HoldVoiceOverlay(private val ui:KeyboardRoot):View(ui.context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val d=resources.displayMetrics.density
    private var amplitude=0f;private var cancelled=false;private var waiting=false
    private var message="松手完成 · 上滑取消"
    fun state(cancel:Boolean){cancelled=cancel;message=if(cancel)"松手取消本次录音"else"松手完成 · 上滑取消";invalidate()}
    fun status(text:String){if(!cancelled&&!waiting)message=text;invalidate()}
    fun level(value:Float){amplitude=value.coerceIn(0f,1f);invalidate()}
    fun finishing(){waiting=true;message="正在完成识别…";invalidate()}
    override fun onDraw(canvas:Canvas){
        paint.color=ui.theme.canvas.toInt();paint.alpha=245;canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint);paint.alpha=255
        paint.color=if(cancelled)0xffc9434b.toInt()else ui.theme.accent.toInt()
        val cx=width/2f;val cy=height*.42f
        paint.strokeWidth=3*d;paint.strokeCap=Paint.Cap.ROUND
        val phase=android.os.SystemClock.uptimeMillis()/220f
        for(i in -12..12){val envelope=1f-kotlin.math.abs(i)/15f;val half=(2f+sin(phase+i*.48f).let {kotlin.math.abs(it)}*amplitude*36f*envelope)*d
            canvas.drawLine(cx+i*7*d,cy-half,cx+i*7*d,cy+half,paint)}
        paint.textSize=15*d;paint.textAlign=Paint.Align.CENTER;canvas.drawText(message,cx,height*.76f,paint)
        if(!waiting&&amplitude>.001f)postInvalidateOnAnimation()
    }
}
