package me.djyx.modularime.ui

import android.graphics.*
import android.graphics.drawable.Drawable
import me.djyx.modularime.core.KeyboardTexture
import me.djyx.modularime.core.BackgroundCoverage
import java.io.File

/** Decode and frost once off-thread. Neither a key press nor a frame runs a blur. */
internal data class KeyboardBackground(val bitmap:Bitmap,val frost:Bitmap,val average:Long,val bottomAverage:Long) {
    companion object {
        fun load(file:File,targetWidth:Int,targetHeight:Int):KeyboardBackground? = runCatching {
            val bounds=BitmapFactory.Options().apply {inJustDecodeBounds=true}
            BitmapFactory.decodeFile(file.path,bounds)
            require(bounds.outWidth>0&&bounds.outHeight>0)
            val options=BitmapFactory.Options().apply {
                var sample=1
                val maxWidth=targetWidth.coerceIn(320,1600);val maxHeight=targetHeight.coerceIn(240,1000)
                while(bounds.outWidth/sample>maxWidth*2 || bounds.outHeight/sample>maxHeight*2)sample*=2
                inSampleSize=sample;inPreferredConfig=Bitmap.Config.ARGB_8888
            }
            val decoded=BitmapFactory.decodeFile(file.path,options)?:return null
            val ratio=minOf(1f,1600f/decoded.width,1000f/decoded.height)
            val bitmap=if(ratio<1f)Bitmap.createScaledBitmap(decoded,maxOf(1,(decoded.width*ratio).toInt()),maxOf(1,(decoded.height*ratio).toInt()),true).also {decoded.recycle()}else decoded
            val thumb=Bitmap.createScaledBitmap(bitmap,48,48,true)
            val pixels=IntArray(48*48);thumb.getPixels(pixels,0,48,0,0,48,48);thumb.recycle()
            fun average(start:Int):Long {
                var red=0L;var green=0L;var blue=0L;val count=pixels.size-start
                for(i in start until pixels.size){val pixel=pixels[i];red+=Color.red(pixel);green+=Color.green(pixel);blue+=Color.blue(pixel)}
                return Color.rgb((red/count).toInt(),(green/count).toInt(),(blue/count).toInt()).toLong() and 0xffffffffL
            }
            val frost=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888)
            // A bounded 5×5 convolution on a 48×48 thumbnail creates one shared frosted plate.
            val blurred=IntArray(pixels.size)
            for(y in 0 until 48)for(x in 0 until 48){
                var r=0;var g=0;var b=0
                for(dy in -2..2)for(dx in -2..2){val color=pixels[(y+dy).coerceIn(0,47)*48+(x+dx).coerceIn(0,47)];r+=Color.red(color);g+=Color.green(color);b+=Color.blue(color)}
                blurred[y*48+x]=Color.rgb(r/25,g/25,b/25)
            }
            frost.setPixels(blurred,0,48,0,0,48,48)
            KeyboardBackground(bitmap,frost,average(0),average(40*48))
        }.getOrNull()
    }
}

/** Sharp photograph plus one cached, clipped frost layer behind Glass key caps. */
internal class KeyboardImageDrawable(private val image:KeyboardBackground,private val opacity:Int,
                                     private val scale:Int,
                                     private val texture:KeyboardTexture,private val viewport:(()->RectF)?=null,
                                     private val clip:(()->RectF)?=null,private val caps:()->List<RectF>):Drawable() {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val source=Rect(0,0,image.bitmap.width,image.bitmap.height)
    private val destination=RectF()
    private val path=Path()
    private var pathWidth=-1;private var pathHeight=-1
    override fun draw(canvas:Canvas){
        if(bounds.isEmpty)return
        val area=viewport?.invoke()?:RectF(bounds)
        if(area.isEmpty)return
        val fill=BackgroundCoverage.fill(image.bitmap.width,image.bitmap.height,BackgroundCoverage.Box(area.left,area.top,area.right,area.bottom),scale)
        destination.set(fill.left,fill.top,fill.right,fill.bottom)
        val saved=canvas.save();canvas.clipRect(bounds);paint.alpha=opacity.coerceIn(0,100)*255/100
        clip?.invoke()?.let {canvas.clipRect(it)}
        canvas.drawBitmap(image.bitmap,source,destination,paint)
        if(texture==KeyboardTexture.GLASS){
            if(pathWidth!=bounds.width()||pathHeight!=bounds.height()){
                pathWidth=bounds.width();pathHeight=bounds.height();path.rewind()
                caps().forEach {path.addRoundRect(it,texture.radiusDp*resourcesDensity,texture.radiusDp*resourcesDensity,Path.Direction.CW)}
            }
            if(!path.isEmpty){canvas.clipPath(path);paint.alpha=opacity.coerceIn(0,100)*150/100;canvas.drawBitmap(image.frost,null,destination,paint)}
        }
        canvas.restoreToCount(saved)
    }
    var resourcesDensity=1f
    override fun setAlpha(alpha:Int){}
    override fun setColorFilter(filter:ColorFilter?){paint.colorFilter=filter}
    @Deprecated("Deprecated in Java")override fun getOpacity()=PixelFormat.TRANSLUCENT
}
