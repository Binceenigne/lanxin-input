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
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

class RimeEngine(private val context: Context) {
    // JNI is process-global. Onboarding and the IME must share one ordered queue.
    companion object {
        private val worker=Executors.newSingleThreadExecutor { r -> Thread(r,"ime-rime").apply { priority=Thread.NORM_PRIORITY } }
        private var ready=false
        // A maintenance operation destroys every native session. Pointer-valued handles can be
        // reused by librime, so checking only find_session(handle) is insufficient afterwards.
        @Volatile private var sessionGeneration=0L
        const val MAX_USER_DICTIONARY_BYTES=512*1024
        private val syllables=Regex("[a-z]+(?: [a-z]+)*")
        private val countPattern=Regex("[0-9]{1,10}")
        private data class ValidatedDictionary(val text:String,val rows:Int)

        /** Pure, complete validation; safe to call before applying any other backup sections. */
        fun validateUserDictionary(text:String) { validatedDictionary(text) }

        private fun validatedDictionary(text:String):ValidatedDictionary {
            require(text.length<=MAX_USER_DICTIONARY_BYTES){"中文用户词库超过512 KiB限制"}
            val encoded=Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(text))
            require(encoded.remaining()<=MAX_USER_DICTIONARY_BYTES){"中文用户词库超过512 KiB限制"}
            val normalized=StringBuilder(text.length);var rows=0;var lines=0
            text.removePrefix("\uFEFF").lineSequence().forEach {line->
                require(++lines<=40000 && line.length<=4096){"中文用户词库行数或单行长度超限"}
                if(line.isBlank() || line.startsWith('#'))return@forEach
                val fields=line.split('\t')
                require(fields.size==3){"中文用户词库必须是词条、拼音、次数三列"}
                val phrase=fields[0];val code=fields[1].trim(' ');val count=fields[2]
                require(phrase.isNotBlank() && phrase.length<=1024 && phrase.none {it.isISOControl()}){"中文用户词库含无效词条"}
                require(code.length<=2048 && syllables.matches(code)){"中文用户词库含无效拼音"}
                require(countPattern.matches(count) && (count.toLongOrNull()?:-1L) in 0..2147483646L){"中文用户词库含无效次数"}
                require(++rows<=20000){"中文用户词库超过20000条限制"}
                if(rows>1)normalized.append('\n')
                normalized.append(phrase).append('\t').append(code).append('\t').append(count)
            }
            // Removing comments also prevents the librime '# no comment' directive from changing
            // how later rows are parsed. Metadata never chooses a database or overwrites its owner.
            return ValidatedDictionary(normalized.toString(),rows)
        }

        /** Exports the actual modular_zh user dictionary through librime's official Levers API. */
        fun exportUserDictionary(context:Context,result:(Result<String>)->Unit) {
            val app=context.applicationContext;val main=Handler(Looper.getMainLooper())
            worker.execute {
                val outcome=runCatching {
                    ensureReady(app)
                    withTransferFile(app) {file->
                        sessionGeneration++
                        check(RimeNative.exportUserDictionary(file.absolutePath)>=0){"中文用户词库导出失败"}
                        require(file.length()<=MAX_USER_DICTIONARY_BYTES){"中文用户词库超过512 KiB限制"}
                        val bytes=file.readBytes()
                        try {
                            val text=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
                            validateUserDictionary(text)
                            text
                        } finally {bytes.fill(0)}
                    }
                }
                main.post {result(outcome)}
            }
        }

        /** Validates all rows first, then merges through librime; an empty dictionary is a no-op. */
        fun importUserDictionary(context:Context,text:String,result:(Result<Int>)->Unit) {
            val app=context.applicationContext;val main=Handler(Looper.getMainLooper())
            worker.execute {
                val outcome=runCatching {
                    val validated=validatedDictionary(text)
                    if(validated.rows==0)0 else {
                        ensureReady(app)
                        withTransferFile(app) {file->
                            val bytes=validated.text.toByteArray(Charsets.UTF_8)
                            try {file.writeBytes(bytes)} finally {bytes.fill(0)}
                            sessionGeneration++
                            val imported=RimeNative.importUserDictionary(file.absolutePath)
                            check(imported==validated.rows){"词库导入未完整完成；部分词条可能已合并，请重试"}
                            imported
                        }
                    }
                }
                main.post {result(outcome)}
            }
        }

        private fun <T> withTransferFile(context:Context,operation:(File)->T):T {
            val directory=File(context.filesDir,"rime-transfer")
            check(directory.isDirectory || directory.mkdir()){"无法创建私有词库临时目录"}
            check(directory.canonicalFile.parentFile==context.filesDir.canonicalFile){"无效的词库临时目录"}
            // Recover remnants of an interrupted process; never enumerate/copy live LevelDB files.
            directory.listFiles()?.filter {it.name.startsWith("transfer-") && it.name.endsWith(".tsv") && it.isFile && it.canonicalFile.parentFile==directory.canonicalFile}
                ?.forEach {check(it.delete()){"无法清理上次词库临时文件"}}
            val file=File.createTempFile("transfer-",".tsv",directory)
            try {return operation(file)} finally {
                // Truncate before unlinking so a failed delete does not retain exported input data.
                runCatching {file.outputStream().use {}}
                check(!file.exists() || file.delete()){"无法清理私有词库临时文件"}
            }
        }

        private fun ensureReady(context:Context) {
            if(ready)return
            RimeNative.load();val shared=installAssets(context)
            val user=File(context.filesDir,"rime-user").apply {mkdirs()}
            RimeNative.initialize(shared.absolutePath,user.absolutePath)
            ready=true
        }

        private fun installAssets(context:Context):File {
            val shared=File(context.filesDir,"rime-shared")
            val manifest=context.assets.open("rime/PACK.json").bufferedReader().use {it.readText()}
            val schemas=context.assets.list("rime").orEmpty().filter {it.endsWith(".yaml")}.sorted().joinToString("\n") {name->name+context.assets.open("rime/$name").bufferedReader().use {it.readText()}}
            val stamp=MessageDigest.getInstance("SHA-256").digest((manifest+schemas).toByteArray()).joinToString(""){"%02x".format(it)}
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
    }
    private val main=Handler(Looper.getMainLooper())
    @Volatile private var handle=0L
    @Volatile private var handleGeneration=-1L
    @Volatile private var sessionExpected=false
    private var epoch=-1L
    private val closed=AtomicBoolean(false)
    @Volatile var busy=false; private set
    /** Main-thread lifecycle hint. The worker still checks generations before any JNI operation. */
    fun needsRestart()=!closed.get() && !busy && (!sessionExpected || handle==0L || handleGeneration!=sessionGeneration)
    fun prepare(result:(Result<Unit>)->Unit) {
        worker.execute {
            val outcome=runCatching {
                ensureReady(context)
                for(schema in listOf("modular_zh","modular_t9","modular_zh_private","modular_t9_private")) {
                    val probe=RimeNative.createSession(schema);check(probe!=0L);RimeNative.destroySession(probe)
                }
            }
            main.post {if(!closed.get())result(outcome)}
        }
    }
    fun start(stamp:SessionStamp, mode:InputMode, learn:Boolean, reset:Boolean=false, result:(Result<EngineFrame>)->Unit) {
        if(closed.get()) return
        sessionExpected=true
        busy=true
        worker.execute {
            val outcome=runCatching {
                if(reset) { sessionGeneration++;if(ready) RimeNative.shutdown();ready=false;handle=0;File(context.filesDir,"rime-user").deleteRecursively() }
                ensureReady(context)
                destroyHandle()
                val schema="modular_"+(if(mode==InputMode.ZH9) "t9" else "zh")+(if(learn) "" else "_private")
                handle=RimeNative.createSession(schema);epoch=stamp.epoch;handleGeneration=sessionGeneration
                check(handle!=0L)
                RimeNative.setCorrectionWeights(handle,me.djyx.modularime.data.CorrectionMemory(context).nativeWeights(learn&&mode==InputMode.ZH26))
                decode(RimeNative.command(handle,0,0))
            }
            busy=false
            val generation=sessionGeneration
            main.post { if(!closed.get() && generation==sessionGeneration) result(outcome) }
        }
    }
    fun command(stamp:SessionStamp,op:Int,value:Int=0,result:(Result<EngineFrame>)->Unit) {
        if(closed.get())return
        worker.execute {
            if(stamp.epoch!=epoch || handle==0L || handleGeneration!=sessionGeneration) return@execute
            val outcome=runCatching {
                val frame=decode(RimeNative.command(handle,op,value))
                if(op==10)frame.copy(candidates=frame.candidates.map {it.copy(index=it.index+value.coerceAtLeast(0))})else frame
            }
            val generation=sessionGeneration
            main.post {if(!closed.get() && generation==sessionGeneration)result(outcome)}
        }
    }
    fun updateCorrectionWeights(stamp:SessionStamp,serialized:String){
        if(closed.get())return
        worker.execute {
            if(stamp.epoch==epoch&&handle!=0L&&handleGeneration==sessionGeneration)
                runCatching {RimeNative.setCorrectionWeights(handle,serialized)}
        }
    }
    fun finish() {
        if(closed.get())return
        sessionExpected=false
        worker.execute {destroyHandle();epoch=-1}
    }
    fun close() {
        if(!closed.compareAndSet(false,true))return
        sessionExpected=false
        worker.execute {destroyHandle();epoch=-1}
    }
    private fun destroyHandle() {
        if(handle!=0L && handleGeneration==sessionGeneration)RimeNative.destroySession(handle)
        handle=0;handleGeneration=-1
    }
    private fun decode(a:Array<String>):EngineFrame {
        require(a.size>=8)
        val n=a[7].toInt();require(n>=0 && n<=(a.size-8)/2)
        val offset=8+n*2
        return EngineFrame(a[0],a[1],a[2],(0 until n).map {Candidate(a[8+it*2],a[9+it*2],it)},a[3],a[5]=="1",a[4].toInt(),a[6]=="1",
            a.getOrNull(offset)?.toIntOrNull()?:0,a.getOrNull(offset+1)?.toIntOrNull()?:0,a.getOrNull(offset+2)?.toIntOrNull()?:0,a.getOrNull(offset+3)?.toIntOrNull()?:0)
    }
}
