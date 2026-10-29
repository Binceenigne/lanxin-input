package me.djyx.modularime.core

import kotlin.math.ln
import kotlin.math.pow

/** Aggregate palette statistics only; no editor text, app names, or event history. */
class PaletteUsage(serialized:String="",private val capacity:Int=512,private val now:()->Long=System::currentTimeMillis) {
    private data class Stat(var count:Long,var heat:Double,var bucket:Long)
    private val stats=linkedMapOf<String,Stat>()
    // Coarse half-hour buckets avoid retaining individual key timestamps. Heat halves in 6 hours.
    private fun bucket()=(now()/1_800_000L).coerceAtLeast(0)
    init {
        serialized.lineSequence().take(capacity*4).forEach {line->
            val parts=line.split('\t',limit=4)
            val count=parts.firstOrNull()?.toLongOrNull()
            val value=if(parts.size==4)parts[3] else parts.getOrNull(1).orEmpty()
            val heat=if(parts.size==4)parts[1].toDoubleOrNull() else 0.0
            val time=if(parts.size==4)parts[2].toLongOrNull() else bucket()
            if(count!=null && count>0 && heat!=null && heat.isFinite() && heat>=0 && time!=null && time>=0 && valid(value) && stats.size<capacity)
                stats[value]=Stat(count,heat.coerceAtMost(6.0),time)
        }
    }
    private fun valid(value:String)=value.isNotBlank() && value.length<=128 && value.none {it=='\n'||it=='\r'||it=='\t'}
    private fun heat(s:Stat,time:Long)=s.heat*0.5.pow((time-s.bucket).coerceAtLeast(0)/12.0)
    private fun score(s:Stat,time:Long)=ln(1.0+s.count.toDouble())+2.0*heat(s,time)
    fun record(value:String,allowed:Boolean):Boolean {
        if(!allowed || !valid(value))return false
        val time=bucket()
        if(value !in stats && stats.size>=capacity)stats.remove(stats.minBy {score(it.value,time)}.key)
        val s=stats.getOrPut(value){Stat(0,0.0,time)}
        s.heat=(heat(s,time)+1.0).coerceAtMost(6.0);s.bucket=maxOf(time,s.bucket)
        if(s.count<Long.MAX_VALUE)s.count++
        return true
    }
    /** Keep aggregate history when an explicitly saved item is renamed or merged. */
    fun rename(from:String,to:String):Boolean {
        if(from==to || !valid(to))return false
        val source=stats[from]?:return false
        val target=stats[to]
        val merged=if(target==null)source else {
            val time=maxOf(bucket(),source.bucket,target.bucket)
            val count=if(Long.MAX_VALUE-source.count<target.count)Long.MAX_VALUE else source.count+target.count
            Stat(count,(heat(source,time)+heat(target,time)).coerceAtMost(6.0),time)
        }
        val updated=linkedMapOf<String,Stat>()
        stats.forEach {(key,value)->when(key){from,to->updated.putIfAbsent(to,merged);else->updated[key]=value}}
        stats.clear();stats.putAll(updated)
        return true
    }
    fun retainKeys(keys:Set<String>){stats.keys.retainAll(keys)}
    /** Rank on panel entry, never while the user is tapping; stable ties preserve muscle memory. */
    fun ranked(defaults:List<String>,limit:Int=60):List<String> {
        val time=bucket()
        return (stats.keys+defaults).distinct().sortedByDescending {stats[it]?.let {s->score(s,time)}?:0.0}.take(limit)
    }
    fun serialize()=stats.entries.joinToString("\n"){"${it.value.count}\t${it.value.heat}\t${it.value.bucket}\t${it.key}"}
}
