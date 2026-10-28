package me.djyx.modularime.engine

import android.content.Context
import android.os.Handler
import android.os.Looper
import me.djyx.modularime.core.*
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject
import java.security.MessageDigest

class RimeEngine(private val context: Context) {
    private val worker=Executors.newSingleThreadExecutor { r -> Thread(r,"ime-rime").apply { priority=Thread.NORM_PRIORITY } }
    private val main=Handler(Looper.getMainLooper())
    private var handle=0L
    private var epoch=-1L
    private var ready=false
    private val closed=AtomicBoolean(false)
    @Volatile var busy=false; private set
    fun start(stamp:SessionStamp, mode:InputMode, learn:Boolean, reset:Boolean=false, result:(Result<EngineFrame>)->Unit) {
        if(closed.get()) return
        busy=true
        worker.execute {
            val outcome=runCatching {
                if(reset) { if(ready) RimeNative.shutdown();ready=false;handle=0;File(context.filesDir,"rime-user").deleteRecursively() }
                if(!ready) {
                    RimeNative.load(); val shared=installAssets()
                    val user=File(context.filesDir,"rime-user").apply {mkdirs()}
                    RimeNative.initialize(shared.absolutePath,user.absolutePath);ready=true
                }
                if(handle!=0L) RimeNative.destroySession(handle)
                val schema="modular_"+(if(mode==InputMode.ZH9) "t9" else "zh")+(if(learn) "" else "_private")
                handle=RimeNative.createSession(schema);epoch=stamp.epoch
                check(handle!=0L);decode(RimeNative.command(handle,0,0))
            }
            busy=false
            main.post { if(!closed.get()) result(outcome) }
        }
    }
    fun command(stamp:SessionStamp,op:Int,value:Int=0,result:(Result<EngineFrame>)->Unit) {
        if(closed.get())return
        worker.execute {
            if(stamp.epoch!=epoch || handle==0L) return@execute
            val outcome=runCatching {decode(RimeNative.command(handle,op,value))}
            main.post {if(!closed.get())result(outcome)}
        }
    }
    fun finish() {
        if(closed.get())return
        worker.execute { if(handle!=0L){RimeNative.destroySession(handle);handle=0};epoch=-1 }
    }
    fun close() {
        if(!closed.compareAndSet(false,true))return
        worker.execute {if(ready)RimeNative.shutdown();handle=0;ready=false};worker.shutdown()
    }
    private fun installAssets():File {
        val shared=File(context.filesDir,"rime-shared")
        val manifest=context.assets.open("rime/PACK.json").bufferedReader().use {it.readText()}
        val stamp=MessageDigest.getInstance("SHA-256").digest((manifest+"/schema-0.1.0").toByteArray()).joinToString(""){"%02x".format(it)}
        val marker=File(shared,".installed")
        if(marker.exists() && marker.readText()==stamp)return shared
        val temp=File(context.filesDir,"rime-shared.new");temp.deleteRecursively();temp.mkdirs()
        fun copy(asset:String,dest:File) {
            val entries=context.assets.list(asset).orEmpty()
            if(entries.isNotEmpty()) {dest.mkdirs();entries.forEach {copy("$asset/$it",File(dest,it))}}
            else context.assets.open(asset).use {input -> dest.parentFile?.mkdirs();dest.outputStream().use {input.copyTo(it)}}
        }
        copy("rime",temp)
        val files=JSONObject(manifest).getJSONObject("files")
        files.keys().forEach {rel ->
            val f=File(temp,rel);check(f.canonicalPath.startsWith(temp.canonicalPath+File.separator))
            val hash=f.inputStream().use {input -> val md=MessageDigest.getInstance("SHA-256");val b=ByteArray(65536);while(true){val n=input.read(b);if(n<0)break;md.update(b,0,n)};md.digest().joinToString(""){"%02x".format(it)} }
            check(hash==files.getString(rel)){"Dictionary checksum mismatch"}
        }
        File(temp,".installed").writeText(stamp)
        val old=File(context.filesDir,"rime-shared.old");old.deleteRecursively()
        if(shared.exists())check(shared.renameTo(old))
        check(temp.renameTo(shared));old.deleteRecursively();return shared
    }
    private fun decode(a:Array<String>):EngineFrame {
        require(a.size>=8)
        val n=a[7].toInt().coerceIn(0,20);require(a.size>=8+n*2)
        return EngineFrame(a[0],a[1],a[2],(0 until n).map {Candidate(a[8+it*2],a[9+it*2],it)},a[3],a[5]=="1",a[4].toInt(),a[6]=="1")
    }
}
