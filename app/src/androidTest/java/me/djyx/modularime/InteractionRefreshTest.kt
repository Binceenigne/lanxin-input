package me.djyx.modularime

import android.content.ContextWrapper
import android.view.*
import android.widget.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ime.CommitController
import me.djyx.modularime.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InteractionRefreshTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private fun views(view:View):List<View> = listOf(view)+(if(view is ViewGroup)(0 until view.childCount).flatMap {views(view.getChildAt(it))}else emptyList())
    private fun layout(root:KeyboardRoot){root.measure(View.MeasureSpec.makeMeasureSpec(863,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2640,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}
    private fun root(block:(KeyboardRoot,MutableList<String>)->Unit){
        val base=instrumentation.targetContext;val name="interaction-${java.util.UUID.randomUUID()}"
        instrumentation.runOnMainSync {
            val context=object:ContextWrapper(base){override fun getSharedPreferences(n:String,m:Int)=base.getSharedPreferences(name,m)}
            val prefs=AppPrefs(context);prefs.put("animations",false);prefs.put("haptic",false)
            val feedback=Feedback(context,prefs);val actions=mutableListOf<String>();val root=KeyboardRoot(context,prefs,feedback,actions::add)
            try{block(root,actions)}finally{root.dispose();feedback.close();base.deleteSharedPreferences(name)}
        }
    }
    @Test fun referenceGeometryKeepsTenPitchesHalfPitchHomeInsetAndWideSpace()=root {root,_->
        root.keyboard(InputMode.ZH26);layout(root)
        val keys=views(root.getChildAt(2)).filterIsInstance<KeyView>()
        fun key(id:String)=keys.single {it.spec.action==id}
        fun center(key:KeyView):Float {val xy=IntArray(2);key.getLocationInWindow(xy);return xy[0]+key.width/2f}
        assertEquals(10,Layouts.rows(InputMode.ZH26,false,"↵").first().size)
        val pitch=center(key("w"))-center(key("q"))
        assertEquals(.5f*pitch,center(key("a"))-center(key("q")),2f)
        assertEquals(.5f*pitch,center(key("p"))-center(key("l")),2f)
        assertEquals(8f/3,key("space").width/key("period").width.toFloat(),.04f)
        val cap=key("q").capBounds();assertEquals(74f,cap.width(),2f)
        assertEquals(.82f,cap.height()/key("q").height,.01f)
        val surface=(root.getChildAt(2) as ViewGroup).getChildAt(0)
        val rows=if(surface is GlobalInkArea)surface.getChildAt(0) as ViewGroup else surface as ViewGroup
        assertEquals(4,rows.childCount)
        for(index in 0 until rows.childCount)assertTrue(rows.getChildAt(index) is TypingRow)
    }
    @Test fun realBottomPreviewChangesGeometryWithoutReplacingItsButtons()=root {root,_->
        root.keyboard(InputMode.ZH26);root.adjustBottomToolbar();layout(root)
        assertEquals("accessory",root.prefs.text("bottomMode"));assertEquals("bottom_adjust",root.panel)
        val accessory=root.getChildAt(3) as ViewGroup;val first=accessory.getChildAt(0)
        fun drag(title:String,fraction:Float){
            val bar=views(root).filterIsInstance<SeekBar>().single {it.contentDescription==title}
            val time=android.os.SystemClock.uptimeMillis();val x=bar.paddingLeft+(bar.width-bar.paddingLeft-bar.paddingRight)*fraction
            for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP)){
                val event=MotionEvent.obtain(time,time+16,action,x,bar.height/2f,0);bar.dispatchTouchEvent(event);event.recycle()
            };layout(root)
        }
        drag("左右边距",.7f);assertTrue(root.prefs.number("bottomMargin",16)>32);assertSame(first,accessory.getChildAt(0))
        drag("图标大小",.8f);assertTrue(root.prefs.number("bottomIconSize",28)>28);assertSame(first,accessory.getChildAt(0))
        drag("底栏高度",.8f);assertTrue(accessory.height>root.dp(70));assertSame(first,accessory.getChildAt(0))
        assertEquals("bottom_adjust",root.panel);assertEquals(root.dp(root.prefs.number("bottomMargin",16)),accessory.paddingLeft)
        root.keyboard(InputMode.ZH26);layout(root);assertEquals(accessory.height,root.getChildAt(3).height)
    }
    @Test fun fourSectorTargetsAndSelectionToggleKeepOneStableEditorLayout()=root {root,actions->
        root.editPad(false);layout(root);val body=root.getChildAt(2) as ViewGroup;val layout=body.getChildAt(0)
        for(label in listOf("向上移动一行","向下移动一行","向左移动","向右移动")){
            val sector=views(root).single {it.contentDescription==label};assertTrue(sector.isClickable);assertEquals(sector.width,sector.height);sector.performClick()
        }
        assertEquals(listOf("up","down","left","right"),actions)
        views(root).filterIsInstance<TextView>().single {it.text=="选择"}.performClick();assertEquals("select",actions.last())
        root.editPad(true);assertSame(layout,body.getChildAt(0));assertEquals(1,views(root).filterIsInstance<TextView>().count {it.text=="选中"})
    }
    @Test fun aiTabsKeepOfficialIconsTextFooterAndReadyCardsStayInPlace()=root {root,actions->
        val panel=AiPanel(root,"reply",{},actions::add);layout(root)
        val header=views(root.getChildAt(1)).filterIsInstance<TextView>()
        assertEquals(listOf("回复","写作","润色","翻译"),header.map {it.text.toString()});assertTrue(header.all {it.compoundDrawables[0]!=null})
        for(label in listOf("截屏回复","默认动作","设置","停止"))assertTrue(views(root.getChildAt(2)).filterIsInstance<TextView>().single {it.text==label}.compoundDrawables.all {it==null})
        panel.prepare(1){};panel.result(0,"第一段",false)
        val card=views(root).filterIsInstance<TextView>().single {it.text=="第一段"};panel.result(0,"第一段正文",true)
        assertSame(card,views(root).filterIsInstance<TextView>().single {it.text=="第一段正文"});assertTrue(card.isEnabled)
    }
    @Test fun upDownMoveOneVisualWrappedLineAndShiftExtendsTheSelection(){
        lateinit var editor:EditText;lateinit var writer:CommitController;var before=0;var lineBefore=0
        ActivityScenario.launch(me.djyx.modularime.settings.PhraseEditorActivity::class.java).use {scenario->
            scenario.onActivity {activity->
                var selection:((Int,Int)->Unit)?=null
                editor=object:EditText(activity){override fun onSelectionChanged(start:Int,end:Int){super.onSelectionChanged(start,end);selection?.invoke(start,end)}}
                editor.inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                editor.showSoftInputOnFocus=false
                editor.setText("abcdefghij ".repeat(40));editor.textSize=20f
                val outer=FrameLayout(activity);outer.addView(editor,FrameLayout.LayoutParams((240*activity.resources.displayMetrics.density).toInt(),-1));activity.setContentView(outer);editor.requestFocus()
                // Keep actual TextView arrow/selection behavior, independent of the global
                // IMM's asynchronous served-view handoff between instrumentation activities.
                val connection=object:android.view.inputmethod.InputConnectionWrapper(editor.onCreateInputConnection(android.view.inputmethod.EditorInfo()),false){
                    override fun sendKeyEvent(event:KeyEvent)=editor.dispatchKeyEvent(event)
                }
                writer=CommitController {connection}
                selection={start,end->writer.selectionChanged(start,end)}
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity {before=editor.layout.getLineStart(3)+4;editor.setSelection(before);lineBefore=editor.layout.getLineForOffset(before);writer.move(KeyEvent.KEYCODE_DPAD_UP)}
            instrumentation.waitForIdleSync()
            scenario.onActivity {assertEquals(lineBefore-1,editor.layout.getLineForOffset(editor.selectionEnd));assertTrue(editor.selectionEnd>0);writer.move(KeyEvent.KEYCODE_DPAD_DOWN)}
            instrumentation.waitForIdleSync()
            scenario.onActivity {assertEquals(lineBefore,editor.layout.getLineForOffset(editor.selectionEnd));editor.setSelection(before);writer.selectionMode(true);writer.move(KeyEvent.KEYCODE_DPAD_UP,true)}
            instrumentation.waitForIdleSync()
            scenario.onActivity {assertEquals(before,editor.selectionStart);assertEquals(lineBefore-1,editor.layout.getLineForOffset(editor.selectionEnd));assertNotEquals(editor.selectionStart,editor.selectionEnd)}
        }
    }
}
