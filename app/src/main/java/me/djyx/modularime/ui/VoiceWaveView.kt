package me.djyx.modularime.ui
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.exp

/** Actual RMS history with frame-rate-independent interpolation; silence settles to quiet dots. */
class VoiceWaveView(context:Context,color:Int):View(context){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.color=color;strokeCap=Paint.Cap.ROUND}
    private val target=FloatArray(41)
    private val shown=FloatArray(41)
    private var lastFrame=0L
    private var lastSample=0L
    private val baseColor=color
    init{contentDescription="麦克风音量";importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
    fun level(value:Float){
        for(i in 0 until target.lastIndex)target[i]=target[i+1]
        target[target.lastIndex]=value.coerceIn(0f,1f);lastSample=SystemClock.uptimeMillis()
        if(!ValueAnimator.areAnimatorsEnabled())target.copyInto(shown)
        postInvalidateOnAnimation()
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        paint.shader=LinearGradient(0f,0f,w.toFloat(),0f,intArrayOf(0xff89dceb.toInt(),baseColor,0xffb4befe.toInt()),null,Shader.TileMode.CLAMP)
    }
    override fun onDraw(c:Canvas){
        val now=SystemClock.uptimeMillis();val dt=if(lastFrame==0L)16f else (now-lastFrame).coerceIn(1,64).toFloat();lastFrame=now
        val d=resources.displayMetrics.density;paint.strokeWidth=2.6f*d
        if(now-lastSample>180)for(i in target.indices)target[i]*=exp(-dt/170f)
        val amount=1-exp(-dt/65f);var moving=false
        for(i in shown.indices){
            shown[i]+=(target[i]-shown[i])*amount
            if(abs(shown[i]-target[i])>.001f || target[i]>.001f)moving=true
            val x=width*(i+1)/(shown.size+1f);val h=2.6f*d+shown[i]*height*.52f
            paint.alpha=(90+165*shown[i].coerceIn(0f,1f)).toInt()
            c.drawLine(x,height/2-h/2,x,height/2+h/2,paint)
        }
        if(moving && isShown && ValueAnimator.areAnimatorsEnabled())postInvalidateOnAnimation()
    }
    override fun onDetachedFromWindow(){lastFrame=0L;super.onDetachedFromWindow()}
}
