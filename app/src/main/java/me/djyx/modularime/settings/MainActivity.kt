package me.djyx.modularime.settings

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import me.djyx.modularime.BuildConfig
import me.djyx.modularime.R
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.ai.AccessibilityCaptureService
import me.djyx.modularime.core.*
import me.djyx.modularime.data.*
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.speech.MicrophonePermissionActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Settings only. The IME is a separate native InputMethodService, never a WebView. */
class MainActivity:ComponentActivity() {
    private companion object {
        // A document transfer can outlive an Activity recreation or a native dictionary callback.
        val bundleWorker=Executors.newSingleThreadExecutor()
        val bundleOperation=AtomicBoolean(false)
    }
    private lateinit var prefs:AppPrefs
    private lateinit var secrets:SecretStore
    private lateinit var container:SettingsWebContainer
    private val testClient=CompletionClient()
    private val keywordClient=CompletionClient()
    private var keywordReviewBusy=false
    private var keywordReviewStatus=""
    private var keywordSuggestion=""
    private var keywordGeneration=0
    private val io=Executors.newSingleThreadExecutor()
    private var destroyed=false
    private var navigationVersion=1
    private var installedApps=JSONArray()
    private var appsLoading=false
    private var appsError=""
    private var bundleBusy=false
    private var bundlePickerPending=false
    private var bundleSelection=setOf<String>()
    private var inputMethodReceiverRegistered=false
    private val resourceListener:()->Unit={publish()}
    private val preferenceListener=SharedPreferences.OnSharedPreferenceChangeListener {_,key->
        if(key in setOf("aiConsent","aiKeywordReview","private","learning","aiApps","excludedApps","apiBase","model","phrasesRevision","resetLearning","aiKeywords"))cancelKeywordReview()
        publish()
    }
    private val inputMethodReceiver=object:BroadcastReceiver(){
        override fun onReceive(context:Context,intent:Intent){if(intent.action==Intent.ACTION_INPUT_METHOD_CHANGED)publish()}
    }
    private val imagePicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)importAsset(uri,true)}
    private val audioPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)importAsset(uri,false)}
    private val bundleExport=registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->bundlePickerPending=false;if(uri!=null)transferBundle(uri,true)else {bundleBusy=false;publish()}}
    private val bundleImport=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->bundlePickerPending=false;if(uri!=null)transferBundle(uri,false)else {bundleBusy=false;publish()}}
    private val flags=mapOf("animations" to true,"clipboardHistory" to true,"haptic" to true,"sound" to false,"flick" to true,"longPressHints" to true,"aiConsent" to false,"aiInline" to false,"aiInputMode" to false,"aiProofread" to false,"aiWake" to false,"aiKeywordReview" to false,"private" to false,"learning" to true)
    private val ranges=mapOf("rowHeight" to Triple(40,76,62),"keyboardWidth" to Triple(65,100,100),"keyboardOffset" to Triple(0,100,50),"keyFontSize" to Triple(14,25,20),"radiusDp" to Triple(0,24,8),"borderDp" to Triple(0,3,0),"gapDp" to Triple(0,8,2),"bottomMargin" to Triple(0,64,16),"bottomIconSize" to Triple(18,38,28),"bottomHeight" to Triple(42,96,54),"imageOpacity" to Triple(0,100,60),"vibrationMs" to Triple(0,40,0),"amplitude" to Triple(1,255,80),"volume" to Triple(0,100,25),"flickDp" to Triple(12,32,16),"aiDelay" to Triple(200,2000,500),"aiInlineDelay" to Triple(200,2000,500),"aiSpellDelay" to Triple(200,3000,1000),"aiWriteVariants" to Triple(1,3,1),"aiLength" to Triple(20,300,60),"aiVariants" to Triple(1,3,3))
    private val choices=mapOf("aiPreviewMode" to listOf("visual","composing"),"appTheme" to listOf("system","light","dark"),"colorMode" to listOf("custom","system","light","dark"),"theme" to ThemeTokens.presets.map {it.id},"keyStyle" to listOf("bare","outline","filled"),"bottomMode" to listOf("accessory","system"),"vibrationPolicy" to listOf("follow_dnd","always"),"mode" to InputMode.values().map {it.name},"aiThinking" to listOf("disabled","low","medium","high"))
    private val texts=mapOf("aiPreviewMode" to "composing","appTheme" to "system","colorMode" to "custom","theme" to "blue","keyStyle" to "bare","bottomMode" to "system","vibrationPolicy" to "follow_dnd","mode" to "ZH26","toolbar" to Layouts.defaultToolbar.joinToString(","),"bottomActions" to "ime,hide","flickMap" to "","apiBase" to "https://nl.easyclin.cn/v1","model" to "deepseek-flash","aiApps" to "","aiScenarios" to "{}","aiWakeWord" to "小蓝","aiWakeRules" to AiPreferences.DEFAULT_WAKE_RULES,"aiKeywords" to "","aiThinking" to "low","excludedApps" to "")

    override fun onCreate(state:Bundle?) {
        setTheme(R.style.SettingsTheme)
        super.onCreate(state);prefs=AppPrefs(this);secrets=SecretStore(this)
        bundleSelection=state?.getStringArrayList("bundleSelection")?.filter {it in PreferenceBundle.groups}?.toSet().orEmpty()
        bundlePickerPending=state?.getBoolean("bundlePickerPending",false)?:false;bundleBusy=bundlePickerPending
        if(!prefs.raw.contains("rowHeight") && prefs.raw.contains("keyHeight"))prefs.put("rowHeight",prefs.number("keyHeight",54).coerceIn(40,76))
        container=SettingsWebContainer(this,::publish,{payload->
            runOnUiThread {if(!destroyed)runCatching {command(JSONObject(payload))}.onFailure {
                notifyUser("操作未完成，请检查配置或资源状态后重试");publish()
            }}
        },{Toast.makeText(this,"设置页面已停止，请重新打开应用",Toast.LENGTH_LONG).show();finish()})
        container.start()
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true){
            override fun handleOnBackPressed(){if(container.loaded)container.evaluate("window.onNativeBack?.()")else finish()}
        })
        ResourcePreparation.listen(resourceListener)
        prefs.raw.registerOnSharedPreferenceChangeListener(preferenceListener)
        ContextCompat.registerReceiver(this,inputMethodReceiver,IntentFilter(Intent.ACTION_INPUT_METHOD_CHANGED),ContextCompat.RECEIVER_EXPORTED)
        inputMethodReceiverRegistered=true
        ResourcePreparation.start(this)
        ResourcePreparation.checkInk()
        loadApps()
        updateAppearance()
    }
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);navigationVersion++;publish()}
    override fun onSaveInstanceState(outState:Bundle){outState.putStringArrayList("bundleSelection",ArrayList(bundleSelection));outState.putBoolean("bundlePickerPending",bundlePickerPending);super.onSaveInstanceState(outState)}
    override fun onResume(){super.onResume();if(::container.isInitialized){container.resume();publish();ResourcePreparation.checkInk()}}
    override fun onWindowFocusChanged(hasFocus:Boolean){super.onWindowFocusChanged(hasFocus);if(hasFocus&&::prefs.isInitialized&&::container.isInitialized)publish()}
    override fun onPause(){testClient.cancel();cancelKeywordReview();if(::container.isInitialized)container.pause();super.onPause()}
    override fun onDestroy(){destroyed=true;ResourcePreparation.remove(resourceListener);if(inputMethodReceiverRegistered)unregisterReceiver(inputMethodReceiver);if(::prefs.isInitialized)prefs.raw.unregisterOnSharedPreferenceChangeListener(preferenceListener);if(::container.isInitialized)container.destroy();testClient.close();keywordClient.close();io.shutdown();super.onDestroy()}
    private fun requiredInk()=prefs.text("settingsRequiredInk").split(',').filter {it in ResourcePreparation.languages}.distinct()
    private fun updateAppearance(){
        val dark=when(prefs.text("appTheme","system")){"dark"->true;"light"->false;else->(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES}
        container.appearance(dark)
    }
    private fun snapshot():JSONObject {
        val p=JSONObject();flags.forEach {(k,v)->p.put(k,prefs.flag(k,v))};ranges.forEach {(k,v)->p.put(k,prefs.number(k,v.third))};texts.forEach {(k,v)->p.put(k,prefs.text(k,v))};p.put("model","deepseek-flash");p.put("toolbar",prefs.toolbarItems().joinToString(","))
        ThemeTokens.presets.forEach {theme->for(key in listOf("canvas","candidate","label","muted","accent","accent2","fill","border"))p.put("color.${theme.id}.$key",prefs.text("color.${theme.id}.$key"))}
        val imm=getSystemService(InputMethodManager::class.java)
        val enabled=imm.enabledInputMethodList.any {it.packageName==packageName}
        val selected=Settings.Secure.getString(contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/")==true
        val themes=JSONArray(ThemeTokens.presets.map {theme->
            val colors=JSONObject()
            mapOf("canvas" to theme.canvas,"candidate" to theme.candidate,"label" to theme.label,"muted" to theme.muted,"accent" to theme.accent,"accent2" to theme.accent2,"fill" to theme.fill,"border" to theme.border).forEach {(key,value)->colors.put(key,"#%06X".format(value and 0xffffff))}
            JSONObject().put("id",theme.id).put("title",theme.title).put("colors",colors)
        })
        val phrases=runCatching {PhraseStore(this).all()}.getOrDefault(emptyList())
        return JSONObject().put("phrasePreviews",JSONArray(phrases.map {TextSafety.headCodePoints(it,100)})).put("phraseRevision",prefs.number("phrasesRevision",0)).put("prefs",p).put("version",BuildConfig.VERSION_NAME).put("resources",ResourcePreparation.json())
            .put("onboarded",prefs.number("onboardingVersion",0)>=2).put("enabled",enabled).put("selected",selected)
            .put("ink",ResourcePreparation.inkJson()).put("inkDownloading",ResourcePreparation.downloadsJson())
            .put("inkErrors",ResourcePreparation.inkErrorsJson()).put("requiredInk",JSONArray(requiredInk()))
            .put("apiKeyConfigured",getSharedPreferences("encrypted",MODE_PRIVATE).contains("apiKey"))
            .put("accessibilityCaptureSupported",android.os.Build.VERSION.SDK_INT>=30)
            .put("accessibilityCaptureReady",AccessibilityCaptureService.ready())
            .put("darkSystem",(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES)
            .put("microphoneGranted",checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
            .put("reduceMotion",Settings.Global.getFloat(contentResolver,Settings.Global.ANIMATOR_DURATION_SCALE,1f)==0f)
            .put("backgroundConfigured",File(filesDir,"keyboard-background").isFile).put("soundConfigured",File(filesDir,"key-sound").isFile)
            .put("themes",themes).put("actions",JSONObject(Layouts.actions))
            .put("editorPackage",intent.getStringExtra("editorPackage").orEmpty())
            .put("installedApps",installedApps).put("appsLoading",appsLoading).put("appsError",appsError)
            .put("bundleBusy",bundleBusy)
            .put("keywordReview",JSONObject().put("busy",keywordReviewBusy).put("status",keywordReviewStatus).put("suggestion",keywordSuggestion).put("lastAt",prefs.raw.getLong("aiKeywordReviewAt",0L)))
            .put("navigation",JSONObject().put("id",navigationVersion).put("page",intent.getStringExtra("page").orEmpty().let {if(it in setOf("ai","backup","tools"))it else ""}).put("feature",intent.getStringExtra("aiFeature").orEmpty().let {if(it in setOf("ghost","inline","spell","write","reply","wake","keywords","panel","proofread","translate"))it else ""}))
    }
    private fun publish(){if(!destroyed&&::container.isInitialized){updateAppearance();container.evaluate("window.onNativeState?.(${snapshot()})")}}
    private fun notifyUser(message:String){if(!destroyed&&::container.isInitialized)container.evaluate("window.onNativeNotice?.(${JSONObject.quote(message)})")}
    private fun command(data:JSONObject){
        when(data.getString("action")) {
            "ready"->publish()
            "editPhrase"->{
                val original=if(data.has("index")&&!data.isNull("index")){
                    require(data.optInt("revision",-1)==prefs.number("phrasesRevision",0)){"常用语已更新，请重新打开"}
                    PhraseStore(this).all().getOrNull(data.getInt("index"))?:error("常用语已更新")
                }else null
                cancelKeywordReview();startActivity(Intent(this,PhraseEditorActivity::class.java).putExtra("original",original))
            }
            "openAccessibilityCapture"->startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            "set"->{
                val k=data.getString("key")
                when {
                    k in flags->prefs.put(k,data.getBoolean("value"))
                    k in ranges->{val r=ranges.getValue(k);prefs.put(k,data.getInt("value").coerceIn(r.first,r.second))}
                    k in texts->{val v=data.getString("value");require(v.length<=8192);if(k in choices)require(v in choices.getValue(k));if(k=="toolbar")ToolbarConfig.validateCanonical(v);if(k=="bottomActions"){val items=v.split(',');require(items.size in 1..6 && items.all {it in Layouts.actions})};if(k=="aiScenarios")PreferenceBundle.validateScenarios(v);if(k=="aiWakeRules")AiPreferences.validateWakeRules(v);if(k=="aiKeywords")AiPreferences.validateKeywords(v);if(k=="aiApps")require(v.lineSequence().all {it.isBlank() || PreferenceBundle.validPackage(it.trim())});if(k=="aiWakeWord")require(v.isNotBlank() && v.length<=24 && v.none {it.isISOControl()});prefs.put(k,v)}
                    k.matches(Regex("color\\.(blue|light|mint|lavender|coral|cream|dark|amber)\\.(canvas|candidate|label|muted|accent|accent2|fill|border)"))->{val v=data.getString("value");require(v.isEmpty() || ThemeTokens.color(v)!=null);prefs.put(k,v)}
                    else->error("Unknown preference")
                }
                if(k in setOf("aiConsent","private","aiApps","excludedApps","apiBase","model"))testClient.cancel()
                publish()
            }
            "prepare"->ResourcePreparation.start(this)
            "finishOnboarding"->{
                check(ResourcePreparation.allReady(requiredInk()))
                check(getSystemService(InputMethodManager::class.java).enabledInputMethodList.any {it.packageName==packageName})
                check(Settings.Secure.getString(contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/")==true)
                prefs.put("onboardingVersion",2);publish()
            }
            "enable"->startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            "select"->getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            "microphone"->startActivity(Intent(this,MicrophonePermissionActivity::class.java))
            "downloadInk"->ResourcePreparation.downloadInk(data.getString("language"))
            "requireInk"->{
                val items=data.getJSONArray("languages");require(items.length()<=ResourcePreparation.languages.size)
                val selected=(0 until items.length()).map {items.getString(it)}.distinct()
                require(selected.all {it in ResourcePreparation.languages})
                prefs.put("settingsRequiredInk",selected.joinToString(","));publish()
                selected.forEach {ResourcePreparation.downloadInk(it)}
            }
            "saveKey"->{
                val key=data.getString("value");require(key.length<=8192)
                io.execute {
                    val result=runCatching {secrets.put("apiKey",key)}
                    runOnUiThread {notifyUser(if(result.isSuccess)"密钥已加密保存"else"密钥保存失败，未降级为明文存储");publish()}
                }
            }
            "testAi"->{
                if(!prefs.flag("aiConsent") || !prefs.allowed(packageName) || prefs.flag("private") || prefs.excluded(packageName)){
                    notifyUser("请先开启云端授权、允许本应用并关闭私密输入，再发起连接测试");return
                }
                notifyUser("正在测试固定句子的流式连接…")
                testClient.request(CompletionClient.Config(prefs.text("apiBase",texts.getValue("apiBase")),secrets.get("apiKey"),"deepseek-flash"),CompletionClient.Query(SessionStamp(0,0),"你好，今天","","zh")){event->
                    when(event){is CompletionClient.Event.Text->if(event.done)notifyUser("流式连接成功");is CompletionClient.Event.Error->notifyUser(event.message)}
                }
            }
            "cancelAi"->testClient.cancel()
            "aiSettingsOpened"->{if(prefs.flag("aiKeywordReview"))reviewKeywords(false)}
            "reviewKeywords"->reviewKeywords(true)
            "cancelKeywordReview"->{cancelKeywordReview();keywordReviewStatus="已取消词库关键词整理";publish()}
            "applyKeywordSuggestion"->{
                check(!keywordReviewBusy && keywordSuggestion.isNotBlank())
                prefs.put("aiKeywords",AiPreferences.validateKeywords(keywordSuggestion));keywordSuggestion="";keywordReviewStatus="已采用关键词，可继续手动调整";publish()
            }
            "refreshApps"->loadApps()
            "exportBundle","importBundle"->{
                check(!bundleBusy && !bundleOperation.get());bundleSelection=PreferenceBundle.selection(data.getJSONArray("groups"));bundleBusy=true;bundlePickerPending=true;publish()
                try{if(data.getString("action")=="exportBundle")bundleExport.launch("蓝心输入法-${java.time.LocalDate.now()}.bset")else bundleImport.launch(arrayOf("application/zip","application/octet-stream","*/*"))}
                catch(error:Exception){bundleBusy=false;bundlePickerPending=false;throw error}
            }
            "importImage"->imagePicker.launch(arrayOf("image/*"))
            "importAudio"->audioPicker.launch(arrayOf("audio/*"))
            "removeImage"->{val file=File(filesDir,"keyboard-background");check(!file.exists()||file.delete());notifyUser("已移除背景");publish()}
            "removeAudio"->{val file=File(filesDir,"key-sound");check(!file.exists()||file.delete());notifyUser("已恢复系统音效");publish()}
            "resetToolbar"->{prefs.resetToolbar();publish()}
            "clearClips"->{
                prefs.put("clipboardGeneration",prefs.number("clipboardGeneration",0)+1)
                io.execute {
                    val result=runCatching {ClipboardHistory(this).clear()}
                    runOnUiThread {if(!destroyed)notifyUser(if(result.isSuccess)"已清空本地剪贴板历史"else"清除未完成，请重试")}
                }
            }
            "resetLearning"->io.execute {
                val result=runCatching {
                    PhraseStore(this).clearUsage()
                    LocalStore(this).let {try{it.clearEnglish()}finally{it.close()}}
                    prefs.put("resetLearning",prefs.number("resetLearning",0)+1)
                }
                runOnUiThread {if(!destroyed){notifyUser(if(result.isSuccess)"已清除词频与纠错习惯；中文词库将在下次会话重置"else"清除未完成，请重试");publish()}}
            }
            "close"->finish()
            else->error("Unknown action")
        }
    }
    private fun keywordReviewAllowed()=prefs.flag("aiConsent") && prefs.allowed(packageName) && !prefs.flag("private") &&
        prefs.flag("learning",true) && !prefs.excluded(packageName)
    private fun cancelKeywordReview(){
        keywordGeneration++;keywordClient.cancel()
        if(keywordReviewBusy)keywordReviewStatus="词库关键词整理已停止"
        keywordReviewBusy=false
    }
    private fun reviewKeywords(manual:Boolean){
        if(keywordReviewBusy)return
        val now=System.currentTimeMillis()
        val last=prefs.raw.getLong("aiKeywordReviewAt",0L)
        if(!manual && last>0 && now-last in 0L until (7L*24*60*60*1000))return
        if(!keywordReviewAllowed()){
            if(manual){keywordReviewStatus="请开启云端授权、允许蓝心输入法，并关闭私密输入与本地学习限制后重试";publish()}
            return
        }
        val generation=++keywordGeneration
        keywordReviewBusy=true;keywordSuggestion="";keywordReviewStatus="正在读取已有词库与已保存常用语…";publish()
        io.execute {
            val prepared=runCatching {
                // Only existing aggregate vocabulary and explicitly saved phrases; never inspect host text or record input.
                val phrases=PhraseStore(this).all().map {it.trim()}.filter {it.length in 2..80}
                val words=LocalStore(this).englishCounts().entries.sortedByDescending {it.value}.map {it.key}.filter {it.length>=2}
                var length=0
                val source=(phrases+words).distinct().filter {it.isNotBlank() && !TextSafety.looksSecret(it)}.take(64).filter {entry->
                    if(length+entry.length+1<=1600){length+=entry.length+1;true}else false
                }.joinToString("\n")
                source to secrets.get("apiKey")
            }
            runOnUiThread {
                if(destroyed || generation!=keywordGeneration || !keywordReviewAllowed())return@runOnUiThread
                if(prepared.isFailure){keywordReviewBusy=false;keywordReviewStatus="无法读取现有词库，请重试";publish();return@runOnUiThread}
                val (source,key)=prepared.getOrThrow()
                if(source.isBlank() || key.isBlank()){
                    keywordReviewBusy=false;keywordReviewStatus=if(source.isBlank())"尚无可整理的个人词条。可先手动填写领域关键词，或保存自己的常用语。"else "请先配置 API Key";publish();return@runOnUiThread
                }
                prefs.raw.edit().putLong("aiKeywordReviewAt",now).apply()
                keywordReviewStatus="正在从已有词条整理关键词，完成后由你确认…";publish()
                keywordClient.requestWork(CompletionClient.Config(prefs.text("apiBase",texts.getValue("apiBase")),key,"deepseek-flash"),
                    CompletionClient.Work("",source,CompletionClient.Task.KEYWORDS,maxTokens=256,maxChars=512)){event->
                    if(generation!=keywordGeneration || !keywordReviewAllowed())return@requestWork
                    when(event){
                        is CompletionClient.Event.Text->if(event.done){
                            keywordReviewBusy=false
                            val result=event.text.trim()
                            keywordSuggestion=runCatching {AiPreferences.validateKeywords(result)}.getOrDefault("").takeIf {!TextSafety.looksSecret(it)}.orEmpty()
                            keywordReviewStatus=if(keywordSuggestion.isBlank())"没有可用的关键词建议，请手动填写"else "建议来自已有词条；采用后才会更新全局关键词"
                            publish()
                        }
                        is CompletionClient.Event.Error->{keywordReviewBusy=false;keywordReviewStatus=event.message;publish()}
                    }
                }
            }
        }
    }
    private fun loadApps(){
        if(appsLoading)return
        appsLoading=true;appsError="";publish()
        io.execute {
            val result=runCatching {
                val launcher=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                @Suppress("DEPRECATION")
                val apps=packageManager.queryIntentActivities(launcher,0).distinctBy {it.activityInfo.packageName}
                    .map {it.activityInfo.packageName to it.loadLabel(packageManager).toString().take(128)}
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER){it.second})
                JSONArray(apps.map {(pkg,label)->JSONObject().put("packageName",pkg).put("label",label)})
            }
            runOnUiThread {installedApps=result.getOrDefault(JSONArray());appsLoading=false;appsError=if(result.isFailure)"无法读取可启动应用，请重试或使用包名授权。"else "";publish()}
        }
    }
    private fun transferBundle(uri:Uri,export:Boolean){
        val selected=bundleSelection.toSet()
        if(selected.isEmpty()){bundleBusy=false;notifyUser("请重新选择要处理的备份分组");publish();return}
        if(!bundleOperation.compareAndSet(false,true)){bundleBusy=false;notifyUser("已有备份任务正在处理，请稍后重试");publish();return}
        notifyUser(if(export)"正在生成所选分组的备份…"else"正在检查备份格式与校验和…")
        val context=applicationContext
        bundleWorker.execute {
            val prepared=runCatching {
                if(export)PreferenceBundle.snapshot(context,selected)
                else contentResolver.openInputStream(uri).use {PreferenceBundle.read(requireNotNull(it))}
            }
            runOnUiThread {
                if(prepared.isFailure){finishBundle(export,Result.failure(prepared.exceptionOrNull()!!),false);return@runOnUiThread}
                val contents=prepared.getOrThrow()
                val dictionaries=if("dictionaries" in selected)contents.sections["dictionaries"]else null
                fun save(){bundleWorker.execute {
                    val result=runCatching {
                        if(export){contentResolver.openOutputStream(uri,"wt").use {PreferenceBundle.write(contents,requireNotNull(it))};selected}
                        else PreferenceBundle.restore(context,contents,selected)
                    }
                    runOnUiThread {finishBundle(export,result,dictionaries?.has("rimeUserDictionary")==true,if(export)null else "恢复写入未完整完成；部分词库或设置可能已恢复，请重试。")}
                }}
                if(dictionaries==null)save()
                else if(export)RimeEngine.exportUserDictionary(context){outcome->
                    outcome.onSuccess {text->dictionaries.put("rimeUserDictionary",text);save()}
                        .onFailure {finishBundle(true,Result.failure(it),false)}
                }
                else if(dictionaries.has("rimeUserDictionary"))RimeEngine.importUserDictionary(context,dictionaries.getString("rimeUserDictionary")){outcome->
                    outcome.onSuccess {
                        // A reset requested before this import must not erase the just-imported dictionary.
                        prefs.put("appliedLearningReset",prefs.number("resetLearning",0));save()
                    }.onFailure {finishBundle(false,Result.failure(it),true,"中文词库导入失败；部分词条可能已合并。其他分组未恢复，请重试。")}
                }
                else save()
            }
        }
    }
    private fun finishBundle(export:Boolean,result:Result<Set<String>>,rime:Boolean,errorNotice:String?=null){
        bundleOperation.set(false);bundleBusy=false
        if(result.isSuccess){
            if(!export)testClient.cancel()
            val done=result.getOrThrow();val label=mapOf("settings" to "设置","phrases" to "常用语","usage" to "使用习惯","dictionaries" to if(rime)"中英文个人词库"else"英文个人词频")
            notifyUser((if(export)"已导出："else"已恢复：")+done.joinToString("、"){label.getValue(it)}+if(!export && "settings" in done)"。云端与应用授权已关闭，请按需重新授权。"else if(!export)"。重新打开键盘生效。"else "。不含密钥或授权。")
        }else notifyUser(errorNotice?:if(export)"备份失败，文件未完整写入，请重试。"else"导入未完成：请确认是有效的 .bset 文件（不超过 2 MB）、词库格式与校验和正确，且包含所选分组。")
        publish()
    }
    private fun importAsset(uri:Uri,isImage:Boolean){
        notifyUser("正在验证文件…")
        io.execute {
            val temp=File(cacheDir,if(isImage)"image-import.tmp"else"sound-import.tmp")
            val result=runCatching {
                contentResolver.openInputStream(uri).use {input->requireNotNull(input);temp.outputStream().use {out->
                    val buffer=ByteArray(8192);var total=0
                    while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=if(isImage)8*1024*1024 else 2*1024*1024);out.write(buffer,0,n)}
                }}
                val target=File(filesDir,if(isImage)"keyboard-background"else"key-sound");val staged=File(filesDir,target.name+".new")
                if(isImage){
                    val options=BitmapFactory.Options().apply {inJustDecodeBounds=true};BitmapFactory.decodeFile(temp.path,options)
                    require(options.outWidth in 1..30000 && options.outHeight in 1..30000)
                    options.inJustDecodeBounds=false;options.inSampleSize=1
                    while(options.outWidth/options.inSampleSize>2048 || options.outHeight/options.inSampleSize>2048)options.inSampleSize*=2
                    val bitmap=BitmapFactory.decodeFile(temp.path,options)?:error("Invalid image")
                    staged.outputStream().use {check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))};bitmap.recycle()
                }else{
                    val retriever=MediaMetadataRetriever()
                    try{retriever.setDataSource(temp.path);val duration=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0;require(duration in 1..1000)}finally{retriever.release()}
                    temp.copyTo(staged,true)
                }
                check(staged.renameTo(target))
            }
            temp.delete();runOnUiThread {notifyUser(if(result.isSuccess)"导入完成，重新打开键盘生效"else"导入失败：图片限 8 MB，短音效限 1 秒 / 2 MB");publish()}
        }
    }
}
