package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executor

class OrderedBatchQueueTest {
    private class Worker:Executor {val jobs=ArrayDeque<Runnable>();override fun execute(command:Runnable){jobs.add(command)};fun drain(){while(jobs.isNotEmpty())jobs.removeFirst().run()}}
    @Test fun mergesOnlyTheConsecutiveUnstartedTailWithoutLosingItems(){
        val worker=Worker();val queue=OrderedBatchQueue<Char>(worker);val groups=mutableListOf<String>()
        "sjsjksj".forEach {queue.submit(it,"one"){groups.add(it.joinToString(""))}}
        assertEquals(1,worker.jobs.size);worker.drain();assertEquals(listOf("sjsjksj"),groups)
    }
    @Test fun controlAndOwnerBoundariesKeepTheirOriginalFifoPosition(){
        val worker=Worker();val queue=OrderedBatchQueue<Char>(worker);val seen=mutableListOf<String>()
        queue.submit('a',"one"){seen.add(it.joinToString(""))};queue.submit('b',"one"){seen.add(it.joinToString(""))}
        queue.barrier {seen.add("commit")};queue.submit('c',"one"){seen.add(it.joinToString(""))}
        queue.submit('d',"two"){seen.add(it.joinToString(""))};queue.submit('e',"one"){seen.add(it.joinToString(""))}
        worker.drain();assertEquals(listOf("ab","commit","c","d","e"),seen)
    }
    @Test fun aRunningDecodeIsFrozenButCadenceWaitStillCollectsNewSource(){
        val worker=Worker();val queue=OrderedBatchQueue<Char>(worker);val seen=mutableListOf<String>()
        queue.submit('a',"one",before={queue.submit('b',"one"){seen.add("wrong")}}){items->
            seen.add(items.joinToString(""));queue.submit('c',"one"){seen.add(it.joinToString(""))}
        }
        worker.drain();assertEquals(listOf("ab","c"),seen)
    }
    @Test fun boundedBatchesDoNotReorderTheOverflow(){
        val worker=Worker();val queue=OrderedBatchQueue<Int>(worker,2);val groups=mutableListOf<List<Int>>()
        (0..4).forEach {queue.submit(it,1){groups.add(it)}};worker.drain()
        assertEquals(listOf(listOf(0,1),listOf(2,3),listOf(4)),groups)
    }
}
