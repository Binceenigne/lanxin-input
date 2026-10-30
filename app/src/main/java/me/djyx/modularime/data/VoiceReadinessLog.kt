package me.djyx.modularime.data

import android.content.Context
import android.os.Looper
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Bounded diagnostic state transitions only: no text, keys, audio, package names or secrets. */
internal object VoiceReadinessLog {
    data class State(val enabled:Boolean,val model:Boolean,val resources:Boolean,val restricted:Boolean,
        val ownEditor:Boolean,val teaching:Boolean,val phase:String)
    private val worker=Executors.newSingleThreadScheduledExecutor {Thread(it,"ime-voice-diagnostic")}
    private val lock=Any()
    private val events=ArrayDeque<JSONObject>()
    private var last:State?=null
    private var scheduled=false
    fun changed(context:Context,source:String,state:State){
        check(Looper.myLooper()==Looper.getMainLooper())
        synchronized(lock){
        if(state==last)return
        last=state
        events.addLast(JSONObject().put("at",System.currentTimeMillis()).put("source",source)
            .put("enabled",state.enabled).put("modelResident",state.model).put("resourcesReady",state.resources)
            .put("privacyRestricted",state.restricted).put("ownEditor",state.ownEditor).put("teaching",state.teaching)
            .put("preparation",state.phase))
        while(events.size>64)events.removeFirst()
        if(scheduled)return
        scheduled=true
        val app=context.applicationContext
        worker.schedule({
            val snapshot=synchronized(lock){scheduled=false;events.toList()}
            val json=JSONObject().put("format",1).put("scope","availability transitions; no input or audio")
                .put("events",JSONArray(snapshot)).toString().toByteArray(Charsets.UTF_8)
                val dir=File(app.filesDir,"diagnostics").apply {mkdirs()}
                val file=AtomicFile(File(dir,"voice-readiness.json"))
                runCatching {val stream=file.startWrite();try{stream.write(json);file.finishWrite(stream)}catch(error:Throwable){file.failWrite(stream);throw error}}
        },400,TimeUnit.MILLISECONDS)
        }
    }
}
