package me.djyx.modularime

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Explicit synthetic test-device probe. Never registered in the production application. */
@RunWith(AndroidJUnit4::class)
class PinyinAuditProbeTest {
    @Test fun inspectSyntheticKeyboardWindows(){
        val inst=InstrumentationRegistry.getInstrumentation()
        assumeTrue("Synthetic keyboard audit must be explicitly enabled",InstrumentationRegistry.getArguments().getString("correctionAudit")=="true")
        val automation=inst.uiAutomation
        val info=automation.serviceInfo
        info.flags=info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        automation.serviceInfo=info
        check(automation.windows.any {it.isFocused&&it.root?.packageName?.toString()=="me.djyx.modularime.test"}){"Only the dedicated synthetic host may be foreground"}
        val windows=JSONArray()
        fun collect(node:AccessibilityNodeInfo?,rows:JSONArray,depth:Int=0){
            if(node==null||depth>25||rows.length()>2000)return
            val bounds=Rect();node.getBoundsInScreen(bounds)
            rows.put(JSONObject().put("text",node.text?.toString().orEmpty()).put("description",node.contentDescription?.toString().orEmpty())
                .put("class",node.className?.toString()).put("id",node.viewIdResourceName).put("package",node.packageName?.toString()).put("bounds",bounds.flattenToString()))
            for(index in 0 until node.childCount)collect(node.getChild(index),rows,depth+1)
        }
        for(window in automation.windows){
            val root=window.root?:continue
            if(root.packageName?.toString() !in setOf("com.iflytek.inputmethod","me.djyx.modularime.test","me.djyx.modularime"))continue
            val rows=JSONArray();collect(root,rows);windows.put(JSONObject().put("type",window.type).put("focused",window.isFocused).put("nodes",rows))
        }
        val folder=File(inst.targetContext.filesDir,"pinyin-correction-audit").apply {mkdirs()}
        File(folder,"probe.json").writeText(JSONObject().put("syntheticOnly",true).put("windows",windows).toString(2))
    }
}
