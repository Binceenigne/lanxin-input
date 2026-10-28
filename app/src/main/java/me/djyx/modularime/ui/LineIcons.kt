package me.djyx.modularime.ui
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/** Original line icons, normalized to a 24 x 24 viewport; no icon font dependency. */
object LineIcons {
    fun draw(c:Canvas,p:Paint,id:String,x:Float,y:Float,size:Float) {
        c.save();c.translate(x-size/2,y-size/2);c.scale(size/24,size/24)
        p.style=Paint.Style.STROKE;p.strokeWidth=1.7f;p.strokeCap=Paint.Cap.ROUND;p.strokeJoin=Paint.Join.ROUND
        fun line(a:Float,b:Float,d:Float,e:Float)=c.drawLine(a,b,d,e,p)
        fun path(vararg points:Float){val path=Path();path.moveTo(points[0],points[1]);for(i in 2 until points.size step 2)path.lineTo(points[i],points[i+1]);c.drawPath(path,p)}
        when(id) {
            "menu" -> for(a in listOf(3f,14f))for(b in listOf(3f,14f))c.drawRoundRect(RectF(a,b,a+7,b+7),1.7f,1.7f,p)
            "clipboard" -> {c.drawCircle(6f,18f,3f,p);c.drawCircle(18f,18f,3f,p);line(4f,3f,18f,16f);line(20f,3f,6f,16f)}
            "emoji" -> {c.drawCircle(12f,12f,10f,p);c.drawCircle(8f,9f,.5f,p);c.drawCircle(16f,9f,.5f,p);c.drawArc(RectF(6f,8f,18f,18f),20f,140f,false,p)}
            "edit" -> {line(12f,3f,12f,21f);line(8f,3f,16f,3f);line(8f,21f,16f,21f);path(5f,8f,2f,12f,5f,16f);path(19f,8f,22f,12f,19f,16f)}
            "voice" -> {c.drawRoundRect(RectF(9f,2f,15f,15f),3f,3f,p);c.drawArc(RectF(5f,4f,19f,19f),0f,180f,false,p);line(12f,19f,12f,23f)}
            "space" -> {path(2f,14f,2f,19f,22f,19f,22f,14f)}
            "hide" -> path(4f,8f,12f,16f,20f,8f)
            "backspace" -> {path(8f,5f,22f,5f,22f,19f,8f,19f,1f,12f,8f,5f);path(12f,9f,17f,15f);path(17f,9f,12f,15f)}
            "ime","language","layout" -> {c.drawCircle(12f,12f,10f,p);c.drawOval(RectF(7f,2f,17f,22f),p);line(2f,12f,22f,12f);c.drawArc(RectF(2f,4f,22f,13f),0f,180f,false,p)}
            "left" -> path(15f,4f,7f,12f,15f,20f)
            "right" -> path(9f,4f,17f,12f,9f,20f)
            "up" -> path(4f,15f,12f,7f,20f,15f)
            "down" -> path(4f,9f,12f,17f,20f,9f)
            "enter" -> {path(21f,5f,21f,15f,3f,15f);path(8f,10f,3f,15f,8f,20f)}
            "settings" -> {c.drawCircle(12f,12f,4f,p);for(i in 0..7){c.save();c.rotate(i*45f,12f,12f);path(9f,4f,10f,1f,14f,1f,15f,4f);c.restore()};c.drawCircle(12f,12f,9f,p)}
            "ink" -> {path(4f,20f,6f,13f,17f,2f,22f,7f,11f,18f,4f,20f);line(14f,5f,19f,10f)}
            "private" -> {path(3f,5f,12f,2f,21f,5f,20f,15f,12f,22f,4f,15f,3f,5f);line(12f,6f,12f,17f)}
            "ai" -> {path(12f,2f,15f,9f,22f,12f,15f,15f,12f,22f,9f,15f,2f,12f,9f,9f,12f,2f)}
            "theme" -> {c.drawCircle(12f,12f,9f,p);c.drawCircle(8f,8f,1f,p);c.drawCircle(15f,7f,1f,p);c.drawCircle(7f,14f,1f,p);c.drawCircle(15f,16f,2f,p)}
            "phrases" -> {c.drawRoundRect(RectF(2f,3f,22f,18f),3f,3f,p);path(6f,18f,6f,23f,12f,18f);line(6f,8f,18f,8f);line(6f,13f,14f,13f)}
            else -> {c.drawCircle(12f,12f,8f,p);line(8f,12f,16f,12f)}
        }
        p.style=Paint.Style.FILL;c.restore()
    }
}
