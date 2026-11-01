package me.djyx.modularime.core

/** Ephemeral confirmed fragments from one shrinking native composition, never editor history. */
class SelectedPhrase {
    data class Step(val text:String,val continued:Boolean,val complete:Boolean,val spelling:String="")
    private var epoch=Long.MIN_VALUE
    private var suffix=""
    private var prefix=""
    private var originalSpelling=""
    val pending get()=prefix.isNotEmpty()
    fun clear(){epoch=Long.MIN_VALUE;suffix="";prefix="";originalSpelling=""}

    fun advance(session:Long,before:String,result:EngineFrame,chosen:Boolean,verified:Boolean,allowed:Boolean):Step? {
        if(epoch!=session){clear();epoch=session}
        if(!allowed){clear();return null}
        if(pending&&before!=suffix){clear();epoch=session}
        if(!chosen){
            if(result.commit.isNotEmpty()||pending&&result.raw!=suffix)clear()
            return null
        }
        if(result.commit.isEmpty()){
            if(pending&&result.raw!=suffix)clear()
            return null
        }
        val remainder=result.raw.trimStart('\'')
        val word=result.commit
        if(!verified||before.isEmpty()||before.length>2048||remainder.length>=before.length||!before.endsWith(remainder)||
            word.length>128||word.codePoints().anyMatch {Character.UnicodeScript.of(it)!=Character.UnicodeScript.HAN}){
            clear();return null
        }
        val continued=pending
        if(!continued)originalSpelling=before
        val joined=prefix+word
        if(joined.length>128){clear();return null}
        if(remainder.isEmpty()){
            val spelling=originalSpelling
            clear()
            return if(continued)Step(joined,true,true,spelling)else null
        }
        prefix=joined;suffix=result.raw
        return Step(joined,continued,false)
    }
}
