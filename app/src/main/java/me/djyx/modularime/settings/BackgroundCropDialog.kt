package me.djyx.modularime.settings

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

/** Real local image crop. Nothing is uploaded and no HTML keyboard is drawn. */
class BackgroundCropDialog(
    context:Context,private val bitmap:Bitmap,private val aspectRatio:Float,
    private val saved:(Bitmap)->Unit,private val dismissed:()->Unit
):Dialog(context,android.R.style.Theme_Material_Light_NoActionBar) {
    private lateinit var crop:CropView
    private var completed=false
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        val root=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL;setBackgroundColor(Color.rgb(28,31,38));setPadding(dp(20),dp(24),dp(20),dp(24))}
        root.addView(TextView(context).apply {text="裁剪键盘背景";setTextColor(Color.WHITE);textSize=22f},LinearLayout.LayoutParams(-1,dp(48)))
        root.addView(TextView(context).apply {text="拖动照片取景，双指或滑条缩放。裁剪框与当前键盘比例一致。";setTextColor(Color.LTGRAY);textSize=13f},LinearLayout.LayoutParams(-1,dp(56)))
        crop=CropView(context,bitmap,aspectRatio);root.addView(crop,LinearLayout.LayoutParams(-1,0,1f))
        root.addView(SeekBar(context).apply {max=200;progress=0;contentDescription="照片缩放，100%到300%";setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {override fun onProgressChanged(bar:SeekBar?,value:Int,user:Boolean){if(user)crop.setZoom(1f+value/100f)};override fun onStartTrackingTouch(bar:SeekBar?){};override fun onStopTrackingTouch(bar:SeekBar?){} })},LinearLayout.LayoutParams(-1,dp(56)))
        val actions=LinearLayout(context).apply {gravity=Gravity.END}
        actions.addView(Button(context).apply {text="取消";setOnClickListener {dismiss()}})
        actions.addView(Button(context).apply {text="保存并应用";setOnClickListener {if(!completed){val output=crop.output();completed=true;saved(output);dismiss()}}})
        root.addView(actions,LinearLayout.LayoutParams(-1,dp(56)));setContentView(root)
        setOnDismissListener {bitmap.recycle();dismissed()}
        window?.setLayout(-1,-1)
    }
    private fun dp(value:Int)=(value*context.resources.displayMetrics.density+.5f).toInt()
    private class CropView(context:Context,private val bitmap:Bitmap,private val ratio:Float):View(context){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val frame=RectF();private var zoom=1f;private var dx=0f;private var dy=0f;private var previousX=0f;private var previousY=0f
        private val scaler=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){override fun onScale(detector:ScaleGestureDetector):Boolean{setZoom(zoom*detector.scaleFactor);return true}})
        init {contentDescription="照片裁剪区域，可拖动与双指缩放";isFocusable=true}
        override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
            val width=min(w.toFloat(),h*ratio.coerceIn(.5f,4f));val height=width/ratio.coerceIn(.5f,4f)
            frame.set((w-width)/2,(h-height)/2,(w+width)/2,(h+height)/2);clamp()
        }
        private fun scale()=max(frame.width()/bitmap.width,frame.height()/bitmap.height)*zoom
        private fun clamp(){val scale=scale();val x=max(0f,(bitmap.width*scale-frame.width())/2);val y=max(0f,(bitmap.height*scale-frame.height())/2);dx=dx.coerceIn(-x,x);dy=dy.coerceIn(-y,y)}
        fun setZoom(value:Float){zoom=value.coerceIn(1f,3f);clamp();invalidate()}
        override fun onDraw(canvas:Canvas){
            super.onDraw(canvas);if(frame.isEmpty)return
            val scale=scale();val left=frame.centerX()-bitmap.width*scale/2+dx;val top=frame.centerY()-bitmap.height*scale/2+dy
            canvas.drawBitmap(bitmap,null,RectF(left,top,left+bitmap.width*scale,top+bitmap.height*scale),paint)
            paint.color=0xAA101218.toInt();canvas.drawRect(0f,0f,width.toFloat(),frame.top,paint);canvas.drawRect(0f,frame.bottom,width.toFloat(),height.toFloat(),paint);canvas.drawRect(0f,frame.top,frame.left,frame.bottom,paint);canvas.drawRect(frame.right,frame.top,width.toFloat(),frame.bottom,paint)
            paint.style=Paint.Style.STROKE;paint.strokeWidth=2f;paint.color=Color.WHITE;canvas.drawRect(frame,paint);paint.strokeWidth=1f;paint.color=0x66FFFFFF
            for(i in 1..2){val x=frame.left+frame.width()*i/3;val y=frame.top+frame.height()*i/3;canvas.drawLine(x,frame.top,x,frame.bottom,paint);canvas.drawLine(frame.left,y,frame.right,y,paint)};paint.style=Paint.Style.FILL
        }
        override fun onTouchEvent(event:MotionEvent):Boolean{
            scaler.onTouchEvent(event)
            when(event.actionMasked){MotionEvent.ACTION_DOWN->{previousX=event.x;previousY=event.y;parent.requestDisallowInterceptTouchEvent(true)};MotionEvent.ACTION_MOVE->{if(!scaler.isInProgress&&event.pointerCount==1){dx+=event.x-previousX;dy+=event.y-previousY;clamp();invalidate()};previousX=event.x;previousY=event.y};MotionEvent.ACTION_UP->{performClick();parent.requestDisallowInterceptTouchEvent(false)};MotionEvent.ACTION_CANCEL->parent.requestDisallowInterceptTouchEvent(false)}
            return true
        }
        override fun performClick():Boolean{super.performClick();return true}
        fun output():Bitmap{
            val targetWidth=1200;val targetHeight=(targetWidth/ratio.coerceIn(.5f,4f)).toInt().coerceAtLeast(1)
            val output=Bitmap.createBitmap(targetWidth,targetHeight,Bitmap.Config.ARGB_8888);val canvas=Canvas(output);canvas.drawColor(Color.rgb(239,241,245))
            val screenScale=scale();val factor=targetWidth/frame.width();canvas.scale(factor,factor)
            val left=frame.width()/2-bitmap.width*screenScale/2+dx;val top=frame.height()/2-bitmap.height*screenScale/2+dy
            canvas.drawBitmap(bitmap,null,RectF(left,top,left+bitmap.width*screenScale,top+bitmap.height*screenScale),paint);return output
        }
    }
}
