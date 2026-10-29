package me.djyx.modularime.core

/** Small process-memory cache. Computation happens outside its lock; no query is persisted. */
internal class BoundedQueryCache<K,V>(private val capacity:Int) {
    private val values=object:LinkedHashMap<K,V>(capacity, .75f, true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<K,V>?)=size>capacity
    }
    init {require(capacity>0)}
    @Synchronized fun get(key:K):V?=values[key]
    @Synchronized fun put(key:K,value:V){values[key]=value}
    @Synchronized fun size()=values.size
}
