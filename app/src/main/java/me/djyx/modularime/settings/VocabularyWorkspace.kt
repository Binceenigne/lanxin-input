package me.djyx.modularime.settings

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.ai.VocabularyExpansionClient
import me.djyx.modularime.data.*
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.Executors

/** App-only vocabulary controller. File work never blocks WebView/IME's main thread.
 * Network work exists only after an explicit foreground start; finished stages survive pause. */
class VocabularyWorkspace(
    private val context:Context,private val prefs:AppPrefs,private val secrets:SecretStore,
    private val allowed:()->Boolean,private val changed:()->Unit,private val notice:(String)->Unit,
    private val operation:(JSONObject)->Unit,
    private val expansion:VocabularyExpansionClient=VocabularyExpansionClient()
) {
    companion object {
        val mutationActions=setOf("saveWord","removeWord","clearWords","addVocabularyWords","removeExternalDictionary")
        val actions=mutationActions+setOf("openVocabulary","closeVocabulary","queryVocabulary","previewExternalDictionary","refreshVocabularyReview",
            "setVocabularyReviewPeriod","startVocabularyExpansion","pauseVocabularyExpansion","resumeVocabularyExpansion","cancelVocabularyExpansion",
            "acceptVocabularyExpansion","snoozeVocabularyReview","clearVocabularyReview")
    }
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor {r->Thread(r,"vocabulary-workspace")}
    private val lexicon=PersonalLexicon(prefs)
    private val external=ExternalLexiconStore(context)
    private val review=VocabularyReviewStore(context)
    @Volatile private var closed=false
    @Volatile private var foreground=false
    @Volatile private var opened=false
    @Volatile private var launchVersion=0L
    @Volatile private var runVersion=0L
    private var queryVersion=0L
    private var previewVersion=0L
    private var offset=0;private var limit=100;private var query="";private var source="all";private var language=""
    private var pending=0
    @Volatile private var reviewing=false
    private var page=JSONObject().put("items",JSONArray()).put("total",0).put("offset",0).put("limit",100).put("hasMore",false)
    private var sources=JSONArray()
    private var preview:JSONObject?=null
    private var reviewUi:JSONObject?=null
    private var status=""
    private var reviewStatus="idle";private var reviewMessage="";private var completedScenes=0;private var totalScenes=0;private var thinking=false
    val busy get()=pending>0||reviewing
    fun ui():JSONObject=JSONObject().put("vocabularyPage",page).put("personalWords",page.optJSONArray("items")?:JSONArray())
        .put("externalDictionaries",sources).put("externalDictionaryPreview",preview?:JSONObject.NULL).put("vocabularyStatus",status)
        .put("vocabularyReview",reviewUi?.let {it.put("busy",reviewing).put("status",reviewStatus).put("message",reviewMessage)
            .put("completedScenes",completedScenes).put("totalScenes",totalScenes).put("thinking",thinking)}?:JSONObject.NULL)
    private fun post(action:()->Unit){main.post {if(!closed)action()}}
    fun onResume(){foreground=true;if(opened)refresh()}
    fun onPause(){foreground=false;pause()}
    fun settingsChanged(){pause()}
    fun close(){onPause();closed=true;expansion.close();worker.shutdown()}
    private fun refresh(){
        val version=++queryVersion;val off=offset;val count=limit;val text=query;val origin=source;val lang=language
        worker.execute {
            val result=runCatching {lexicon.warmUp();external.warmUp();var snapshot=review.snapshot()
                val checkpoint=snapshot.checkpoint
                if(!reviewing&&checkpoint!=null&&checkpoint.stage in setOf("analysis","expansion","saving"))snapshot=review.saveCheckpoint(checkpoint.copy(stage="paused"))
                Triple(lexicon.page(off,count,text,origin,lang),external.sourcesJson(),snapshot.toJson())}
            post {if(version!=queryVersion)return@post
                result.onSuccess {(p,s,r)->page=p;sources=s;reviewUi=r;status="本机保存"
                    if(!reviewing){val cp=r.optJSONObject("checkpoint");reviewStatus=cp?.optString("stage")?:"idle";completedScenes=cp?.optJSONArray("completedSceneIds")?.length()?:0;totalScenes=cp?.optJSONArray("scenes")?.length()?:0}
                }.onFailure {status="读取未完成，请重试"}
                changed()
            }
        }
    }
    private fun ack(data:JSONObject,result:Result<String>){
        val id=data.optString("requestId")
        if(id.matches(Regex("[A-Za-z0-9_-]{1,100}")))operation(JSONObject().put("id",id).put("success",result.isSuccess)
            .put("message",result.getOrElse {it.message?.takeIf {m->m.length<=120}?:"词库操作未完成，请重试"}))
        else result.exceptionOrNull()?.let {notice("词库操作未完成，请检查文件格式与本地空间")}
    }
    private fun mutate(data:JSONObject,action:()->String){
        pending++;changed()
        worker.execute {
            val result=runCatching {lexicon.warmUp();action()}
            post {pending=(pending-1).coerceAtLeast(0);ack(data,result);refresh();changed()}
        }
    }
    fun handle(data:JSONObject):Boolean {
        val action=data.optString("action");if(action !in actions)return false
        when(action){
            "openVocabulary"->{opened=true;refresh()}
            "closeVocabulary"->{opened=false;pause()}
            "queryVocabulary"->{offset=data.optInt("offset",0).coerceAtLeast(0);limit=data.optInt("limit",100).coerceIn(1,200)
                query=data.optString("query").take(200);source=data.optString("source","all");language=data.optString("language");refresh()}
            "addVocabularyWords"->{val text=data.getString("text");require(text.length<=20000);mutate(data){
                val result=lexicon.addWords(text);review.recordAdded(text.lineSequence().filter {it.isNotBlank()}.toList(),"manual",!prefs.flag("private")&&prefs.flag("learning",true))
                if(result.added==0)"词条已存在"else "已添加 ${result.added} 条"+if(result.pending.isNotEmpty())"，${result.pending.size} 条待补充读音"else""
            }}
            "saveWord"->{val item=JSONObject(data.getJSONObject("entry").toString());mutate(data){
                val phrase=lexicon.phraseText(item.optString("id"))
                if(phrase!=null)PhraseStore(context).update(phrase,item.getString("word"))else lexicon.upsert(item)
                "词条已保存"
            }}
            "removeWord"->{val id=data.getString("id");mutate(data){lexicon.removeCombined(id);"词条已删除"}}
            "clearWords"->mutate(data){lexicon.clear();PhraseStore(context).replaceAll(emptyList());"个人词库已清空"}
            "removeExternalDictionary"->{val id=data.getString("id");mutate(data){external.remove(id);"外部词库及文件已删除"}}
            "previewExternalDictionary"->{val id=data.getString("id");val off=data.optInt("offset",0);val size=data.optInt("limit",100).coerceIn(1,100);val version=++previewVersion
                preview=null;changed();worker.execute {val result=runCatching {external.preview(id,off,size)}
                    post {if(version==previewVersion){result.onSuccess {preview=it}.onFailure {notice("无法预览这个词库，请刷新后重试")};changed()}}}}
            "refreshVocabularyReview"->refresh()
            "setVocabularyReviewPeriod"->{val days=data.getInt("days");require(days in setOf(3,7));reviewLocal {review.setPeriodDays(days)}}
            "snoozeVocabularyReview"->reviewLocal {review.snooze()}
            "clearVocabularyReview"->{runVersion++;pause();reviewLocal {review.clear()}}
            "startVocabularyExpansion"->start(data.optString("periodId"),false)
            "resumeVocabularyExpansion"->start("",true)
            "pauseVocabularyExpansion"->pause()
            "cancelVocabularyExpansion"->{runVersion++;launchVersion++;reviewing=false;expansion.cancel();reviewMessage="本次已停止，已加入的词保留";reviewLocal {review.cancelReview()}}
            "acceptVocabularyExpansion"->{require(allowed());val words=data.getJSONArray("words").let {a->require(a.length()<=2000);(0 until a.length()).map {a.getString(it)}}
                mutate(data){val unique=words.distinct();val result=lexicon.addWords(unique,"ai",allowed());check(result.added+result.duplicates==unique.size){"授权已变化，未完整加入词库"};review.markAccepted(unique);"已加入 ${result.added} 条词语"}}
        }
        return true
    }
    private fun reviewLocal(action:()->Any){worker.execute {val result=runCatching(action);post {if(result.isFailure)notice("本地整理记录未保存，请检查存储后重试");refresh()}}}
    fun importUri(uri:Uri){
        mutate(JSONObject()){
            val name=context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {c->if(c.moveToFirst())c.getString(0)else null}?:"导入词库"
            val bytes=context.contentResolver.openInputStream(uri)?.use {input->
                val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192);var total=0
                while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=32*1024*1024){"外部词库最多32 MiB"};out.write(buffer,0,n)};out.toByteArray()
            }?:error("无法读取所选文件")
            try {val text=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
                val saved=external.importText(name,text);"已导入 ${saved.count} 条词语"
            }finally {bytes.fill(0)}
        }
    }
    private fun pause(){
        launchVersion++;val wasBusy=reviewing;reviewing=false;expansion.pause()
        if(wasBusy){reviewStatus="paused";reviewMessage="已暂停，回到本页后可继续";thinking=false;changed()}
    }
    private fun start(periodId:String,resume:Boolean){
        if(reviewing)return
        if(!foreground||!opened||!allowed()){reviewMessage="请配置模型、开启云端授权并允许蓝心，退出私密与学习限制后重试";notice(reviewMessage);changed();return}
        reviewing=true;reviewStatus="analysis";reviewMessage="准备本周期的词语汇总…";val version=++launchVersion;val run=++runVersion;changed()
        worker.execute {
            var preparedCheckpoint:VocabularyReviewStore.Checkpoint?=null
            val prepared=runCatching {
                lexicon.warmUp();val snapshot=review.snapshot();val cp=if(resume)snapshot.checkpoint?:error("没有可继续的任务")else review.beginReview(periodId.ifBlank {snapshot.current.id})
                preparedCheckpoint=cp
                val key=secrets.get("apiKey");require(key.isNotBlank());val config=CompletionClient.Config(prefs.text("apiBase"),key,prefs.text("model"),reasoningFormat=prefs.text("aiReasoningFormat","auto"))
                Triple(config,cp,VocabularyExpansionClient.Request(cp.periodId,cp.words,lexicon.items().map {it.word},snapshot.scenes,snapshot.expanded))
            }
            post {
                if(version!=launchVersion||!foreground||!opened||!reviewing||!allowed()){
                    preparedCheckpoint?.let {saveInactive(it,run,"paused","")};return@post
                }
                prepared.onFailure {reviewing=false;reviewStatus="failed";reviewMessage=if(preparedCheckpoint==null)"当前周期没有待整理增量，或已有尚未完成的任务"else"请检查模型配置与密钥，再继续本次任务";preparedCheckpoint?.let {cp->saveInactive(cp,run,"failed",reviewMessage)};refresh()}.onSuccess {(config,cp,request)->
                    expansion.start(config,request,cp){event->receive(event,run)}
                }
            }
        }
    }
    private fun saveInactive(cp:VocabularyReviewStore.Checkpoint,run:Long,stage:String,error:String){
        if(closed)return
        worker.execute {if(run==runVersion)runCatching {review.saveCheckpoint(cp.copy(stage=stage,error=error))};post {if(run==runVersion)refresh()}}
    }
    private fun postRun(run:Long,needsRunning:Boolean=false,action:()->Unit)=post {
        if(run==runVersion&&(!needsRunning||reviewing&&foreground&&opened))action()
    }
    private fun receive(event:VocabularyExpansionClient.Event,run:Long){
        if(run!=runVersion)return
        when(event){
            is VocabularyExpansionClient.Event.CheckpointSaved->{
                val saved=worker.submit<JSONObject> {check(run==runVersion);review.saveCheckpoint(event.checkpoint).toJson()}.get()
                postRun(run){reviewUi=saved;changed()}
            }
            is VocabularyExpansionClient.Event.Progress->postRun(run,true){reviewStatus=event.stage;reviewMessage=event.message;completedScenes=event.completedScenes;totalScenes=event.totalScenes;thinking=event.thinking;changed()}
            is VocabularyExpansionClient.Event.Completed->{
                worker.execute {
                    if(run!=runVersion)return@execute
                    val result=runCatching {
                        check(!closed&&foreground&&opened&&reviewing&&allowed()){"页面或授权已变化，结果尚未加入词库"}
                        val words=event.checkpoint.candidates.map {it.word}.distinct()
                        val added=lexicon.addWords(words,"ai",allowed())
                        check(added.added+added.duplicates==words.size&&allowed()){"授权已变化，未完整加入词库"}
                        check(run==runVersion){"任务已变更"};review.finishReview(event.checkpoint,words)
                        "已加入 ${added.added} 条相关词，去重 ${added.duplicates} 条"+if(added.pending.isNotEmpty())"；${added.pending.size} 条已保存，待补读音"else""
                    }
                    if(result.isFailure&&run==runVersion)runCatching {review.saveCheckpoint(event.checkpoint.copy(stage="failed",error="保存尚未完成，可继续重试"))}
                    postRun(run){reviewing=false;thinking=false;reviewStatus=if(result.isSuccess)"complete"else"failed";reviewMessage=result.getOrElse {"词库保存未完成，可继续重试"};refresh()}
                }
            }
            is VocabularyExpansionClient.Event.Paused->postRun(run){reviewing=false;thinking=false;reviewStatus="paused";refresh()}
            is VocabularyExpansionClient.Event.Cancelled->postRun(run){reviewing=false;thinking=false;reviewStatus="cancelled";refresh()}
            is VocabularyExpansionClient.Event.Failed->postRun(run){reviewing=false;thinking=false;reviewStatus="failed";reviewMessage=event.message;refresh()}
        }
    }
}
