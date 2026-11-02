package me.djyx.modularime.core

import kotlin.math.ln

/** Reorder only genuine matches. Candidate identity and native iterator indices stay intact. */
object CandidateWeights {
    /** A saved word starts with the same evidence as one recent confirmed selection.
     * Its stored count is a logarithmic prior, not a fabricated adoption or timestamp. */
    fun savedWordWeight(frequency:Int):Double = if(frequency in 1..9999)2.0+ln(1.0+frequency)else 0.0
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

    /**
     * The decoder's first two choices have a default preference, rather than an immovable slot.
     * One recent confirmed choice can pass the decoder's default; further uses strengthen it.
     * PaletteUsage still owns heat decay and sustained-habit promotion. Saved vocabulary has
     * a separate prior, so adding a real word need not pretend that it was typed or AI-adopted.
     * Only confirmed local words (native or recalled memory) compete with those choices;
     * English/emoji extras keep their weighted order after them. Explicitly pinned vocabulary
     * may be retained by the caller. No candidates or iterator indices are created here.
     */
    fun rankLocal(items:List<Candidate>,weights:Map<String,Double>,protectedCount:Int=0,savedWords:Map<String,Double> = emptyMap()):List<Candidate> {
        if(weights.isEmpty()&&savedWords.isEmpty())return items
        val keep=protectedCount.coerceIn(0,items.size)
        data class Ranked(val candidate:Candidate,val score:Double,val preferred:Boolean,val saved:Boolean)
        val ranked=items.drop(keep).map {candidate->
            val saved=savedWords[candidate.text]?.takeIf {it.isFinite()&&it>0}?:0.0
            val learned=maxOf(saved,weights[candidate.text]?.takeIf {it.isFinite()&&it>0}?:0.0)
            val prior=if(candidate.source==CandidateSource.NATIVE)when(candidate.index){0->6.0;1->3.0;else->0.0}else 0.0
            val score=maxOf(prior,3.0*learned)
            val local=candidate.source==CandidateSource.NATIVE||candidate.source==CandidateSource.MEMORY
            Ranked(candidate,score,local&&score>=3.0,saved>0.0)
        }.sortedWith(compareByDescending<Ranked> {it.preferred}.thenByDescending {it.score}.thenByDescending {it.saved})
        return items.take(keep)+ranked.map {it.candidate}
    }
}
