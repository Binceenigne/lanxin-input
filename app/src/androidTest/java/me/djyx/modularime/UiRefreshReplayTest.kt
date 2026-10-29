package me.djyx.modularime

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.*
import android.graphics.Rect
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Opt-in UI replay of synthetic text in the test APK. No chat app, recorder or AI request. */
@RunWith(AndroidJUnit4::class)
class UiRefreshReplayTest {
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private val automation get()=instrumentation.uiAutomation
    private fun nodes(root:AccessibilityNodeInfo):Sequence<AccessibilityNodeInfo> = sequence {
        yield(root);for(i in 0 until root.childCount)root.getChild(i)?.let {yieldAll(nodes(it))}
    }
    private fun all():Sequence<AccessibilityNodeInfo> = sequence {
        automation.rootInActiveWindow?.let {yieldAll(nodes(it))}
        for(window in automation.windows)window.root?.let {yieldAll(nodes(it))}
    }
    private fun rect(node:AccessibilityNodeInfo)=Rect().also(node::getBoundsInScreen)
    private fun find(label:String):AccessibilityNodeInfo? = all().firstOrNull {
        it.isVisibleToUser&&!rect(it).isEmpty&&(it.text?.toString()==label||it.contentDescription?.toString()==label||it.contentDescription?.toString()?.startsWith("$label，")==true)
    }
    private fun waitFor(label:String):AccessibilityNodeInfo {
        val until=SystemClock.uptimeMillis()+15000
        while(SystemClock.uptimeMillis()<until){find(label)?.let {return it};SystemClock.sleep(100)}
        throw AssertionError("Control did not appear: $label")
    }
    private fun touch(bounds:Rect){
        val now=SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            val event=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,bounds.exactCenterX(),bounds.exactCenterY(),0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
            assertTrue(automation.injectInputEvent(event,true));event.recycle()
        }
        SystemClock.sleep(850) // Wait for the real IME window to settle, not just the View callback.
    }
    private fun tap(label:String){
        // Invoke the actual accessible control after binding. Screen coordinates can
        // be stale while Android is moving the IME window between two panel heights.
        assertTrue("Control refused click: $label",waitFor(label).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        SystemClock.sleep(850)
    }
    private fun field(){
        val until=SystemClock.uptimeMillis()+15000
        while(SystemClock.uptimeMillis()<until){
            val node=all().firstOrNull {it.isVisibleToUser&&it.packageName=="me.djyx.modularime.test"&&(it.viewIdResourceName=="android:id/edit"||it.className=="android.widget.EditText")}
            if(node!=null){touch(rect(node).apply {bottom=top+100});return};SystemClock.sleep(100)
        }
        throw AssertionError("Synthetic host editor not accessible: "+all().map {"${it.packageName}:${it.className}:${it.viewIdResourceName}"}.distinct().take(20).toList())
    }
    private fun screenshot(name:String){
        SystemClock.sleep(800)
        val image=automation.takeScreenshot()?:throw AssertionError("Screenshot unavailable")
        File(instrumentation.targetContext.cacheDir,"ui-refresh-$name.png").outputStream().use {assertTrue(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))};image.recycle()
    }
    @Test fun nativePagesAndLiveBottomControls(){
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("uiRefreshReplay")=="true")
        val context=instrumentation.targetContext;val prefs=AppPrefs(context)
        val values=linkedMapOf<String,Any>("theme" to "light","colorMode" to "light","mode" to "ZH26","rowHeight" to 64,"bottomMode" to "accessory","bottomActions" to "hide,clipboard","bottomMargin" to 16,"bottomIconSize" to 28,"bottomHeight" to 54,"toolbar" to "menu,clipboard,emoji,edit,voice,hide","animations" to true,"private" to false,"clipboardHistory" to true,"aiInputMode" to false,"aiInline" to false,"aiProofread" to false,"aiWake" to false,"aiConsent" to true,"aiApps" to "me.djyx.modularime.test","excludedApps" to "","aiScenarios" to "{\"me.djyx.modularime.test\":\"reply\"}")
        val old=values.keys.associateWith {prefs.raw.all[it]};val info=automation.serviceInfo;val flags=info.flags
        info.flags=flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        automation.serviceInfo=info
        val clipboard=context.getSystemService(ClipboardManager::class.java);var previous:ClipData?=null
        instrumentation.runOnMainSync {
            previous=clipboard.primaryClip
            values.forEach {(key,value)->when(value){is String->prefs.put(key,value);is Boolean->prefs.put(key,value);is Int->prefs.put(key,value)}}
            context.startActivity(Intent().setClassName("me.djyx.modularime.test","me.djyx.modularime.ImeHostActivity").putExtra("seed","蓝心输入法交互验收。").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        try {
            SystemClock.sleep(1200);field();waitFor("更多");screenshot("01-keyboard")
            tap("更多");tap("AI 助手");tap("回复");waitFor("截屏回复");screenshot("02-ai-menu")
            tap("返回字母键盘");tap("文字编辑");screenshot("03-editor-sectors")
            tap("返回字母键盘")
            instrumentation.runOnMainSync {clipboard.setPrimaryClip(ClipData.newPlainText("Synthetic UI fixture","周三下午一起吃饭吧").apply {addItem(ClipData.Item("稍等，我整理好发给你。"));addItem(ClipData.Item("蓝心输入法，本机剪贴板历史"))})}
            tap("剪贴板");waitFor("周三下午一起吃饭吧");screenshot("04-local-clipboard")
            tap("返回字母键盘");tap("更多")
            repeat(4){if(find("底栏调节")==null)all().firstOrNull {it.isScrollable&&it.className=="android.widget.ScrollView"}?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);SystemClock.sleep(200)}
            tap("底栏调节")
            for((label,progress) in listOf("左右边距" to 32f,"图标大小" to 14f,"底栏高度" to 26f)){
                val slider=waitFor(label)
                assertTrue(slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,Bundle().apply {putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,progress)}))
            }
            assertEquals(32,prefs.number("bottomMargin",0));assertEquals(32,prefs.number("bottomIconSize",0));assertEquals(68,prefs.number("bottomHeight",0))
            screenshot("05-bottom-toolbar")
        }finally {
            runCatching {tap("收起")}
            instrumentation.runOnMainSync {
                val edit=prefs.raw.edit();old.forEach {(key,value)->when(value){null->edit.remove(key);is String->edit.putString(key,value);is Boolean->edit.putBoolean(key,value);is Int->edit.putInt(key,value)}};check(edit.commit())
                previous?.let(clipboard::setPrimaryClip)?:clipboard.clearPrimaryClip()
            }
            val restore=automation.serviceInfo;restore.flags=flags;automation.serviceInfo=restore
        }
    }
}
