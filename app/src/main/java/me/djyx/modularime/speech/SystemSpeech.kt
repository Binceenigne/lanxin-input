package me.djyx.modularime.speech
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.*

class SystemSpeech(private val context:Context) {
    private var recognizer:SpeechRecognizer?=null
    fun hasOffline()=Build.VERSION.SDK_INT>=31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    fun start(language:String,offline:Boolean,emit:(String,Boolean)->Unit,status:(String)->Unit) {
        close()
        if(offline && !hasOffline()){status("设备没有可用的系统离线识别服务");return}
        if(!offline && !SpeechRecognizer.isRecognitionAvailable(context)){status("设备未安装系统识别服务");return}
        try {
            val r=if(offline && Build.VERSION.SDK_INT>=31)SpeechRecognizer.createOnDeviceSpeechRecognizer(context)else SpeechRecognizer.createSpeechRecognizer(context)
            recognizer=r
            r.setRecognitionListener(object:RecognitionListener {
                override fun onReadyForSpeech(params:Bundle?){status(if(offline)"正在聆听 · 系统离线" else "正在聆听 · 系统服务可能联网")}
                override fun onBeginningOfSpeech(){}
                override fun onRmsChanged(rmsdB:Float){}
                override fun onBufferReceived(buffer:ByteArray?){}
                override fun onEndOfSpeech(){status("正在识别…")}
                override fun onError(error:Int){status(when(error){SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS->"缺少麦克风权限";SpeechRecognizer.ERROR_NO_MATCH->"未识别到语音，请重试";SpeechRecognizer.ERROR_RECOGNIZER_BUSY->"识别服务忙，请重试";else->"语音识别失败（$error）"})}
                override fun onResults(results:Bundle?){emit(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty(),true);status("识别完成，确认后插入")}
                override fun onPartialResults(results:Bundle?){emit(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty(),false)}
                override fun onEvent(eventType:Int,params:Bundle?){}
            })
            r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,language).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,offline))
        }catch(_:Exception){close();status("无法启动系统识别服务")}
    }
    fun stop(){runCatching {recognizer?.stopListening()}}
    fun close(){runCatching {recognizer?.cancel();recognizer?.destroy()};recognizer=null}
}
