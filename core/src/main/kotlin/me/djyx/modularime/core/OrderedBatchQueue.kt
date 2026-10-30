package me.djyx.modularime.core

import java.util.concurrent.Executor

/** One FIFO shared with control operations. Only the unfrozen tail can merge;
 * a barrier or another owner closes it before later work can be submitted. */
class OrderedBatchQueue<T>(private val executor:Executor,private val maxBatch:Int=256) {
    private inner class Batch(val key:Any,val before:()->Unit,val run:(List<T>)->Unit,val items:MutableList<T>,var frozen:Boolean=false)
    private val lock=Any()
    private var tail:Batch?=null
    init {require(maxBatch>0)}
    fun submit(item:T,key:Any,before:()->Unit={},run:(List<T>)->Unit){
        synchronized(lock){
            val previous=tail
            if(previous!=null&&!previous.frozen&&previous.key==key&&previous.items.size<maxBatch){previous.items.add(item);return}
            val batch=Batch(key,before,run,mutableListOf(item));tail=batch
            executor.execute {
                batch.before()
                val items=synchronized(lock){batch.frozen=true;if(tail===batch)tail=null;batch.items.toList()}
                batch.run(items)
            }
        }
    }
    fun barrier(run:()->Unit){synchronized(lock){tail=null;executor.execute {run()}}}
}
