package me.djyx.modularime
import android.graphics.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.djyx.modularime.ui.LucideIcons
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LucideDrawingTest {
    @Test fun relativeSvgPathsKeepTheirOwnOrigins(){
        val bitmap=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.BLACK}
        LucideIcons.draw(InstrumentationRegistry.getInstrumentation().targetContext,Canvas(bitmap),paint,"hide",24f,24f,24f)
        val bounds=Rect(48,48,0,0)
        for(y in 0..47)for(x in 0..47)if(Color.alpha(bitmap.getPixel(x,y))>0){bounds.left=minOf(bounds.left,x);bounds.top=minOf(bounds.top,y);bounds.right=maxOf(bounds.right,x+1);bounds.bottom=maxOf(bounds.bottom,y+1)}
        assertTrue("Chevron lost relative line segments",bounds.width()>bounds.height())
        assertTrue(bounds.left>=15 && bounds.right<=33)
        bitmap.recycle()
    }
}
