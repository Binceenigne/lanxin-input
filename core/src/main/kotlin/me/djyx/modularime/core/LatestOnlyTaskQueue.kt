package me.djyx.modularime.core

import java.util.concurrent.Executor

/** Auxiliary work only. Never use for native commands, host commits or their callbacks. */
class LatestOnlyTaskQueue(private val worker:Executor,private val delivery:Executor):AutoCloseable {
    private val lock=Any()
    @Volatile private var generation=0L
    private var pending:Runnable?=null
    private var running=false
    @Volatile private var closed=false
    fun <T> submit(work:()->T,result:(Result<T>)->Unit)=submitCancellable({work()},result)
    /** A running auxiliary search can abandon expensive matching at its next safe boundary. */
    fun <T> submitCancellable(work:(cancelled:()->Boolean)->T,result:(Result<T>)->Unit) {
        val start=synchronized(lock){
            if(closed)return
            val ticket=++generation
            pending=Runnable {
                val outcome=runCatching {work {closed||ticket!=generation}}
                delivery.execute {if(synchronized(lock){!closed&&ticket==generation})result(outcome)}
            }
            if(running)false else {running=true;true}
        }
        if(start)worker.execute(::drain)
    }
    private fun drain(){while(true){
        val next=synchronized(lock){pending.also {pending=null;if(it==null)running=false}}?:return
        next.run()
    }}
    fun cancel(){synchronized(lock){generation++;pending=null}}
    override fun close(){synchronized(lock){closed=true;generation++;pending=null}}
}
