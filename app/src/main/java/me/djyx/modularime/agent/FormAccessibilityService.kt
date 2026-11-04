package me.djyx.modularime.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import me.djyx.modularime.core.FormFieldRules
import me.djyx.modularime.core.TextSafety
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit, separate opt-in. No event collection, key filtering, text writes or submit action.
 * Tree work runs off the IME thread, and nodes expire without being stored on disk. */
class FormAccessibilityService:AccessibilityService() {
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor {r->Thread(r,"agent-form-access").apply {isDaemon=true}}
    private data class Field(val node:AccessibilityNodeInfo,val label:String,val value:String?,val type:Int)
    data class Lease internal constructor(val snapshot:String,val id:String,val source:String,val window:Int,val original:String?,val type:Int,val wasFocused:Boolean,val replaceExisting:Boolean)
    private var token=""
    private var source=""
    private var windowId=-1
    private var expires=0L
    private val fields=linkedMapOf<String,Field>() // Only touched on the worker.
    @Volatile private var closed=false
    override fun onServiceConnected(){
        serviceInfo=serviceInfo.apply {eventTypes=0;flags=AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS}
        if(Build.VERSION.SDK_INT>=33)setCacheEnabled(false)
        connected=this
        notifyState()
    }
    override fun onAccessibilityEvent(event:AccessibilityEvent?){} // No passive collection.
    override fun onInterrupt(){}
    override fun onUnbind(intent:Intent?):Boolean {if(connected===this)connected=null;notifyState();if(!closed)worker.execute {clear()};return super.onUnbind(intent)}
    override fun onDestroy(){close();super.onDestroy()}
    private fun notifyState(){sendBroadcast(Intent(STATE_CHANGED).setPackage(packageName))}
    private fun close(){if(closed)return;closed=true;if(connected===this)connected=null;notifyState();worker.execute {clear()};worker.shutdown()}
    @Suppress("DEPRECATION") private fun clear(){fields.values.forEach {it.node.recycle()};fields.clear();token="";source="";windowId=-1;expires=0}
    private fun <T> async(task:()->T,done:(Result<T>)->Unit){
        if(closed){done(Result.failure(IllegalStateException("表单辅助已断开")));return}
        runCatching {worker.execute {val result=runCatching(task);main.post {if(!closed)done(result)else done(Result.failure(IllegalStateException("表单辅助已断开")))}}}
            .onFailure {done(Result.failure(IllegalStateException("表单辅助已断开")))}
    }
    /** The IME ownership gate may use main-thread-only own-editor readbacks. Never
     * call it on this tree worker or block the IME while traversing another app. */
    private fun allowed(current:()->Boolean):Boolean {
        if(Looper.myLooper()==Looper.getMainLooper())return !closed&&runCatching(current).getOrDefault(false)
        val result=AtomicBoolean(false);val done=CountDownLatch(1)
        main.post {try {result.set(!closed&&runCatching(current).getOrDefault(false))}finally {done.countDown()}}
        return done.await(1000,TimeUnit.MILLISECONDS)&&result.get()
    }
    @Suppress("DEPRECATION") private fun applicationRoot(pkg:String):AccessibilityNodeInfo {
        val all=windows
        try {
            val application=all.firstOrNull {it.type==AccessibilityWindowInfo.TYPE_APPLICATION&&it.isFocused}
                ?:error("没有聚焦的应用窗口，请关闭系统弹窗后重试")
            val root=application.root?:error("应用未提供可读取的表单")
            if(root.packageName?.toString()!=pkg){root.recycle();error("前台应用已变化，未读取")}
            return root
        }finally {all.forEach {it.recycle()}}
    }
    private fun text(node:AccessibilityNodeInfo)=if(node.isShowingHintText)""else node.text?.toString().orEmpty()
    // Chromium can expose editable nodes with inputType=0. Read metadata only;
    // the actual EditorInfo privacy gate must pass after focus, before any value read.
    private fun rejection(node:AccessibilityNodeInfo,label:String)=FormFieldRules.rejection(if(node.inputType==0)1 else node.inputType,node.isPassword,label+" "+node.viewIdResourceName?.substringAfterLast('/').orEmpty())
    @Suppress("DEPRECATION") private fun label(node:AccessibilityNodeInfo):String {
        val labelled=node.labeledBy
        val explicit=try {labelled?.text?.toString().orEmpty()}finally {labelled?.recycle()}
        val hint=node.hintText?.toString().orEmpty()
        val description=node.contentDescription?.toString().orEmpty()
        val parent=node.parent
        val sibling=try {
            if(parent==null)""else (0 until minOf(parent.childCount,12)).mapNotNull {i->parent.getChild(i)?.let {child->
                try {if(child==node||child.isEditable) null else child.text?.toString()?.take(100)}finally {child.recycle()}
            }}.firstOrNull().orEmpty()
        }finally {parent?.recycle()}
        return listOf(explicit,hint,description,sibling,node.viewIdResourceName?.substringAfterLast('/').orEmpty())
            .firstOrNull {it.isNotBlank()}.orEmpty().replace(Regex("[\\p{Cntrl}]")," ").take(160)
    }
    fun read(pkg:String,current:()->Boolean,done:(Result<JSONObject>)->Unit)=async({
        require(allowed(current)){"授权或输入位置已变化"};clear()
        val root=applicationRoot(pkg)
        source=pkg;windowId=root.windowId;token=UUID.randomUUID().toString();expires=SystemClock.elapsedRealtime()+120000
        val expiryToken=token
        main.postDelayed({if(!closed)runCatching {worker.execute {if(token==expiryToken)clear()}}},120000)
        val result=JSONArray();var visited=0;var skipped=0
        @Suppress("DEPRECATION") fun visit(node:AccessibilityNodeInfo,depth:Int){
            try {
                if(++visited>512||depth>28||result.length()>=32||closed)return
                if(node.isVisibleToUser&&node.isEditable&&node.isEnabled){
                    val name=label(node);val reason=rejection(node,name)
                    if(reason!=null){skipped++;return} // Never read protected values.
                    val value=if(node.inputType==0)null else text(node)
                    if(value!=null&&(TextSafety.looksSecret(value)||value.length>16000)){skipped++;return}
                    val id="f${result.length()+1}";val bounds=Rect();node.getBoundsInScreen(bounds)
                    fields[id]=Field(AccessibilityNodeInfo.obtain(node),name,value,node.inputType)
                    result.put(JSONObject().put("id",id).put("label",name.ifBlank {"未标注文本框"}).put("hasValue",value?.isNotEmpty()?:JSONObject.NULL).put("requiresEditorCheck",value==null)
                        .put("focused",node.isFocused).put("bounds",JSONArray(listOf(bounds.left,bounds.top,bounds.right,bounds.bottom))))
                }
                if(node.isVisibleToUser)for(i in 0 until minOf(node.childCount,128)){
                    if(visited>=512||result.length()>=32)break
                    node.getChild(i)?.let {visit(it,depth+1)}
                }
            }finally {node.recycle()}
        }
        visit(root,0)
        // Chromium connects its virtual tree asynchronously after the first query.
        // Retry an empty tree only for this explicit tool call, with one shared node
        // budget; ordinary typing never starts this worker or waits for this delay.
        var retries=0
        while(result.length()==0&&skipped==0&&visited<512&&retries++<4){
            Thread.sleep(150)
            require(allowed(current)){"授权或输入位置已变化"}
            val fresh=applicationRoot(pkg)
            if(fresh.windowId!=windowId){@Suppress("DEPRECATION") fresh.recycle();error("应用窗口已变化，请重新读取")}
            visit(fresh,0)
        }
        require(allowed(current)){"授权或输入位置已变化"}
        AgentTools.success("找到 ${result.length()} 个可填文本框，跳过 $skipped 个受保护字段")
            .put("snapshot",token).put("fields",result).put("scope","仅当前应用可访问的可见文本框；不含HTML源码；不自动提交")
    },done)
    private fun field(snapshot:String,id:String,pkg:String):Field {
        require(snapshot==token&&pkg==source&&SystemClock.elapsedRealtime()<expires){"表单快照已过期，请重新读取"}
        val root=applicationRoot(pkg)
        @Suppress("DEPRECATION") val same=try {root.windowId==windowId}finally {root.recycle()}
        require(same){"应用窗口已变化，请重新读取"}
        val value=fields[id]?:error("没有这个可填字段，请重新读取")
        require(value.node.refresh()&&value.node.windowId==windowId&&value.node.packageName?.toString()==pkg&&value.node.isEditable&&value.node.isEnabled&&value.node.isVisibleToUser){"字段已变化，请重新读取"}
        require(label(value.node)==value.label&&rejection(value.node,value.label)==null&&value.node.inputType==value.type){"字段属性已变化，未填写"}
        require(value.value==null||text(value.node)==value.value){"字段已由用户或页面修改，未覆盖"}
        return value
    }
    fun focus(snapshot:String,id:String,pkg:String,replace:Boolean,current:()->Boolean,done:(Result<Lease>)->Unit)=async({
        require(allowed(current)){"操作已停止"}
        val field=field(snapshot,id,pkg);require(replace||field.value.isNullOrEmpty()){"字段已有内容；只有用户明确要求替换才允许覆盖"}
        val wasFocused=field.node.isFocused
        require(allowed(current)&&(wasFocused||field.node.performAction(AccessibilityNodeInfo.ACTION_FOCUS))){"应用拒绝聚焦此字段"}
        Lease(snapshot,id,pkg,windowId,field.value,field.type,wasFocused,replace)
    },done)
    fun verify(lease:Lease,current:()->Boolean,done:(Result<Boolean>)->Unit)=async({
        allowed(current)&&field(lease.snapshot,lease.id,lease.source).node.isFocused
    },done)
    fun consumed(lease:Lease){if(!closed)runCatching {worker.execute {if(lease.snapshot==token){@Suppress("DEPRECATION") val removed=fields.remove(lease.id);removed?.node?.recycle()}}}}
    fun forget(){if(!closed)runCatching {worker.execute {clear()}}}
    companion object {
        const val STATE_CHANGED="me.djyx.modularime.FORM_ACCESS_CHANGED"
        @Volatile var connected:FormAccessibilityService?=null;private set
        fun ready()=connected!=null
    }
}
