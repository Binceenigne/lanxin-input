package me.djyx.modularime.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.LruCache
import me.djyx.modularime.core.ThemeContrast
import kotlin.math.ceil

/** Shared paint-only atlas: blur is rasterized once per geometry/palette/state, not per frame. */
internal object TriggerSurface {
    private data class Key(val width:Int,val height:Int,val left:Float,val top:Float,val right:Float,val bottom:Float,
        val radius:Float,val density:Float,val face:Long,val canvas:Long,val dark:Boolean,val inset:Boolean)
    private data class Surface(val image:Bitmap,val padding:Int)
    private const val LIMIT_KIB=6*1024
    private val cache=object:LruCache<Key,Surface>(LIMIT_KIB){override fun sizeOf(key:Key,value:Surface)=(value.image.allocationByteCount+1023)/1024}
    private val bitmapPaint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    internal fun cachedBytes()=cache.size()*1024
    private fun shadow(color:Long,alpha:Int)=(color.toInt() and 0xffffff) or (alpha shl 24)
    private fun padding(density:Float)=ceil(density*7.7f).toInt()
    @Synchronized private fun bitmap(key:Key):Surface {
        cache.get(key)?.let {return it}
        val padding=padding(key.density)
        val image=Bitmap.createBitmap(key.width+padding*2,key.height+padding*2,Bitmap.Config.ARGB_8888)
        val c=Canvas(image).apply {translate(padding.toFloat(),padding.toFloat())};val paint=Paint(Paint.ANTI_ALIAS_FLAG);val rect=RectF(key.left,key.top,key.right,key.bottom)
        val blur=key.density*3.0f;val offset=key.density*1.7f
        val dark=shadow(ThemeContrast.mix(key.canvas,0xff000000,.65f),if(key.dark)165 else 105)
        val light=shadow(ThemeContrast.mix(key.canvas,0xffffffff,if(key.dark).24f else .88f),if(key.dark)135 else 235)
        paint.color=key.face.toInt()
        if(!key.inset){
            paint.setShadowLayer(blur,offset,offset,dark);c.drawRoundRect(rect,key.radius,key.radius,paint)
            paint.setShadowLayer(blur,-offset,-offset,light);c.drawRoundRect(rect,key.radius,key.radius,paint)
            paint.clearShadowLayer();c.drawRoundRect(rect,key.radius,key.radius,paint)
        }else {
            c.drawRoundRect(rect,key.radius,key.radius,paint)
            val inside=Path().apply {addRoundRect(rect,key.radius,key.radius,Path.Direction.CW)}
            val outside=Path().apply {
                fillType=Path.FillType.EVEN_ODD
                addRect(-blur*4,-blur*4,key.width+blur*4,key.height+blur*4,Path.Direction.CW)
                addRoundRect(rect,key.radius,key.radius,Path.Direction.CW)
            }
            c.save();c.clipPath(inside)
            paint.color=Color.BLACK;paint.setShadowLayer(blur,offset,offset,dark);c.drawPath(outside,paint)
            paint.color=Color.WHITE;paint.setShadowLayer(blur,-offset,-offset,light);c.drawPath(outside,paint)
            paint.clearShadowLayer();c.restore()
        }
        return Surface(image,padding).also {cache.put(key,it)}
    }
    fun draw(canvas:Canvas,rect:RectF,width:Float,height:Float,radius:Float,density:Float,face:Long,background:Long,dark:Boolean,pressed:Float,paint:Paint){
        val w=ceil(width).toInt().coerceAtLeast(1);val h=ceil(height).toInt().coerceAtLeast(1)
        paint.color=face.toInt();paint.style=Paint.Style.FILL;canvas.drawRoundRect(rect,radius,radius,paint)
        // Deliberately oversized user caps must not create an unbounded shadow bitmap.
        val padding=padding(density)
        if((w+padding*2).toLong()*(h+padding*2)>1_048_576L)return
        val key=Key(w,h,rect.left,rect.top,rect.right,rect.bottom,radius,density,face,background,dark,false)
        val amount=pressed.coerceIn(0f,1f)
        if(amount<1f){val surface=bitmap(key);bitmapPaint.alpha=((1f-amount)*255).toInt();canvas.drawBitmap(surface.image,-surface.padding.toFloat(),-surface.padding.toFloat(),bitmapPaint)}
        if(amount>0f){val surface=bitmap(key.copy(inset=true));bitmapPaint.alpha=(amount*255).toInt();canvas.drawBitmap(surface.image,-surface.padding.toFloat(),-surface.padding.toFloat(),bitmapPaint)}
        bitmapPaint.alpha=255
    }
}
