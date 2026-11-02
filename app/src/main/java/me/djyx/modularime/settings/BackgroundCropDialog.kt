package me.djyx.modularime.settings

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.net.Uri
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.core.BackgroundCoverage
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Real local image crop. Nothing is uploaded and no HTML keyboard is drawn. */
class BackgroundCropDialog(
    context:Context,private val bitmap:Bitmap,private val aspectRatio:Float,
    private val saved:(Bitmap)->Unit,private val dismissed:()->Unit
):Dialog(context,android.R.style.Theme_Material_Light_NoActionBar) {
    companion object {
        /** Called on the settings IO worker; a private copy permits one-shot content streams. */
        internal fun decodeSource(context:Context,uri:Uri):Bitmap {
            val temp=File.createTempFile("keyboard-crop-source-",".tmp",context.cacheDir)
            try {
                context.contentResolver.openInputStream(uri).use {input->
                    requireNotNull(input)
                    temp.outputStream().use {output->
                        val buffer=ByteArray(8192);var bytes=0
                        while(true){val n=input.read(buffer);if(n<0)break;bytes+=n;require(bytes<=8*1024*1024);output.write(buffer,0,n)}
                    }
                }
                val options=BitmapFactory.Options().apply {inJustDecodeBounds=true}
                BitmapFactory.decodeFile(temp.path,options)
                require(options.outWidth in 1..30000&&options.outHeight in 1..30000);options.inJustDecodeBounds=false
                while(options.outWidth/options.inSampleSize.coerceAtLeast(1)>2048||options.outHeight/options.inSampleSize.coerceAtLeast(1)>2048)options.inSampleSize=options.inSampleSize.coerceAtLeast(1)*2
                val bitmap=BitmapFactory.decodeFile(temp.path,options)?:error("无法读取照片")
                val orientation=runCatching {android.media.ExifInterface(temp.path).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,1)}.getOrDefault(1)
                val transform=Matrix().apply {when(orientation){2->setScale(-1f,1f);3->setRotate(180f);4->setScale(1f,-1f);5->{setRotate(90f);postScale(-1f,1f)};6->setRotate(90f);7->{setRotate(270f);postScale(-1f,1f)};8->setRotate(270f)}}
                return if(transform.isIdentity)bitmap else Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,transform,true).also {bitmap.recycle()}
            } finally {temp.delete()}
        }
        internal fun keyboardAspect(prefs:AppPrefs):Float {
            val measuredWidth=prefs.number("settingsPreviewWidthPx",0);val measuredHeight=prefs.number("settingsPreviewHeightPx",0)
            val metrics=prefs.context.resources.displayMetrics
            val screenWidth=metrics.widthPixels/metrics.density;val screenHeight=metrics.heightPixels/metrics.density
            val layout=prefs.text("layout","full")
            val width=(if(layout=="floating")minOf(screenWidth,560f)else screenWidth)*(when(layout){"one-handed"->prefs.number("oneHandWidth",75);"floating"->prefs.number("floatWidth",70);else->prefs.number("keyboardWidth",100)})/100f
            val height=minOf(prefs.number("rowHeight",62)*4*(if(layout=="floating")prefs.number("floatHeight",100)else 100)/100f,maxOf(140f,screenHeight-190f))
            val keyWidth=if(measuredWidth>0&&measuredHeight>0)measuredWidth.toFloat()else width*metrics.density
            val keyHeight=if(measuredWidth>0&&measuredHeight>0)measuredHeight.toFloat()else height*metrics.density
            val topWidth=prefs.number("settingsPreviewToolbarWidthPx",keyWidth.toInt()).toFloat()
            val topHeight=prefs.number("settingsPreviewToolbarHeightPx",(42*metrics.density).toInt()).toFloat()
            val bottomWidth=prefs.number("settingsPreviewBottomWidthPx",keyWidth.toInt()).toFloat()
            val bottomHeight=prefs.number("settingsPreviewBottomHeightPx",if(prefs.text("bottomMode","system")=="accessory")(prefs.number("bottomHeight",54)*metrics.density).toInt()else 0).toFloat()
            val area=BackgroundCoverage.stacked(keyWidth,keyHeight,topWidth,topHeight,bottomWidth,bottomHeight,prefs::flag)
            return area.width/area.height.coerceAtLeast(1f)
        }
        /** Caller owns recycling; this is shared by the production settings worker and device tests. */
        internal fun saveBackground(context:Context,prefs:AppPrefs,bitmap:Bitmap){
            val target=File(context.filesDir,"keyboard-background");val staged=File(context.filesDir,"keyboard-background.new")
            staged.outputStream().use {check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))};check(staged.renameTo(target))
            fun average(bottom:Boolean):String {
                var red=0L;var green=0L;var blue=0L;var count=0
                val start=if(bottom)(bitmap.height*.8f).toInt()else 0
                for(y in start until bitmap.height step 4)for(x in 0 until bitmap.width step 4){val color=bitmap.getPixel(x,y);red+=Color.red(color);green+=Color.green(color);blue+=Color.blue(color);count++}
                return "#%02X%02X%02X".format(red/count,green/count,blue/count)
            }
            prefs.put("backgroundAverage",average(false));prefs.put("backgroundBottomAverage",average(true));prefs.put("backgroundEnabled",true);prefs.put("backgroundTextColor","auto");prefs.put("colorMode","custom");prefs.put("imageScale",100);prefs.put("imageOffsetX",50);prefs.put("imageOffsetY",50)
            prefs.put("backgroundPaletteEnabled",false);prefs.put("backgroundRevision",prefs.number("backgroundRevision",0)+1)
        }
    }
    private lateinit var crop:CropView
    private var completed=false
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        val root=LinearLayout(context).apply {orientation=LinearLayout.VERTICAL;setBackgroundColor(Color.rgb(28,31,38));setPadding(dp(20),dp(24),dp(20),dp(24))}
        root.addView(TextView(context).apply {text="裁剪键盘背景";setTextColor(Color.WHITE);textSize=22f},LinearLayout.LayoutParams(-1,dp(48)))
        root.addView(TextView(context).apply {text="拖动照片取景，双指或滑条缩放。裁剪框按所选背景覆盖范围显示。";setTextColor(Color.LTGRAY);textSize=13f},LinearLayout.LayoutParams(-1,dp(56)))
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
    private class CropView(context:Context,private val bitmap:Bitmap,aspect:Float):View(context){
        private val ratio=aspect.takeIf {it.isFinite()&&it>0f}?:1f
        // Overlay/grid drawing changes alpha. Photographs must always use an opaque paint.
        private val bitmapPaint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val frame=RectF();private var zoom=1f;private var dx=0f;private var dy=0f;private var previousX=0f;private var previousY=0f
        private val scaler=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){override fun onScale(detector:ScaleGestureDetector):Boolean{setZoom(zoom*detector.scaleFactor);return true}})
        init {contentDescription="照片裁剪区域，可拖动与双指缩放";isFocusable=true}
        override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
            val width=min(w.toFloat(),h*ratio).coerceAtLeast(1f)
            val height=min(h.toFloat(),width/ratio).coerceAtLeast(1f)
            frame.set((w-width)/2,(h-height)/2,(w+width)/2,(h+height)/2);clamp()
        }
        private fun scale()=max(frame.width()/bitmap.width,frame.height()/bitmap.height)*zoom
        private fun clamp(){val scale=scale();val x=max(0f,(bitmap.width*scale-frame.width())/2);val y=max(0f,(bitmap.height*scale-frame.height())/2);dx=dx.coerceIn(-x,x);dy=dy.coerceIn(-y,y)}
        fun setZoom(value:Float){zoom=value.coerceIn(1f,3f);clamp();invalidate()}
        override fun onDraw(canvas:Canvas){
            super.onDraw(canvas);if(frame.isEmpty)return
            val scale=scale();val left=frame.centerX()-bitmap.width*scale/2+dx;val top=frame.centerY()-bitmap.height*scale/2+dy
            canvas.drawBitmap(bitmap,null,RectF(left,top,left+bitmap.width*scale,top+bitmap.height*scale),bitmapPaint)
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
            // Preserve the actual keyboard aspect, including wide landscape keyboards,
            // while retaining the previous 1200×2400 upper allocation bounds.
            val targetWidth=min(1200f,2400f*ratio).roundToInt().coerceAtLeast(1)
            val targetHeight=(targetWidth/ratio).roundToInt().coerceIn(1,2400)
            val output=Bitmap.createBitmap(targetWidth,targetHeight,Bitmap.Config.ARGB_8888);val canvas=Canvas(output);canvas.drawColor(Color.rgb(239,241,245))
            val screenScale=scale();canvas.scale(targetWidth/frame.width(),targetHeight/frame.height())
            val left=frame.width()/2-bitmap.width*screenScale/2+dx;val top=frame.height()/2-bitmap.height*screenScale/2+dy
            canvas.drawBitmap(bitmap,null,RectF(left,top,left+bitmap.width*screenScale,top+bitmap.height*screenScale),bitmapPaint);return output
        }
    }
}
