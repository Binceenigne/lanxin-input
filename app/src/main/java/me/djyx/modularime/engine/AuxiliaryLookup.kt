package me.djyx.modularime.engine

import android.os.Handler
import android.os.Looper
import android.os.Process
import me.djyx.modularime.core.LatestOnlyTaskQueue
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** One running query and one replaceable pending query; no debounce or Rime queue sharing. */
class AuxiliaryLookup:AutoCloseable {
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor {task->Thread({Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);task.run()},"ime-auxiliary")}
    private val latest=LatestOnlyTaskQueue(worker,Executor {main.post(it)})
    fun <T> submit(query:()->T,result:(Result<T>)->Unit)=latest.submit(query,result)
    fun <T> submitCancellable(query:(cancelled:()->Boolean)->T,result:(Result<T>)->Unit)=latest.submitCancellable(query,result)
    fun cancel()=latest.cancel()
    override fun close(){latest.close();worker.shutdown();main.removeCallbacksAndMessages(null)}
}
