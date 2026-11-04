package me.djyx.modularime

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.InputMode
import me.djyx.modularime.core.ThemeContrast
import me.djyx.modularime.core.ThemeTokens
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.settings.BackgroundCropDialog
import me.djyx.modularime.settings.PhraseEditorActivity
import me.djyx.modularime.ui.Feedback
import me.djyx.modularime.ui.KeyboardRoot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/** Generated local pixels only. Uses the real crop dialog, settings IO helpers and native backdrop.
 * Does not launch settings onboarding, fetch a resource, read a user photo, or invoke a recorder. */
@RunWith(AndroidJUnit4::class)
class BackgroundCropFlowTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private val red=Color.rgb(196,32,32)
    private val blue=Color.rgb(32,64,196)
    private val green=Color.rgb(80,176,112)
    private fun <T> main(block:()->T):T {val value=AtomicReference<T>();instrumentation.runOnMainSync {value.set(block())};return value.get()}
    private fun waitFor(label:String,condition:()->Boolean){
        val until=SystemClock.uptimeMillis()+15000
        while(SystemClock.uptimeMillis()<until){if(main(condition))return;SystemClock.sleep(20)}
        fail(label)
    }
    private fun views(view:View):List<View> = listOf(view)+(if(view is ViewGroup)(0 until view.childCount).flatMap {views(view.getChildAt(it))}else emptyList())
    private fun layout(root:KeyboardRoot){
        val metrics=root.resources.displayMetrics
        root.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(metrics.heightPixels,View.MeasureSpec.AT_MOST))
        root.layout(0,0,root.measuredWidth,root.measuredHeight)
    }
    private fun bounded(bitmap:Bitmap){assertTrue(bitmap.width in 1..1200);assertTrue(bitmap.height in 1..2400);assertTrue(bitmap.allocationByteCount<=1200*2400*4)}
    private fun closeColor(expected:Int,actual:Int,tolerance:Int=12){
        assertEquals(Color.red(expected).toDouble(),Color.red(actual).toDouble(),tolerance.toDouble())
        assertEquals(Color.green(expected).toDouble(),Color.green(actual).toDouble(),tolerance.toDouble())
        assertEquals(Color.blue(expected).toDouble(),Color.blue(actual).toDouble(),tolerance.toDouble())
    }
    private fun crop(scenario:ActivityScenario<PhraseEditorActivity>,source:Bitmap,prefs:AppPrefs):Bitmap {
        val result=AtomicReference<Bitmap>();lateinit var dialog:BackgroundCropDialog
        scenario.onActivity {activity->
            dialog=BackgroundCropDialog(activity,source,BackgroundCropDialog.keyboardAspect(prefs),{result.set(it)},{})
            dialog.show()
        }
        try {
            waitFor("Real crop view was not laid out"){
                views(dialog.window!!.decorView).any {it.contentDescription=="照片裁剪区域，可拖动与双指缩放"&&it.width>0&&it.height>0}
            }
            scenario.onActivity {
                val save=views(dialog.window!!.decorView).filterIsInstance<Button>().single {it.text.toString()=="保存并应用"}
                assertTrue(save.performClick())
            }
            return result.get()?:throw AssertionError("Real crop save did not produce an image")
        } finally {scenario.onActivity {if(dialog.isShowing)dialog.dismiss()}}
    }
    @Test fun realCropHonorsMeasuredAspectExifFallbackGeometryAndBoundedNativeRendering(){
        val isolated=ResourceTestFixtures.isolatedContext("background-crop")
        val context=isolated;val prefs=AppPrefs(context)
        main {prefs.raw.edit().putBoolean("animations",false).putBoolean("haptic",false).putBoolean("sound",false).putBoolean("backgroundEnabled",false).putString("texture","jelly").putInt("imageOpacity",100).putInt("rowHeight",40).putString("layout","floating").putInt("floatWidth",70).putInt("floatHeight",100).commit()}
        lateinit var feedback:Feedback;lateinit var root:KeyboardRoot
        main {feedback=Feedback(context,prefs);root=KeyboardRoot(context,prefs,feedback){};root.setFloatingViewportHeight(context.resources.displayMetrics.heightPixels)}
        try {
            ActivityScenario.launch(PhraseEditorActivity::class.java).use {scenario->
                // A synthetic landscape JPEG becomes red above blue after EXIF's 90° rotation.
                val sourceFile=File(context.cacheDir,"generated-exif.jpg")
                val source=Bitmap.createBitmap(4096,1024,Bitmap.Config.ARGB_8888)
                Canvas(source).apply {drawColor(blue);drawRect(0f,0f,2048f,1024f,Paint().apply {color=red})}
                sourceFile.outputStream().use {assertTrue(source.compress(Bitmap.CompressFormat.JPEG,100,it))};source.recycle()
                ExifInterface(sourceFile.path).apply {setAttribute(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_ROTATE_90.toString());saveAttributes()}
                val decoded=BackgroundCropDialog.decodeSource(context,Uri.fromFile(sourceFile))
                assertEquals(512,decoded.width);assertEquals(2048,decoded.height)
                assertTrue(context.cacheDir.listFiles().orEmpty().none {it.name.startsWith("keyboard-crop-source-")})
                closeColor(red,decoded.getPixel(decoded.width/2,decoded.height/4));closeColor(blue,decoded.getPixel(decoded.width/2,decoded.height*3/4))
                // The measured 8:1 keyboard must win over the deliberately different floating fallback.
                main {prefs.put("settingsPreviewWidthPx",2400);prefs.put("settingsPreviewHeightPx",300)}
                val cropped=crop(scenario,decoded,prefs)
                try {
                    bounded(cropped);assertEquals(1200,cropped.width);assertEquals(150,cropped.height)
                    closeColor(red,cropped.getPixel(600,30));closeColor(blue,cropped.getPixel(600,120))
                    BackgroundCropDialog.saveBackground(context,prefs,cropped)
                } finally {cropped.recycle()}
                val saved=BitmapFactory.decodeFile(File(context.filesDir,"keyboard-background").path)?:throw AssertionError("Saved PNG did not decode")
                try {assertEquals(1200,saved.width);assertEquals(150,saved.height);closeColor(red,saved.getPixel(600,30));closeColor(blue,saved.getPixel(600,120))}finally{saved.recycle()}
                assertTrue(prefs.hasBackground());assertEquals("custom",prefs.text("colorMode"));assertFalse(prefs.flag("backgroundPaletteEnabled"))
                closeColor(Color.rgb(114,48,114),ThemeTokens.color(prefs.text("backgroundAverage"))!!.toInt())
                closeColor(blue,prefs.bottomBarColor())
                val theme=prefs.theme();assertTrue(theme.label in setOf(Color.BLACK.toLong() and 0xffffffffL,Color.WHITE.toLong() and 0xffffffffL));assertTrue(ThemeContrast.ratio(theme.label,theme.canvas)>=4.5)
                val imageFile=File(context.filesDir,"keyboard-background")
                // Valid PNG permits trailing bytes. Reserve room so a second real image can
                // reproduce the first file's exact size and mtime while changing its pixels.
                imageFile.appendBytes(ByteArray(4096))
                main {root.refreshTheme();root.keyboard(InputMode.EN26);layout(root)}
                waitFor("Native background worker did not bind the saved crop"){
                    val body=root.getChildAt(2) as ViewGroup;body.childCount>0&&body.getChildAt(0).background!=null
                }
                main {
                    val body=root.getChildAt(2);val rendered=Bitmap.createBitmap(body.width,body.height,Bitmap.Config.ARGB_8888)
                    try {body.draw(Canvas(rendered));closeColor(red,rendered.getPixel(1,body.height/8));closeColor(blue,rendered.getPixel(1,body.height*7/8));closeColor(blue,prefs.bottomBarColor())}finally{rendered.recycle()}
                }
                val originalSize=imageFile.length();val originalTime=imageFile.lastModified()
                val firstImage=BitmapFactory.decodeFile(imageFile.path)!!
                val flipped=Bitmap.createBitmap(firstImage,0,0,firstImage.width,firstImage.height,android.graphics.Matrix().apply {setScale(1f,-1f)},false)
                try {imageFile.outputStream().use {assertTrue(flipped.compress(Bitmap.CompressFormat.PNG,100,it))}}finally{flipped.recycle();firstImage.recycle()}
                assertTrue(imageFile.length()<=originalSize)
                java.io.RandomAccessFile(imageFile,"rw").use {it.setLength(originalSize)}
                assertTrue(imageFile.setLastModified(originalTime))
                assertEquals(originalSize,imageFile.length());assertEquals(originalTime,imageFile.lastModified())
                // Mirror the service's public appearance-notification sequence, including
                // rebinding the typing canvas which owns the asynchronous background.
                main {prefs.put("backgroundRevision",prefs.number("backgroundRevision",0)+1);root.refreshTheme();root.keyboard(InputMode.EN26);layout(root)}
                waitFor("Explicit image revision reused a stale same-size/same-mtime background"){
                    val body=root.getChildAt(2);val pixel=Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888)
                    try {
                        val canvas=Canvas(pixel);canvas.translate(-1f,-(body.height/8).toFloat());body.draw(canvas)
                        val color=pixel.getPixel(0,0)
                        kotlin.math.abs(Color.blue(color)-Color.blue(blue))<=12&&kotlin.math.abs(Color.red(color)-Color.red(blue))<=12
                    } finally {pixel.recycle()}
                }
                // No preview measurement: compare fallback cropping to the actual measured native body,
                // rather than repeating the settings formula in the test.
                main {prefs.raw.edit().remove("settingsPreviewWidthPx").remove("settingsPreviewHeightPx").apply();prefs.put("backgroundEnabled",false)}
                for(mode in listOf("floating","one-handed")){
                    val bodyRatio=main {
                        prefs.put("layout",mode);prefs.put("oneHandWidth",65);root.keyboard(InputMode.EN26);layout(root)
                        val body=root.getChildAt(2)
                        assertTrue(body.width>0&&body.height>0)
                        body.width.toFloat()/body.height
                    }
                    val uniform=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888).apply {eraseColor(green)}
                    val fallback=crop(scenario,uniform,prefs)
                    try {
                        bounded(fallback)
                        // Each integral output axis may round by half a pixel, including wide tablets.
                        assertTrue("Crop diverged from the actual native body",kotlin.math.abs(fallback.width-bodyRatio*fallback.height)<=.51f*(1f+bodyRatio))
                        closeColor(green,fallback.getPixel(fallback.width/2,fallback.height/2),0)
                    }finally{fallback.recycle()}
                }
                // A positive aspect smaller than one representable output column stays finite and bounded.
                main {prefs.put("settingsPreviewWidthPx",1);prefs.put("settingsPreviewHeightPx",1_000_000)}
                val narrow=crop(scenario,Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888).apply {eraseColor(green)},prefs)
                try {bounded(narrow);assertEquals(1,narrow.width);assertEquals(2400,narrow.height);closeColor(green,narrow.getPixel(0,1200),0)}finally{narrow.recycle()}
            }
        } finally {main {root.dispose();feedback.close()};ResourceTestFixtures.cleanup(isolated)}
    }
    @Test fun selectedBackgroundAreasShareOneContinuousPhotoAndTheNextCropAspect(){
        val context=ResourceTestFixtures.isolatedContext("background-coverage");val prefs=AppPrefs(context)
        lateinit var root:KeyboardRoot;lateinit var feedback:Feedback
        main {
            prefs.raw.edit().putBoolean("animations",false).putBoolean("haptic",false).putBoolean("sound",false)
                .putString("texture","flat").putString("bottomMode","accessory").putInt("imageOpacity",100)
                .putBoolean("backgroundKeyboard",true).putBoolean("backgroundToolbar",true).putBoolean("backgroundBottomBar",true).apply()
            feedback=Feedback(context,prefs);root=KeyboardRoot(context,prefs,feedback){};root.keyboard(InputMode.EN26);layout(root)
        }
        try{
            val image=Bitmap.createBitmap(600,600,Bitmap.Config.ARGB_8888)
            for(y in 0 until 600){val value=y*255/599;for(x in 0 until 600)image.setPixel(x,y,Color.rgb(value,value,value))}
            try{BackgroundCropDialog.saveBackground(context,prefs,image)}finally{image.recycle()}
            main {root.refreshTheme();root.keyboard(InputMode.EN26);layout(root)}
            waitFor("Shared image surfaces did not bind"){root.candidateContentView.background is android.graphics.drawable.LayerDrawable}
            main {
                layout(root)
                val body=root.getChildAt(2) as ViewGroup;val row=views(body).first {it.background is me.djyx.modularime.ui.KeyboardImageDrawable};val top=root.candidateContentView;val bottom=root.getChildAt(3)
                val total=bottom.bottom-top.top;val scale=maxOf(root.width/600f,total/600f);val offset=(total-600*scale)/2
                val samples=mutableListOf<Int>()
                for(view in listOf(top,row,bottom)){
                    val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
                    try{
                        view.background.setBounds(0,0,view.width,view.height);view.background.draw(Canvas(bitmap))
                        val y=view.height/2;val origin=if(view===row)body.top+row.top else view.top
                        val expected=(((origin-top.top+y-offset)/scale)*255/599).toInt().coerceIn(0,255)
                        val value=Color.red(bitmap.getPixel(view.width/2,y));assertEquals(expected.toDouble(),value.toDouble(),3.0);samples+=value
                    }finally{bitmap.recycle()}
                }
                assertTrue(samples[0]<samples[1]&&samples[1]<samples[2])
                prefs.raw.edit().putInt("settingsPreviewWidthPx",600).putInt("settingsPreviewHeightPx",100)
                    .putInt("settingsPreviewToolbarWidthPx",600).putInt("settingsPreviewToolbarHeightPx",30)
                    .putInt("settingsPreviewBottomWidthPx",600).putInt("settingsPreviewBottomHeightPx",20).apply()
                assertEquals(4f,BackgroundCropDialog.keyboardAspect(prefs),.001f)
                prefs.put("backgroundToolbar",false);prefs.put("backgroundBottomBar",false)
                assertEquals(6f,BackgroundCropDialog.keyboardAspect(prefs),.001f)
            }
        }finally{main{root.dispose();feedback.close()};context.cleanup()}
    }

}
