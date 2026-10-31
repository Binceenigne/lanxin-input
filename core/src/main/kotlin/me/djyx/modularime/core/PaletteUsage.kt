package me.djyx.modularime.core

import kotlin.math.ln
import kotlin.math.pow

/** Aggregate palette statistics only; no editor text, app names, or event history. */
class PaletteUsage(serialized:String="",private val capacity:Int=512,private val now:()->Long=System::currentTimeMillis) {
    private data class Stat(var count:Long,var heat:Double,var bucket:Long,
        var since:Long=bucket,var activeDays:Int=1,var lastDay:Long=bucket/48,
        var permanent:Double=0.0,var extended:Boolean=false)
    private val stats=linkedMapOf<String,Stat>()
    // Coarse half-hour buckets avoid retaining individual key timestamps. Heat halves in 6 hours.
    private fun bucket()=(now()/1_800_000L).coerceAtLeast(0)
    init {
        serialized.lineSequence().take(capacity*4).forEach {line->
            val parts=line.split('\t',limit=8)
            val count=parts.firstOrNull()?.toLongOrNull()
            val modern=parts.size==8
            val value=if(modern)parts[7]else if(parts.size==4)parts[3] else parts.getOrNull(1).orEmpty()
            val heat=if(modern||parts.size==4)parts[1].toDoubleOrNull() else 0.0
            val time=if(modern||parts.size==4)parts[2].toLongOrNull() else bucket()
            if(count==null || count<=0 || heat==null || !heat.isFinite() || heat<0 || time==null || time<0 || !valid(value) || stats.size>=capacity)return@forEach
            val stat=Stat(count,heat.coerceAtMost(6.0),time)
            if(modern){
                val since=parts[3].toLongOrNull();val days=parts[4].toIntOrNull();val last=parts[5].toLongOrNull();val floor=parts[6].toDoubleOrNull()
                if(since==null||since !in 0..time||days==null||days<1||last==null||last !in since/48..time/48||days.toLong()>last-since/48+1||days.toLong()>count||floor==null||!floor.isFinite()||floor !in 0.0..4.0)return@forEach
                if(floor>0 && (days<7 || time-since<14*48))return@forEach
                stat.since=since;stat.activeDays=days;stat.lastDay=last;stat.permanent=floor;stat.extended=true
            }
            stats[value]=stat
        }
    }
    private fun valid(value:String)=value.isNotBlank() && value.length<=128 && value.none {it=='\n'||it=='\r'||it=='\t'}
    private fun heat(s:Stat,time:Long)=s.heat*0.5.pow((time-s.bucket).coerceAtLeast(0)/12.0)
    private fun score(s:Stat,time:Long)=ln(1.0+s.count.toDouble())+maxOf(2.0*heat(s,time),s.permanent)
    fun weight(value:String)=stats[value]?.let {score(it,bucket())}?:0.0
    fun weights():Map<String,Double> {val time=bucket();return stats.mapValues {score(it.value,time)}}
    fun isPermanent(value:String)=(stats[value]?.permanent?:0.0)>0
    fun record(value:String,allowed:Boolean):Boolean {
        if(!allowed || !valid(value))return false
        val time=bucket()
        if(value !in stats && stats.size>=capacity){
            // A promoted habit is retained until an explicit clear/removal, even when cold.
            val victim=stats.entries.filter {it.value.permanent==0.0}.minByOrNull {score(it.value,time)}?:return false
            stats.remove(victim.key)
        }
        val s=stats.getOrPut(value){Stat(0,0.0,time)}
        val day=time/48
        if(s.count==0L){s.since=time;s.activeDays=1;s.lastDay=day}
        else if(day>s.lastDay){
            if(s.permanent==0.0 && day-s.lastDay>3){s.since=time;s.activeDays=1}
            else if(s.activeDays<Int.MAX_VALUE)s.activeDays++
            s.lastDay=day
        }
        s.heat=(heat(s,time)+1.0).coerceAtMost(6.0);s.bucket=maxOf(time,s.bucket)
        if(s.count<Long.MAX_VALUE)s.count++
        s.extended=true
        // Promotion requires repeated use across time, never a single burst followed by waiting.
        if(s.permanent==0.0 && day>=s.lastDay && time-s.since>=14*48 && s.activeDays>=7)
            s.permanent=(2.0*s.heat).coerceIn(2.0,4.0)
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
            val proof=if(source.permanent>target.permanent || source.permanent==target.permanent&&source.activeDays>=target.activeDays)source else target
            Stat(count,(heat(source,time)+heat(target,time)).coerceAtMost(6.0),time,
                proof.since,proof.activeDays,proof.lastDay,maxOf(source.permanent,target.permanent),source.extended||target.extended)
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
    fun serialize()=stats.entries.joinToString("\n"){(key,s)->
        if(s.extended)"${s.count}\t${s.heat}\t${s.bucket}\t${s.since}\t${s.activeDays}\t${s.lastDay}\t${s.permanent}\t$key"
        else "${s.count}\t${s.heat}\t${s.bucket}\t$key"
    }
}
