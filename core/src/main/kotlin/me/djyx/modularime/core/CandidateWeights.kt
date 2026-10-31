package me.djyx.modularime.core

/** Reorder only genuine matches. Protected local slots and native iterator indices stay intact. */
object CandidateWeights {
    fun merge(vararg sources:Map<String,Double>):Map<String,Double> {
        val result=linkedMapOf<String,Double>()
        sources.forEach {source->source.forEach {(text,weight)->
            if(weight.isFinite()&&weight>0)result[text]=maxOf(result[text]?:0.0,weight)
        }}
        return result
    }
    fun rank(items:List<Candidate>,weights:Map<String,Double>,protectedCount:Int):List<Candidate> {
        if(weights.isEmpty())return items
        val keep=protectedCount.coerceIn(0,items.size)
        return items.take(keep)+items.drop(keep).sortedByDescending {weights[it.text]?:0.0}
    }
}
