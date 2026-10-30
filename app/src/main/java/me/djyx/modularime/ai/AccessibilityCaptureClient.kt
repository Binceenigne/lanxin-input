package me.djyx.modularime.ai

import android.content.*
import android.os.*
import android.provider.Settings

/** Same-UID Messenger protocol. The exported service still requires Android's
 * BIND_ACCESSIBILITY_SERVICE permission; no screenshot entry point is exported. */
internal object CaptureIpc {
    const val ACTION="me.djyx.modularime.PRIVATE_CAPTURE_CONNECTION"
    const val STATE_CHANGED="me.djyx.modularime.CAPTURE_CONNECTION_CHANGED"
    const val REGISTER=1;const val CAPTURE=2;const val CANCEL=3;const val STATE=4;const val RESULT=5
}

/** Screenshot service lives apart from the WebView/ONNX/Rime process. Only one
 * explicitly requested JPEG crosses Binder; editor/privacy ownership stays here. */
internal object AccessibilityCaptureClient {
    private val main=Handler(Looper.getMainLooper())
    private var context:Context?=null
    @Volatile private var remote:Messenger?=null
    private var bound=false
    @Volatile private var connected=false
    private var enabled=false
    private var nextId=0
    private data class Pending(val id:Int,val callback:(Result<ByteArray>)->Unit,val timeout:Runnable)
    private var pending:Pending?=null
    private val replies=Messenger(Handler(Looper.getMainLooper()){message->
        when(message.what){
            CaptureIpc.STATE->{setConnected(message.arg1==1);true}
            CaptureIpc.RESULT->{
                val bytes=message.data.getByteArray("jpeg")
                val current=pending?.takeIf {it.id==message.arg1}
                if(current==null)bytes?.fill(0)else {
                    pending=null;main.removeCallbacks(current.timeout)
                    current.callback(if(bytes!=null)Result.success(bytes)else Result.failure(ScreenCaptureException(message.data.getString("error")?:"无障碍截图失败，请重试")))
                };true
            }
            else->false
        }
    })
    private val connection=object:ServiceConnection {
        override fun onServiceConnected(name:ComponentName,binder:IBinder){
            remote=Messenger(binder)
            if(!send(CaptureIpc.REGISTER))disconnected()
        }
        override fun onServiceDisconnected(name:ComponentName){disconnected()}
        override fun onBindingDied(name:ComponentName){unbind();disconnected();main.postDelayed({context?.let(::initialize)},350)}
        override fun onNullBinding(name:ComponentName){unbind();disconnected()}
    }
    fun initialize(value:Context){
        check(Looper.myLooper()==Looper.getMainLooper())
        context=value.applicationContext
        if(Build.VERSION.SDK_INT<30)return
        val component=ComponentName(value,AccessibilityCaptureService::class.java)
        val allowed=Settings.Secure.getString(value.contentResolver,Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').mapNotNull(ComponentName::unflattenFromString).any {it==component}
        if(enabled!=allowed){enabled=allowed;notifyState()}
        if(!allowed){unbind();disconnected();return}
        if(!bound){
            bound=runCatching {value.applicationContext.bindService(Intent(value,AccessibilityCaptureRelayService::class.java).setAction(CaptureIpc.ACTION),connection,Context.BIND_AUTO_CREATE)}.getOrDefault(false)
        }else if(remote!=null)send(CaptureIpc.REGISTER)
    }
    fun ready()=Build.VERSION.SDK_INT>=30&&connected&&remote!=null
    fun status()=when {Build.VERSION.SDK_INT<30->"unsupported";ready()->"ready";enabled->"disconnected";else->"disabled"}
    private fun send(what:Int,id:Int=0,crop:Int=0):Boolean=runCatching {
        val target=remote?:return false
        target.send(Message.obtain(null,what,id,crop).apply {replyTo=replies});true
    }.getOrDefault(false)
    private fun setConnected(value:Boolean){if(connected!=value){connected=value;notifyState()}}
    private fun notifyState(){context?.sendBroadcast(Intent(CaptureIpc.STATE_CHANGED).setPackage(context!!.packageName))}
    private fun unbind(){if(bound){context?.let {runCatching {it.unbindService(connection)}};bound=false};remote=null}
    private fun disconnected(){
        remote=null;setConnected(false)
        pending?.let {pending=null;main.removeCallbacks(it.timeout);it.callback(Result.failure(ScreenCaptureException("无障碍截图服务已断开，请在系统设置重新开启")))}
    }
    fun request(crop:Int,callback:(Result<ByteArray>)->Unit):()->Unit {
        check(Looper.myLooper()==Looper.getMainLooper())
        check(ready()){"无障碍截图服务尚未连接"}
        pending?.let {send(CaptureIpc.CANCEL,it.id);main.removeCallbacks(it.timeout);pending=null;it.callback(Result.failure(ScreenCaptureException("上一次截图已取消")))}
        val id=++nextId
        val timeout=Runnable {pending?.takeIf {it.id==id}?.let {pending=null;send(CaptureIpc.CANCEL,id);it.callback(Result.failure(ScreenCaptureException("无障碍截图超时，请重试")))}}
        pending=Pending(id,callback,timeout);main.postDelayed(timeout,6500)
        if(!send(CaptureIpc.CAPTURE,id,crop.coerceAtLeast(0)))main.post {disconnected()}
        return {if(pending?.id==id){pending=null;main.removeCallbacks(timeout);send(CaptureIpc.CANCEL,id)}}
    }
}
