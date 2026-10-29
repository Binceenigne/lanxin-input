package me.djyx.modularime.handwriting
import com.google.mlkit.vision.digitalink.recognition.*
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager

/** Real vector-stroke recognizer. Requires an explicit per-language model download; no fake ONNX fallback. */
class InkProvider {
    data class Point(val x:Float,val y:Float,val t:Long)
    private var recognizer:DigitalInkRecognizer?=null
    private var language=""
    private var generation=0L
    private fun model(lang:String):DigitalInkRecognitionModel {
        val id=DigitalInkRecognitionModelIdentifier.fromLanguageTag(lang)?:error("Unsupported handwriting language")
        return DigitalInkRecognitionModel.builder(id).build()
    }
    fun download(lang:String,wifiOnly:Boolean=true,callback:(Boolean)->Unit) {
        val conditions=DownloadConditions.Builder().apply {if(wifiOnly)requireWifi()}.build()
        RemoteModelManager.getInstance().download(model(lang),conditions)
            .addOnSuccessListener {callback(true)}.addOnFailureListener {callback(false)}
    }
    fun ready(lang:String,callback:(Boolean)->Unit) {
        RemoteModelManager.getInstance().isModelDownloaded(model(lang)).addOnSuccessListener {callback(it)}.addOnFailureListener {callback(false)}
    }
    /** Load only an already-downloaded model; never start a background download. */
    fun prewarm(lang:String){
        val ticket=generation
        ready(lang){available->if(available && ticket==generation && (language!=lang || recognizer==null)){
            recognizer?.close();language=lang;recognizer=DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model(lang)).build())
        }}
    }
    fun cancel(){generation++}
    fun recognize(strokes:List<List<Point>>,lang:String,callback:(List<String>,String?)->Unit) {
        val ticket=++generation
        if(strokes.isEmpty()){callback(emptyList(),null);return}
        ready(lang) {ready ->
            if(ticket!=generation)return@ready
            if(!ready){callback(emptyList(),"未下载手写模型：请在设置中下载 $lang");return@ready}
            if(language!=lang || recognizer==null){recognizer?.close();language=lang;recognizer=DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model(lang)).build())}
            val builder=Ink.builder()
            strokes.take(100).forEach {points ->
                if(points.isNotEmpty()){val stroke=Ink.Stroke.builder();points.take(4096).forEach {stroke.addPoint(Ink.Point.create(it.x,it.y,it.t))};builder.addStroke(stroke.build())}
            }
            recognizer!!.recognize(builder.build()).addOnSuccessListener {result -> if(ticket==generation)callback(result.candidates.map {it.text},null)}
                .addOnFailureListener {if(ticket==generation)callback(emptyList(),"手写识别失败")}
        }
    }
    fun close(){cancel();recognizer?.close();recognizer=null}
}
