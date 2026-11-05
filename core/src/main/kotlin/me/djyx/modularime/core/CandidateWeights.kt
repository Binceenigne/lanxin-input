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

    /** A choice explicitly confirmed for this exact spelling may beat the literal default.
     * This is separate from general word heat. Never invent a match or change its native address. */
    fun rankSpellingChoices(items:List<Candidate>,weights:Map<String,Double>,rawLength:Int):List<Candidate> {
        if(weights.isEmpty()||rawLength<=0)return items
        // Recalled memory uses the existing clear-raw + whole-word commit path;
        // unlike native prefixes, its confirmation consumes the entire spelling.
        fun score(candidate:Candidate):Double = if(candidate.source==CandidateSource.NATIVE&&candidate.consumedRaw==rawLength||candidate.source==CandidateSource.MEMORY)
            weights[candidate.text]?.takeIf {it.isFinite()&&it>=2.0}?:0.0 else 0.0
        if(items.none {score(it)>0.0})return items
        return items.sortedByDescending(::score)
    }

    /** Keep native selection addresses. A verified whole literal can own its text;
     * a native prefix/repair cannot absorb an exact recalled word's whole-input commit.
     * For auxiliary duplicates, exact evidence wins without inventing any evidence. */
    fun mergeRecall(items:List<Candidate>,rawLength:Int):List<Candidate> {
        val native=items.filter {it.source==CandidateSource.NATIVE}
        val nativeWords=native.map {it.text}.toHashSet()
        val wholeNative=native.filter {rawLength>=0&&it.corrections.isEmpty()&&it.consumedRaw==rawLength}.map {it.text}.toHashSet()
        val recalled=linkedMapOf<String,Candidate>()
        items.filter {it.source!=CandidateSource.NATIVE}.forEach {candidate->
            val previous=recalled[candidate.text]
            if(previous==null||previous.exactMatch!=true&&candidate.exactMatch==true)recalled[candidate.text]=candidate
        }
        val seen=hashSetOf<String>()
        return items.filter {candidate->
            candidate.source==CandidateSource.NATIVE||
                candidate===recalled[candidate.text]&&candidate.text !in wholeNative&&
                (candidate.text !in nativeWords||candidate.exactMatch==true)&&seen.add(candidate.text)
        }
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
    fun rankLocal(items:List<Candidate>,weights:Map<String,Double>,protectedCount:Int=0,savedWords:Map<String,Double> = emptyMap(),rawLength:Int=-1):List<Candidate> {
        if(weights.isEmpty()&&savedWords.isEmpty())return items
        val keep=protectedCount.coerceIn(0,items.size)
        // Learning may reorder genuine homophones. It must not turn a decoder's
        // literal leading word into a different spelling just because the repaired
        // word was recently used often (shenqi -> shengqi).
        val literalLead=items.firstOrNull {it.source==CandidateSource.NATIVE&&it.index==0}
            ?.let {it.corrections.isEmpty()&&it.exactMatch!=false&&(rawLength<0||it.consumedRaw<0||it.consumedRaw==rawLength)}==true
        val wholeLiteral=rawLength>=0&&items.any {candidate->
            candidate.exactMatch==true||candidate.source==CandidateSource.NATIVE&&candidate.corrections.isEmpty()&&candidate.consumedRaw==rawLength
        }
        val exactRecallWords=items.asSequence().filter {it.source==CandidateSource.MEMORY&&it.exactMatch==true}.map {it.text}.toHashSet()
        data class Ranked(val candidate:Candidate,val score:Double,val preferred:Boolean,val saved:Boolean,val repaired:Boolean)
        val ranked=items.drop(keep).map {candidate->
            val saved=savedWords[candidate.text]?.takeIf {it.isFinite()&&it>0}?:0.0
            val learned=maxOf(saved,weights[candidate.text]?.takeIf {it.isFinite()&&it>0}?:0.0)
            val prior=if(candidate.source==CandidateSource.NATIVE)when(candidate.index){0->6.0;1->3.0;else->0.0}else 0.0
            val score=maxOf(prior,3.0*learned)
            val local=candidate.source==CandidateSource.NATIVE||candidate.source==CandidateSource.MEMORY
            val repaired=candidate.corrections.isNotEmpty()||candidate.exactMatch==false
            val partial=rawLength>=0&&candidate.consumedRaw in 0 until rawLength
            // A legacy span is not proof of whole consumption. Keep its address
            // selectable, but let the same-text exact recall own whole-word confirmation.
            val unknownDuplicate=candidate.source==CandidateSource.NATIVE&&candidate.consumedRaw<0&&candidate.text in exactRecallWords
            val blocked=wholeLiteral&&(repaired||partial||unknownDuplicate)||literalLead&&repaired
            Ranked(candidate,score,local&&score>=3.0&&!blocked,saved>0.0,blocked)
        }.sortedWith(Comparator {a,b->
            when {
                a.preferred!=b.preferred->if(a.preferred)-1 else 1
                a.preferred->compareValues(b.score,a.score).takeIf {it!=0}?:compareValues(b.saved,a.saved)
                // The native translator already organizes real coverage groups.
                // Unrelated heat must not send every prefix behind weak whole repairs.
                else->0
            }
        })
        return items.take(keep)+ranked.map {it.candidate}
    }
}
