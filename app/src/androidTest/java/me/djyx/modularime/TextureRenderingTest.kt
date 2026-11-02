package me.djyx.modularime

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class TextureRenderingTest {
    private val i get()=InstrumentationRegistry.getInstrumentation()
    private fun keys(view:View):List<KeyView> = if(view is KeyView)listOf(view)else if(view is ViewGroup)(0 until view.childCount).flatMap {keys(view.getChildAt(it))}else emptyList()
    private fun fixture(block:(KeyboardRoot,AppPrefs,MutableList<String>)->Unit){
        val base=i.targetContext;val name="texture-render-${UUID.randomUUID()}"
        i.runOnMainSync {
            val context=object:ContextWrapper(base){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
            val prefs=AppPrefs(context);prefs.put("animations",false);prefs.put("haptic",false);prefs.put("sound",false);prefs.put("backgroundEnabled",false)
            val feedback=Feedback(context,prefs);val actions=mutableListOf<String>();val root=KeyboardRoot(context,prefs,feedback){actions+=it}
            try{block(root,prefs,actions)}finally{root.dispose();feedback.close();base.deleteSharedPreferences(name)}
        }
    }
    private fun layout(root:KeyboardRoot,width:Int=1080){repeat(2){root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}}
    private fun image(view:View,background:Int):Bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also {it.eraseColor(background);view.draw(Canvas(it))}
    private fun pixels(bitmap:Bitmap)=IntArray(bitmap.width*bitmap.height).also {bitmap.getPixels(it,0,bitmap.width,0,0,bitmap.width,bitmap.height)}
    private fun save(bitmap:Bitmap,name:String){val folder=File(i.targetContext.filesDir,"trigger-flat").apply {mkdirs()};File(folder,"$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}}
    private fun touch(key:KeyView,action:Int){val time=SystemClock.uptimeMillis();val event=MotionEvent.obtain(time,time,action,key.width/2f,key.height/2f,0);try{key.dispatchTouchEvent(event)}finally{event.recycle()}}

    @Test fun triggerBecomesInsetWithoutMovingTheGlyphOrTouchTargetAndRestoresItsRaisedFace()=fixture {root,prefs,actions->
        prefs.put("texture","trigger");root.keyboard(InputMode.ZH26);layout(root)
        val q=keys(root.keyboardContentView).single {it.spec.action=="q"};val bounds=q.surfaceBounds();val pitch=listOf(q.left,q.top,q.width,q.height)
        val rest=image(q,root.theme.canvas.toInt());val fullRest=image(root,root.theme.canvas.toInt());save(fullRest,"trigger-light");fullRest.recycle()
        touch(q,MotionEvent.ACTION_DOWN)
        val pressed=image(q,root.theme.canvas.toInt());assertFalse(pixels(rest).contentEquals(pixels(pressed)))
        assertEquals(1f,q.scaleX,0f);assertEquals(1f,q.scaleY,0f);assertEquals(bounds,q.surfaceBounds());assertEquals(pitch,listOf(q.left,q.top,q.width,q.height))
        val full=image(root,root.theme.canvas.toInt());save(full,"trigger-pressed");full.recycle()
        touch(q,MotionEvent.ACTION_UP);assertEquals(listOf("q"),actions)
        val restored=image(q,root.theme.canvas.toInt());assertArrayEquals(pixels(rest),pixels(restored));rest.recycle();pressed.recycle();restored.recycle()
    }
    @Test fun flatUsesSolidRoleColorsWithoutDrawingAnEdgeOrShadowAndKeepsPressedGeometry()=fixture {root,prefs,actions->
        prefs.put("texture","flat");root.keyboard(InputMode.ZH26);layout(root)
        val all=keys(root.keyboardContentView)
        for((action,function,accept) in listOf(Triple("q",false,false),Triple("backspace",true,false),Triple("enter",true,true))){
            val key=all.single {it.spec.action==action};val rect=key.surfaceBounds();val color=TextureKeyColors.resolve(KeyboardTexture.FLAT,root.theme,function,accept,false)
            val bitmap=image(key,root.theme.canvas.toInt());val x=rect.centerX().toInt();val y=(rect.top+2).toInt()
            assertEquals(color.face.toInt(),bitmap.getPixel(x,y));assertEquals(color.face.toInt(),bitmap.getPixel((rect.left+2).toInt(),rect.centerY().toInt()))
            assertEquals(root.theme.canvas.toInt(),bitmap.getPixel(0,key.height/2));bitmap.recycle()
            touch(key,MotionEvent.ACTION_DOWN);assertEquals(rect,key.surfaceBounds());assertEquals(1f,key.scaleX,0f)
            val down=image(key,root.theme.canvas.toInt());assertEquals(color.pressedFace.toInt(),down.getPixel(x,y));down.recycle();touch(key,MotionEvent.ACTION_CANCEL)
        }
        assertTrue(actions.isEmpty());val full=image(root,root.theme.canvas.toInt());save(full,"flat-light");full.recycle()
        root.keyboard(InputMode.EN26,true);layout(root);val shift=keys(root.keyboardContentView).single {it.spec.action=="shift"};assertTrue(shift.isSelected)
        val selected=image(shift,root.theme.canvas.toInt());val r=shift.surfaceBounds();assertEquals(TextureKeyColors.baseFace(root.theme,true,false).toInt(),selected.getPixel(r.centerX().toInt(),(r.top+2).toInt()));selected.recycle()
    }
    @Test fun newTexturesKeepAllModesAndPaletteChangesAndWarmRenderingUsesABoundedAtlas()=fixture {root,prefs,_->
        val metrics=JSONObject()
        for(texture in listOf("trigger","flat")){
            prefs.put("texture",texture)
            for(theme in listOf("porcelain","ink")){
                prefs.put("theme",theme);root.refreshTheme();root.keyboard(InputMode.EN26);layout(root)
                assertTrue(keys(root.keyboardContentView).any {it.spec.action=="q"});assertEquals(root.dp(42),root.candidateContentView.height)
                val full=image(root,root.theme.canvas.toInt());save(full,"$texture-$theme");full.recycle()
            }
            prefs.put("theme","porcelain");root.refreshTheme();root.keyboard(InputMode.ZH26);layout(root)
            val key=keys(root.keyboardContentView).single {it.spec.action=="q"};val bitmap=Bitmap.createBitmap(key.width,key.height,Bitmap.Config.ARGB_8888);val canvas=Canvas(bitmap)
            repeat(8){key.draw(canvas)}
            val bytes=TriggerSurface.cachedBytes()
            val times=(0 until 96).map {val start=SystemClock.elapsedRealtimeNanos();key.draw(canvas);(SystemClock.elapsedRealtimeNanos()-start)/1e6}.sorted()
            assertEquals(bytes,TriggerSurface.cachedBytes());assertTrue(TriggerSurface.cachedBytes()<=6*1024*1024)
            metrics.put(texture,JSONObject().put("samples",96).put("p50Ms",times[47]).put("p95Ms",times[91]).put("maxMs",times.last()).put("atlasBytes",TriggerSurface.cachedBytes()));bitmap.recycle()
            for(mode in listOf(InputMode.ZH26,InputMode.ZH9,InputMode.EN26,InputMode.NUMBERS)){
                root.keyboard(mode);layout(root);assertTrue(keys(root.keyboardContentView).isNotEmpty())
            }
        }
        val folder=File(i.targetContext.filesDir,"trigger-flat").apply {mkdirs()};File(folder,"render-metrics.json").writeText(metrics.put("scope","Warm single-key software draw, not physical screen timing or decode latency").toString(2))
    }
}
