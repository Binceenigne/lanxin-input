package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test
import java.util.ArrayDeque
import java.util.concurrent.Executor

class LatestOnlyTaskQueueTest {
    @Test fun runningMatcherObservesReplacementAndStopsBeforeTheNextExpensiveStep(){
        val worker=Manual();val delivery=Manual();val queue=LatestOnlyTaskQueue(worker,delivery)
        val steps=mutableListOf<Int>();val values=mutableListOf<Int>()
        queue.submitCancellable({cancelled->
            steps+=1;assertFalse(cancelled())
            queue.submit({2}){values+=it.getOrThrow()}
            assertTrue(cancelled());if(!cancelled())steps+=99;1
        }){values+=it.getOrThrow()}
        worker.drain();delivery.drain();assertEquals(listOf(1),steps);assertEquals(listOf(2),values)
    }
    @Test fun cancelAndCloseInvalidateRunningCooperativeTokens(){
        for(close in listOf(false,true)){
            val worker=Manual();val delivery=Manual();val queue=LatestOnlyTaskQueue(worker,delivery)
            var delivered=false
            queue.submitCancellable({cancelled->assertFalse(cancelled());if(close)queue.close()else queue.cancel();assertTrue(cancelled());7}){delivered=true}
            worker.drain();delivery.drain();assertFalse(delivered)
        }
    }
    private class Manual:Executor {
        val tasks=ArrayDeque<Runnable>()
        override fun execute(command:Runnable){tasks.add(command)}
        fun drain(){while(tasks.isNotEmpty())tasks.removeFirst().run()}
    }
    @Test fun queuedQueriesCollapseToNewestWithoutWaitingForTypingToStop(){
        val worker=Manual();val delivery=Manual();val queue=LatestOnlyTaskQueue(worker,delivery)
        val computed=mutableListOf<Int>();val delivered=mutableListOf<Int>()
        repeat(30){value->queue.submit({computed.add(value);value}){delivered.add(it.getOrThrow())}}
        assertEquals(1,worker.tasks.size);worker.drain();delivery.drain()
        assertEquals(listOf(29),computed);assertEquals(listOf(29),delivered)
        queue.submit({30}){delivered.add(it.getOrThrow())};worker.drain();delivery.drain();assertEquals(listOf(29,30),delivered)
    }
    @Test fun runningQueryCanFinishWhileOnlyLatestReplacementIsComputed(){
        val worker=Manual();val delivery=Manual();val queue=LatestOnlyTaskQueue(worker,delivery)
        val computed=mutableListOf<Int>();val delivered=mutableListOf<Int>()
        queue.submit({
            computed.add(1)
            queue.submit({computed.add(2);2}){delivered.add(it.getOrThrow())}
            queue.submit({computed.add(3);3}){delivered.add(it.getOrThrow())}
            1
        }){delivered.add(it.getOrThrow())}
        worker.drain();delivery.drain()
        assertEquals(listOf(1,3),computed);assertEquals(listOf(3),delivered)
    }
    @Test fun cancellationAndNewerSubmissionInvalidateAlreadyPostedDelivery(){
        val worker=Manual();val delivery=Manual();val queue=LatestOnlyTaskQueue(worker,delivery)
        val values=mutableListOf<Int>()
        queue.submit({1}){values.add(it.getOrThrow())};worker.drain();queue.cancel();delivery.drain();assertTrue(values.isEmpty())
        queue.submit({2}){values.add(it.getOrThrow())};worker.drain()
        queue.submit({3}){values.add(it.getOrThrow())};delivery.drain();assertTrue(values.isEmpty())
        worker.drain();delivery.drain();assertEquals(listOf(3),values)
        queue.submit({4}){values.add(it.getOrThrow())};worker.drain();queue.close();delivery.drain()
        queue.submit({5}){values.add(it.getOrThrow())};worker.drain();delivery.drain();assertEquals(listOf(3),values)
    }
    @Test fun oneFailedQueryDoesNotStopTheNextQuery(){
        val worker=Manual();val delivery=Manual();val queue=LatestOnlyTaskQueue(worker,delivery)
        var failed=false;var value=0
        queue.submit<Int>({error("synthetic failure")}){failed=it.isFailure};worker.drain();delivery.drain();assertTrue(failed)
        queue.submit({7}){value=it.getOrThrow()};worker.drain();delivery.drain();assertEquals(7,value)
    }
}
