package me.djyx.modularime.engine

import android.content.Context
import android.os.Handler
import android.os.Looper
import me.djyx.modularime.core.AssociationLexicon
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.Executors

class AssociationEngine(private val context:Context) {
    private val worker=Executors.newSingleThreadExecutor()
    private val main=Handler(Looper.getMainLooper())
    private var lexicon:AssociationLexicon?=null
    @Volatile private var closed=false
    fun suggest(prefix:String,weights:Map<String,Double> = emptyMap(),result:(Result<List<String>>)->Unit){worker.execute {
        val answer=runCatching {
            val dictionary=lexicon?:run {
                val bytes=context.assets.open("associations.tsv").use {it.readBytes()}
                val expected=JSONObject(context.assets.open("association-pack.json").bufferedReader().use {it.readText()}).getString("sha256")
                check(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}==expected)
                AssociationLexicon(bytes.toString(Charsets.UTF_8).lineSequence()).also {lexicon=it}
            }
            dictionary.suggest(prefix,weights=weights)
        };main.post {if(!closed)result(answer)}
    }}
    fun close(){closed=true;worker.shutdown();main.removeCallbacksAndMessages(null)}
}
