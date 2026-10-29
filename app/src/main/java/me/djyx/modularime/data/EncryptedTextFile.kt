package me.djyx.modularime.data

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Private encrypted UTF-8 file. Failed writes retain the previous authenticated file. */
internal class EncryptedTextFile(context:Context,file:File,private val purpose:String){
    private val atomic=AtomicFile(file)
    private val secrets=SecretStore(context)
    val file:File=file
    fun exists()=file.isFile || File(file.path+".bak").isFile
    fun read()=atomic.openRead().use {secrets.readFile(it,purpose)}
    fun write(text:String){
        val parent=file.parentFile!!;check(parent.isDirectory||parent.mkdirs()){"无法创建私有数据目录"}
        val output=atomic.startWrite()
        try{
            secrets.writeFile(output,text,purpose);atomic.finishWrite(output)
            check(file.isFile && !File(file.path+".new").exists() && !File(file.path+".bak").exists()){"私有数据文件未完整保存"}
        }catch(error:Throwable){atomic.failWrite(output);throw error}
    }
    fun delete(){atomic.delete();val pending=File(file.path+".new");check(!pending.exists()||pending.delete());check(!exists()){"无法删除私有数据文件"}}
}

/** Activity and IME stores share a lock for each physical private store. */
internal object StoreLocks {
    private val locks=ConcurrentHashMap<String,Any>()
    fun forFile(file:File)=locks.getOrPut(file.canonicalPath){Any()}
}
