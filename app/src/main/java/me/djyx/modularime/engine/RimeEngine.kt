package me.djyx.modularime.engine

import android.content.Context
import android.os.Handler
import android.os.Looper
import me.djyx.modularime.core.*
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import me.djyx.modularime.resources.RimeResources

class RimeEngine(private val context: Context) {
    private data class Typing(val stamp:SessionStamp,val value:Int,val physical:Boolean,val result:(Result<EngineFrame>)->Unit)
    // JNI is process-global. Onboarding and the IME must share one ordered queue.
    companion object {
        private val worker=Executors.newSingleThreadExecutor { r -> Thread(r,"ime-rime").apply { priority=Thread.NORM_PRIORITY } }
        private val orderedQueue=OrderedBatchQueue<Typing>(worker)
        private fun ordered(action:()->Unit)=orderedQueue.barrier(action)
        private var ready=false
        @Volatile private var activeResourcesRevision=""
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
            ordered {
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
            ordered {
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
            RimeNative.load()
            val user=File(context.filesDir,"rime-user").apply {mkdirs()}
            RimeResources.withInstalled(context) { shared, revision ->
                RimeNative.initialize(shared.absolutePath,user.absolutePath)
                activeResourcesRevision=revision
                ready=true
            }
        }

        /** Instrumentation only: synchronous JNI actions on the same exclusive production queue.
         * The caller supplies an isolated test files directory, never the live user dictionary.
         */
        internal fun <T> withIsolatedRuntimeForTest(context:Context, action:(File)->T, result:(Result<T>)->Unit) {
            require(context.filesDir.name.startsWith("resource-test-"))
            val main=Handler(Looper.getMainLooper())
            ordered {
                val outcome=runCatching {
                    RimeNative.load();sessionGeneration++;RimeNative.shutdown();ready=false;activeResourcesRevision=""
                    try {
                        RimeResources.withInstalled(context) { shared, _ ->
                            val user=File(context.filesDir,"rime-user").apply {mkdirs()}
                            RimeNative.initialize(shared.absolutePath,user.absolutePath)
                            action(shared)
                        }
                    } finally {
                        RimeNative.shutdown();ready=false;activeResourcesRevision="";sessionGeneration++
                    }
                }
                main.post {result(outcome)}
            }
        }
    }
    private val main=Handler(Looper.getMainLooper())
    @Volatile private var handle=0L
    @Volatile private var handleGeneration=-1L
    @Volatile private var sessionExpected=false
    private var epoch=-1L
    private val closed=AtomicBoolean(false)
    @Volatile var busy=false; private set
    @Volatile private var typingCadenceMs=0L
    @Volatile private var typingObserver:((Int,Boolean,Long,Long)->Unit)?=null
    private var lastTypingStarted=0L // exclusive native worker
    private var physicalKeyboard=false // exclusive native worker
    private fun keyboardGeometry(physical:Boolean){
        if(physicalKeyboard!=physical){RimeNative.setPhysicalKeyboard(handle,physical);physicalKeyboard=physical}
    }
    internal fun typingCadenceForTest(millis:Long){
        require(context.filesDir.name.startsWith("resource-test-")&&millis in setOf(0L,16L,32L))
        typingCadenceMs=millis
    }
    internal fun observeTypingForTest(observer:(Int,Boolean,Long,Long)->Unit){
        require(context.filesDir.name.startsWith("resource-test-"));typingObserver=observer
    }
    private fun paceTyping(){
        val remaining=typingCadenceMs*1_000_000-(System.nanoTime()-lastTypingStarted)
        if(remaining>0)android.os.SystemClock.sleep((remaining+999_999)/1_000_000)
        lastTypingStarted=System.nanoTime()
    }
    /** Coalesce only uninterrupted plain letters. Control operations use ordered()
     * and close the shared tail, so no confirmation/lifecycle operation can be crossed. */
    fun commandTyping(stamp:SessionStamp,value:Int,result:(Result<EngineFrame>)->Unit){
        commandTyping(stamp,value,false,result)
    }
    fun commandTyping(stamp:SessionStamp,value:Int,physical:Boolean,result:(Result<EngineFrame>)->Unit){
        if(closed.get())return
        if(value !in 'a'.code..'z'.code){command(stamp,1,value,result);return}
        orderedQueue.submit(Typing(stamp,value,physical,result),Triple(this,stamp.epoch,physical),::paceTyping){items->
            if(stamp.epoch!=epoch||handle==0L||handleGeneration!=sessionGeneration)return@submit
            val outcomes=try {
                keyboardGeometry(physical)
                val letters=items.map {it.value.toChar()}.joinToString("")
                val observer=typingObserver
                val started=if(observer!=null)System.nanoTime()else 0L
                val cpuStarted=if(observer!=null)android.os.Debug.threadCpuTimeNanos()else 0L
                val combined=if(items.size>1)RimeNative.appendSpelling(handle,letters)else null
                val frames=if(combined==null)items.map {runCatching {decode(RimeNative.command(handle,1,it.value))}}
                else {
                    val full=decode(combined);val before=combined.last()
                    items.indices.map {index->Result.success(if(index==items.lastIndex)full else
                        EngineFrame(raw=before+letters.take(index+1),rawCaret=before.length+index+1,displayDeferred=true))}
                }
                observer?.invoke(items.size,combined!=null,System.nanoTime()-started,android.os.Debug.threadCpuTimeNanos()-cpuStarted)
                frames
            }catch(error:Throwable){items.map {Result.failure<EngineFrame>(error)}}
            val generation=sessionGeneration
            main.post {if(!closed.get()&&generation==sessionGeneration)items.zip(outcomes).forEach {(item,outcome)->item.result(outcome)}}
        }
    }
    /** Main-thread lifecycle hint. The worker still checks generations before any JNI operation. */
    fun needsRestart()=!closed.get() && !busy && (!sessionExpected || handle==0L || handleGeneration!=sessionGeneration)
    fun resourcesNeedReload()=RimeResources.installedRevision.isNotEmpty() && RimeResources.installedRevision!=activeResourcesRevision
    /** Call only at an empty composition boundary. This invalidates all native sessions. */
    fun reloadResources(result:(Result<Unit>)->Unit) {
        ordered {
            val outcome=runCatching {
                if(resourcesNeedReload()) {sessionGeneration++;if(ready)RimeNative.shutdown();ready=false;handle=0L}
                ensureReady(context)
            }
            main.post {if(!closed.get())result(outcome)}
        }
    }
    fun prepare(result:(Result<Unit>)->Unit) {
        ordered {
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
        ordered {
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
        commandInternal(stamp,op,value,null,result)
    }
    fun commandFromKeyboard(stamp:SessionStamp,op:Int,value:Int,physical:Boolean,result:(Result<EngineFrame>)->Unit){
        commandInternal(stamp,op,value,physical,result)
    }
    private fun commandInternal(stamp:SessionStamp,op:Int,value:Int,physical:Boolean?,result:(Result<EngineFrame>)->Unit) {
        if(closed.get())return
        ordered {
            if(stamp.epoch!=epoch || handle==0L || handleGeneration!=sessionGeneration) return@ordered
            val outcome=runCatching {
                physical?.let(::keyboardGeometry)
                val frame=decode(RimeNative.command(handle,op,value))
                if(op==10)frame.copy(candidates=frame.candidates.map {if(it.nativeAbsolute)it else it.copy(index=it.index+value.coerceAtLeast(0),nativeAbsolute=true)})else frame
            }
            val generation=sessionGeneration
            main.post {if(!closed.get() && generation==sessionGeneration)result(outcome)}
        }
    }
    fun updateCorrectionWeights(stamp:SessionStamp,serialized:String){
        if(closed.get())return
        ordered {
            if(stamp.epoch==epoch&&handle!=0L&&handleGeneration==sessionGeneration)
                runCatching {RimeNative.setCorrectionWeights(handle,serialized)}
        }
    }
    fun finish() {
        if(closed.get())return
        sessionExpected=false
        ordered {destroyHandle();epoch=-1}
    }
    fun close() {
        if(!closed.compareAndSet(false,true))return
        sessionExpected=false
        ordered {destroyHandle();epoch=-1}
    }
    private fun destroyHandle() {
        if(handle!=0L && handleGeneration==sessionGeneration)RimeNative.destroySession(handle)
        handle=0;handleGeneration=-1;physicalKeyboard=false
    }
    private fun decode(a:Array<String>):EngineFrame {
        require(a.size>=8)
        val n=a[7].toInt();require(n>=0 && n<=(a.size-8)/2)
        val offset=8+n*2
        val known=a.getOrNull(offset+4)=="ce1"
        val addresses=offset+5+n
        val absolute=known&&a.getOrNull(addresses)=="ca1"
        val candidates=(0 until n).map {index->
            val edit=CorrectionMetadata.decode(if(known)a.getOrNull(offset+5+index).orEmpty()else"",a[0])
            val address=if(absolute)a.getOrNull(addresses+1+index)?.toIntOrNull()?.takeIf {it>=0} else null
            require(!absolute||address!=null){"Invalid native candidate address"}
            Candidate(a[8+index*2],a[9+index*2],address?:index,nativeAbsolute=absolute,corrections=edit.edits,fullSpelling=edit.fullSpelling,consumedRaw=edit.consumedRaw)
        }
        return EngineFrame(a[0],a[1],a[2],candidates,a[3],a[5]=="1",a[4].toInt(),a[6]=="1",
            a.getOrNull(offset)?.toIntOrNull()?:0,a.getOrNull(offset+1)?.toIntOrNull()?:0,a.getOrNull(offset+2)?.toIntOrNull()?:0,a.getOrNull(offset+3)?.toIntOrNull()?:0,
            nativeCorrectionMetadata=known,pendingCorrections=candidates.firstOrNull()?.corrections.orEmpty())
    }
}
