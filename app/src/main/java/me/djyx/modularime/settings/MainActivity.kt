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
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import me.djyx.modularime.BuildConfig
import me.djyx.modularime.agent.AppAgentWorkspace
import me.djyx.modularime.R
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.ai.ReasoningPolicy
import me.djyx.modularime.ai.AccessibilityCaptureService
import me.djyx.modularime.core.*
import me.djyx.modularime.data.*
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.speech.MicrophonePermissionActivity
import me.djyx.modularime.speech.CloudSpeechProbe
import me.djyx.modularime.speech.CloudSpeechDiscovery
import me.djyx.modularime.ui.Feedback
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Settings only. The IME is a separate native InputMethodService, never a WebView. */
class MainActivity:ComponentActivity() {
    private var previewPinned=false
    private var hardwarePreview=false
    private var pendingBeta:BetaEnrollment?=null
    private companion object {
        // A document transfer can outlive an Activity recreation or a native dictionary callback.
        val bundleWorker=Executors.newSingleThreadExecutor()
        val bundleOperation=AtomicBoolean(false)
    }
    private lateinit var prefs:AppPrefs
    private lateinit var secrets:SecretStore
    private lateinit var container:SettingsWebContainer
    private val testClient=CompletionClient()
    private var apiTestBusy=false
    private var apiTestSuccess=false
    private var apiTestStatus=""
    private var stylusStatus=JSONObject().put("state","unchecked").put("devices",JSONArray())
    private var apiTestMode=""
    private var apiTestReason=""
    private var apiTestKind="binding"
    private var apiTestPhase="idle"
    private var apiTestTarget="chat"
    private val apiCheckResults=JSONObject()
    private var applyingProbeMode=false
    private var apiTestRevision=0
    private var apiConfigurationSaved=false
    private val cloudSpeechProbe=CloudSpeechProbe()
    private val cloudSpeechDiscovery=CloudSpeechDiscovery()
    private var cloudSpeechBusy=false
    private var cloudSpeechSuccess=false
    private var cloudSpeechStatus=""
    @Volatile private var cloudSpeechRevision=0
    private var applyingCloudSpeech=false
    private var tourFeature=""
    private var tourStatus=""
    private var tourActive=false
    private var tourStep=0
    private var tourCount=0
    private var tourCompleted=false
    private var tourStepMessage=""
    private var tourStepPhase=""
    private var tourStepStartedAt=0L
    private var tourStepDurationMs=0L
    private val tourReceiver=object:BroadcastReceiver(){override fun onReceive(context:Context,intent:Intent){
        if(intent.getIntExtra("generation",-1)!=prefs.number("settingsTourGeneration",0))return
        tourFeature=intent.getStringExtra("feature").orEmpty();tourStatus=intent.getStringExtra("status").orEmpty()
        tourActive=intent.getBooleanExtra("active",false);tourStep=intent.getIntExtra("stepIndex",0);tourCount=intent.getIntExtra("stepCount",0);tourCompleted=intent.getBooleanExtra("completed",false)
        tourStepMessage=intent.getStringExtra("stepMessage").orEmpty();tourStepPhase=intent.getStringExtra("stepPhase").orEmpty()
        tourStepStartedAt=intent.getLongExtra("stepStartedAt",0);tourStepDurationMs=intent.getLongExtra("stepDurationMs",0)
        // Keep the finished preset editor private until it closes, avoiding real AI requests
        // against demo content when the user's normal completion mode is enabled.
        if(!tourActive){
            prefs.put("settingsPreviewTour",false)
            // Playback owns the forced preview only while it runs. Keep its editor
            // private and its result visible, but allow hide/back and a fresh replay.
            previewRequested=false
            previewPinned=false;prefs.put("settingsAppearancePinned",false)
            prefs.put("settingsAppearancePreview",false)
        }
        publish()
    }}
    private fun stopNativeTour(){
        if(!::prefs.isInitialized)return
        sendBroadcast(Intent("me.djyx.modularime.SETTINGS_PREVIEW_ACTION").setPackage(packageName).putExtra("tool","tour").putExtra("step","stop").putExtra("generation",prefs.number("settingsTourGeneration",0)))
        prefs.put("settingsPreviewTour",false);prefs.put("settingsTourGeneration",prefs.number("settingsTourGeneration",0)+1)
        tourActive=false;previewEditor?.privateImeOptions="lanxin.settings.preview"
    }
    private val keywordClient=CompletionClient()
    private val themeClient=ThemeGenerationClient()
    private var themeBusy=false
    private var themeStatus=""
    private var themeResult:JSONObject?=null
    private var themeRevision=0
    private var themeGeneration=0
    private var previewEditor:EditText?=null
    private var previewRequested=false
    private var previewSuspended=false
    private var previewShowPending=false
    private var previewAppearanceOnly=false
    private var previewFocusGeneration=0
    private var appearanceNavigationPending:Int?=null
    private var feedback:Feedback?=null
    private var backgroundPreview=""
    private var dictionaryBusy=false
    private var lastOperation=JSONObject()
    private val personalLexicon by lazy {PersonalLexicon(prefs)}
    private var vocabulary:VocabularyWorkspace?=null
    private var appAgent:AppAgentWorkspace?=null
    private fun agent()=appAgent?:AppAgentWorkspace(this,prefs,secrets,{publicationResumed&&!destroyed},::publish,{key,value->
        command(JSONObject().put("action","set").put("key",key).put("value",value))
    }).also {appAgent=it}
    private fun vocabulary():VocabularyWorkspace=vocabulary?:VocabularyWorkspace(this,prefs,secrets,::keywordReviewAllowed,
        {if(!destroyed){if(vocabulary?.busy==true)window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);publish()}},
        ::notifyUser,{value->lastOperation=value;publish()}).also {vocabulary=it}
    private var keywordReviewBusy=false
    private var keywordReviewStatus=""
    private var keywordSuggestion=""
    private var keywordGeneration=0
    private val io=Executors.newSingleThreadExecutor()
    private var destroyed=false
    private val publicationHandler=Handler(Looper.getMainLooper())
    private var publicationTask:Runnable?=null
    private var publicationResumed=false
    private var appearanceDark:Boolean?=null
    private var phrasePreviewRevision:Int?=null
    private var phrasePreviews=JSONArray()
    private var themeDefinitionsRaw:String?=null
    private var themeDefinitions=JSONArray()
    private var paletteKeyboardSignature=""
    private var paletteKeyboard=JSONObject()
    private var navigationVersion=1
    private var installedApps=JSONArray()
    private var appsLoading=false
    private var appsError=""
    private var bundleBusy=false
    private var bundlePickerPending=false
    private var bundleSelection=setOf<String>()
    private var inputMethodReceiverRegistered=false
    private val captureReceiver=object:BroadcastReceiver(){override fun onReceive(context:Context?,intent:Intent?){publish()}}
    private val resourceListener:()->Unit={publish()}
    private val preferenceListener=SharedPreferences.OnSharedPreferenceChangeListener {_,key->
        if(key==null || key in setOf("apiBase","model"))ensureSelfAiDefault()
        if((key==null || key in setOf("aiConsent","private","aiApps","excludedApps","apiBase","model","aiCompletionMode","fimBaseUrl","aiReasoningFormat"))&&!(key in setOf("aiCompletionMode","fimBaseUrl","aiReasoningFormat")&&applyingProbeMode))cancelApiTest(key==null || key in setOf("apiBase","model","aiCompletionMode","fimBaseUrl","aiReasoningFormat"))
        if(SpeechApiPreferences.affects(prefs,key)&&!applyingCloudSpeech)cancelCloudSpeechTest(key!= "speechBackend")
        if(SpeechApiPreferences.affects(prefs,key)&&!applyingCloudSpeech)restoreCompatibleSpeechBackend()
        if(key==null || key in setOf("aiConsent","aiKeywordReview","private","learning","aiApps","excludedApps","apiBase","model","aiReasoningFormat","phrasesRevision","resetLearning","aiKeywords"))cancelKeywordReview()
        if(key==null || key in setOf("aiConsent","private","aiApps","excludedApps","apiBase","model","aiReasoningFormat"))cancelThemeGeneration()
        if(key==null || key in setOf("aiConsent","private","learning","aiApps","excludedApps","apiBase","model","aiReasoningFormat"))vocabulary?.settingsChanged()
        // IME geometry, clipboard suppression and aggregate runtime counters are not settings state.
        if(key==null || key in flags || key in ranges || key in texts || key.startsWith("color.") ||
            key in setOf("onboardingVersion","settingsRequiredInk","phrasesRevision","personalWords","aiKeywordReviewAt","settingsAppearancePreview","aiCompletionMode","speechBackend","cloudSpeechModel","cloudSpeechBinding"))publish()
    }
    private val inputMethodReceiver=object:BroadcastReceiver(){
        override fun onReceive(context:Context,intent:Intent){if(intent.action==Intent.ACTION_INPUT_METHOD_CHANGED)publish()}
    }
    private val imagePicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)prepareImageCrop(uri)}
    private val audioPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)importAsset(uri,false)}
    private val bundleExport=registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->bundlePickerPending=false;if(uri!=null)transferBundle(uri,true)else {bundleBusy=false;publish()}}
    private val bundleImport=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->bundlePickerPending=false;if(uri!=null)transferBundle(uri,false)else {bundleBusy=false;publish()}}
    private val wordsExport=registerForActivityResult(ActivityResultContracts.CreateDocument("text/tab-separated-values")){uri->if(uri!=null)transferWords(uri,true)else {dictionaryBusy=false;publish()}}
    private val wordsImport=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)transferWords(uri,false)else {dictionaryBusy=false;publish()}}
    private val externalWordsImport=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)vocabulary().importUri(uri)}
    private val flags=mapOf("animations" to true,"clipboardHistory" to true,"haptic" to true,"hardwareEnglishWordMode" to false,"sound" to false,"flick" to true,"longPressHints" to true,"aiConsent" to false,"aiInline" to false,"aiInputMode" to false,"aiProofread" to false,"aiWake" to false,"aiKeywordReview" to false,"vocabularyReviewReminder" to true,"private" to false,"learning" to true,"backgroundEnabled" to true,"backgroundPaletteEnabled" to false,"downloadWifi" to true,"swipeDeletePreedit" to true,"doubleSwipeDeleteAll" to false,"spaceTouchpad" to true,"spaceDoubleSwipeSelect" to true,"spaceHoldVoice" to true,"globalHandwriting" to true,"speechLively" to false,"speechIndependentApi" to false,"editTouchpad" to false,"touchpadEdgeRepeat" to false) + me.djyx.modularime.core.BackgroundCoverage.defaults + AiNoticePreferences.flags + me.djyx.modularime.core.StylusPreferences.flags
    private val ranges=mapOf("touchpadJoystickSpeed" to Triple(50,200,100),"rowHeight" to Triple(40,76,62),"keyboardWidth" to Triple(65,100,100),"keyboardOffset" to Triple(0,100,50),"keyFontSize" to Triple(14,25,20),"radiusDp" to Triple(0,24,8),"borderDp" to Triple(0,3,0),"gapDp" to Triple(0,8,2),"bottomMargin" to Triple(0,64,16),"bottomIconSize" to Triple(18,38,28),"bottomHeight" to Triple(42,96,54),"imageOpacity" to Triple(0,100,60),"vibrationMs" to Triple(0,40,0),"amplitude" to Triple(1,255,80),"volume" to Triple(0,100,25),"flickDp" to Triple(12,32,16),"aiDelay" to Triple(200,2000,500),"aiInlineDelay" to Triple(200,2000,500),"aiSpellDelay" to Triple(200,3000,1000),"aiWriteVariants" to Triple(1,3,1),"aiLength" to Triple(20,300,60),"aiVariants" to Triple(1,3,3),"splitGap" to Triple(0,40,18),"oneHandWidth" to Triple(55,90,75),"keyWidthPercent" to Triple(50,200,100),"keyHeightPercent" to Triple(50,200,100),"fontScale" to Triple(75,125,100),"imageScale" to Triple(100,200,100),"imageOffsetX" to Triple(0,100,50),"imageOffsetY" to Triple(0,100,50),"floatWidth" to Triple(45,90,70),"floatHeight" to Triple(65,125,100),"floatXFine" to Triple(0,10000,5000),"floatYFine" to Triple(0,10000,0),"floatX" to Triple(0,100,50),"floatY" to Triple(0,100,0)) + HardwareCandidates.ranges + AppearancePreferences.keyGapRanges + AiNoticePreferences.ranges + me.djyx.modularime.core.StylusPreferences.ranges
    private val choices=mapOf("speechExpressionEngine" to listOf("llm","bailian"),"speechExpressionStyle" to listOf("emoji","kaomoji"),"touchpadMode" to listOf("follow","joystick"),"touchpadLocation" to listOf("space","bottom"),"aiPreviewMode" to listOf("visual","composing"),"appTheme" to listOf("system","light","dark"),"colorMode" to listOf("custom","system","light","dark"),"keyStyle" to listOf("bare","outline","filled"),"bottomMode" to listOf("accessory","system"),"vibrationPolicy" to listOf("follow_dnd","always"),"mode" to InputMode.values().map {it.name},"aiThinking" to AssistantPreferences.thinking,"texture" to KeyboardTexture.entries.map {it.id},"layout" to listOf("full","split","one-handed","floating"),"oneHandSide" to listOf("left","right"),"soundPreset" to Feedback.presets.keys.toList()) + HardwareCandidates.choices + AssistantPreferences.choices + AiPreferences.passiveThinkingChoices + AiNoticePreferences.choices
    private val texts=mapOf("speechExpressionEngine" to "llm","speechExpressionStyle" to "emoji","touchpadMode" to "follow","touchpadLocation" to "space","aiPreviewMode" to "composing","appTheme" to "system","colorMode" to "custom","theme" to "porcelain","keyStyle" to "bare","bottomMode" to "system","vibrationPolicy" to "follow_dnd","mode" to "ZH26","toolbar" to Layouts.defaultToolbar.joinToString(","),"bottomActions" to "ime,hide","flickMap" to "","apiBase" to "","fimBaseUrl" to "","aiReasoningFormat" to AiPreferences.DEFAULT_REASONING_FORMAT,"model" to "","aiApps" to BuildConfig.APPLICATION_ID,"aiScenarios" to "{}","aiWakeWord" to "小蓝","aiWakeRules" to AiPreferences.DEFAULT_WAKE_RULES,"aiKeywords" to "","aiThinking" to "low","excludedApps" to "","themeLight" to "porcelain","themeDark" to "ink","texture" to "jelly","customThemes" to "[]","layout" to "full","oneHandSide" to "right","soundPreset" to "system","backgroundTextColor" to "auto","backgroundBarColor" to "auto","backgroundAverage" to "#EFF1F5","backgroundBottomAverage" to "#EFF1F5") + HardwareCandidates.strings + AssistantPreferences.texts + AiPreferences.passiveThinkingDefaults + SpeechApiPreferences.texts + AiNoticePreferences.texts

    override fun onCreate(state:Bundle?) {
        setTheme(R.style.SettingsTheme)
        super.onCreate(state);prefs=AppPrefs(this);secrets=SecretStore(this)
        restoreCompatibleSpeechBackend()
        if(intent.getStringExtra("page")=="appearance")appearanceNavigationPending=navigationVersion
        ensureSelfAiDefault()
        AccessibilityCaptureService.initialize(this)
        ContextCompat.registerReceiver(this,captureReceiver,IntentFilter(AccessibilityCaptureService.STATE_CHANGED).apply {addAction(me.djyx.modularime.agent.FormAccessibilityService.STATE_CHANGED)},ContextCompat.RECEIVER_NOT_EXPORTED)
        bundleSelection=state?.getStringArrayList("bundleSelection")?.filter {it in PreferenceBundle.groups}?.toSet().orEmpty()
        bundlePickerPending=state?.getBoolean("bundlePickerPending",false)?:false;bundleBusy=bundlePickerPending
        if(!prefs.raw.contains("rowHeight") && prefs.raw.contains("keyHeight"))prefs.put("rowHeight",prefs.number("keyHeight",54).coerceIn(40,76))
        container=SettingsWebContainer(this,::publish,{payload->runOnUiThread {if(!destroyed)handleCommand(payload)}},
            {Toast.makeText(this,"设置页面已停止，请重新打开应用",Toast.LENGTH_LONG).show();finish()},
            {if((previewPinned||hardwarePreview)&&previewRequested&&!previewSuspended)showPreviewKeyboard(force=previewPinned)})
        container.start()
        attachPreviewEditor()
        prefs.put("settingsAppearancePreview",false)
        prefs.put("settingsHardwarePreview",false)
        prefs.put("settingsAppearancePinned",false)
        prefs.put("settingsThemePreview","")
        prefs.raw.edit().remove("settingsPreviewWidthPx").remove("settingsPreviewHeightPx").remove("settingsPreviewToolbarWidthPx").remove("settingsPreviewToolbarHeightPx").remove("settingsPreviewBottomWidthPx").remove("settingsPreviewBottomHeightPx").apply()
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true){
            override fun handleOnBackPressed(){if(container.loaded)container.evaluate("window.onNativeBack?.()")else finish()}
        })
        ResourcePreparation.listen(resourceListener)
        prefs.raw.registerOnSharedPreferenceChangeListener(preferenceListener)
        agent()
        ContextCompat.registerReceiver(this,inputMethodReceiver,IntentFilter(Intent.ACTION_INPUT_METHOD_CHANGED),ContextCompat.RECEIVER_EXPORTED)
        inputMethodReceiverRegistered=true
        ContextCompat.registerReceiver(this,tourReceiver,IntentFilter("me.djyx.modularime.SETTINGS_TOUR_STATE"),ContextCompat.RECEIVER_NOT_EXPORTED)
        ResourcePreparation.refresh(this)
        ResourcePreparation.checkInk()
        loadApps()
        updateAppearance()
        loadBackgroundPreview()
        vocabulary()
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent);setIntent(intent);navigationVersion++
        appearanceNavigationPending=if(intent.getStringExtra("page")=="appearance")navigationVersion else null
        previewFocusGeneration++
        container.invalidateDocumentEditorFocus()
        publish()
    }
    override fun onSaveInstanceState(outState:Bundle){outState.putStringArrayList("bundleSelection",ArrayList(bundleSelection));outState.putBoolean("bundlePickerPending",bundlePickerPending);super.onSaveInstanceState(outState)}
    override fun onResume(){super.onResume();AccessibilityCaptureService.initialize(this);publicationResumed=true;vocabulary?.onResume();if(::container.isInitialized){container.resume();publish();ResourcePreparation.refresh(this);ResourcePreparation.checkInk();if(previewRequested&&(previewPinned||hardwarePreview))activateAppearancePreview(true)}}
    override fun onWindowFocusChanged(hasFocus:Boolean){super.onWindowFocusChanged(hasFocus);if(hasFocus&&::prefs.isInitialized&&::container.isInitialized){publish();if(previewRequested&&(previewPinned||hardwarePreview)&&!previewSuspended&&(previewShowPending||container.imeVisible))showPreviewKeyboard(force=previewShowPending,resetPreview=previewShowPending)}}
    override fun onPause(){appAgent?.pause();vocabulary?.onPause();window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);stopNativeTour();publicationResumed=false;publicationTask?.let(publicationHandler::removeCallbacks);publicationTask=null;cancelApiTest();cancelCloudSpeechTest();cancelKeywordReview();cancelThemeGeneration();activateAppearancePreview(false,false);if(::container.isInitialized)container.pause();super.onPause()}
    override fun onDestroy(){appAgent?.close();vocabulary?.close();runCatching {unregisterReceiver(captureReceiver)};stopNativeTour();runCatching {unregisterReceiver(tourReceiver)};destroyed=true;publicationTask?.let(publicationHandler::removeCallbacks);publicationTask=null;ResourcePreparation.remove(resourceListener);if(inputMethodReceiverRegistered)unregisterReceiver(inputMethodReceiver);if(::prefs.isInitialized){prefs.put("settingsAppearancePreview",false);prefs.put("settingsAppearancePinned",false);prefs.put("settingsHardwarePreview",false);prefs.put("settingsThemePreview","");prefs.raw.unregisterOnSharedPreferenceChangeListener(preferenceListener)};if(::container.isInitialized)container.destroy();testClient.close();cloudSpeechProbe.close();cloudSpeechDiscovery.close();keywordClient.close();themeClient.close();feedback?.close();io.shutdown();super.onDestroy()}
    private fun requiredInk()=prefs.text("settingsRequiredInk").split(',').filter {it in ResourcePreparation.languages}.distinct()
    private var appAppearanceKey=""
    private fun updateAppearance(){
        val systemDark=(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES
        val appMode=prefs.text("appTheme","system");val raw=prefs.text("customThemes","[]")
        val id=when(prefs.text("colorMode","custom")){
            "system"->prefs.text(if(systemDark)"themeDark"else"themeLight",if(systemDark)"ink"else"porcelain")
            "light"->prefs.text("themeLight","porcelain");"dark"->prefs.text("themeDark","ink")
            else->prefs.text("theme","porcelain")
        }
        val key="$appMode:$systemDark:$id:$raw"
        if(appAppearanceKey==key)return
        appAppearanceKey=key
        val custom=AppearancePreferences.customThemes(raw).firstOrNull {it.id==id&&
            (appMode !in setOf("light","dark")||it.dark==(appMode=="dark"))}
        val dark=custom?.dark?:when(appMode){"dark"->true;"light"->false;else->systemDark}
        appearanceDark=dark
        container.appearance(dark,custom?.canvas?.toInt())
    }
    private fun snapshot():JSONObject {
        val p=JSONObject();flags.forEach {(k,v)->p.put(k,prefs.flag(k,v))};ranges.forEach {(k,v)->p.put(k,if(k in AppearancePreferences.keyGapRanges)AppearancePreferences.keyGapDp(prefs,k)else prefs.number(k,v.third))};texts.forEach {(k,v)->p.put(k,prefs.text(k,v))};p.put("toolbar",prefs.toolbarItems().joinToString(","))
        val completionMode=prefs.completionMode()
        p.put("aiCompletionMode",completionMode).put("aiCompatibility",completionMode=="chat").put("aiPartialMode",completionMode=="partial")
        p.put("aiReasoningFormat",prefs.text("aiReasoningFormat",AiPreferences.DEFAULT_REASONING_FORMAT))
        p.put("speechBackend",prefs.text("speechBackend","local").takeIf {it in setOf("local","bailian")}?:"local")
        p.put("cloudSpeechModel",prefs.text("cloudSpeechModel",CloudSpeechProbe.DEFAULT_MODEL))
        ThemeTokens.presets.forEach {theme->for(key in listOf("canvas","candidate","label","muted","accent","accent2","fill","border"))p.put("color.${theme.id}.$key",prefs.text("color.${theme.id}.$key"))}
        val imm=getSystemService(InputMethodManager::class.java)
        val enabled=imm.enabledInputMethodList.any {it.packageName==packageName}
        val selected=Settings.Secure.getString(contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/")==true
        val customThemesRaw=prefs.text("customThemes","[]")
        val paletteSignature=prefs.texture().id+customThemesRaw+ThemeTokens.presets.joinToString("|"){theme->ThemeTokens.colorSlots.joinToString(","){key->p.optString("color.${theme.id}.$key")}}
        if(themeDefinitionsRaw!=paletteSignature){
            themeDefinitions=JSONArray((ThemeTokens.presets+AppearancePreferences.customThemes(customThemesRaw)).map {theme->
                val colors=JSONObject()
                mapOf("canvas" to theme.canvas,"candidate" to theme.candidate,"label" to theme.label,"muted" to theme.muted,"accent" to theme.accent,"accent2" to theme.accent2,"fill" to theme.fill,"border" to theme.border).forEach {(key,value)->colors.put(key,"#%06X".format((ThemeTokens.color(p.optString("color.${theme.id}.$key"))?:value) and 0xffffff))}
                fun c(key:String)=ThemeTokens.color(colors.getString(key))!!
                val effective=theme.copy(canvas=c("canvas"),candidate=c("candidate"),label=c("label"),muted=c("muted"),accent=c("accent"),accent2=c("accent2"),fill=c("fill"),border=c("border"))
                JSONObject().put("id",theme.id).put("title",theme.title).put("dark",theme.dark).put("colors",colors).put("previewFaces",PaletteKeyboardPreview.faces(effective,prefs.texture()))
            });themeDefinitionsRaw=paletteSignature
        }
        val keyboardSignature=prefs.text("mode","ZH26")+"|"+prefs.text("flickMap")+"|"+prefs.toolbarItems().joinToString(",")
        if(paletteKeyboardSignature!=keyboardSignature){
            val mode=runCatching {InputMode.valueOf(prefs.text("mode","ZH26"))}.getOrDefault(InputMode.ZH26)
            paletteKeyboard=PaletteKeyboardPreview.layout(mode,Layouts.hints(prefs.text("flickMap"),mode),prefs.toolbarItems(),keyboardSignature)
            paletteKeyboardSignature=keyboardSignature
        }
        val phrasesRevision=prefs.number("phrasesRevision",0)
        if(phrasePreviewRevision!=phrasesRevision){
            phrasePreviews=JSONArray(runCatching {PhraseStore(this).all()}.getOrDefault(emptyList()).map {TextSafety.headCodePoints(it,100)})
            phrasePreviewRevision=prefs.number("phrasesRevision",0)
        }
        return JSONObject().put("stylus",stylusStatus).put("phrasePreviews",phrasePreviews).put("phraseRevision",phrasePreviewRevision).put("prefs",p).put("version",BuildConfig.VERSION_NAME).put("resources",ResourcePreparation.json())
            .put("onboarded",prefs.number("onboardingVersion",0)>=2).put("enabled",enabled).put("selected",selected)
            .put("ink",ResourcePreparation.inkJson()).put("inkDownloading",ResourcePreparation.downloadsJson())
            .put("inkErrors",ResourcePreparation.inkErrorsJson()).put("requiredInk",JSONArray(requiredInk()))
            .put("apiKeyConfigured",getSharedPreferences("encrypted",MODE_PRIVATE).contains("apiKey"))
            .put("reasoning",ReasoningPolicy.resolve(prefs.text("apiBase"),prefs.text("model"),prefs.text("aiReasoningFormat",AiPreferences.DEFAULT_REASONING_FORMAT)).toJson())
            .put("reasoningFormats",JSONArray(ReasoningPolicy.formats.map {JSONArray(listOf(it.first,it.second))}))
            .put("apiTest",apiTestJson()).put("apiChecks",apiChecksJson())
            .put("speechApiKeyConfigured",getSharedPreferences("encrypted",MODE_PRIVATE).contains(SpeechApiPreferences.KEY))
            .put("cloudSpeechSupported",CloudSpeechProbe.isSupportedBase(SpeechApiPreferences.base(prefs))).put("cloudSpeechConfigured",cloudSpeechConfigured())
            .put("cloudSpeechTest",JSONObject().put("busy",cloudSpeechBusy).put("success",cloudSpeechSuccess).put("status",cloudSpeechStatus).put("revision",cloudSpeechRevision))
            .put("largeScreen",resources.configuration.smallestScreenWidthDp>=600)
            .put("nativeTour",JSONObject().put("active",tourActive).put("feature",tourFeature).put("status",tourStatus).put("stepIndex",tourStep).put("stepCount",tourCount).put("completed",tourCompleted)
                .put("stepMessage",tourStepMessage).put("stepPhase",tourStepPhase).put("stepStartedAt",tourStepStartedAt).put("stepDurationMs",tourStepDurationMs))
            .put("imeVisible",container.imeVisible)
            .put("accessibilityCaptureSupported",android.os.Build.VERSION.SDK_INT>=30)
            .put("accessibilityCaptureReady",AccessibilityCaptureService.ready()).put("accessibilityCaptureStatus",AccessibilityCaptureService.status())
            .put("formAccessibilityReady",me.djyx.modularime.agent.FormAccessibilityService.ready())
            .put("darkSystem",(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES)
            .put("microphoneGranted",checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
            .put("reduceMotion",Settings.Global.getFloat(contentResolver,Settings.Global.ANIMATOR_DURATION_SCALE,1f)==0f)
            .put("backgroundConfigured",File(filesDir,"keyboard-background").isFile).put("backgroundPreview",backgroundPreview).put("soundConfigured",File(filesDir,"key-sound").isFile)
            .put("appearancePreview",JSONObject().put("active",prefs.flag("settingsAppearancePreview")).put("editorVisible",previewEditor?.visibility==View.VISIBLE)
                .put("requested",previewRequested).put("pinned",previewPinned).put("showPending",previewShowPending).put("navigationPending",appearanceNavigationPending?:0).put("focusGeneration",previewFocusGeneration))
            .put("themeGeneration",JSONObject().put("busy",themeBusy).put("status",themeStatus).put("result",themeResult).put("revision",themeRevision))
            .apply {agent().snapshot().let {s->s.keys().forEach {key->put(key,s.get(key))}}}
            .put("personalWords",JSONArray()).put("dictionaryBusy",dictionaryBusy||vocabulary?.busy==true)
            .apply {vocabulary?.ui()?.let {v->v.keys().forEach {key->put(key,v.get(key))}}}
            .put("vocabularyTab",intent.getStringExtra("vocabularyTab").orEmpty())
            .put("lastOperation",lastOperation)
            .put("themes",themeDefinitions).put("paletteKeyboard",paletteKeyboard).put("actions",JSONObject(Layouts.actions))
            .put("editorPackage",intent.getStringExtra("editorPackage").orEmpty())
            .put("installedApps",installedApps).put("appsLoading",appsLoading).put("appsError",appsError)
            .put("bundleBusy",bundleBusy)
            .put("keywordReview",JSONObject().put("busy",keywordReviewBusy).put("status",keywordReviewStatus).put("suggestion",keywordSuggestion).put("lastAt",prefs.raw.getLong("aiKeywordReviewAt",0L)))
            .put("navigation",JSONObject().put("id",navigationVersion).put("page",intent.getStringExtra("page").orEmpty().let {if(it in setOf("ai","backup","tools","appearance","agent","settings","resources","privacy","feedback","speech","vocabulary"))it else ""}).put("section",intent.getStringExtra("settingPage").orEmpty().takeIf {it in me.djyx.modularime.agent.AgentSettingCatalog.pages}.orEmpty()).put("feature",intent.getStringExtra("aiFeature").orEmpty().let {if(it in setOf("ghost","inline","spell","write","reply","wake","keywords","panel","proofread","translate"))it else ""}))
    }
    private fun publish(){
        if(Looper.myLooper()!=publicationHandler.looper){publicationHandler.post(::publish);return}
        if(destroyed || !publicationResumed || !::container.isInitialized || !container.loaded || publicationTask!=null)return
        // Settings snapshots are replaceable state. JNI actions and host commits never pass here.
        publicationTask=Runnable {
            publicationTask=null
            if(!destroyed && publicationResumed && container.loaded){updateAppearance();container.evaluate("window.onNativeState?.(${snapshot()})")}
        }.also {publicationHandler.post(it)}
    }
    private fun notifyUser(message:String){if(!destroyed&&::container.isInitialized)container.evaluate("window.onNativeNotice?.(${JSONObject.quote(message)})")}
    private fun handleCommand(payload:String){
        val data=runCatching {JSONObject(payload)}.getOrElse {notifyUser("操作格式无效");return}
        val result=runCatching {command(data)}
        val action=data.optString("action");val id=data.optString("requestId").takeIf {it.matches(Regex("[A-Za-z0-9_-]{1,100}"))}
        val failure=when(action){"saveTheme"->"配色未保存：请检查八色与名称，最多保留24套自定义配色。";"removeTheme"->"配色未删除：它可能已被更新，请重新打开后重试。";"saveWord"->"词语未保存：请检查词语、编码、词频与重复项，请检查本机词库容量。";else->"操作未完成，请检查配置或资源状态后重试"}
        if(id!=null && (result.isFailure || action !in VocabularyWorkspace.mutationActions)){lastOperation=JSONObject().put("id",id).put("success",result.isSuccess).put("message",if(result.isSuccess)"已保存"else failure);publish()}
        if(result.isFailure){notifyUser(failure);publish()}
    }
    private fun command(data:JSONObject){
        if(data.optString("action") in AppAgentWorkspace.actions&&agent().handle(data))return
        if(data.optString("action") in VocabularyWorkspace.actions&&vocabulary().handle(data))return
        when(data.getString("action")) {
            "importExternalDictionary"->externalWordsImport.launch(arrayOf("text/*","application/octet-stream","application/x-yaml","application/yaml"))
            "ready"->publish()
            "openAgentUrl"->{
                val url=data.getString("url").toHttpUrlOrNull()?:error("无效来源地址")
                require(url.isHttps&&url.username.isEmpty()&&url.password.isEmpty())
                startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url.toString())).addCategory(Intent.CATEGORY_BROWSABLE))
            }
            "betaEnrollment"->{
                val config=BetaEnrollment.load(this)?.takeIf {it.accepts(data.optString("code"))}
                pendingBeta=config
                val result=JSONObject().put("accepted",config!=null)
                if(config!=null)result.put("base",config.base).put("model",config.model)
                container.evaluate("window.onBetaEnrollment?.($result)")
            }
            "saveAndTestApi"->saveAndTestApi(data)
            "selectCompletionMode"->probeSavedCompletionMode(AiPreferences.validateCompletionMode(data.getString("mode")))
            "selectReasoningFormat"->probeSavedReasoningFormat(AiPreferences.validateReasoningFormat(data.getString("format")))
            "selectSpeechBackend"->selectSpeechBackend(data)
            "saveAndTestSpeechApi"->saveIndependentSpeech(data)
            "clearSpeechApiKey"->clearSpeechApiKey()
            "cancelCloudSpeechTest"->{cancelCloudSpeechTest();publish()}
            "settingsEditorFocus"->{val editing=data.getBoolean("editing");container.editorFocusChanged(editing);if(!editing&&previewPinned&&previewRequested&&!previewSuspended)window.decorView.post {showPreviewKeyboard(force=true)}}
            "appearanceRouteReady"->{
                val navigation=data.getInt("navigationId")
                if(navigation!=navigationVersion||appearanceNavigationPending!=navigation||intent.getStringExtra("page")!="appearance")return
                appearanceNavigationPending=null
                hardwarePreview=false;prefs.put("settingsHardwarePreview",false)
                previewEditor?.privateImeOptions="lanxin.settings.preview";previewPinned=true
                container.invalidateDocumentEditorFocus()
                activateAppearancePreview(true,explicitAppearance=true)
            }
            "nativeTour"->{
                val feature=data.getString("feature");val step=data.getString("step")
                require(feature in NativeDemoScope.features);require(step in setOf("play","stop","end"))
                stopNativeTour();tourFeature=feature;tourStep=0;tourCount=0;tourCompleted=false
                tourStepMessage="";tourStepPhase="";tourStepStartedAt=0;tourStepDurationMs=0
                if(step!="play"){tourStatus="演示已停止";activateAppearancePreview(false)}
                else {
                    val selected=Settings.Secure.getString(contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/")==true
                    if(!selected){tourStatus="请先把蓝心设为当前输入法，再播放演示";publish();return}
                    tourStatus="正在打开自动演示 · 预设文案 · 不联网";tourActive=true
                    prefs.put("settingsTourFeature",feature);prefs.put("settingsPreviewTour",true)
                    previewEditor?.privateImeOptions=NativeDemoScope.EDITOR_OPTIONS
                    activateAppearancePreview(true)
                    previewEditor?.let {getSystemService(InputMethodManager::class.java).restartInput(it)}
                    val generation=prefs.number("settingsTourGeneration",0)
                    publicationHandler.postDelayed({
                        if(!destroyed&&tourActive&&tourCount==0&&prefs.number("settingsTourGeneration",0)==generation){
                            stopNativeTour();tourStatus="键盘尚未连接到演示输入框，请重新播放";activateAppearancePreview(false);publish()
                        }
                    },5000)
                }
            }
            "hardwarePreview"->{
                val enabled=data.getBoolean("enabled")
                hardwarePreview=enabled;previewPinned=false;prefs.put("settingsHardwarePreview",enabled)
                previewEditor?.privateImeOptions=if(enabled)HardwareCandidates.PREVIEW_EDITOR_OPTIONS else "lanxin.settings.preview"
                activateAppearancePreview(enabled)
                if(enabled)previewEditor?.let {getSystemService(InputMethodManager::class.java).restartInput(it)}
            }
            "appearancePreview"->{val enabled=data.getBoolean("enabled");hardwarePreview=false;prefs.put("settingsHardwarePreview",false);previewEditor?.privateImeOptions="lanxin.settings.preview";previewPinned=enabled;if(!enabled)stopNativeTour();activateAppearancePreview(enabled)}
            "appearanceAction"->{
                val tool=data.getString("tool");require(tool in setOf("resize","bottom_adjust","toolbar"))
                activateAppearancePreview(true)
                previewEditor?.postDelayed({if(!destroyed&&previewRequested)sendBroadcast(Intent("me.djyx.modularime.SETTINGS_PREVIEW_ACTION").setPackage(packageName).putExtra("tool",tool).putExtra("settingsPreview",true))},220)
            }
            "previewTheme"->{val item=validatedTheme(data);prefs.put("settingsThemePreview",JSONObject(item.toString()).apply {remove("id")}.toString());publish()}
            "cancelThemePreview"->{prefs.put("settingsThemePreview","");publish()}
            "saveTheme"->saveTheme(data)
            "saveAgentTheme"->{
                if(data.optBoolean("apply"))saveTheme(data)else {
                    val themes=JSONArray(prefs.text("customThemes","[]"));require(themes.length()<AppearancePreferences.MAX_CUSTOM_THEMES)
                    val item=validatedTheme(data,"custom_${UUID.randomUUID().toString().replace("-", "")}")
                    themes.put(item);prefs.put("customThemes",AppearancePreferences.validateCustomThemes(themes.toString()));notifyUser("已存入配色库");publish()
                }
            }
            "removeTheme"->removeTheme(data.getString("id"))
            "generateTheme"->generateTheme(data.getString("intention"),data.optBoolean("fromBackground"))
            "cancelThemeGeneration"->{cancelThemeGeneration();publish()}
            "previewFeedback"->{feedback?.close();feedback=Feedback(this,prefs).also {it.reload()};window.decorView.postDelayed({if(!destroyed)feedback?.tap(window.decorView)},140)}
            "saveWord"->{personalLexicon.upsert(data.getJSONObject("entry"));notifyUser("个人词语已保存");publish()}
            "removeWord"->{personalLexicon.remove(data.getString("id"));notifyUser("词语已移除");publish()}
            "clearWords"->{personalLexicon.clear();notifyUser("已清空手动维护的个人词语");publish()}
            "exportWords","importWords"->{check(!dictionaryBusy);dictionaryBusy=true;publish();if(data.getString("action")=="exportWords")wordsExport.launch("蓝心个人词语.tsv")else wordsImport.launch(arrayOf("text/*","application/octet-stream"))}
            "editPhrase"->{
                val original=if(data.has("index")&&!data.isNull("index")){
                    require(data.optInt("revision",-1)==prefs.number("phrasesRevision",0)){"常用语已更新，请重新打开"}
                    PhraseStore(this).all().getOrNull(data.getInt("index"))?:error("常用语已更新")
                }else null
                cancelKeywordReview();startActivity(Intent(this,PhraseEditorActivity::class.java).putExtra("original",original))
            }
            "openAccessibilityCapture"->startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            "openFormAccessibility"->startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            "set"->{
                val k=data.getString("key")
                when {
                    k==SpeechApiPreferences.SWITCH->SpeechApiPreferences.chooseIndependent(prefs,data.getBoolean("value"))
                    k=="fimBaseUrl"->error("FIM 地址由同源自动检测维护")
                    k=="aiReasoningFormat"->probeSavedReasoningFormat(AiPreferences.validateReasoningFormat(data.getString("value")))
                    k in setOf("model","apiBase","fimBaseUrl")->{
                        val value=if(k=="model")AiPreferences.validateModel(data.getString("value"),allowEmpty=true)else AiPreferences.validateBaseUrl(data.getString("value"),allowEmpty=true)
                        val edit=prefs.raw.edit().putString(k,value)
                        if(k=="apiBase"&&value!=prefs.text(k)){edit.putString("cloudSpeechBinding","");if(!SpeechApiPreferences.independent(prefs))edit.putString("speechBackend","local")}
                        if(k in setOf("model","apiBase")&&value!=prefs.text(k))edit.putString("aiReasoningFormat",AiPreferences.DEFAULT_REASONING_FORMAT)
                        edit.apply()
                    }
                    k=="speechLively"->prefs.put(k,data.getBoolean("value"))
                    k=="speechExpressionStyle"->{val value=data.getString("value");require(value in setOf("emoji","kaomoji"));prefs.put(k,value)}
                    k=="speechExpressionEngine"->{val value=data.getString("value");require(value in setOf("llm","bailian"));require(value!="bailian"||prefs.text("speechBackend","local")=="bailian"&&cloudSpeechConfigured());prefs.put(k,value)}
                    k in setOf("spaceTouchpad","touchpadLocation","bottomActions","bottomMode")->{
                        val value:Any=if(k=="spaceTouchpad")data.getBoolean("value")else data.getString("value")
                        check(prefs.setGesturePreference(k,value,data.optBoolean("confirmed",false)))
                    }
                    k in flags->{if(k=="downloadWifi")check(ResourcePreparation.downloadsJson().length()==0);prefs.put(k,data.getBoolean("value"))}
                    k in ranges->{val r=ranges.getValue(k);prefs.put(k,data.getInt("value").coerceIn(r.first,r.second))}
                    k in texts->{val v=data.getString("value");require(v.length<=if(k=="customThemes")32768 else if(k=="aiPolishScenes")16384 else 8192);if(k in choices)require(v in choices.getValue(k));if(k in setOf("theme","themeLight","themeDark")){require(AppearancePreferences.validThemeId(v));check(!prefs.hasBackground());if(v.startsWith("custom_"))require(AppearancePreferences.customThemes(prefs.text("customThemes","[]")).any {it.id==v})};if(k=="customThemes")AppearancePreferences.validateCustomThemes(v);if(k in setOf("backgroundTextColor","backgroundBarColor"))require(v=="auto"||v.matches(Regex("#[0-9A-Fa-f]{6}")));if(k in setOf("backgroundAverage","backgroundBottomAverage"))require(v.matches(Regex("#[0-9A-Fa-f]{6}")));if(k=="colorMode"&&v=="system")check(!prefs.hasBackground());if(k=="toolbar")ToolbarConfig.validateCanonical(v);if(k=="bottomActions"){val items=v.split(',');require(items.size in 1..6 && items.all {it in Layouts.actions})};if(k=="aiScenarios")PreferenceBundle.validateScenarios(v);if(k in AssistantPreferences.texts)AssistantPreferences.validate(k,v);if(k=="aiWakeRules")AiPreferences.validateWakeRules(v);if(k=="aiKeywords")AiPreferences.validateKeywords(v);if(k in setOf("aiApps","hardwareLocalApps","hardwarePassthroughApps"))require(v.lineSequence().all {it.isBlank() || PreferenceBundle.validPackage(it.trim())});if(k=="aiWakeWord")require(v.isNotBlank() && v.length<=24 && v.none {it.isISOControl()});prefs.put(k,v)}
                    k.matches(Regex("color\\.(blue|light|mint|lavender|coral|cream|dark|amber)\\.(canvas|candidate|label|muted|accent|accent2|fill|border)"))->{val v=data.getString("value");require(v.isEmpty() || ThemeTokens.color(v)!=null);prefs.put(k,v)}
                    else->error("Unknown preference")
                }
                publish()
            }
            "prepare"->ResourcePreparation.start(this)
            "pauseResources"->ResourcePreparation.pause(this)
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
            "probeStylus"->{
                stylusStatus=JSONObject().put("state","checking").put("devices",JSONArray());publish()
                bundleWorker.execute {
                    val result=runCatching {me.djyx.modularime.ui.StylusHaptics.devices()}
                        .getOrElse {JSONObject().put("state","error").put("devices",JSONArray())}
                    runOnUiThread {if(!destroyed){stylusStatus=result;publish()}}
                }
            }
            "requireInk"->{
                // Legacy clients cannot turn the complete onboarding bundle into a subset.
                prefs.put("settingsRequiredInk",ResourcePreparation.languages.joinToString(","));publish()
                ResourcePreparation.start(this)
            }
            "saveKey"->{
                val key=data.getString("value");require(key.length<=8192)
                cancelApiTest(true)
                if(!SpeechApiPreferences.independent(prefs))cancelCloudSpeechTest()
                io.execute {
                    val result=runCatching {secrets.put("apiKey",key);SpeechApiPreferences.invalidateShared(prefs)}
                    runOnUiThread {vocabulary?.settingsChanged();if(result.isSuccess)ensureSelfAiDefault(force=true);notifyUser(if(result.isSuccess)"密钥已加密保存"else"密钥保存失败，未降级为明文存储");publish()}
                }
            }
            "testAi"->{
                if(!prefs.flag("aiConsent") || !prefs.allowed(packageName) || prefs.flag("private") || prefs.excluded(packageName)){
                    notifyUser("请先开启云端授权、允许本应用并关闭私密输入，再发起连接测试");return
                }
                probeSavedCompletionMode(prefs.completionMode())
            }
            "cancelAi"->{cancelApiTest();publish()}
            "aiSettingsOpened"->{}
            "reviewKeywords","openVocabularyReview"->{intent.putExtra("page","vocabulary").putExtra("vocabularyTab","review");navigationVersion++;vocabulary().handle(JSONObject().put("action","openVocabulary"));publish()}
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
            "removeImage"->{val file=File(filesDir,"keyboard-background");check(!file.exists()||file.delete());backgroundPreview="";prefs.put("backgroundEnabled",false);prefs.put("backgroundRevision",prefs.number("backgroundRevision",0)+1);notifyUser("已移除背景");publish()}
            "removeAudio"->{val file=File(filesDir,"key-sound");check(!file.exists()||file.delete());prefs.put("soundPreset","system");notifyUser("已恢复系统音效");publish()}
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
    private fun cancelApiTest(invalidateSuccess:Boolean=false){
        testClient.cancel();apiTestRevision++
        if(apiTestBusy){apiTestBusy=false;apiTestSuccess=false;apiTestPhase="cancelled";apiTestStatus="连接测试已取消，请重试"}
        else if(invalidateSuccess){apiTestSuccess=false;apiTestPhase="stale";apiTestStatus="连接配置已更改，请重新测试"}
        if(invalidateSuccess)apiCheckResults.keys().asSequence().toList().forEach {kind->
            apiCheckResults.getJSONObject(kind).put("busy",false).put("success",false).put("phase","stale").put("status","连接配置已更改，请重新测试")
        }
        if(invalidateSuccess){apiTestMode="";apiTestReason=""}
    }
    private fun apiTestJson()=JSONObject().put("busy",apiTestBusy).put("success",apiTestSuccess).put("status",apiTestStatus).put("revision",apiTestRevision)
        .put("kind",apiTestKind).put("phase",apiTestPhase).put("target",apiTestTarget)
        .put("mode",apiTestMode).put("reason",apiTestReason).put("compatibility",prefs.completionMode()=="chat").put("partialMode",prefs.completionMode()=="partial").put("configSaved",apiConfigurationSaved)
    private fun apiChecksJson():JSONObject {
        if(apiTestPhase!="idle"&&apiTestStatus.isNotBlank())apiCheckResults.put(apiTestKind,apiTestJson())
        return apiCheckResults
    }
    private fun beginApiCheck(kind:String,target:String){
        if(apiTestPhase!="idle"&&apiTestStatus.isNotBlank()){
            val previous=apiTestJson()
            if(apiTestBusy)previous.put("busy",false).put("success",false).put("phase","cancelled")
                .put("status","已开始新的检测，此检测已取消")
            apiCheckResults.put(apiTestKind,previous)
        }
        apiTestKind=kind;apiTestPhase="running";apiTestTarget=target
    }
    /** Configuring this app defaults its own consent only; global/private/other-app gates stay independent. */
    private fun ensureSelfAiDefault(force:Boolean=false){
        if(!force&&prefs.flag("selfAiDefaultInitialized"))return
        if(!getSharedPreferences("encrypted",MODE_PRIVATE).contains("apiKey"))return
        val configured=AiPreferences.serviceConfigured(prefs.text("apiBase"),prefs.text("model"),true)
        if(!configured)return
        val apps=prefs.text("aiApps").lineSequence().map {it.trim()}.filter {it.isNotEmpty()}.toMutableList()
        if(packageName !in apps)apps+=packageName
        prefs.raw.edit().putBoolean("selfAiDefaultInitialized",true).putString("aiApps",apps.distinct().joinToString("\n")).apply()
    }
    /** Explicit binding probes use fixed synthetic text, never field contents or host context. */
    private fun probeApiBinding(config:CompletionClient.Config)=probeApiBinding(config,"completion")
    private fun probeApiBinding(config:CompletionClient.Config,kind:String)=probeApiBinding(config,kind,null)
    private fun probeApiBinding(config:CompletionClient.Config,kind:String,acceptedAction:(()->Unit)?){
        testClient.cancel();val revision=++apiTestRevision
        val selected=if(config.compatibility)"chat"else if(config.partialMode)"partial"else"fim"
        beginApiCheck(kind,selected)
        apiTestBusy=true;apiTestSuccess=false;apiTestMode="";apiTestReason="";apiConfigurationSaved=true
        apiTestStatus=if(selected=="fim")"正在自动寻找并验证 FIM 接口…"else "正在验证${completionModeTitle(selected)}，当前选择保持不变…"
        publish()
        val receive:(CompletionClient.BindingProbe)->Unit=receive@{result->
            if(destroyed||revision!=apiTestRevision)return@receive
            apiTestBusy=false
            val accepted=result.success&&result.mode==selected
            // Only this confirmed result bypasses this Activity's own cancellation.
            // Other preference listeners still invalidate ordinary active AI requests.
            if(accepted){
                applyingProbeMode=true
                try {
                    prefs.raw.edit().apply {
                        if(selected=="fim")putString("fimBaseUrl",AiPreferences.validateBaseUrl(result.fimBaseUrl))
                        putString("aiCompletionMode",selected)
                    }.apply()
                }finally{applyingProbeMode=false}
            }
            apiTestSuccess=accepted;apiTestPhase=if(accepted)"success"else"failure";apiTestMode=if(accepted)selected else "";apiTestReason=result.reason
            apiTestStatus=if(accepted)"${completionModeTitle(selected)}连接成功，已保存所选接口"else result.reason.ifBlank {"${completionModeTitle(selected)}不可用，已保留原接口选择"}
            publish()
            if(accepted)acceptedAction?.invoke()
        }
        if(selected=="fim")testClient.probeFimEndpoints(config,receive)else testClient.probeMode(config,selected,receive)
    }
    private fun completionModeTitle(mode:String)=when(mode){"fim"->"FIM ";"partial"->"百炼前缀续写";else->"Chat Completions "}
    private fun savedAiConfig(key:String,mode:String=prefs.completionMode())=CompletionClient.Config(prefs.text("apiBase"),key,prefs.text("model"),compatibility=mode=="chat",fimBaseUrl=prefs.text("fimBaseUrl"),partialMode=mode=="partial",reasoningFormat=prefs.text("aiReasoningFormat",AiPreferences.DEFAULT_REASONING_FORMAT))
    private fun probeSavedCompletionMode(mode:String){
        if(prefs.flag("private")||prefs.excluded(packageName)){apiTestKind="completion";apiTestPhase="failure";apiTestSuccess=false;apiTestStatus="当前处于隐私保护，未测试接口";publish();return}
        AiPreferences.validateBaseUrl(prefs.text("apiBase"));AiPreferences.validateModel(prefs.text("model"));AiPreferences.validateBaseUrl(prefs.text("fimBaseUrl"),allowEmpty=true)
        testClient.cancel();val revision=++apiTestRevision
        beginApiCheck("completion",mode)
        apiTestBusy=true;apiTestSuccess=false;apiTestMode="";apiTestReason="";apiTestStatus="正在读取已保存配置，验证${completionModeTitle(mode)}…";publish()
        io.execute {
            val saved=runCatching {secrets.get("apiKey").also {require(it.isNotBlank())}}
            runOnUiThread {
                if(destroyed||revision!=apiTestRevision)return@runOnUiThread
                saved.onSuccess {probeApiBinding(savedAiConfig(it,mode))}
                    .onFailure {apiTestBusy=false;apiTestPhase="failure";apiTestStatus="无法读取已保存密钥，请先保存服务配置";publish()}
            }
        }
    }
    private fun probeSavedReasoningFormat(format:String){
        if(prefs.flag("private")||prefs.excluded(packageName)){apiTestKind="reasoning";apiTestPhase="failure";apiTestSuccess=false;apiTestStatus="当前处于隐私保护，未测试思考参数";publish();return}
        AiPreferences.validateBaseUrl(prefs.text("apiBase"));AiPreferences.validateModel(prefs.text("model"))
        val base=prefs.text("apiBase");val model=prefs.text("model")
        testClient.cancel();val revision=++apiTestRevision
        beginApiCheck("reasoning",format)
        apiTestBusy=true;apiTestSuccess=false;apiTestMode="";apiTestReason="";apiConfigurationSaved=false
        apiTestStatus="正在用固定测试文字逐档验证思考参数，原格式保持不变…";publish()
        io.execute {
            val saved=runCatching {secrets.get("apiKey").also {require(it.isNotBlank())}}
            runOnUiThread {
                if(destroyed||revision!=apiTestRevision||base!=prefs.text("apiBase")||model!=prefs.text("model"))return@runOnUiThread
                saved.onFailure {apiTestBusy=false;apiTestPhase="failure";apiTestStatus="无法读取已保存密钥，请先保存服务配置";publish()}
                saved.onSuccess {key->
                    testClient.probeReasoningFormat(savedAiConfig(key).copy(reasoningFormat=format)){result->
                        if(destroyed||revision!=apiTestRevision||base!=prefs.text("apiBase")||model!=prefs.text("model"))return@probeReasoningFormat
                        apiTestBusy=false;apiTestSuccess=result.success;apiTestPhase=if(result.success)"success"else"failure";apiTestReason=result.reason
                        apiTestMode=if(result.success)"reasoning"else ""
                        if(result.success){
                            applyingProbeMode=true
                            try{prefs.put("aiReasoningFormat",format)}finally{applyingProbeMode=false}
                            apiConfigurationSaved=true
                        }
                        apiTestStatus=result.reason;publish()
                    }
                }
            }
        }
    }
    private fun cloudSpeechConfigured()=SpeechApiPreferences.configured(prefs)
    private fun restoreCompatibleSpeechBackend(){
        if(prefs.text("speechBackend","local")=="bailian"&&!cloudSpeechConfigured()){
            SpeechApiPreferences.invalidateActive(prefs)
            cloudSpeechSuccess=false;cloudSpeechStatus="云语音配置已不兼容，已恢复本地语音；下载就绪后即可使用"
        }
    }
    private fun cancelCloudSpeechTest(invalidate:Boolean=false){
        cloudSpeechRevision++;cloudSpeechProbe.cancel();cloudSpeechDiscovery.cancel()
        if(cloudSpeechBusy){cloudSpeechBusy=false;cloudSpeechSuccess=false;cloudSpeechStatus="云语音检测已取消，原语音方式保持不变"}
        else if(invalidate){cloudSpeechSuccess=false;cloudSpeechStatus="云语音配置已变化，请重新检测"}
    }
    private fun selectSpeechBackend(data:JSONObject){
        val backend=data.getString("backend");require(backend in setOf("local","bailian"))
        cancelCloudSpeechTest()
        if(backend=="local"){
            applyingCloudSpeech=true;try{prefs.put("speechBackend","local")}finally{applyingCloudSpeech=false}
            cloudSpeechSuccess=true;cloudSpeechStatus=if(ResourcePreparation.speech)"已切换本地语音，不联网"else"已切换本地语音；下载完成后可录音";publish();return
        }
        val independent=SpeechApiPreferences.independent(prefs)
        val model=if(independent)SpeechApiPreferences.model(prefs)else data.optString("model",SpeechApiPreferences.model(prefs))
        checkSpeechConnection(SpeechApiPreferences.base(prefs),model,SpeechApiPreferences.key(prefs),independent)
    }
    private fun speechCheckAllowed():Boolean {
        if(prefs.flag("private")||prefs.excluded(packageName)){
            cloudSpeechSuccess=false;cloudSpeechStatus="当前处于隐私保护，未检测云语音";publish();return false
        }
        return true
    }
    /** The dedicated form never exposes or receives an existing secret. Empty key reuses it. */
    private fun saveIndependentSpeech(data:JSONObject,internalConfig:CloudSpeechProbe.Config?=null){
        if(!speechCheckAllowed())return
        require(internalConfig!=null||SpeechApiPreferences.independent(prefs))
        val base=internalConfig?.baseUrl?:AiPreferences.validateBaseUrl(data.getString("base"))
        require(CloudSpeechProbe.isSupportedBase(base)){"当前仅支持百炼实时 ASR 的 HTTPS 服务地址；未转发密钥"}
        val model=internalConfig?.model?:data.optString("model").trim()
        if(model.isNotEmpty())CloudSpeechProbe.validateModel(model)
        val supplied=internalConfig?.key?:data.optString("key").trim()
        require(supplied.length<=8192&&supplied.all {it.code in 33..126})
        cancelCloudSpeechTest()
        applyingCloudSpeech=true
        try{prefs.raw.edit().putBoolean(SpeechApiPreferences.SWITCH,true).putString(SpeechApiPreferences.BASE,base)
            .putString(SpeechApiPreferences.MODEL,model).putString(SpeechApiPreferences.BINDING,"").putString("speechBackend","local").apply()}
        finally{applyingCloudSpeech=false}
        val revision=++cloudSpeechRevision
        cloudSpeechBusy=true;cloudSpeechSuccess=false;cloudSpeechStatus="正在加密保存独立语音配置…";publish()
        io.execute {
            val saved=runCatching {
                if(supplied.isNotBlank())secrets.put(SpeechApiPreferences.KEY,supplied)
                secrets.get(SpeechApiPreferences.KEY).also {require(it.isNotBlank())}
            }
            runOnUiThread {
                if(destroyed||revision!=cloudSpeechRevision)return@runOnUiThread
                saved.onFailure {cloudSpeechBusy=false;cloudSpeechStatus="独立语音密钥保存失败，请重新输入";publish()}
                saved.onSuccess {
                    checkSpeechConnection(base,model,SpeechApiPreferences.KEY,true)
                }
            }
        }
    }
    private fun clearSpeechApiKey(){
        cancelCloudSpeechTest()
        applyingCloudSpeech=true
        try{val edit=prefs.raw.edit().putString(SpeechApiPreferences.BINDING,"");if(SpeechApiPreferences.independent(prefs))edit.putString("speechBackend","local");edit.apply()}
        finally{applyingCloudSpeech=false}
        val revision=++cloudSpeechRevision
        cloudSpeechBusy=true;cloudSpeechSuccess=false;cloudSpeechStatus="正在移除独立语音密钥…";publish()
        io.execute {
            val removed=runCatching {secrets.put(SpeechApiPreferences.KEY,"")}
            runOnUiThread {
                if(destroyed||revision!=cloudSpeechRevision)return@runOnUiThread
                applyingCloudSpeech=true
                try{val edit=prefs.raw.edit().putString(SpeechApiPreferences.BINDING,"");if(SpeechApiPreferences.independent(prefs))edit.putString("speechBackend","local");edit.apply()}
                finally{applyingCloudSpeech=false}
                cloudSpeechBusy=false;cloudSpeechStatus=if(removed.isSuccess)"已清除独立语音密钥，使用本地语音"else"密钥移除未完成，请重试";publish()
            }
        }
    }
    private fun checkSpeechConnection(base:String,requestedModel:String,keyName:String,independent:Boolean){
        if(!speechCheckAllowed())return
        if(!CloudSpeechProbe.isSupportedBase(base)){cloudSpeechSuccess=false;cloudSpeechStatus="当前地址不支持百炼实时 ASR；未读取或转发密钥";publish();return}
        cancelCloudSpeechTest();val revision=++cloudSpeechRevision
        cloudSpeechBusy=true;cloudSpeechSuccess=false;cloudSpeechStatus="正在自动探测语音接口并验证会话；不会开启麦克风…";publish()
        io.execute {
            val discovered=runCatching {
                val key=secrets.get(keyName).also {require(it.isNotBlank())}
                key to cloudSpeechDiscovery.models(base,key,requestedModel){revision==cloudSpeechRevision}
            }
            runOnUiThread {
                if(destroyed||revision!=cloudSpeechRevision)return@runOnUiThread
                discovered.onFailure {cloudSpeechBusy=false;cloudSpeechStatus="无法读取或探测语音配置，请检查已保存地址、密钥和模型";publish()}
                discovered.onSuccess {(key,models)->
                    fun probe(index:Int){
                        if(destroyed||revision!=cloudSpeechRevision||SpeechApiPreferences.independent(prefs)!=independent)return
                        val config=CloudSpeechProbe.Config(base,key,models[index])
                        cloudSpeechProbe.probe(config){result->
                            if(destroyed||revision!=cloudSpeechRevision)return@probe
                            if(!result.success&&index+1<models.size){probe(index+1);return@probe}
                            cloudSpeechBusy=false;cloudSpeechSuccess=result.success
                            if(result.success){
                                applyingCloudSpeech=true
                                try{prefs.raw.edit().putString("speechBackend","bailian")
                                    .putString(SpeechApiPreferences.modelKey(prefs),config.model)
                                    .putString(SpeechApiPreferences.bindingKey(prefs),CloudSpeechProbe.binding(config)).apply()}
                                finally{applyingCloudSpeech=false}
                            }
                            cloudSpeechStatus=if(result.success)"${config.model} 连接成功，已启用云语音；实际录音仍需联网与应用授权"else result.message+"；可继续使用本地语音"
                            publish()
                        }
                    }
                    probe(0)
                }
            }
        }
    }
    /** Configured self-use never enables the global network switch. */
    private fun saveAndTestApi(data:JSONObject){
        appAgent?.configurationChanged()
        if(prefs.flag("private")||prefs.excluded(packageName)){notifyUser("当前处于隐私保护，请退出后再测试连接");return}
        val supplied=data.getString("key").trim();val base=AiPreferences.validateBaseUrl(data.getString("base"))
        val model=AiPreferences.validateModel(data.optString("model",prefs.text("model",texts.getValue("model"))))
        val previousFim=if(base==prefs.text("apiBase"))prefs.text("fimBaseUrl")else ""
        val fimBase=AiPreferences.validateBaseUrl(previousFim,allowEmpty=true)
        val enrollment=if(data.optBoolean("useBeta"))checkNotNull(pendingBeta)else null
        val key=if(enrollment!=null){require(supplied.isEmpty());enrollment.credential(base,model)}else supplied
        val reasoningFormat=if(base==prefs.text("apiBase")&&model==prefs.text("model"))prefs.text("aiReasoningFormat",AiPreferences.DEFAULT_REASONING_FORMAT)else AiPreferences.DEFAULT_REASONING_FORMAT
        pendingBeta=null
        require(key.length<=8192)
        if(!SpeechApiPreferences.independent(prefs))cancelCloudSpeechTest()
        // Persist before taking the request generation: the preference listener cancels
        // all earlier checks, including changes coming from native settings or import.
        prefs.put("apiBase",base)
        prefs.put("model",model)
        prefs.put("fimBaseUrl",fimBase)
        prefs.put("aiReasoningFormat",reasoningFormat)
        testClient.cancel();val revision=++apiTestRevision
        beginApiCheck("binding","chat")
        apiTestBusy=true;apiTestSuccess=false;apiTestMode="";apiTestReason="";apiConfigurationSaved=false;apiTestStatus="正在加密保存并检测 Chat Completions…";publish()
        io.execute {
            val saved=runCatching {
                if(key.isNotEmpty()){
                    secrets.put("apiKey",key)
                    // Credential persistence is real even if its subsequent connectivity
                    // check is cancelled. Invalidate the old speech binding before any
                    // stale UI callback can return and leave a cached old key active.
                    SpeechApiPreferences.invalidateShared(prefs)
                }
                secrets.get("apiKey").also {require(it.isNotBlank())}
            }
            runOnUiThread {
                if(destroyed||revision!=apiTestRevision)return@runOnUiThread
                saved.onFailure {apiTestBusy=false;apiTestPhase="failure";apiTestStatus="密钥保存失败，请重新输入";publish()}
                saved.onSuccess {secret->
                    if(prefs.flag("private")||prefs.excluded(packageName)){cancelApiTest();publish();return@onSuccess}
                    ensureSelfAiDefault(force=true)
                    probeApiBinding(CompletionClient.Config(base,secret,model,compatibility=true,fimBaseUrl=fimBase,partialMode=false,reasoningFormat=reasoningFormat),"binding",acceptedAction=enrollment?.let {beta->{saveIndependentSpeech(JSONObject(),beta.speechConfig())}})
                }
            }
        }
    }
    private fun attachPreviewEditor(){
        val content=findViewById<ViewGroup>(android.R.id.content)
        val root=content.getChildAt(0) as? LinearLayout?:return
        if(root.childCount>0)root.getChildAt(0).layoutParams=LinearLayout.LayoutParams(-1,0,1f)
        val editor=me.djyx.modularime.ui.OwnEditorEditText(this).apply {
            hint="";contentDescription="外观预览输入框";setSingleLine(false);maxLines=2
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
            privateImeOptions="lanxin.settings.preview"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,15f)
            setPadding(dp(18),dp(4),dp(18),dp(4));visibility=View.GONE
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        previewEditor=editor;root.addView(editor,LinearLayout.LayoutParams(-1,1))
    }
    private fun dp(value:Int)=(value*resources.displayMetrics.density+.5f).toInt()
    private fun activateAppearancePreview(enabled:Boolean,updateRequest:Boolean=true,explicitAppearance:Boolean=false){
        previewFocusGeneration++
        val wasEnabled=prefs.flag("settingsAppearancePreview")
        if(updateRequest){previewRequested=enabled;if(!enabled)previewPinned=false}
        prefs.put("settingsAppearancePreview",enabled&&!previewSuspended)
        prefs.put("settingsAppearancePinned",enabled&&previewPinned&&!previewSuspended)
        previewEditor?.visibility=if(enabled&&!previewSuspended)View.VISIBLE else View.GONE
        if(enabled&&!previewSuspended){
            if(!wasEnabled||explicitAppearance)previewShowPending=true
            if(explicitAppearance)previewAppearanceOnly=true
            val dark=prefs.theme().dark
            previewEditor?.let {editor->
                // Appearance needs a real IME connection, not a visible test field. The
                // explicit teaching flow keeps its editor so adopted text remains visible.
                val teaching=editor.privateImeOptions==NativeDemoScope.EDITOR_OPTIONS
                val visible=teaching||hardwarePreview
                val wantedHeight=if(visible)dp(48)else 1
                if(editor.layoutParams.height!=wantedHeight)editor.layoutParams=editor.layoutParams.apply {height=wantedHeight}
                editor.alpha=if(visible)1f else 0f
                editor.importantForAccessibility=if(visible)View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_NO
                editor.contentDescription=if(hardwarePreview)"外设键盘预览输入框"else if(teaching)"自动演示专用输入框"else ""
                editor.hint=if(hardwarePreview)"在此输入，预览候选菜单"else ""
                editor.setBackgroundColor(if(visible)Color.parseColor(if(dark)"#2F343E"else"#FFFFFF")else Color.TRANSPARENT)
                editor.setTextColor(Color.parseColor(if(dark)"#E2E5EC"else"#353B4B"))
            }
            // Reopening after a tall tool panel must establish the normal keyboard surface.
            // Repeated state publications do not restart the active preview composition.
            showPreviewKeyboard(force=previewShowPending,resetPreview=!wasEnabled||explicitAppearance)
        }else{
            previewShowPending=false
            if(updateRequest)previewAppearanceOnly=false
            prefs.put("settingsThemePreview","")
            if(updateRequest)prefs.raw.edit().remove("settingsPreviewWidthPx").remove("settingsPreviewHeightPx").remove("settingsPreviewToolbarWidthPx").remove("settingsPreviewToolbarHeightPx").remove("settingsPreviewBottomWidthPx").remove("settingsPreviewBottomHeightPx").apply()
            previewEditor?.let {getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken,0);it.clearFocus();if(updateRequest)it.text.clear()}
        }
        publish()
    }
    private fun showPreviewKeyboard(force:Boolean=false,resetPreview:Boolean=false){
        if(destroyed||!previewRequested||previewSuspended||!hasWindowFocus()||(!force&&!container.imeVisible))return
        val selected=Settings.Secure.getString(contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/")==true
        if(!selected){notifyUser("请先将蓝心选为当前输入法，才能预览真实键盘");return}
        val generation=previewFocusGeneration
        container.withDocumentEditorFocus(appearanceOnly=previewAppearanceOnly) {editing->
            if(destroyed||generation!=previewFocusGeneration||!previewRequested||previewSuspended||!hasWindowFocus()||(!force&&!container.imeVisible))return@withDocumentEditorFocus
            if(editing){previewShowPending=false;previewAppearanceOnly=false;container.showDocumentKeyboard();return@withDocumentEditorFocus}
            previewEditor?.takeIf {it.visibility==View.VISIBLE}?.let {editor->
                editor.requestFocus()
                if(resetPreview&&editor.privateImeOptions!=NativeDemoScope.EDITOR_OPTIONS)getSystemService(InputMethodManager::class.java).restartInput(editor)
                editor.post {
                    if(!destroyed&&generation==previewFocusGeneration&&previewRequested&&!previewSuspended&&editor.hasFocus()&&!container.editingDocument&&hasWindowFocus()&&(force||container.imeVisible)){
                        previewShowPending=false;previewAppearanceOnly=false
                        getSystemService(InputMethodManager::class.java).showSoftInput(editor,InputMethodManager.SHOW_IMPLICIT)
                    }
                }
            }
        }
    }
    private fun validatedTheme(data:JSONObject,id:String="custom_preview"):JSONObject {
        val item=JSONObject().put("id",id).put("name",data.getString("name").trim()).put("dark",data.getBoolean("dark")).put("colors",data.getJSONObject("colors"))
        AppearancePreferences.validateCustomThemes(JSONArray().put(item).toString())
        return item
    }
    private fun saveTheme(data:JSONObject){
        val fromBackground=data.optBoolean("fromBackground")&&prefs.hasBackground()
        val existingId=data.optString("id").takeIf {it.isNotEmpty()}
        check(!prefs.hasBackground()||fromBackground||existingId!=null)
        val themes=JSONArray(prefs.text("customThemes","[]"))
        val existingIndex=if(existingId==null)-1 else (0 until themes.length()).firstOrNull {themes.getJSONObject(it).getString("id")==existingId}?:error("配色已变更")
        require(existingId!=null||themes.length()<AppearancePreferences.MAX_CUSTOM_THEMES){"自定义配色最多24套"}
        val item=validatedTheme(data,existingId?:"custom_${UUID.randomUUID().toString().replace("-","")}")
        if(existingIndex>=0)themes.put(existingIndex,item)else themes.put(item)
        val id=item.getString("id");val dark=item.getBoolean("dark")
        val edit=prefs.raw.edit().putString("customThemes",AppearancePreferences.validateCustomThemes(themes.toString())).putString("settingsThemePreview","")
        // Moving an edited palette between light/dark groups must not leave a mismatched system slot.
        if(dark&&prefs.text("themeLight")==id)edit.putString("themeLight","porcelain")
        if(!dark&&prefs.text("themeDark")==id)edit.putString("themeDark","ink")
        if(prefs.text("colorMode")=="system")edit.putString(if(dark)"themeDark"else"themeLight",id)
        else edit.putString("colorMode","custom").putString("theme",id)
        if(fromBackground)edit.putBoolean("backgroundPaletteEnabled",true)
        edit.apply();notifyUser(if(existingId==null)"配色已命名保存并应用"else"配色已更新并应用");publish()
    }
    private fun removeTheme(id:String){
        require(id.startsWith("custom_"))
        val source=JSONArray(AppearancePreferences.validateCustomThemes(prefs.text("customThemes","[]")))
        val removed=(0 until source.length()).map {source.getJSONObject(it)}.firstOrNull {it.getString("id")==id}?:error("配色已变更")
        val kept=JSONArray((0 until source.length()).map {source.getJSONObject(it)}.filter {it.getString("id")!=id})
        val edit=prefs.raw.edit().putString("customThemes",AppearancePreferences.validateCustomThemes(kept.toString())).putString("settingsThemePreview","")
        if(prefs.text("theme")==id)edit.putString("theme",if(removed.getBoolean("dark"))"ink"else"porcelain")
        if(prefs.text("themeLight")==id)edit.putString("themeLight","porcelain")
        if(prefs.text("themeDark")==id)edit.putString("themeDark","ink")
        edit.apply();notifyUser("自定义配色已删除");publish()
    }
    private fun themeAllowed()=prefs.flag("aiConsent")&&prefs.allowed(packageName)&&!prefs.flag("private")&&!prefs.excluded(packageName)
    private fun cancelThemeGeneration(){themeGeneration++;themeClient.cancel();if(themeBusy)themeStatus="已停止配色生成";themeBusy=false}
    private fun generateTheme(intention:String,fromBackground:Boolean=false){
        require(intention.isNotBlank()&&intention.length<=160&&intention.none {it.isISOControl()})
        if(!themeAllowed()){themeStatus="请先开启云端授权、允许蓝心应用，并关闭私密输入";publish();return}
        if(TextSafety.looksSecret(intention)){themeStatus="意象中疑似包含敏感内容，未发送";publish();return}
        check(!prefs.hasBackground()||fromBackground);cancelThemeGeneration();val generation=++themeGeneration
        themeBusy=true;themeResult=null;themeStatus="正在生成八色配色…";publish()
        io.execute {
            val key=runCatching {secrets.get("apiKey")}.getOrDefault("")
            runOnUiThread {
                if(destroyed||generation!=themeGeneration||!themeAllowed())return@runOnUiThread
                if(key.isBlank()){themeBusy=false;themeStatus="请先加密保存 API Key";publish();return@runOnUiThread}
                val swatches=if(fromBackground)JSONObject().put("average",prefs.text("backgroundAverage","#EFF1F5")).put("bottomAverage",prefs.text("backgroundBottomAverage","#EFF1F5"))else null
                themeClient.generate(prefs.text("apiBase",texts.getValue("apiBase")),key,intention,swatches,model=prefs.text("model",texts.getValue("model")),reasoningFormat=prefs.text("aiReasoningFormat",AiPreferences.DEFAULT_REASONING_FORMAT)){result->
                    if(destroyed||generation!=themeGeneration||!themeAllowed())return@generate
                    themeBusy=false
                    result.onSuccess {item->themeResult=item;themeRevision++;themeStatus="生成完成，请在真实键盘预览后命名保存"}
                        .onFailure {themeStatus=it.message?:"配色生成失败，请重试"}
                    publish()
                }
            }
        }
    }
    private fun transferWords(uri:Uri,export:Boolean){
        io.execute {
            val result=runCatching {
                val lexicon=personalLexicon
                if(export){contentResolver.openOutputStream(uri,"wt").use {requireNotNull(it).write(lexicon.exportTsv().toByteArray(Charsets.UTF_8))};"个人词库已导出为 TSV"}
                else {
                    val bytes=contentResolver.openInputStream(uri).use {input->requireNotNull(input);val out=ByteArrayOutputStream();val buffer=ByteArray(8192);while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=32*1024*1024){"词库文件限32 MiB"};out.write(buffer,0,n)};out.toByteArray()}
                    val decoder=Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    val added=lexicon.importTsv(decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF"));"已导入 $added 条个人词语，重复项已跳过"
                }
            }
            runOnUiThread {dictionaryBusy=false;vocabulary?.handle(JSONObject().put("action","refreshVocabularyReview"));notifyUser(result.getOrElse {if(export)"词库导出失败，请重试"else"词库导入未写入：请检查四列TSV、词条格式与本机容量"});publish()}
        }
    }
    private fun loadBackgroundPreview(){
        io.execute {
            val data=runCatching {
                val file=File(filesDir,"keyboard-background");if(!file.isFile)return@runCatching ""
                val options=BitmapFactory.Options().apply {inSampleSize=4}
                val bitmap=BitmapFactory.decodeFile(file.path,options)?:return@runCatching ""
                val thumb=Bitmap.createScaledBitmap(bitmap,320,(bitmap.height*320f/bitmap.width).toInt().coerceAtLeast(1),true)
                val out=ByteArrayOutputStream();thumb.compress(Bitmap.CompressFormat.JPEG,75,out);if(thumb!==bitmap)thumb.recycle();bitmap.recycle()
                "data:image/jpeg;base64,"+Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP)
            }.getOrDefault("")
            runOnUiThread {if(!destroyed){backgroundPreview=data;publish()}}
        }
    }
    private fun prepareImageCrop(uri:Uri){
        notifyUser("正在读取照片，下一步按背景覆盖范围裁剪…")
        io.execute {
            val result=runCatching {BackgroundCropDialog.decodeSource(this,uri)}
            runOnUiThread {
                if(destroyed){result.getOrNull()?.recycle();return@runOnUiThread}
                result.onSuccess {bitmap->
                    previewSuspended=true;activateAppearancePreview(false,false)
                    val ratio=BackgroundCropDialog.keyboardAspect(prefs)
                    BackgroundCropDialog(this,bitmap,ratio,{cropped->saveCroppedBackground(cropped)},{previewSuspended=false;if(previewRequested)activateAppearancePreview(true)}).show()
                }.onFailure {notifyUser("无法读取照片：请使用不超过8MB的有效图片")}
            }
        }
    }
    private fun saveCroppedBackground(bitmap:Bitmap){
        io.execute {
            val result=runCatching {BackgroundCropDialog.saveBackground(this,prefs,bitmap)}
            bitmap.recycle();runOnUiThread {notifyUser(if(result.isSuccess)"背景已裁剪并应用，键盘实时更新"else"背景保存失败，请重试");loadBackgroundPreview();publish()}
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
                keywordClient.requestWork(savedAiConfig(key),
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
        if(appsLoading){return}
        appsLoading=true;appsError="";publish()
        io.execute {
            val result=runCatching {
                val launcher=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                @Suppress("DEPRECATION")
                val resolved=packageManager.queryIntentActivities(launcher,0).distinctBy {it.activityInfo.packageName}
                val icons=container.appIcons.replace(resolved.associate {it.activityInfo.packageName to it.activityInfo.applicationInfo})
                val apps=resolved.map {it.activityInfo.packageName to it.loadLabel(packageManager).toString().take(128)}
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER){it.second})
                JSONArray(apps.map {(pkg,label)->JSONObject().put("packageName",pkg).put("label",label).put("icon",icons[pkg].orEmpty())})
            }
            runOnUiThread {if(!destroyed){installedApps=result.getOrDefault(JSONArray());appsLoading=false;appsError=if(result.isFailure)"暂时无法读取应用列表，请刷新重试。"else "";publish()}}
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
        }else notifyUser(errorNotice?:if(export)"备份失败，文件未完整写入，请重试。"else"导入未完成：请确认是有效的 .bset 文件（不超过 64 MiB）、词库格式与校验和正确，且包含所选分组。")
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
