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
import me.djyx.modularime.core.*
import me.djyx.modularime.data.*
import me.djyx.modularime.speech.MicrophonePermissionActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Settings only. The IME is a separate native InputMethodService, never a WebView. */
class MainActivity:ComponentActivity() {
    private lateinit var prefs:AppPrefs
    private lateinit var secrets:SecretStore
    private lateinit var container:SettingsWebContainer
    private val testClient=CompletionClient()
    private val io=Executors.newSingleThreadExecutor()
    private var destroyed=false
    private var inputMethodReceiverRegistered=false
    private val resourceListener:()->Unit={publish()}
    private val preferenceListener=SharedPreferences.OnSharedPreferenceChangeListener {_,_->publish()}
    private val inputMethodReceiver=object:BroadcastReceiver(){
        override fun onReceive(context:Context,intent:Intent){if(intent.action==Intent.ACTION_INPUT_METHOD_CHANGED)publish()}
    }
    private val imagePicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)importAsset(uri,true)}
    private val audioPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)importAsset(uri,false)}
    private val flags=mapOf("animations" to true,"haptic" to true,"sound" to false,"flick" to true,"longPressHints" to true,"aiConsent" to false,"private" to false,"learning" to true,"clipboardHistory" to false)
    private val ranges=mapOf("rowHeight" to Triple(40,76,54),"keyboardWidth" to Triple(65,100,100),"keyboardOffset" to Triple(0,100,50),"keyFontSize" to Triple(14,25,20),"radiusDp" to Triple(0,24,8),"borderDp" to Triple(0,3,0),"gapDp" to Triple(0,8,2),"imageOpacity" to Triple(0,100,60),"vibrationMs" to Triple(0,40,0),"amplitude" to Triple(1,255,80),"volume" to Triple(0,100,25),"flickDp" to Triple(12,32,16),"aiDelay" to Triple(200,1500,350))
    private val choices=mapOf("appTheme" to listOf("system","light","dark"),"colorMode" to listOf("custom","system","light","dark"),"theme" to ThemeTokens.presets.map {it.id},"keyStyle" to listOf("bare","outline","filled"),"bottomMode" to listOf("accessory","system"),"vibrationPolicy" to listOf("follow_dnd","always"),"mode" to InputMode.values().map {it.name})
    private val texts=mapOf("appTheme" to "system","colorMode" to "custom","theme" to "blue","keyStyle" to "bare","bottomMode" to "system","vibrationPolicy" to "follow_dnd","mode" to "ZH26","toolbar" to Layouts.defaultToolbar.joinToString(","),"bottomActions" to "ime,hide","flickMap" to "","phrases" to "你好\n谢谢\n稍后回复你","apiBase" to "","model" to "","aiApps" to "","excludedApps" to "")

    override fun onCreate(state:Bundle?) {
        setTheme(R.style.SettingsTheme)
        super.onCreate(state);prefs=AppPrefs(this);secrets=SecretStore(this)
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
        updateAppearance()
    }
    override fun onResume(){super.onResume();if(::container.isInitialized){container.resume();publish();ResourcePreparation.checkInk()}}
    override fun onWindowFocusChanged(hasFocus:Boolean){super.onWindowFocusChanged(hasFocus);if(hasFocus&&::prefs.isInitialized&&::container.isInitialized)publish()}
    override fun onPause(){testClient.cancel();if(::container.isInitialized)container.pause();super.onPause()}
    override fun onDestroy(){destroyed=true;ResourcePreparation.remove(resourceListener);if(inputMethodReceiverRegistered)unregisterReceiver(inputMethodReceiver);if(::prefs.isInitialized)prefs.raw.unregisterOnSharedPreferenceChangeListener(preferenceListener);if(::container.isInitialized)container.destroy();testClient.close();io.shutdown();super.onDestroy()}
    private fun requiredInk()=prefs.text("settingsRequiredInk").split(',').filter {it in ResourcePreparation.languages}.distinct()
    private fun updateAppearance(){
        val dark=when(prefs.text("appTheme","system")){"dark"->true;"light"->false;else->(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES}
        container.appearance(dark)
    }
    private fun snapshot():JSONObject {
        val p=JSONObject();flags.forEach {(k,v)->p.put(k,prefs.flag(k,v))};ranges.forEach {(k,v)->p.put(k,prefs.number(k,v.third))};texts.forEach {(k,v)->p.put(k,prefs.text(k,v))}
        ThemeTokens.presets.forEach {theme->for(key in listOf("canvas","candidate","label","muted","accent","accent2","fill","border"))p.put("color.${theme.id}.$key",prefs.text("color.${theme.id}.$key"))}
        val imm=getSystemService(InputMethodManager::class.java)
        val enabled=imm.enabledInputMethodList.any {it.packageName==packageName}
        val selected=Settings.Secure.getString(contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/")==true
        val themes=JSONArray(ThemeTokens.presets.map {theme->
            val colors=JSONObject()
            mapOf("canvas" to theme.canvas,"candidate" to theme.candidate,"label" to theme.label,"muted" to theme.muted,"accent" to theme.accent,"accent2" to theme.accent2,"fill" to theme.fill,"border" to theme.border).forEach {(key,value)->colors.put(key,"#%06X".format(value and 0xffffff))}
            JSONObject().put("id",theme.id).put("title",theme.title).put("colors",colors)
        })
        return JSONObject().put("prefs",p).put("version",BuildConfig.VERSION_NAME).put("resources",ResourcePreparation.json())
            .put("onboarded",prefs.number("onboardingVersion",0)>=2).put("enabled",enabled).put("selected",selected)
            .put("ink",ResourcePreparation.inkJson()).put("inkDownloading",ResourcePreparation.downloadsJson())
            .put("inkErrors",ResourcePreparation.inkErrorsJson()).put("requiredInk",JSONArray(requiredInk()))
            .put("apiKeyConfigured",getSharedPreferences("encrypted",MODE_PRIVATE).contains("apiKey"))
            .put("darkSystem",(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES)
            .put("microphoneGranted",checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
            .put("reduceMotion",Settings.Global.getFloat(contentResolver,Settings.Global.ANIMATOR_DURATION_SCALE,1f)==0f)
            .put("backgroundConfigured",File(filesDir,"keyboard-background").isFile).put("soundConfigured",File(filesDir,"key-sound").isFile)
            .put("themes",themes).put("actions",JSONObject(Layouts.actions))
            .put("editorPackage",intent.getStringExtra("editorPackage").orEmpty())
    }
    private fun publish(){if(!destroyed&&::container.isInitialized){updateAppearance();container.evaluate("window.onNativeState?.(${snapshot()})")}}
    private fun notifyUser(message:String){if(!destroyed&&::container.isInitialized)container.evaluate("window.onNativeNotice?.(${JSONObject.quote(message)})")}
    private fun command(data:JSONObject){
        when(data.getString("action")) {
            "ready"->publish()
            "set"->{
                val k=data.getString("key")
                when {
                    k in flags->prefs.put(k,data.getBoolean("value"))
                    k in ranges->{val r=ranges.getValue(k);prefs.put(k,data.getInt("value").coerceIn(r.first,r.second))}
                    k in texts->{val v=data.getString("value");require(v.length<=8192);if(k in choices)require(v in choices.getValue(k));if(k=="toolbar"||k=="bottomActions"){val items=v.split(',');require(items.size in 1..6 && items.distinct().size==items.size && items.all {it in Layouts.actions})};prefs.put(k,v)}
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
                testClient.request(CompletionClient.Config(prefs.text("apiBase"),secrets.get("apiKey"),prefs.text("model")),CompletionClient.Query(SessionStamp(0,0),"你好，今天","","zh")){event->
                    when(event){is CompletionClient.Event.Text->if(event.done)notifyUser("流式连接成功");is CompletionClient.Event.Error->notifyUser(event.message)}
                }
            }
            "cancelAi"->testClient.cancel()
            "importImage"->imagePicker.launch(arrayOf("image/*"))
            "importAudio"->audioPicker.launch(arrayOf("audio/*"))
            "removeImage"->{val file=File(filesDir,"keyboard-background");check(!file.exists()||file.delete());notifyUser("已移除背景");publish()}
            "removeAudio"->{val file=File(filesDir,"key-sound");check(!file.exists()||file.delete());notifyUser("已恢复系统音效");publish()}
            "resetToolbar"->{prefs.resetToolbar();publish()}
            "clearClips"->{LocalStore(this).clearClips();notifyUser("已清空剪贴板历史")}
            "resetLearning"->{LocalStore(this).clearEnglish();prefs.put("resetLearning",prefs.number("resetLearning",0)+1);notifyUser("个人词频将在下次中文会话重置")}
            "close"->finish()
            else->error("Unknown action")
        }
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
