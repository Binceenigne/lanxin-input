package me.djyx.modularime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.core.KeyboardTexture
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.settings.BackgroundCropDialog
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.KeyboardRoot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

/** Pixel regression on a white host surface: no sample candidates or recognizer output. */
@RunWith(AndroidJUnit4::class)
class SpacingBackdropTest {
    private val inst get()=InstrumentationRegistry.getInstrumentation()
    private fun <T> main(block:()->T):T {val result=AtomicReference<T>();inst.runOnMainSync {result.set(block())};return result.get()}
    private fun layout(root:KeyboardRoot){repeat(2){root.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}}
    private fun draw(root:KeyboardRoot)=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888).also {it.eraseColor(Color.WHITE);root.draw(Canvas(it))}
    private fun fixture(block:(AppPrefs,KeyboardRoot)->Unit){
        val context=ResourceTestFixtures.isolatedContext("spacing-backdrop");lateinit var feedback:Feedback;lateinit var root:KeyboardRoot
        val prefs=AppPrefs(context)
        try {
            main {prefs.raw.edit().putBoolean("animations",false).putBoolean("haptic",false).putBoolean("sound",false).putBoolean("backgroundEnabled",false).putString("colorMode","custom").putInt("keyGapHorizontalDp",0).putInt("keyGapVerticalDp",0).commit();feedback=Feedback(context,prefs);root=KeyboardRoot(context,prefs,feedback){}}
            block(prefs,root)
        }finally{main {root.dispose();feedback.close()};context.cleanup()}
    }
    @Test fun compactSidesMatchTheKeyboardCanvasAndLeaveOutsideProfilesTransparent()=fixture {prefs,root->main {
        for(profile in listOf("full","one-handed","floating"))for(texture in KeyboardTexture.entries)for(theme in listOf("porcelain","ink")){
            prefs.put("layout",profile);prefs.put("texture",texture.id);prefs.put("theme",theme);root.refreshTheme();root.keyboard(InputMode.ZH26);layout(root)
            val body=root.keyboardContentView;val reference=root.candidateContentView
            assertTrue(body.left>reference.left);assertTrue(body.right<reference.right)
            val image=draw(root);val y=body.top+body.height/2
            try {
                assertEquals("$profile/$texture/$theme left",root.theme.canvas.toInt(),image.getPixel(reference.left+1,y))
                assertEquals("$profile/$texture/$theme right",root.theme.canvas.toInt(),image.getPixel(reference.right-2,y))
                assertTrue(root.touchRegion().contains(reference.left+1,y));assertTrue(root.touchRegion().contains(reference.right-2,y))
                if(reference.left>2)assertEquals("Outside the keyboard must remain transparent",Color.WHITE,image.getPixel(reference.left-2,y))
                if(reference.right<root.width-2)assertEquals(Color.WHITE,image.getPixel(reference.right+1,y))
            }finally{image.recycle()}
        }
    }}
    @Test fun compactPhotoSidesContinueTheImageAndTurnOffWithKeyboardCoverage()=fixture {prefs,root->
        val source=Bitmap.createBitmap(600,600,Bitmap.Config.ARGB_8888)
        for(y in 0 until 600)for(x in 0 until 600)source.setPixel(x,y,Color.rgb(40,30+y/3,180))
        try {main {BackgroundCropDialog.saveBackground(prefs.context,prefs,source)}}finally{source.recycle()}
        for(texture in listOf("jelly","glass","flat")){
            main {
                prefs.raw.edit().putString("layout","one-handed").putString("texture",texture).putInt("imageOpacity",100)
                    .putBoolean("backgroundKeyboard",true).putBoolean("backgroundToolbar",true).putBoolean("backgroundBottomBar",true).commit()
                root.refreshTheme();root.keyboard(InputMode.EN26);layout(root)
            }
            val end=SystemClock.uptimeMillis()+8000
            while(SystemClock.uptimeMillis()<end&&!main {root.candidateContentView.background is android.graphics.drawable.LayerDrawable})SystemClock.sleep(10)
            main {
                assertTrue("The real decoded image was never bound",root.candidateContentView.background is android.graphics.drawable.LayerDrawable)
                layout(root);val body=root.keyboardContentView;val reference=root.candidateContentView;val y=body.top+body.height/2
                val image=draw(root)
                try {
                    for((outer,inner) in listOf(reference.left+1 to body.left+1,reference.right-2 to body.right-2)){
                        val actual=image.getPixel(outer,y);val expected=image.getPixel(inner,y)
                        assertEquals(255,Color.alpha(actual));assertEquals(40.0,Color.red(actual).toDouble(),2.0)
                        assertEquals(Color.green(expected).toDouble(),Color.green(actual).toDouble(),2.0)
                        assertEquals(180.0,Color.blue(actual).toDouble(),2.0)
                    }
                }finally{image.recycle()}
                assertEquals(reference.width,root.backgroundMeasurements().getValue("settingsPreviewWidthPx"))
                prefs.put("backgroundKeyboard",false);root.refreshTheme();layout(root)
                val plain=draw(root)
                try {assertEquals(root.theme.canvas.toInt(),plain.getPixel(reference.left+1,y));assertEquals(root.theme.canvas.toInt(),plain.getPixel(reference.right-2,y))}finally{plain.recycle()}
            }
        }
    }
}
