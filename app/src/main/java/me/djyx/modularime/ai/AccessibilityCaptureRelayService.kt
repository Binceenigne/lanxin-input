package me.djyx.modularime.ai

import android.app.Service
import android.content.Intent
import android.os.*

/** Private app-only relay in the screenshot process. AccessibilityService.onBind
 * is reserved for the Android system; app IPC uses this unexported component. */
class AccessibilityCaptureRelayService:Service(){
    override fun onBind(intent:Intent)=CaptureProcessBridge.endpoint.binder
    override fun onUnbind(intent:Intent?):Boolean {CaptureProcessBridge.releaseClient();return false}
}

internal object CaptureProcessBridge {
    var service:AccessibilityCaptureService?=null
    private val clients=mutableSetOf<Messenger>()
    private var id=0
    private var cancel:(()->Unit)?=null
    val endpoint=Messenger(Handler(Looper.getMainLooper()){message->
        val reply=message.replyTo?:return@Handler true
        when(message.what){
            CaptureIpc.REGISTER->{clients.add(reply);state(reply)}
            CaptureIpc.CANCEL->if(id==message.arg1){cancel?.invoke();cancel=null}
            CaptureIpc.CAPTURE->{
                val current=service;val request=message.arg1
                if(current==null||Build.VERSION.SDK_INT<30)answer(reply,request,Result.failure(ScreenCaptureException("无障碍服务尚未连接，请在系统设置关闭后重新开启")))
                else {cancel?.invoke();id=request;cancel=current.capture(message.arg2){result->cancel=null;answer(reply,request,result)}}
            }
        };true
    })
    private fun state(client:Messenger){if(runCatching {client.send(Message.obtain(null,CaptureIpc.STATE,if(service!=null)1 else 0,0))}.isFailure)clients.remove(client)}
    fun publish(){clients.toList().forEach(::state)}
    fun releaseClient(){cancel?.invoke();cancel=null;clients.clear()}
    private fun answer(client:Messenger,id:Int,result:Result<ByteArray>){
        val bytes=result.getOrNull()
        try {client.send(Message.obtain(null,CaptureIpc.RESULT,id,0).apply {data=Bundle().apply {
            if(bytes!=null)putByteArray("jpeg",bytes)else putString("error",result.exceptionOrNull()?.message?:"无障碍截图失败")
        }})}catch(_:RemoteException){}finally {bytes?.fill(0)}
    }
}
