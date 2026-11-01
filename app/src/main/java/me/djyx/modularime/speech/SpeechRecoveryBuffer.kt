package me.djyx.modularime.speech

/** At most 30 seconds of current capture, RAM only. Overflow never masquerades as
 * a complete recording; every retained PCM cell is zeroed on transfer/cancellation. */
internal class SpeechRecoveryBuffer(private val capacity:Int=16_000*30) {
    private var samples=ShortArray(capacity)
    private var count=0
    private var overflow=false
    @Synchronized fun append(pcm:ShortArray,length:Int){
        if(overflow)return
        if(length>samples.size-count){overflow=true;samples.fill(0);count=0;return}
        pcm.copyInto(samples,count,0,length);count+=length
    }
    @Synchronized fun take():FloatArray? {
        val result=if(overflow||count==0)null else FloatArray(count){samples[it]/32768f}
        clear();return result
    }
    @Synchronized fun clear(){samples.fill(0);count=0;overflow=false}
    companion object {
        fun preserve(prior:String,recovered:String)=if(prior.isBlank()||recovered.startsWith(prior))recovered.ifBlank {prior}else prior
    }
}
