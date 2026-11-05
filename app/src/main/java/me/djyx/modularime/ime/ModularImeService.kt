package me.djyx.modularime.ime

import me.djyx.modularime.agent.*

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.*
import android.text.InputType
import android.view.*
import android.view.inputmethod.*
import android.widget.*
import me.djyx.modularime.R
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.ai.ReasoningPolicy
import me.djyx.modularime.ai.ScreenCaptureBroker
import me.djyx.modularime.ai.AccessibilityCaptureService
import me.djyx.modularime.core.*
import me.djyx.modularime.data.*
import me.djyx.modularime.engine.RimeEngine
import me.djyx.modularime.engine.AssociationEngine
import me.djyx.modularime.engine.AuxiliaryLookup
import me.djyx.modularime.handwriting.InkProvider
import me.djyx.modularime.settings.MainActivity
import me.djyx.modularime.settings.ResourcePreparation
import me.djyx.modularime.speech.*
import me.djyx.modularime.ui.*
import org.json.JSONObject

open class ModularImeService:InputMethodService() {
    private var ownFrameworkConnection:InputConnection?=null
    private var ownReaderToken:String?=null
    private var ownReadbackConnection:InputConnection?=null
    override fun getCurrentInputConnection():InputConnection? {
        val framework=super.getCurrentInputConnection()?:return null
        val info=currentInputEditorInfo
        if(info?.packageName!=packageName)return framework
        val token=OwnEditorReadbacks.token(info)
        if(framework!==ownFrameworkConnection||token!=ownReaderToken){
            ownFrameworkConnection=framework;ownReaderToken=token
            ownReadbackConnection=OwnEditorReadbacks.wrap(framework,token)
        }
        return ownReadbackConnection
    }
    private lateinit var prefs:AppPrefs
    private lateinit var feedback:Feedback
    private lateinit var engine:RimeEngine
    private lateinit var local:LocalStore
    private lateinit var aiWords:AiWordMemory
    private val personalLexicon by lazy {PersonalLexicon(prefs)}
    private val externalLexicon by lazy {ExternalLexiconStore(this)}
    private val vocabularyReminder=VocabularyReminder()
    private val correctionMemory by lazy {CorrectionMemory(this)}
    private val correctionSession=CorrectionEvidence.Session()
    private val correctionIntents=linkedMapOf<SessionStamp,CorrectionEvidence.Intent>()
    private val selectedPhrase=SelectedPhrase()
    private val selectionRequests=linkedSetOf<SessionStamp>()
    private data class SpellingChoiceIntent(val raw:String,val text:String,val reset:Int)
    private val spellingChoiceIntents=linkedMapOf<SessionStamp,SpellingChoiceIntent>()
    private var selectedTail:CommitController.WordTail?=null
    private lateinit var secrets:SecretStore
    private var english=EnglishEngine(emptyList())
    private var emojis=EmojiLexicon(emptyList())
    private var lexicalReady=false
    private var lexicalFailed=false
    private var serviceDestroyed=false
    private lateinit var associationEngine:AssociationEngine
    private var associationRequest=0L
    private var associationItems=emptyList<String>()
    private var associationAnchor=""
    private var associationPending=false
    private val predictionEligibility=PredictionEligibility()
    private var readings:PinyinReadingValidator?=null
    private val localWorker=java.util.concurrent.Executors.newSingleThreadExecutor()
    private val clipboardWorker=java.util.concurrent.Executors.newSingleThreadExecutor {work->Thread(work,"clipboard-store")}
    private val auxiliary=AuxiliaryLookup()
    private var clipboardRequest=0L
    private fun clearAssociations(){associationRequest++;associationPending=false;associationItems=emptyList();associationAnchor=""}
    private fun speechLanguage()=prefs.text("speechLanguage","keyboard").let {if(it in setOf("auto","zh","en"))it else if(mode==InputMode.EN26)"en"else"auto"}
    // Voice partials own their composing span; an empty Rime frame must never clear it.
    private fun voiceOwnsEditor()=holdVoice!=null||root?.panel=="voice"
    private fun inkOwnsEditor()=globalInk!=null||root?.panel=="ink"
    private fun prewarmModels(){if(!privacy().sensitive){prewarmSpeech();ink.prewarm(if(mode==InputMode.EN26)"en-US"else"zh-Hans")}}
    private fun showAssociations(){
        val ui=root?:return
        if(hardwareActive||voiceOwnsEditor())return
        if(hasLocalDraft()){renderDraft();return}
        if(privacy().sensitive || frame.raw.isNotEmpty() || en.isNotEmpty() || ui.panel !in listOf("","ink","candidates"))return
        if(!predictionEligibility.matches(aiContext())){if(ui.panel=="ink")ui.inkToolbar()else ui.frame(frame);return}
        val anchor=writer.context(24)
        if(anchor.isEmpty() || anchor.last() !in '㐀'..'鿿' && aiWords.associations(anchor,personalLearning()).isEmpty()){if(ui.panel=="ink")ui.inkToolbar()else ui.frame(frame);return}
        ui.transitionCandidates()
        val ticket=++associationRequest;val session=gate.stamp()
        associationPending=true
        val learn=personalLearning();val reset=prefs.number("resetLearning",0)
        associationEngine.suggest(anchor,aiWords.weights(learn)){result->
            if(ticket==associationRequest)associationPending=false
            if(active&&viewVisible&&!voiceOwnsEditor()&&gate.sameEditor(session)&&ticket==associationRequest&&!privacy().sensitive&&personalLearning()==learn&&prefs.number("resetLearning",0)==reset&&frame.raw.isEmpty()&&en.isEmpty()&&ui.panel in listOf("","ink")&&writer.context(24)==anchor){
                val choices=(aiWords.associations(anchor,personalLearning())+result.getOrDefault(emptyList())).distinct()
                val weights=aiWords.weights(personalLearning())
                associationItems=choices.sortedByDescending {weights[it]?:0.0}.take(12);associationAnchor=anchor;refreshRightAi()
                if(associationItems.isNotEmpty())ui.candidateOnly(associationItems,true){word->
                    if(word in associationItems && writer.context(24)==associationAnchor){
                        ui.transitionCandidates(word)
                        clearAssociations();changed()
                        val accepted=writer.commitObserved(word)
                        if(accepted.submitted){
                            if(accepted.verified)rememberChoice(word,anchor);markCommitted(CommitOrigin.LOCAL_ASSOCIATION);showAssociations()
                        }else {ui.frame(frame);ui.notice("编辑器未接收联想，请检查输入框")}
                    }
                }else if(ui.panel=="ink")ui.inkToolbar()else ui.frame(frame)
            }else if(ticket==associationRequest&&active&&viewVisible&&gate.sameEditor(session)&&frame.raw.isEmpty()&&en.isEmpty()&&ui.panel in setOf("","ink")){
                clearAssociations();if(ui.panel=="ink")ui.inkToolbar()else ui.frame(frame)
            }
        }
    }
    private var candidateLoading=false
    private var horizontalRequest=0L
    private var horizontalLoading=false
    private val horizontalWaiters=mutableListOf<(EngineFrame?)->Unit>()
    private fun loadHorizontalCandidates(){
        if(hardwareActive||root?.panel !in setOf("","candidates"))return
        extendCandidatePool {}
    }
    /** One native continuation and one displayed pool for strip, board and peripheral pages. */
    private fun extendCandidatePool(complete:(EngineFrame?)->Unit){
        if(!active||!viewVisible||!chinese()||nativePending>0||frame.raw.isEmpty()){complete(null);return}
        if(!frame.hasNext){complete(frame);return}
        horizontalWaiters.add(complete)
        if(horizontalLoading)return
        val original=frame;val stamp=gate.stamp();val request=++horizontalRequest
        val native=original.candidates.filter {it.source==CandidateSource.NATIVE}
        val offset=(native.maxOfOrNull {it.index}?:-1)+1
        horizontalLoading=true;candidateLoading=root?.panel=="candidates"
        engine.command(stamp,10,offset){result->
            if(request!=horizontalRequest)return@command
            horizontalLoading=false;candidateLoading=false
            val waiters=horizontalWaiters.toList();horizontalWaiters.clear()
            if(!active||!viewVisible||!gate.accepts(stamp)||frame.raw!=original.raw){waiters.forEach {it(null)};return@command}
            result.onSuccess {batch->
                val existing=frame.candidates
                val addresses=existing.filter {it.source==CandidateSource.NATIVE}.mapTo(HashSet()) {it.index}
                val added=batch.candidates.filter {it.index !in addresses}
                // Paging extends an already presented list. Rank only the new
                // batch, so learned late entries cannot move the user's target.
                publishRankedFrame(frame.copy(candidates=existing+rankLearnedChoices(added,frame.raw,recall=false),hasNext=batch.hasNext&&batch.candidates.isNotEmpty()),stamp,refreshHardware=false)
                if(root?.panel=="candidates")publishCandidateBoard(frame,stamp)
                waiters.forEach {it(frame)}
            }.onFailure {root?.notice("更多候选暂未加载，滑动可重试");waiters.forEach {it(null)}}
        }
    }
    private fun expandedCandidates(reset:Boolean){
        root?:return
        if(!chinese() || literalUmlautOnly(frame)){publishCandidateBoard(frame,frameStamp);return}
        protectCandidateInteraction()
        if(reset)publishCandidateBoard(frame,gate.stamp())
        if(!horizontalLoading)extendCandidatePool {}
    }
    private var root:KeyboardRoot?=null
    private var nativeDemo:NativeFeatureDemo?=null
    private fun startNativeDemo(feature:String,generation:Int){
        if(!active||!viewVisible||!prefs.flag("settingsPreviewTour")||prefs.number("settingsTourGeneration",0)!=generation||
            !NativeDemoScope.allows(packageName,pkg(),currentInputEditorInfo?.privateImeOptions,currentInputEditorInfo?.inputType?:0,currentInputEditorInfo?.imeOptions?:0))return
        if(nativeDemo?.generation==generation)return
        nativeDemo?.dispose();cancelAsync();engine.finish();gate.newSession();writer.forget();frame=EngineFrame();en=""
        lateinit var demo:NativeFeatureDemo
        demo=NativeFeatureDemo(this,prefs,feedback,generation,{currentInputEditorInfo},{currentInputConnection},
            {active&&viewVisible&&!serviceDestroyed&&prefs.flag("settingsPreviewTour")&&prefs.number("settingsTourGeneration",0)==generation},
            {state->sendBroadcast(Intent("me.djyx.modularime.SETTINGS_TOUR_STATE").setPackage(packageName).putExtra("generation",generation)
                .putExtra("active",state.active).putExtra("feature",state.feature).putExtra("status",state.status).putExtra("stepIndex",state.stepIndex).putExtra("stepCount",state.stepCount).putExtra("completed",state.completed)
                .putExtra("stepMessage",state.stepMessage).putExtra("stepPhase",state.stepPhase).putExtra("stepStartedAt",state.stepStartedAt).putExtra("stepDurationMs",state.stepDurationMs))},
            {if(nativeDemo===demo){nativeDemo=null;root?.let {setInputView(it);it.keyboard(mode,shift,enterLabel());it.frame(EngineFrame())}}})
        nativeDemo=demo;setInputView(demo.view)
        if(!demo.play(feature)){
            demo.dispose();nativeDemo=null;root?.let(::setInputView)
            sendBroadcast(Intent("me.djyx.modularime.SETTINGS_TOUR_STATE").setPackage(packageName).putExtra("generation",generation)
                .putExtra("active",false).putExtra("feature",feature).putExtra("status","专用演示输入框尚未就绪，请重新播放"))
        }
    }
    private val main=Handler(Looper.getMainLooper())
    private val gate=SessionGate()
    private var assistantDraft:AssistantDraft?=null
    private var assistantDraftFocused=false
    private var promptEditor:AssistantPromptEditor?=null
    private var draftKind="write"
    private val agentPresentation=AgentPanel.keyboardMemory
    private var agentPanel:AgentPanel?=null
    private var agentThinking="high"
    private var agentRemove:(()->Unit)?=null
    private var voiceAgent:AgentSession?=null
    private var voiceAgentFactory:()->AgentSession={AgentSession(AgentPolicy.Surface.VOICE)}
    private var voiceAgentRemove:(()->Unit)?=null
    private var agentCaptureDone:((AgentSession.ToolResult)->Unit)?=null
    private var agentFormPending=false
    private var agentHostEditActive=false
    private var agentFormSource=""
    private var agentFormCancel:(()->Unit)?=null
    private var formEditorSerial=0L
    private fun stopAgentRuns(){
        if(agentCaptureDone==null&&!agentFormPending){AgentSessions.cancelKeyboardIfRunning();agentHostEditActive=false}
        voiceAgent?.close();voiceAgentRemove?.invoke();voiceAgentRemove=null;voiceAgent=null
    }
    private var draftThinking="low"
    private var draftLanguage="en"
    private var draftStatus=""
    private var workTarget:CommitController.TextTarget?=null
    private var phraseDraft:PhraseDraftEditor?=null
    private fun hasLocalDraft()=assistantDraftFocused&&assistantDraft!=null||phraseDraft!=null
    private data class DraftHost(val owner:InputConnection,val before:String,val after:String,val selected:String,val start:Int,val end:Int)
    private var draftHost:DraftHost?=null
    private fun readDraftHost():DraftHost? {
        val c=currentInputConnection?:return null
        val value=c.getExtractedText(ExtractedTextRequest(),0)?:return null
        return DraftHost(c,c.getTextBeforeCursor(1000,0)?.toString().orEmpty(),c.getTextAfterCursor(100,0)?.toString().orEmpty(),c.getSelectedText(0)?.toString().orEmpty(),value.startOffset+value.selectionStart,value.startOffset+value.selectionEnd)
    }
    private val aiEditNotice=AiEditNotice()
    private val writer=CommitController {phraseDraft?.connection?:(if(assistantDraftFocused)assistantDraft?.connection else null)?:currentInputConnection}.apply {
        onEditHistoryChanged={root?.refreshAvailability()}
        onAiUndoCleared={aiEditNotice.dismiss();agentPresentation.undoId=null;if(assistantDraft!=null&&draftKind=="agent")agentPanel?.bind(AgentSessions.keyboard.snapshot())}
        onAiEditCompleted={edit->
            if(assistantDraft!=null&&draftKind=="agent"&&!assistantDraftFocused&&(agentHostEditActive||agentFormPending||agentPresentation.writing)){
                val turns=AgentSessions.keyboard.snapshot().getJSONArray("turns")
                agentPresentation.appliedTurn=turns.optJSONObject(turns.length()-1)?.optString("id").orEmpty();agentPresentation.undoneTurn="";agentPresentation.undoId=edit.id
                agentPanel?.bind(AgentSessions.keyboard.snapshot())
            }else if(!prefs.flag("aiUndoBadge",true))expireAiUndo(edit.id)
            else if(active&&viewVisible&&!privacy().sensitive&&!hasLocalDraft())root?.let {ui->
                vocabularyReminder.dismiss()
                ui.undoCursor(null)
                aiEditNotice.show(ui,if(edit.replacement)"替换完成"else"输入完成",undo={undoAiEdit(edit.id)},expired={expireAiUndo(edit.id)},closed={requestGhostCursor()},cursorResolved={main.post(::requestGhostCursor)})
                requestGhostCursor()
            }
        }
    }
    private fun undoAiEdit(id:Long){
        if(!active||!viewVisible||privacy().sensitive||hasLocalDraft())return
        cancelAi(clearInline=true){cleared->
            if(!cleared){root?.notice("编辑器未接受预览清理，无法撤销");return@cancelAi}
            writer.undoAiEdit(id){restored->
                if(!active||!viewVisible)return@undoAiEdit
                if(restored){clearAssociations();predictionEligibility.clear();selectedPhrase.clear();selectedTail=null;gate.edit()}
                else root?.notice("输入框已变化或编辑器未接受，无法撤销")
            }
        }
    }
    private fun performEditorHistory(redo:Boolean,force:Boolean=false){
        if(!active||privacy().sensitive||writer.editHistoryState.busy||redo&&!writer.editHistoryState.redo&&!force)return
        cancelAi(clearInline=true){cleared->
            if(!cleared||!active)return@cancelAi
            val local=hasLocalDraft()
            cancelAsync(keepDraft=assistantDraft!=null||phraseDraft!=null);writer.finish();writer.clearAiUndo();writer.forgetCommitAcknowledgements()
            gate.newSession();engine.finish();frame=EngineFrame();en="";beginEngine();root?.frame(frame)
            val epoch=gate.epoch
            writer.editHistory(redo,localEditor=local,force=force){changed->
                if(!active||gate.epoch!=epoch)return@editHistory
                root?.refreshAvailability()
                if(viewVisible)root?.notice(if(changed)if(redo)"已重做"else"已撤回"else if(redo)"编辑器没有执行重做"else"编辑器没有执行撤回")
            }
        }
    }
    private val completion=CompletionClient()
    private val inlineCompletion=CompletionClient()
    private val aiContextReader=EditorContextReader()
    private val inlineContextReader=EditorContextReader()
    private var inlineTask:Runnable?=null
    private var inlineGeneration=0L
    private var inlineAnchor:String?=null
    private var inlineText=""
    private var inlineQuery:CompletionClient.Query?=null
    private var inlineContextCapture:EditorContextReader.Capture?=null
    private var inlineCancellationGeneration:Long?=null
    private var inlineExposure:AiWordHistory.Exposure?=null
    private var inkSpelling=emptyList<String>()
    private var lastInputWasInk=false
    private lateinit var speech:OfflineSpeech
    private var cloudSpeech:CloudSpeech?=null
    private var speechUsesCloud=false
    private var voicePanel:VoicePanel?=null
    private var workVoice=false
    private val speechExpressionClient=CompletionClient()
    private val speechExpressionReader=EditorContextReader()
    private var speechExpressionRevision=0L
    private var speechExpressionAccepting=false
    private var speechExpressionCancellation:Long?=null
    private var speechExpressionFinal=""
    private var speechFinalTranscript:String?=null
    private var cloudSpeechConfigSignature=""
    private var cloudSpeechConfig:CloudSpeechProbe.Config?=null
    private val ink=InkProvider()
    private var active=false
    private var viewVisible=false
    private var mode=InputMode.ZH26
    private var previous=InputMode.ZH26
    private var shift=false
    private var frame=EngineFrame()
    private var frameStamp=SessionStamp(0,0)
    private var candidateVersion=0L
    private class SupplementalMenu(val raw:String,val stamp:SessionStamp,val mode:InputMode,val learn:Boolean,val reset:Int,
        val words:EnglishEngine,val icons:EmojiLexicon,val readings:PinyinReadingValidator?){
        var items:List<Candidate>?=null
        var weights:Map<String,Double> = emptyMap()
        var nativeVersion:Long?=null
        var delivered=false
        var touched=false
    }
    private var supplementalMenu:SupplementalMenu?=null
    private var supplementalDelivery:Runnable?=null
    private var lastSpellingInputAt=0L
    // Only a late supplemental reorder waits for a pause. Native candidates and
    // eager preedit are never held for this timer or the background lookup.
    private val supplementalQuietMillis=200L
    private fun protectCandidateInteraction(){
        supplementalMenu?.let {it.touched=true};supplementalDelivery?.let(main::removeCallbacks);supplementalDelivery=null
        if(hardwareActive){hardwareNavigated=true;auxiliary.cancel()}
    }
    private fun cancelSupplementalMenu(){supplementalDelivery?.let(main::removeCallbacks);supplementalDelivery=null;supplementalMenu=null}
    private val pendingPreedit=PendingPreedit()
    private fun eagerPreedit()=mode==InputMode.ZH26&&!hardwareActive&&!hostPreedit()&&!privacy().sensitive&&
        !voiceOwnsEditor()&&!inkOwnsEditor()&&nativeDemo==null&&root?.panel in setOf("","candidates")
    private fun showPendingPreedit(){if(eagerPreedit())pendingPreedit.preview()?.let {root?.pendingNativeInput(it)}}
    private var candidateSnapshot:CandidateSnapshot?=null
    private var expandedSnapshot:CandidateSnapshot?=null
    private var expandedFrame:EngineFrame?=null
    private fun publishFrame(value:EngineFrame,stamp:SessionStamp,holdCandidates:Boolean=false){
        publishRankedFrame(value.copy(candidates=if(chinese())rankLearnedChoices(value.candidates,value.raw)else value.candidates),stamp,holdCandidates)
    }
    private fun publishRankedFrame(value:EngineFrame,stamp:SessionStamp,holdCandidates:Boolean=false,refreshHardware:Boolean=true){
        frame=value.copy(commit="",candidateVersion=++candidateVersion);frameStamp=stamp
        candidateSnapshot=if(eagerPreedit()&&pendingPreedit.isPending)null else CandidateSnapshot(frame.candidateVersion,stamp,mode,frame.raw,frame.candidates)
        syncPreeditLocation()
        if(eagerPreedit()&&pendingPreedit.isPending)root?.pendingNativeInput(pendingPreedit.preview()?:frame.copy(candidates=emptyList()))
        else root?.frame(frame,holdCandidates,value.commit.takeIf {it.isNotEmpty()},
            preserveCandidates=!holdCandidates&&value.commit.isEmpty()&&frame.raw.isEmpty()&&frame.candidates.isEmpty()&&(associationPending||associationItems.isNotEmpty()))
        if(hardwareActive&&refreshHardware)updateHardwareCandidates()
    }
    private fun publishCandidateBoard(value:EngineFrame,stamp:SessionStamp){
        val displayed=value.copy(candidateVersion=++candidateVersion)
        expandedFrame=displayed
        expandedSnapshot=CandidateSnapshot(displayed.candidateVersion,stamp,mode,displayed.raw,displayed.candidates,true)
        root?.candidateBoard(displayed)
    }
    /** Reorder real local choices by confirmed use without changing their source indices. */
    private fun rankLearnedChoices(items:List<Candidate>,raw:String,recall:Boolean=true):List<Candidate> {
        if(raw.isEmpty()||!personalLearning())return items
        val personal=personalLexicon.suggest(raw,"zh")
        val savedWeights=personal.groupBy {it.word}.mapValues {(_,entries)->CandidateWeights.savedWordWeight(entries.maxOf {it.frequency})}
        val nativeWords=items.filter {it.source==CandidateSource.NATIVE}.map {it.text}.toHashSet()
        // Only an explicitly stored manual code can override a same-text native
        // prefix/repair. Automatically resolved learning is not a custom mapping.
        val explicit=if(recall)personal.filter {personalLexicon.sourceOf(it.id)=="manual"&&LocalLexiconIndex.matchesWholeCode(raw,it.code)}.map {it.word}.toHashSet()else emptySet()
        val saved=if(recall)personal.distinctBy {it.word}.filter {it.word !in nativeWords||it.word in explicit}.mapIndexed {i,item->
            Candidate(item.word,if(item.word !in explicit&&personalLexicon.sourceOf(item.id) in setOf("learned","ai"))"个人学习"else"个人词库",-1000-i,CandidateSource.MEMORY,exactMatch=true)
        }else emptyList()
        val byText=saved.associateBy {it.text}
        val merged=CandidateWeights.mergeRecall(items.map {if(it.source==CandidateSource.NATIVE)it else byText[it.text]?:it}+saved,raw.length)
        val ranked=CandidateWeights.rankLocal(merged,aiWords.weights(true),savedWords=savedWeights,rawLength=raw.length)
        return CandidateWeights.rankSpellingChoices(ranked,aiWords.spellingChoiceWeights(raw,true),raw.length)
    }
    private var en=""
    private var engineAvailable=false
    // Main-thread ownership survives the worker's busy=false / ready-callback interval.
    // Input is already ordered behind start(); it must not be rejected in that interval.
    private var engineStarting:SessionStamp?=null
    private var engineStartRequest=0L
    private fun canOrderNativeInput()=engineAvailable || engineStarting?.let {gate.sameEditor(it)}==true
    private var nativePending=0
    private var nativeCommitAcknowledged=false
    private data class NativeEditorIdentity(val pkg:String,val field:Int,val name:String?,val type:Int,val options:Int,val privateOptions:String?)
    private var nativeEditorIdentity:NativeEditorIdentity?=null
    // Last lifecycle decision only; no text, key events, audio or persistent log.
    private var nativeStartDisposition="none"
    private var nativeSelectionDisposition="none"
    private fun nativeIdentity(info:EditorInfo?)=info?.takeIf {!it.packageName.isNullOrBlank()}?.let {
        NativeEditorIdentity(it.packageName,it.fieldId,it.fieldName,it.inputType,it.imeOptions,it.privateImeOptions)
    }
    private var selecting=false
    private var inkCanvas:InkCanvas?=null
    private var inkInput:HandwritingSession?=null
    private var inkTask:Runnable?=null
    private var inkRequest=0L
    private fun cancelInkRequest(){inkTask?.let(main::removeCallbacks);inkTask=null;ink.cancel();inkRequest++}
    private var inkExpanded=false
    private var inkRevision=0L
    private var speechRevision=0L
    private var hardwareActive=false
    private var physicalObserved=false
    private var hardwareScreenRequested=false
    private var hardwareDismissed=false
    private fun physicalKeyboardConnected()=physicalObserved||resources.configuration.let {
        it.keyboard==android.content.res.Configuration.KEYBOARD_QWERTY&&it.hardKeyboardHidden!=android.content.res.Configuration.HARDKEYBOARDHIDDEN_YES
    }
    private fun showOwnedInputWindow(){
        // Keep InputMethodManager's requested visibility in sync with the service.
        // showWindow alone can leave a visible menu behind a pending system hide.
        requestShowSelf(InputMethodManager.SHOW_IMPLICIT)
        showWindow(true)
    }
    private fun reconcileVisibleInputSurface(){
        // A hide/re-show can deliver the previous view's finish callback after
        // the new window is visible. Recover from framework visibility only;
        // this never opens a dismissed window or changes editor ownership.
        if(active&&!viewVisible&&isInputViewShown&&root?.isShown==true){
            viewVisible=true
            if(hardwareActive)updateHardwareCandidates()
        }
    }
    private fun pinnedScreenPreview()=prefs.flag("settingsAppearancePinned")&&pkg()==packageName&&!hardwarePreviewTarget()
    private fun ensureHardwareWindow(){
        if(!active||!hardwareActive||hardwareDismissed||!hasPhysicalEditor())return
        if(!viewVisible&&(HardwareCandidates.showIdle(prefs.text("hardwareIdleIndicator","always"))||frame.raw.isNotEmpty()||en.isNotEmpty()))showOwnedInputWindow()
        if(viewVisible)requestGhostCursor()
    }
    private val hardwareConsumed=mutableSetOf<Int>()
    private var hardwareShift:Int?=null
    private var hardwareShiftUsed=false
    private var directKeysHidden=false
    private fun hideForDirectKeys(){if(!directKeysHidden){directKeysHidden=true;if(window!=null)requestHideSelf(0)}}
    private fun hasPhysicalEditor()=HardwareCandidates.handlesEditor(currentInputConnection!=null,
        currentInputEditorInfo?.inputType?:InputType.TYPE_NULL,pkg(),prefs.text("hardwareLocalApps",HardwareCandidates.strings.getValue("hardwareLocalApps")),prefs.text("hardwarePassthroughApps"))
    private var hardwarePreviewSeeded=false
    private fun hardwarePreviewTarget()=::prefs.isInitialized&&prefs.flag("settingsHardwarePreview")&&
        currentInputEditorInfo?.packageName==packageName&&currentInputEditorInfo?.privateImeOptions==HardwareCandidates.PREVIEW_EDITOR_OPTIONS
    private fun seedHardwarePreview(){
        if(!hardwarePreviewTarget()||hardwarePreviewSeeded||!viewVisible||!engineAvailable||nativePending>0||privacy().sensitive)return
        hardwarePreviewSeeded=true;hardwareActive=true;root?.hardwareMode=true;requestGhostCursor()
        // A scoped settings example is decoded by the same real engine, never sample candidates.
        if(frame.raw.isEmpty())"nihao".forEach {command(1,it.code)}
    }
    private var hardwareQuery=""
    private var hardwareOffset=0
    private var hardwareSelected=0
    private var hardwareFrame:EngineFrame?=null
    private var hardwareSnapshot:CandidateSnapshot?=null
    private var hardwareRequest=0L
    private var hardwareNavigated=false
    private var hardwareLoading=false
    private var nativePreeditClearPending=false
    private data class HardwareNavigation(val stamp:SessionStamp,val delta:Int,val page:Boolean)
    private val hardwareNavigation=java.util.ArrayDeque<HardwareNavigation>()
    private fun terminalMenuPreedit()=(currentInputEditorInfo?.inputType?:0) and InputType.TYPE_MASK_CLASS==InputType.TYPE_NULL
    private fun hostPreedit()=if(hardwareActive)!terminalMenuPreedit()&&HardwareCandidates.profile(prefs::text,prefs::number).hostPreedit else prefs.text("screenPreeditLocation","menu")=="host"
    private fun syncPreeditLocation(){
        if(!chinese()||hasLocalDraft()||aiGhostShown||workStreaming||workLive||voiceOwnsEditor()||inkOwnsEditor())return
        val text=if(hostPreedit()&&!privacy().sensitive)frame.preedit.ifEmpty {frame.raw}else ""
        if(text.isEmpty()&&writer.composing.isNotEmpty())nativePreeditClearPending=true
        else if(text.isNotEmpty())nativePreeditClearPending=false
        writer.compose(text)
    }
    private fun resetHardwareCandidates(clearNavigation:Boolean=true){hardwareNavigated=false;hardwareRequest++;hardwareLoading=false;hardwareQuery="";hardwareOffset=0;hardwareSelected=0;hardwareFrame=null;hardwareSnapshot=null;if(clearNavigation)hardwareNavigation.clear()}
    private fun updateHardwareCandidates(){
        if(!hardwareActive)return
        val query="${gate.epoch}:${mode}:${frame.raw}:${frame.rawCaret}"
        if(query!=hardwareQuery){resetHardwareCandidates(false);hardwareQuery=query}
        if(frame.raw.isEmpty()){hardwareFrame=null;hardwareSnapshot=null;return}
        if(nativePending>0){hardwareSnapshot=null;return}
        // A same-spelling auxiliary publication must not replace an in-flight
        // requested page with the last completed offset. Its callback reads the
        // current shared pool; a genuinely new spelling resets ownership above.
        if(hardwareLoading)return
        loadHardwarePage(hardwareOffset,hardwareSelected)
    }
    private fun loadHardwarePage(offset:Int,selected:Int=0){
        if(!hardwareActive||frame.raw.isEmpty()||nativePending>0)return
        val count=HardwareCandidates.profile(prefs::text,prefs::number).count
        val target=offset.coerceAtLeast(0);val stamp=gate.stamp();val raw=frame.raw;val caret=frame.rawCaret;val queryMode=mode;val request=++hardwareRequest
        hardwareLoading=true
        fun deliver(value:EngineFrame,absolute:Boolean){
            if(request!=hardwareRequest)return
            hardwareLoading=false
            if(!hardwareActive||!gate.sameEditor(stamp)||frame.raw!=raw||frame.rawCaret!=caret||mode!=queryMode||nativePending>0)return
            if(value.candidates.isEmpty()&&target>0)return
            hardwareOffset=target;hardwareSelected=selected.coerceIn(0,(value.candidates.size.coerceAtMost(count)-1).coerceAtLeast(0))
            // Rank within this page, not the entire returned batch: otherwise arrow paging
            // could repeat a promoted native candidate from a later absolute slice.
            val visible=value.candidates.take(count)
            val page=value.copy(raw=frame.raw,preedit=frame.preedit,candidates=visible,hasNext=value.hasNext||value.candidates.size>count,candidateVersion=++candidateVersion)
            hardwareFrame=page;hardwareSnapshot=CandidateSnapshot(page.candidateVersion,gate.stamp(),mode,raw,page.candidates,absolute)
            root?.hardwareCandidates(page,hardwareSelected,target>0,page.hasNext)
            val navigation=hardwareNavigation.toList();hardwareNavigation.clear()
            navigation.filter {gate.sameEditor(it.stamp)}.forEach {moveHardwareCandidate(it.delta,it.page)}
        }
        if(chinese()&&engineAvailable&&!literalUmlautOnly(frame)){
            fun showPool(){
                if(request!=hardwareRequest)return
                if(frame.candidates.size<target+count&&frame.hasNext){
                    extendCandidatePool {value->
                        if(value!=null)showPool()else if(request==hardwareRequest){
                            hardwareLoading=false
                            if(!gate.accepts(stamp)&&gate.sameEditor(stamp)&&frame.raw==raw&&frame.rawCaret==caret&&nativePending==0)
                                loadHardwarePage(target,selected)
                            else hardwareNavigation.clear()
                        }
                    }
                }else deliver(frame.copy(candidates=frame.candidates.drop(target)),true)
            }
            showPool()
        }else deliver(frame.copy(candidates=frame.candidates.drop(target),hasNext=false),false)
    }
    private fun moveHardwareCandidate(delta:Int,page:Boolean=false){
        hardwareNavigated=true;auxiliary.cancel()
        if(hardwareLoading||nativePending>0){if(hardwareNavigation.size<64)hardwareNavigation.addLast(HardwareNavigation(gate.stamp(),delta,page));return}
        val value=hardwareFrame?:return;val count=HardwareCandidates.profile(prefs::text,prefs::number).count
        val next=hardwareSelected+delta
        when {
            page&&delta>0||!page&&next>=value.candidates.size->if(value.hasNext)loadHardwarePage(hardwareOffset+count)
            page&&delta<0||!page&&next<0->if(hardwareOffset>0)loadHardwarePage((hardwareOffset-count).coerceAtLeast(0),if(page)0 else count-1)
            else->{hardwareSelected=next;root?.hardwareCandidates(value,next,hardwareOffset>0,value.hasNext)}
        }
    }
    private fun chooseHardwareCandidate(position:Int,confirmation:Int=0x20){
        // A loading page never changes the meaning of the still-visible previous page.
        // Before the first page arrives, queue confirmation beside native keystrokes,
        // rather than waiting for an iterator callback and losing its input order.
        val snapshot=hardwareSnapshot
        if(nativePending>0||snapshot==null||!gate.accepts(snapshot.stamp)||snapshot.mode!=mode||snapshot.raw!=frame.raw){
            if(chinese())command(12,confirmation)
            return
        }
        if(hardwareLoading){hardwareRequest++;hardwareLoading=false}
        val value=hardwareFrame?:return;val choice=value.candidates.getOrNull(position)
        if(choice==null){if(chinese())command(12,confirmation)else act("literal:"+confirmation.toChar());return}
        act("candidate:${value.candidateVersion}:${choice.index}")
    }
    private fun toggleHardwareLanguage(){
        resetHardwareCandidates();act("mode:"+if(mode==InputMode.EN26)"ZH26"else"EN26");requestGhostCursor()
    }
    private data class CursorGesture(val stamp:SessionStamp,val owner:InputConnection?,val selecting:Boolean,
        val moves:MutableList<Int> = mutableListOf(),var ready:Boolean=false,var ended:Boolean=false,
        var waiting:Boolean=false,var draining:Boolean=false)
    private var cursorGesture:CursorGesture?=null
    private var spaceTapToken:Long?=null
    private var globalInk:InkCanvas?=null
    private var globalInkReady=false
    private var globalInkWaiting=emptyList<List<InkProvider.Point>>()
    private var globalInkFinish:Runnable?=null
    private data class HoldVoice(val owner:InputConnection?,val stamp:SessionStamp,val anchor:String,val cursor:Pair<Int,Int>?,val overlay:HoldVoiceOverlay,
        val wake:WakeTriggers.VoiceSession,var text:String="",var released:Boolean=false,var complete:Boolean=false)
    private var holdVoice:HoldVoice?=null
    private var holdRequested=false
    private var redrawTask:Runnable?=null
    private var previewGeometryTask:Runnable?=null
    private fun schedulePreviewGeometry(view:KeyboardRoot){
        if(!prefs.flag("settingsAppearancePreview")||previewGeometryTask!=null)return
        previewGeometryTask=Runnable {
            previewGeometryTask=null
            if(root===view&&prefs.flag("settingsAppearancePreview")&&view.panel.isEmpty()){
                val area=view.keyboardContentView
                if(area.width>0&&area.height>0){
                    val measurements=view.backgroundMeasurements()
                    if(measurements.any {(key,value)->prefs.number(key,-1)!=value})prefs.raw.edit().also {edit->measurements.forEach {(key,value)->edit.putInt(key,value)}}.apply()
                }
            }
        }.also {main.postDelayed(it,100)}
    }
    private val appearanceKeys=setOf("texture","theme","themeLight","themeDark","colorMode","customThemes","settingsThemePreview",
        "backgroundEnabled","backgroundRevision","backgroundPaletteEnabled","backgroundAverage","backgroundBottomAverage","backgroundTextColor","backgroundBarColor","imageOpacity","imageBlur",
        "keyWidthPercent","keyHeightPercent","keyGapHorizontalDp","keyGapVerticalDp","gapDp","fontScale","keyFontSize","rowHeight","layout","splitGap","oneHandWidth","oneHandSide","editTouchpad","spaceTouchpad","touchpadLocation","touchpadMode","bottomMode","bottomActions","bottomHeight","bottomIconSize","bottomMargin","toolbar","imageScale") + BackgroundCoverage.defaults.keys
    private val preferenceListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener {_,key->
        if(!serviceDestroyed&&(key==null||key in AiNoticePreferences.keys))aiEditNotice.dismiss()
        if(!serviceDestroyed&&(key==null||key in setOf("private","clipboardHistory","excludedApps")))refreshClipboardPolicy()
        if(!serviceDestroyed&&key in setOf("apiBase","model","aiCompatibility","fimBaseUrl","aiPartialMode","aiCompletionMode")){AgentSessions.cancelKeyboardIfRunning();cancelAi();cancelWork();if(captureEditor!=null)cancelCapture()}
        if(!serviceDestroyed&&key in AiPreferences.passiveThinkingDefaults)cancelAi()
        if(!serviceDestroyed&&SpeechApiPreferences.affects(prefs,key)){cloudSpeechConfigSignature="";cloudSpeechConfig=null;root?.refreshAvailability()}
        if(!serviceDestroyed&&key in setOf("speechLively","speechExpressionEngine","speechExpressionStyle","apiBase","model","aiConsent","aiApps","private","excludedApps")){
            val expressing=voicePanel?.working==true&&!workVoice
            cancelSpeechExpression()
            if(expressing&&root?.panel=="voice")voicePanel?.idle("设置或授权已变化，已保留语音原文")
        }
        if(key!=null&&!serviceDestroyed){
            when {
                key=="hardwareEnglishWordMode"&&hardwareActive->{
                    if(mode==InputMode.EN26){commitEnglish();updateEnglish()}
                    updateHardwareCandidates()
                }
                key in setOf("floatX","floatY","floatXFine","floatYFine","floatWidth","floatHeight")->root?.refreshLayoutGeometry()
                key in appearanceKeys||key.startsWith("color.")||key in HardwareCandidates.strings||key in HardwareCandidates.ranges||key=="touchpadEdgeRepeat"->{
                    redrawTask?.let(main::removeCallbacks)
                    redrawTask=Runnable {
                        if(!active||!viewVisible)return@Runnable
                        val ui=root?:return@Runnable
                        feedback.reload();ui.refreshTheme()
                        if(ui.panel in setOf("bottom_adjust","toolbar")){ui.renderAccessory();return@Runnable}
                        if(ui.panel=="resize"){ui.refreshLayoutGeometry();return@Runnable}
                        if(holdVoice!=null)return@Runnable
                        ui.keyboard(mode,shift,enterLabel());ui.frame(frame);syncPreeditLocation();if(hardwareActive){resetHardwareCandidates();updateHardwareCandidates()};updateNavigationBar();schedulePreviewGeometry(ui)
                    }.also {main.postDelayed(it,16)}
                }
                key=="personalWords"->localWorker.execute {runCatching {personalLexicon.warmUp()};main.post {if(active&&viewVisible&&frame.raw.isNotEmpty())requestAuxiliary(frame,gate.stamp())}}
            }
        }
    }
    private val settingsActionReceiver=object:BroadcastReceiver(){override fun onReceive(context:Context?,intent:Intent?){
        if(intent?.action!="me.djyx.modularime.SETTINGS_PREVIEW_ACTION"||pkg()!=packageName)return
        val tool=intent.getStringExtra("tool")?:return
        if(tool=="tour"&&intent.getStringExtra("step")=="stop"){if(nativeDemo?.generation==intent.getIntExtra("generation",-1))nativeDemo?.stop();return}
        if(!prefs.flag("settingsAppearancePreview"))return
        if(tool=="tour"){
            if(intent.getStringExtra("step") in setOf("stop","end")){nativeDemo?.stop();return}
            if(intent.getStringExtra("step")=="play")startNativeDemo(intent.getStringExtra("feature").orEmpty(),intent.getIntExtra("generation",-1))
            return
        }
        if(tool in setOf("resize","bottom_adjust","toolbar")&&active){
            if(!viewVisible)requestShowSelf(0)
            main.postDelayed({if(active&&prefs.flag("settingsAppearancePreview"))act(tool)},100)
        }
    }}
    private val resourceListener:()->Unit={
        if(!serviceDestroyed&&active){
            root?.refreshAvailability()
            if(ResourcePreparation.rime&&chinese()&&!engineAvailable&&nativePending==0&&!engine.busy)beginEngine()
            else reloadGrammarIfIdle()
        }
    }
    private val speechReadyListener:()->Unit={if(!serviceDestroyed){recordVoiceReadiness("model");root?.refreshAvailability()}}
    private var aiText=""
    private var aiQuery:CompletionClient.Query?=null
    private var aiContextCapture:EditorContextReader.Capture?=null
    private var aiGeneration=0L
    private var aiReady=false
    private var aiExposure:AiWordHistory.Exposure?=null
    private var aiTask:Runnable?=null
    private var lastEngineError=""
    private var prefSnapshot=""
    private var symbolCategory="中文"
    private var symbolsLocked=false
    private var toolOriginInk=false
    private var emojiCategory="常用"
    private val kaomojiGroups=linkedMapOf(
        "颜·开心" to listOf("(๑•̀ㅂ•́)و✧","(｡･ω･｡)","(•̀ᴗ•́)و","(￣▽￣)ノ","(*^▽^*)","ヽ(✿ﾟ▽ﾟ)ノ"),
        "颜·喜欢" to listOf("(づ｡◕‿‿◕｡)づ","(๑•́ ₃ •̀๑)","(｡♥‿♥｡)","(つ≧▽≦)つ"),
        "颜·难过" to listOf("(ಥ_ಥ)","(╥﹏╥)","(；′⌒`)","(╯°□°）╯︵ ┻━┻"))
    private var emojiItems=emptyList<String>()
    private var expressionValues=emptySet<String>()

    private var aiScenario="write"
    private var aiPanel:AiPanel?=null
    private val workClients=List(3){CompletionClient()}
    private var workGeneration=0L
    private var workStamp:SessionStamp?=null
    private var optionPending=false
    private var optionRequest=0L
    private var workAnchor=""
    private var workSelection=""
    private var workStreaming=false
    private var workLive=false
    private var workLiveTask:Runnable?=null
    private var workLiveText=""
    private var workLiveLast=0L
    private var workResults=mutableListOf<String>()
    private var workReady=mutableListOf<Boolean>()
    private var workReplace=""
    private var workReplaceSelected=false
    private var aiProofreading=false
    private var aiConfirmedPrefix=""
    private var aiGhostShown=false
    private data class DeferredCompletionAction(val request:String,val owner:InputConnection?,val epoch:Long)
    private val deferredCompletionActions=ArrayDeque<DeferredCompletionAction>()
    private var completionReplayPosted=false
    private var aiDismissedAnchor:String?=null
    private var aiDismissedContext:EditorContext?=null
    private data class CaptureEditor(val pkg:String,val field:Int,val inputType:Int,val anchor:String,val selected:String)
    private var captureEditor:CaptureEditor?=null
    private var captureToken:Long?=null
    private var captureResumed=false
    private var captureLayoutPending=false
    private var captureAttempt=0L
    private var captureKeepsKeyboard=false
    private var captureRestore:Pair<CaptureEditor,String>?=null
    private var captureRetry:Runnable?=null
    private fun scheduleCaptureResume(delay:Long){
        captureRetry?.let(main::removeCallbacks)
        val task=Runnable {captureRetry=null;resumeCapture()}
        captureRetry=task;main.postDelayed(task,delay)
    }
    private fun aiConfig():CompletionClient.Config {
        val selected=prefs.text("aiCompletionMode","chat")
        return CompletionClient.Config(prefs.text("apiBase"),runCatching {secrets.get("apiKey")}.getOrDefault(""),prefs.text("model",AiPreferences.DEFAULT_MODEL),
            // Each non-default mode is saved only after its explicit connectivity test.
            compatibility=selected !in setOf("fim","partial"),fimBaseUrl=prefs.text("fimBaseUrl"),partialMode=selected=="partial",
            reasoningFormat=prefs.text("aiReasoningFormat",AiPreferences.DEFAULT_REASONING_FORMAT))
    }
    private var cachedThinkingPolicy:ReasoningPolicy.Policy?=null
    private var thinkingBase="";private var thinkingModel="";private var thinkingFormat=""
    private fun thinkingPolicy():ReasoningPolicy.Policy {
        val base=prefs.text("apiBase");val model=prefs.text("model");val selected=prefs.text("aiReasoningFormat",AiPreferences.DEFAULT_REASONING_FORMAT)
        cachedThinkingPolicy?.let {if(base==thinkingBase&&model==thinkingModel&&selected==thinkingFormat)return it}
        val format=selected.takeIf {value->ReasoningPolicy.formats.any {it.first==value}}?:AiPreferences.DEFAULT_REASONING_FORMAT
        return ReasoningPolicy.resolve(base,model,format).also {cachedThinkingPolicy=it;thinkingBase=base;thinkingModel=model;thinkingFormat=selected}
    }
    private fun aiSettings(feature:String="panel"){cancelAsync();startActivity(Intent(this,MainActivity::class.java).putExtra("aiFeature",feature).putExtra("page","ai").putExtra("editorPackage",pkg()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))}
    private fun withAiConsent(next:()->Unit){
        val ui=root?:return
        if(privacy().sensitive){ui.notice("当前输入框处于隐私保护，AI 不可用");return}
        if(!privacy().network){
            val stamp=gate.stamp();val app=pkg()
            AiConsentPanel(ui,app,aiConfig().baseUrl,allow={
                if(active&&gate.accepts(stamp)&&pkg()==app&&!privacy().sensitive){prefs.put("aiApps",(prefs.text("aiApps").lines()+app).filter {it.isNotBlank()}.distinct().joinToString("\n"));prefs.put("aiConsent",true);withAiConsent(next)}
            },settings={aiSettings()});return
        }
        val config=aiConfig()
        if(config.key.isBlank()||config.baseUrl.isBlank()||config.model.isBlank()){AiConsentPanel(ui,pkg(),config.baseUrl,keyMissing=true,settings={aiSettings()});return}
        next()
    }
    private fun cancelCapture(){
        val callback=agentCaptureDone;agentCaptureDone=null
        captureRetry?.let(main::removeCallbacks);captureRetry=null;captureAttempt++;captureRestore=null;ScreenCaptureBroker.cancel();captureEditor=null;captureToken=null;captureResumed=false;captureLayoutPending=false;captureKeepsKeyboard=false
        if(callback!=null){callback(AgentSession.ToolResult(AgentTools.failure("屏幕读取已取消")));if(root?.captureCompact==true&&active&&viewVisible){if(assistantDraft!=null&&draftKind=="agent")mountAgentPrompt()else showAgentConversation()}}
        else if(root?.captureCompact==true&&active&&viewVisible)showAi("reply")
    }
    private fun cancelWork():Boolean {
        voiceAgent?.close();voiceAgentRemove?.invoke();voiceAgentRemove=null;voiceAgent=null
        aiPanel?.setBusy(false)
        val live=workLive
        val wasVoice=workVoice;workVoice=false
        workLiveTask?.let(main::removeCallbacks);workLiveTask=null;workLiveText="";workLive=false
        workGeneration++;workClients.forEach {it.cancel()};workStamp=null;workStreaming=false;workResults.clear();workReady.clear();workReplace="";workSelection="";workTarget=null;writer.cancelStreamReplacement()
        val kept=if(writer.hasGhost&&!aiGhostShown)if(live)writer.finishStream(completed=false)else writer.discardGhost()else true
        if(wasVoice&&root?.panel=="voice")voicePanel?.idle("已停止，已保留写入的文字")
        return kept
    }
    private fun validWork(ticket:Long,stamp:SessionStamp)=active&&viewVisible&&privacy().network&&ticket==workGeneration&&gate.accepts(stamp)&&
        (if(workLive&&writer.hasStream)writer.ownsStream()else writer.context(1000)==workAnchor&&writer.selected()==workSelection)
    private fun showAi(scenario:String=aiScenario){
        optionPending=false;optionRequest++
        if(root?.panel=="ink"||toolOriginInk)lastInputWasInk=true
        if(assistantDraft!=null)closeDraft()
        cancelAi();cancelWork();if(writer.hasGhost){root?.notice("编辑器拒绝撤销，请先处理预览文字");return};speechRevision++;closeSpeech();cancelInkRequest();inkRevision++;inkCanvas?.clearSilently();inkCanvas=null;inkInput=null;writer.finish()
        aiScenario=scenario.takeIf {it in setOf("reply","write","proofread","translate")}?:"write"
        aiPanel=AiPanel(root?:return,aiScenario,{showAi(it)},::act)
        if(aiScenario=="proofread"){
            val scenes=AssistantPreferences.scenes(prefs)
            aiPanel?.options(scenes.map {it.id to it.name},scenes.first().id,"先选中文字；未选中时润色整个输入框",{processText(it)}){from,to->
                val items=AssistantPreferences.scenes(prefs).toMutableList()
                if(from in items.indices&&to in items.indices){items.add(to,items.removeAt(from));prefs.put("aiPolishScenes",AssistantPreferences.encodeScenes(items));showAi("proofread")}
            }
        }else if(aiScenario=="translate"){
            aiPanel?.options(AssistantPreferences.orderedLanguages(prefs).toList(),AssistantPreferences.defaultLanguage(prefs),"点选语言直接翻译 · 长按排序，首格为默认",{language->processTextFor(null,language)}){from,to->
                val ids=AssistantPreferences.orderedLanguages(prefs).keys.toMutableList()
                if(from in ids.indices&&to in ids.indices){ids.add(to,ids.removeAt(from));prefs.put("aiTranslateLanguages",org.json.JSONArray(ids).toString());showAi("translate")}
            }
        }
    }
    private fun aiKey(){withAiConsent {
        val configured=runCatching {org.json.JSONObject(prefs.text("aiScenarios","{}")).optString(pkg())}.getOrDefault("")
        val scenario=configured.takeIf {it in setOf("reply","write","proofread","translate")}?:AiContracts.defaultScenario(pkg()).name.lowercase().also {saveDefaultScenario(it)}
        flushForAi {showAi(scenario);if(scenario=="reply")captureReply()else if(scenario=="write")beginDraft()else processText()}
    }}
    private fun saveDefaultScenario(scenario:String){
        val values=runCatching {org.json.JSONObject(prefs.text("aiScenarios","{}"))}.getOrDefault(org.json.JSONObject())
        values.put(pkg(),scenario);prefs.put("aiScenarios",values.toString())
    }
    private fun chooseDefaultScenario(){
        val ui=root?:return
        val configured=runCatching {org.json.JSONObject(prefs.text("aiScenarios","{}")).optString(pkg())}.getOrDefault("")
        val selected=configured.takeIf {it in setOf("reply","write","proofread","translate")}?:AiContracts.defaultScenario(pkg()).name.lowercase()
        DefaultScenarioPanel(ui,selected){id->saveDefaultScenario(id);showAi(id)}
    }
    private fun captureReply(){withAiConsent {
        if(writer.selected().isNotEmpty()){root?.notice("先取消文本选择再截屏回复");return@withAiConsent}
        cancelCapture();showAi("reply");aiPanel?.status(if(AccessibilityCaptureService.ready())"正在截取当前画面，仅本次请求"else"等待系统截图授权；仅本次画面")
        val info=currentInputEditorInfo?:return@withAiConsent
        captureEditor=CaptureEditor(pkg(),info.fieldId,info.inputType,writer.context(1000),writer.selected());captureResumed=false
        val ui=root?:return@withAiConsent
        val original=captureEditor;val attempt=++captureAttempt;captureLayoutPending=true
        ui.collapseForCapture {
        if(captureAttempt!=attempt||captureEditor!==original)return@collapseForCapture
        captureLayoutPending=false
        if(original==null||!captureMatches(original)){cancelCapture();return@collapseForCapture}
        captureToken=ScreenCaptureBroker.begin(this,ui.captureCropHeight(),onReady={resumeCapture()}){result->
            val expected=captureEditor;captureToken=null;captureEditor=null;captureResumed=false;captureLayoutPending=false
            val bytes=result.getOrNull()
            if(expected==null||!captureMatches(expected)){
                bytes?.fill(0)
                if(expected!=null&&result.isFailure)captureRestore=expected to (result.exceptionOrNull()?.message?:"截图已取消")
                return@begin
            }
            result.onSuccess {jpeg->
                showAi("reply")
                try {startWork(CompletionClient.Task.REPLY,"请根据画面中的对话给出一句合适的回复",jpeg)}finally {jpeg.fill(0)}
            }.onFailure {showAi("reply");aiPanel?.status(it.message?:"截图失败，请重试")}
        }
        // Permission can resolve without restarting the IME window on some Android versions.
        resumeCapture()
        }
    }}
    private fun captureMatches(value:CaptureEditor):Boolean=active&&viewVisible&&privacy().network&&pkg()==value.pkg&&currentInputEditorInfo?.fieldId==value.field&&currentInputEditorInfo?.inputType==value.inputType&&writer.context(1000)==value.anchor&&writer.selected()==value.selected
    private fun resumeCapture(){
        captureRetry?.let(main::removeCallbacks);captureRetry=null
        captureRestore?.let {(expected,message)->
            if(captureMatches(expected)){captureRestore=null;showAi("reply");aiPanel?.status(message)}
            else if(viewVisible&&pkg()!=packageName)captureRestore=null
        }
        val token=captureToken?:return;val expected=captureEditor?:return
        if(!ScreenCaptureBroker.readyForLayout(token)||captureLayoutPending)return
        if(active&&!viewVisible&&privacy().network&&pkg()==expected.pkg&&currentInputEditorInfo?.fieldId==expected.field&&currentInputEditorInfo?.inputType==expected.inputType&&writer.context(1000)==expected.anchor&&writer.selected()==expected.selected){
            requestShowSelf(0)
        }
        if(captureMatches(expected)){
            val revision=ScreenCaptureBroker.beginLayout(token)?:return
            val ui=root?:return;captureLayoutPending=true
            ui.prepareAgentCapture(captureKeepsKeyboard) {
                if(captureToken!=token)return@prepareAgentCapture
                captureLayoutPending=false
                if(!captureMatches(expected)){cancelCapture();return@prepareAgentCapture}
                if(ScreenCaptureBroker.layoutReady(token,revision,if(captureKeepsKeyboard)0 else ui.captureCropHeight())&&ScreenCaptureBroker.consumeWhenReady(token))captureResumed=true
                else scheduleCaptureResume(300)
            }
        }
        else if(viewVisible&&pkg()!=packageName)cancelCapture()
        else scheduleCaptureResume(200)
    }
    private data class AssistantRunOptions(val target:CommitController.TextTarget?=null,val instruction:String="",val thinking:String?=null,val language:String?=null,val voice:Boolean=false)
    private fun beginDraft(kind:String=if(aiScenario=="translate")"translate"else"write"){withAiConsent {
        if(assistantDraft!=null&&draftKind!=kind)closeDraft()
        if(assistantDraft!=null){resumeDraft();return@withAiConsent}
        cancelAi();cancelWork();if(writer.hasGhost){root?.notice("编辑器拒绝撤销，请先处理预览文字");return@withAiConsent}
        clearAssociations();writer.finish();gate.newSession();engine.finish();frame=EngineFrame();en=""
        draftHost=readDraftHost()
        if(draftHost==null){beginEngine();root?.notice("此编辑器无法安全保存指令位置");return@withAiConsent}
        draftKind=if(kind in setOf("translate","agent"))kind else"write"
        draftThinking=thinkingPolicy().normalize(if(draftKind=="agent")agentThinking else prefs.text(if(draftKind=="write")"aiWriteThinking"else"aiTranslateThinking","low"))
        draftLanguage=AssistantPreferences.defaultLanguage(prefs);draftStatus=""
        val bar=AssistantPromptEditor(root?:return@withAiConsent,::resumeDraft)
        promptEditor=bar;assistantDraft=AssistantDraft(this,bar.editor);assistantDraftFocused=true
        if(draftKind=="agent"&&agentPresentation.draft.isNotEmpty()){
            bar.editor.setText(agentPresentation.draft);bar.editor.setSelection(agentPresentation.selection.coerceIn(0,bar.editor.length()),agentPresentation.selectionEnd.coerceIn(0,bar.editor.length()))
        }
        writer.forget();beginEngine();root?.assistantEditor(bar)
        if(lastInputWasInk||root?.panel=="ink"||toolOriginInk)showInk()else {root?.keyboard(mode,shift,enterLabel());root?.frame(frame)}
        renderDraft()
    }}
    private fun renderDraft(){
        if(assistantDraft==null)return
        promptEditor?.bind(if(draftKind=="translate")AssistantPreferences.languages[draftLanguage]?:"英语"else if(draftKind=="agent")agentThinkingOptions().firstOrNull {it.first==thinkingPolicy().normalize(draftThinking)}?.second?:"跟随模型"else thinkingTitle(draftThinking),assistantDraftFocused,draftStatus,draftKind=="agent"&&AgentSessions.keyboard.busy)
    }
    private fun agentThinkingOptions()=me.djyx.modularime.core.AgentThinking.options(thinkingPolicy().options.map {it.first})
    private fun thinkingTitle(value:String)=thinkingPolicy().let {policy->policy.options.firstOrNull {it.first==policy.normalize(value)}?.second?:"跟随模型"}
    private fun pauseDraft(restart:Boolean=true){
        if(!assistantDraftFocused)return
        gate.newSession();engine.finish();writer.finish();assistantDraftFocused=false;writer.forget(draftKind=="agent");frame=EngineFrame();en=""
        if(restart)beginEngine();renderDraft()
    }
    private fun resumeDraft(){
        if(assistantDraft==null)return
        if(draftKind=="agent"&&AgentSessions.keyboard.busy){agentPresentation.mode=if(resources.configuration.screenHeightDp<660)AgentPanel.Mode.COLLAPSED else AgentPanel.Mode.PREVIEW;mountAgentPrompt();return}
        cancelWork();draftStatus=""
        if(assistantDraftFocused){
            // The editor itself will move its caret after this touch. Cancel unconfirmed phonetics.
            cancelAsync(keepDraft=true);writer.finish();writer.forget(draftKind=="agent");gate.newSession();engine.finish();frame=EngineFrame();en=""
        }else {
            cancelAi();writer.finish();draftHost=readDraftHost();gate.newSession();engine.finish();frame=EngineFrame();en=""
            assistantDraftFocused=true;writer.forget(draftKind=="agent")
        }
        beginEngine();if(draftKind=="agent"){agentPresentation.mode=if(resources.configuration.screenHeightDp<660)AgentPanel.Mode.COLLAPSED else AgentPanel.Mode.PREVIEW;mountAgentPrompt()}else {root?.keyboard(mode,shift,enterLabel());root?.frame(frame);renderDraft()}
    }
    private fun closeDraft(restart:Boolean=true,preserveAiUndo:Boolean=false){
        if(assistantDraft==null)return
        if(draftKind=="agent"){agentPanel?.saveReading();agentPresentation.draft=assistantDraft?.text?.toString().orEmpty();agentPresentation.selection=promptEditor?.editor?.selectionStart?:0;agentPresentation.selectionEnd=promptEditor?.editor?.selectionEnd?:0}
        cancelWork();gate.newSession();engine.finish()
        if(assistantDraftFocused){writer.compose("");writer.finish()}
        assistantDraftFocused=false;assistantDraft=null;promptEditor=null;draftHost=null;draftStatus=""
        root?.assistantEditor(null);writer.forget(preserveAiUndo);frame=EngineFrame();en="";if(restart)beginEngine()
    }
    private fun clearDraft(){
        if(assistantDraft==null)return
        if(!assistantDraftFocused)resumeDraft()
        cancelAsync(keepDraft=true);writer.compose("");writer.finish();assistantDraft?.text?.clear();writer.forget();gate.newSession();engine.finish();frame=EngineFrame();en="";beginEngine();root?.keyboard(mode,shift,enterLabel());root?.frame(frame);renderDraft()
    }
    private fun draftOptions(){
        if(assistantDraft==null)return
        flushThen {
            val ui=root?:return@flushThen
            val translating=draftKind=="translate"
            val policy=thinkingPolicy()
            val options=if(translating)AssistantPreferences.orderedLanguages(prefs) else (if(draftKind=="agent")agentThinkingOptions()else policy.options).toMap(LinkedHashMap())
            val selected=if(translating)draftLanguage else policy.normalize(draftThinking)
            AssistantChoicePanel.show(ui,if(translating)"翻译为"else"思考深度",options,selected,::restoreDraftKeyboard){
                if(translating)draftLanguage=it else {draftThinking=it;if(draftKind=="agent")agentThinking=it};restoreDraftKeyboard()
            }
        }
    }
    private fun restoreDraftKeyboard(){if(draftKind=="agent"&&assistantDraft!=null)mountAgentPrompt()else {root?.keyboard(mode,shift,enterLabel());root?.frame(frame);renderDraft()}}
    private fun submitDraft(){
        if(assistantDraft==null||!assistantDraftFocused)return
        if(readDraftHost()!=draftHost){pauseDraft();root?.notice("原输入位置已变化，请点按指令栏继续");return}
        flushForAi {
            val prompt=assistantDraft?.text?.toString().orEmpty().trim()
            if(prompt.isBlank()){root?.notice("先写下你的要求");return@flushForAi}
            if(prompt.codePointCount(0,prompt.length)>4000){root?.notice("指令过长，请缩短后再试");return@flushForAi}
            if(draftKind=="agent"){submitAgentDraft(prompt);return@flushForAi}
            val task=if(draftKind=="translate")CompletionClient.Task.TRANSLATE else CompletionClient.Task.WRITE
            val direct=task==CompletionClient.Task.TRANSLATE||prefs.text("aiWriteOutput","host")=="host"
            val options=AssistantRunOptions(thinking=draftThinking,language=if(task==CompletionClient.Task.TRANSLATE)AssistantPreferences.languages[draftLanguage]?:"英语"else null)
            pauseDraft();aiScenario=if(task==CompletionClient.Task.TRANSLATE)"translate"else"write"
            if(direct){aiPanel=null;root?.keyboard(mode,shift,enterLabel());root?.frame(frame)}
            else {aiPanel=AiPanel(root?:return@flushForAi,aiScenario,{showAi(it)},::act)}
            startAssistantWork(task,prompt,streamHost=direct,options=options)
        }
    }
    private fun processText(sceneId:String?=null)=processTextFor(sceneId,null)
    private fun processTextFor(sceneId:String?,languageId:String?){if(optionPending||aiPanel?.busy==true)return;withAiConsent {
        val request=++optionRequest;optionPending=true
        aiPanel?.setBusy(true)
        main.postDelayed({if(optionPending&&optionRequest==request){optionPending=false;aiPanel?.setBusy(false);aiPanel?.status("输入准备未完成，请重试")}},5000)
        flushForAi {
            if(!optionPending||optionRequest!=request)return@flushForAi
            optionPending=false
            val translating=aiScenario=="translate"
            val target=writer.textTarget()
            if(target==null){aiPanel?.setBusy(false);if(translating)beginDraft("translate")else aiPanel?.status("先输入或选择需要处理的文字");return@flushForAi}
            if(target.text.codePointCount(0,target.text.length)>AiContracts.MAX_RESULT_CHARS){aiPanel?.setBusy(false);aiPanel?.status("原文超过本次处理上限，请分段选择后重试");return@flushForAi}
            val scene=AssistantPreferences.scenes(prefs).let {items->items.firstOrNull {it.id==sceneId}?:items.first()}
            startAssistantWork(if(translating)CompletionClient.Task.TRANSLATE else CompletionClient.Task.PROOFREAD,target.text,
                streamHost=translating||prefs.text("aiPolishOutput","preview")=="host",
                options=AssistantRunOptions(target,if(translating)""else scene.instruction,
                    if(translating)prefs.text("aiTranslateThinking","low")else scene.thinking,
                    if(translating)AssistantPreferences.languages[languageId?:AssistantPreferences.defaultLanguage(prefs)]?:"英语"else null))
        }
        if(optionPending&&optionRequest==request)aiPanel?.setBusy(true)
    }}
    /** Compatibility entry used by screenshot and voice paths; liveHost denotes voice writing. */
    private fun startWork(task:CompletionClient.Task,input:String,image:ByteArray?=null,streamHost:Boolean=false,replace:String="",replaceSelected:Boolean=false,liveHost:Boolean=false){
        val target=if(replace.isNotEmpty())writer.textTarget()?.takeIf {it.text==replace}else null
        startAssistantWork(task,input,image,streamHost,AssistantRunOptions(target=target,voice=liveHost))
    }
    private fun startAssistantWork(task:CompletionClient.Task,input:String,image:ByteArray?=null,streamHost:Boolean=false,options:AssistantRunOptions=AssistantRunOptions()){
        if(!privacy().network||!active||!viewVisible)return
        root?:return
        cancelSpeechExpression()
        cancelAi();cancelWork()
        fun report(message:String){draftStatus=message;renderDraft();if(options.voice)voicePanel?.assistantWork(message,input)else aiPanel?.status(message)}
        if(writer.hasGhost){report("编辑器拒绝撤销，请先处理预览文字");return}
        if(streamHost&&options.target==null&&writer.selected().isNotEmpty()){report("请先取消选区，再生成写作内容");return}
        val anchor=writer.context(1000);val selection=writer.selected()
        if(TextSafety.looksSecret(anchor+input+selection+options.instruction)){report("内容可能包含敏感凭据，未发送");return}
        if(options.target!=null&&(!writer.targetCurrent(options.target)||streamHost&&!writer.prepareStreamReplacement(options.target))){report("原文已变化，未替换");return}
        val ticket=workGeneration;val stamp=gate.stamp();workStamp=stamp;workAnchor=anchor;workSelection=selection
        workStreaming=streamHost;workLive=streamHost;workVoice=options.voice;workLiveLast=0;workTarget=options.target
        aiPanel?.setBusy(true)
        workReplace=options.target?.text.orEmpty();workReplaceSelected=selection.isNotEmpty()
        val count=if(task==CompletionClient.Task.REPLY)prefs.number("aiVariants",3).coerceIn(1,3)else 1
        workResults=MutableList(count){""};workReady=MutableList(count){false}
        if(!streamHost)aiPanel?.prepare(count){adoptWork(it)}
        report(if(options.voice)"思考中…正在连接写作模型"else if(streamHost)"正在连接，正文将直接输入"else"正在生成，完成后点按采用")
        repeat(count){index->
            val reply=AssistantPreferences.reply(prefs,index)
            val thinking=if(options.voice)"high"else options.thinking?:if(task==CompletionClient.Task.REPLY)reply.thinking else prefs.text("aiWriteThinking",prefs.text("aiThinking","low"))
            val limit=if(task==CompletionClient.Task.WRITE)AiContracts.MAX_WRITE_CHARS else if(task==CompletionClient.Task.REPLY)160 else AiContracts.MAX_RESULT_CHARS
            val tokens=when(task){CompletionClient.Task.WRITE->AiContracts.DEFAULT_WRITE_TOKENS;CompletionClient.Task.REPLY->8192;CompletionClient.Task.PROOFREAD,CompletionClient.Task.TRANSLATE->16384;else->4096}
            workClients[index].requestWork(aiConfig(),CompletionClient.Work(anchor,input,task,options.language?:if(mode==InputMode.EN26)"en"else"zh",image,index,tokens,thinking,limit,
                domainKeywords=prefs.text("aiKeywords"),profile=if(options.voice)CompletionClient.Profile.VOICE_WRITE else CompletionClient.Profile.STANDARD,
                instruction=if(task==CompletionClient.Task.REPLY)reply.instruction else options.instruction)){event->
                if(!validWork(ticket,stamp)){
                    if(streamHost&&ticket==workGeneration){cancelWork();liveWritingStatus("输入位置或授权已变化，已停止写入")}
                    return@requestWork
                }
                when(event){
                    is CompletionClient.Event.Text->{
                        if(event.thinking){if(streamHost)report("思考中…")else {draftStatus="思考中…";renderDraft();aiPanel?.result(index,"思考中…",false);aiPanel?.status("正在思考")};return@requestWork}
                        workResults[index]=event.text;workReady[index]=event.done
                        if(streamHost&&event.text.isNotEmpty()){
                            draftStatus="正在写入…";renderDraft();if(workVoice)voicePanel?.assistantWork("正在写入…",input);publishLiveWork(ticket,stamp,event.text,event.done)
                        }else {
                            draftStatus=if(event.done)""else"正在生成预览…";renderDraft()
                            aiPanel?.result(index,event.text,event.done)
                            aiPanel?.status(if(workReady.all {it})"点击结果写入输入框"else "正在生成 · 已完成 ${workReady.count {it}} / $count")
                            if(workReady.all {it})aiPanel?.setBusy(false)
                        }
                    }
                    is CompletionClient.Event.Error->{
                        if(streamHost){cancelWork();liveWritingStatus("${event.message} · 已保留写入的文字")}
                        else {draftStatus="";renderDraft();workResults[index]="";workReady[index]=false;aiPanel?.setBusy(false);aiPanel?.error(index,event.message);aiPanel?.status("生成未完成，可重试")}
                    }
                }
            }
        }
    }
    private fun liveWritingStatus(message:String){draftStatus=message;renderDraft();if(root?.panel=="voice"&&voicePanel!=null){if(workVoice&&workStreaming)voicePanel?.assistantWork(message)else voicePanel?.idle(message)}else if(promptEditor==null){if(aiPanel!=null)aiPanel?.status(message)else if(active&&viewVisible)root?.notice(message)}}
    /** Actual server deltas, coalesced only for bounded Binder edits; no replay after completion. */
    private fun publishLiveWork(ticket:Long,stamp:SessionStamp,text:String,done:Boolean){
        workLiveText=text
        if(done){workLiveTask?.let(main::removeCallbacks);workLiveTask=null}
        if(!done&&workLiveTask!=null)return
        val write=Runnable {
            workLiveTask=null
            if(!workLive||ticket!=workGeneration)return@Runnable
            if(!validWork(ticket,stamp)){cancelWork();liveWritingStatus("输入位置或授权已变化，已停止写入");return@Runnable}
            if(!writer.stream(workLiveText)){cancelWork();liveWritingStatus("编辑器拒绝继续写入，已保留已有文字");return@Runnable}
            workLiveLast=android.os.SystemClock.uptimeMillis()
            if(done){val accepted=writer.finishStream();val voice=workVoice;workVoice=false;workLive=false;workStreaming=false;workStamp=null;aiPanel?.setBusy(false);liveWritingStatus(if(accepted)if(voice)"回答已完成，点击开始录音"else"已写入，点按指令栏继续"else"已停止，请检查当前文字")}
        }
        if(done)write.run()else {workLiveTask=write;main.postDelayed(write,(80-(android.os.SystemClock.uptimeMillis()-workLiveLast)).coerceAtLeast(0))}
    }
    private fun adoptWork(index:Int){
        val stamp=workStamp?:return
        if(!validWork(workGeneration,stamp)||workReady.getOrNull(index)!=true){aiPanel?.status("原文或输入位置已变化，请重新生成");return}
        val text=workResults[index];val target=workTarget
        val success=if(target!=null)writer.replaceTarget(target,text)else writer.commitObserved(text,aiEdit=true).submitted
        cancelWork();gate.edit()
        if(success){closeDraft(false,preserveAiUndo=true);backPanel();showAssociations()}else aiPanel?.status("原文已变化，未替换")
    }

    private fun wakeEnabled()=!hasLocalDraft()&&prefs.flag("aiWake")&&privacy().network
    private fun wakeRules()=prefs.aiWakeRules().filter {it.enabled}
    private fun invokeWake(action:String,prompt:String=""){
        when(action){
            "write"->{if(prompt.isBlank())beginDraft()else {showAi("write");startAssistantWork(CompletionClient.Task.WRITE,prompt,streamHost=prefs.text("aiWriteOutput","host")=="host")}}
            "reply"->captureReply()
            "proofread","translate"->{showAi(action);processText()}
            else->showAi()
        }
    }
    private fun showAgentConversation(){withAiConsent {
        if(assistantDraft!=null&&draftKind!="agent")closeDraft()
        if(assistantDraft==null)beginDraft("agent")
        if(assistantDraftFocused)pauseDraft()
        agentPresentation.mode=AgentPanel.Mode.FOCUS
        mountAgentHistory()
    }}
    private fun mountAgentHistory(){
        val ui=root?:return;val bar=promptEditor?:return
        agentPanel?.saveReading()
        ui.assistantEditor(null);(bar.parent as?android.view.ViewGroup)?.removeView(bar)
        aiPanel=null
        agentRemove?.invoke()
        agentPanel=AgentPanel(ui,::act,false,agentPresentation)
        agentPanel?.attachComposer(bar)
        observeAgent()
    }
    private fun observeAgent(){
        agentRemove?.invoke()
        fun render(){if(root?.panel=="agent"||assistantDraft!=null&&draftKind=="agent"){
            agentPanel?.bind(AgentSessions.keyboard.snapshot())
            if(assistantDraft!=null&&draftKind=="agent"){draftStatus="";renderDraft()}
        }}
        agentRemove=AgentSessions.keyboard.listen(::render);render()
    }
    private fun mountAgentPrompt(){
        if(agentPresentation.mode==AgentPanel.Mode.FOCUS){mountAgentHistory();return}
        val ui=root?:return;val bar=promptEditor?:return
        agentPanel?.saveReading()
        ui.assistantEditor(null);(bar.parent as?android.view.ViewGroup)?.removeView(bar)
        agentPanel=AgentPanel(ui,::act,true,agentPresentation)
        val column=android.widget.LinearLayout(this).apply {orientation=android.widget.LinearLayout.VERTICAL;addView(agentPanel!!.view);addView(bar)}
        ui.assistantEditor(column);ui.keyboard(mode,shift,enterLabel());ui.frame(frame);observeAgent()
    }
    private fun beginAgentPrompt(){
        agentPresentation.mode=if(resources.configuration.screenHeightDp<660)AgentPanel.Mode.COLLAPSED else AgentPanel.Mode.PREVIEW
        if(assistantDraft!=null&&draftKind!="agent")closeDraft()
        if(assistantDraft==null){beginDraft("agent");if(AgentSessions.keyboard.busy)pauseDraft()}
        else if(!AgentSessions.keyboard.busy)resumeDraft()
        mountAgentPrompt()
    }
    private fun submitAgentDraft(prompt:String){
        if(AgentSessions.keyboard.busy)return
        agentPresentation.mode=if(resources.configuration.screenHeightDp<660)AgentPanel.Mode.COLLAPSED else AgentPanel.Mode.PREVIEW
        agentPresentation.followPreview=true;agentPresentation.previewY=0;agentPresentation.draft="";agentPresentation.selection=0;agentPresentation.selectionEnd=0
        pauseDraft();assistantDraft?.text?.clear();mountAgentPrompt()
        var host=readDraftHost()?:return
        val sourcePackage=pkg()
        var editingHost=false
        fun allowed()=active&&!serviceDestroyed&&(viewVisible||agentCaptureDone!=null||agentFormPending)&&privacy().network&&(root?.panel=="agent"||assistantDraft!=null&&draftKind=="agent"||agentCaptureDone!=null)&&
            (if(agentCaptureDone!=null)true else pkg()==sourcePackage&&(if(agentFormPending)agentFormSource==sourcePackage else if(editingHost)currentInputConnection===host.owner else readDraftHost()==host))
        val config=aiConfig()
        val tools=AgentTools(AgentPolicy.Surface.KEYBOARD,prefs,config,
            settings={org.json.JSONArray(AgentSettingCatalog.items.map {it.json(prefs)})},setSetting={key,value->setAgentSetting(key,value)},extra={name,args,current,done->
            if(!current())return@AgentTools
            when(name){
                "read_form"->{
                    val access=FormAccessibilityService.connected
                    if(access==null)done(AgentSession.ToolResult(AgentTools.failure("请先在主动AI助手设置中开启独立的表单辅助服务；现有截图服务不具备读表单权限"),JSONObject().put("kind","settings-link").put("page","assistant")))
                    else access.read(sourcePackage,{FormAccessibilityService.connected===access&&current()}){result->if(current())done(AgentSession.ToolResult(result.getOrElse {AgentTools.failure(it.message?:"表单不可读取")}))}
                }
                "fill_form_field"->fillAgentFormField(args,current,{updated->host=updated;draftHost=updated},done)
                "read_input","replace_input","move_cursor","write_input"->{
                    writer.agentTarget(current){target->
                        if(target==null||!current()){done(AgentSession.ToolResult(AgentTools.failure("输入框无法完整读取或位置已变化")));return@agentTarget}
                        if(TextSafety.looksSecret(target.text)){done(AgentSession.ToolResult(AgentTools.failure("输入内容可能包含敏感凭据，未读取或修改")));return@agentTarget}
                        if(name=="read_input"){
                            val result=if(target.text.length>16000)AgentTools.failure("输入内容较长，请先缩小处理范围")else AgentTools.success("已读取当前输入框").put("text",target.text).put("selectionStart",target.anchor.start).put("selectionEnd",target.anchor.end)
                            done(AgentSession.ToolResult(result));return@agentTarget
                        }
                        try {
                            val occurrence=if(args.has("occurrence"))args.getInt("occurrence")else null
                            editingHost=true;agentHostEditActive=name in setOf("write_input","replace_input")
                            fun finish(ok:Boolean){
                                val updated=if(ok)readDraftHost()else null
                                if(updated!=null){host=updated;draftHost=updated}
                                editingHost=false;agentHostEditActive=false
                                done(AgentSession.ToolResult(if(ok&&updated!=null)AgentTools.success(when(name){"move_cursor"->"光标已移动";"write_input"->"输入完成";else->"替换完成"})else AgentTools.failure("输入框已变化或编辑器未确认，本次操作未获确认")))
                            }
                            if(name=="write_input"){
                                val text=args.getString("text");require(text.isNotBlank()&&text.length<=AiContracts.MAX_WRITE_CHARS)
                                writer.agentReplace(target,minOf(target.anchor.start,target.anchor.end),maxOf(target.anchor.start,target.anchor.end),text,current,::finish)
                            }else if(name=="replace_input"){
                                val range=AgentEditRules.occurrence(target.text,args.getString("original"),occurrence)
                                writer.agentReplace(target,range.first,range.last+1,args.getString("replacement"),current,::finish)
                            }else {
                                val position=AgentEditRules.cursor(target.text,args.optString("anchor"),args.getString("side"),occurrence)
                                writer.agentSelection(target,position,valid=current,done=::finish)
                            }
                        }catch(e:Exception){editingHost=false;agentHostEditActive=false;done(AgentSession.ToolResult(AgentTools.failure(e.message?.take(100)?:"定位文字不明确，未修改")))}
                    }
                }
                "configure_toolbar"->{
                    val area=args.getString("area");val ids=args.getString("actions").split(',').map(String::trim).filter(String::isNotEmpty)
                    require(ids.all {it in Layouts.actions})
                    val result=if(area=="top"){
                        val middle=ids.filter {it !in setOf("menu","hide")};require(middle.size<=ToolbarConfig.MAX_MIDDLE&&middle.distinct()==middle)
                        prefs.put("toolbar",(listOf("menu")+middle+"hide").joinToString(","));AgentTools.success("顶部工具栏已调整")
                    }else {
                        require(area=="bottom"&&ids.size in 1..6)
                        val value=ids.joinToString(",")
                        if(!prefs.setGesturePreference("bottomActions",value))AgentTools.failure("与底栏触摸板互斥，请打开底栏调节后确认关闭触摸板")
                        else {prefs.setGesturePreference("bottomMode","accessory");AgentTools.success("底部工具栏已调整")}
                    };done(AgentSession.ToolResult(result))
                }
                "open_keyboard_tool"->{
                    when(args.getString("tool")){"toolbar"->showToolbar();"resize"->root?.adjustKeyboard();"bottom_adjust"->root?.adjustBottomToolbar();else->error("没有这个调节页")}
                    done(AgentSession.ToolResult(AgentTools.success("已打开键盘调节")))
                }
                "open_settings"->{val page=args.getString("page");require(page in AgentSettingCatalog.pages)
                    done(AgentSession.ToolResult(AgentTools.success("已展示设置入口"),org.json.JSONObject().put("kind","settings-link").put("page",page)))}
                "read_screen"->captureAgentScreen(args.optBoolean("keep_keyboard",false)) {result->
                    val restored=readDraftHost()
                    if(restored!=null&&restored.before==host.before&&restored.after==host.after&&restored.selected==host.selected&&restored.start==host.start&&restored.end==host.end){host=restored;draftHost=restored;done(result)}
                    else {result.image?.fill(0);done(AgentSession.ToolResult(AgentTools.failure("输入位置已变化，画面未发送")))}
                }
                else->done(AgentSession.ToolResult(AgentTools.failure("此工具不可用")))
            }
        })
        AgentSessions.keyboard.send(prompt,config,::allowed,tools,thinking=draftThinking)
    }
    private fun latestAgentTurn():JSONObject?=AgentSessions.keyboard.snapshot().getJSONArray("turns").let {it.optJSONObject(it.length()-1)}
    private fun showAgentMenu(){
        val ui=root?:return;agentPanel?.saveReading()
        promptEditor?.let {bar->(bar.parent as?android.view.ViewGroup)?.removeView(bar);ui.assistantEditor(bar)}
        val box=ui.panel("","agent_menu",ui.keyboardHeight())
        val header=LinearLayout(this).apply {gravity=Gravity.CENTER_VERTICAL}
        header.addView(ui.label("当前会话",14f),LinearLayout.LayoutParams(0,-1,1f))
        header.addView(ui.button("返回"){restoreDraftKeyboard()}.apply {textSize=12f;isSingleLine=true},LinearLayout.LayoutParams(ui.dp(56),-1));ui.customHeader(header)
        listOf("新对话" to "agent_new","复制回答" to "agent_copy","收起回答" to "agent_collapse","关闭小蓝" to "ai_prompt_cancel").forEach {(label,id)->
            box.addView(ui.button(label){act(id)}.apply {textSize=14f;gravity=Gravity.START or Gravity.CENTER_VERTICAL;tag="agent_menu_$id";isEnabled=id!="agent_copy"||!latestAgentTurn()?.optString("text").isNullOrBlank()},LinearLayout.LayoutParams(-1,ui.dp(42)))
        }
    }
    private fun copyAgentAnswer(){
        val turn=latestAgentTurn()?:return;val text=turn.optString("text");if(text.isBlank())return
        val id=turn.optString("id")
        if(serviceDestroyed||localWorker.isShutdown)return
        localWorker.execute {
            val plain=MarkdownText.render(text,0).toString()
            main.post {if(!serviceDestroyed&&latestAgentTurn()?.optString("id")==id){getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("小蓝回答",plain));root?.notice("已复制回答")}}
        }
    }
    private fun applyAgentAnswer(){
        if(AgentSessions.keyboard.busy||agentPresentation.writing||!privacy().network)return
        val turn=latestAgentTurn()?:return;val raw=turn.optString("text");if(raw.isBlank())return
        if(raw.length>AiContracts.MAX_WRITE_CHARS){root?.notice("回答较长，请分段采用");return}
        val initial=readDraftHost()
        if(initial==null||initial!=draftHost){root?.notice("原输入框或光标已变化，请重新聚焦后采用");return}
        pauseDraft();agentPresentation.writing=true;agentPanel?.bind(AgentSessions.keyboard.snapshot())
        val id=turn.optString("id");val owner=initial.owner
        var editing=false
        fun current()=active&&!serviceDestroyed&&privacy().network&&currentInputConnection===owner&&assistantDraft!=null&&draftKind=="agent"&&!assistantDraftFocused&&latestAgentTurn()?.optString("id")==id&&(editing||readDraftHost()==initial)
        if(localWorker.isShutdown){agentPresentation.writing=false;return}
        localWorker.execute {
            val text=MarkdownText.render(raw,0).toString()
            main.post {
                if(!current()){agentPresentation.writing=false;return@post}
                writer.agentTarget(::current){target->
                    if(target==null||TextSafety.looksSecret(target.text)){agentPresentation.writing=false;agentPanel?.bind(AgentSessions.keyboard.snapshot());root?.notice("输入框不可安全读取，未写入");return@agentTarget}
                    editing=true
                    writer.agentReplace(target,minOf(target.anchor.start,target.anchor.end),maxOf(target.anchor.start,target.anchor.end),text,::current){ok->
                        agentPresentation.writing=false
                        if(ok){draftHost=readDraftHost();agentPresentation.appliedTurn=id;agentPresentation.undoneTurn=""}else root?.notice("输入框已变化或编辑器未确认，未完成写入")
                        agentPanel?.bind(AgentSessions.keyboard.snapshot())
                    }
                }
            }
        }
    }
    private fun undoAgentAnswer(){
        if(AgentSessions.keyboard.busy||!privacy().network)return
        val id=agentPresentation.undoId?:return
        pauseDraft()
        writer.undoAiEdit(id){ok->
            if(ok){agentPresentation.undoneTurn=latestAgentTurn()?.optString("id").orEmpty();agentPresentation.appliedTurn="";draftHost=readDraftHost()}
            else {writer.clearAiUndo();root?.notice("输入框或光标已变化，无法撤销")}
            agentPanel?.bind(AgentSessions.keyboard.snapshot())
        }
    }
    /** A bounded, explicitly requested focus handoff. Ordinary AI requests keep their
     * strict original-editor guard; native ordered commits are entirely unchanged. */
    private fun fillAgentFormField(args:JSONObject,current:()->Boolean,adopt:(DraftHost)->Unit,done:(AgentSession.ToolResult)->Unit){
        val access=FormAccessibilityService.connected
        val value=args.optString("text")
        if(access==null||agentFormPending||!current()||value.isBlank()||value.length>16000||TextSafety.looksSecret(value)){
            done(AgentSession.ToolResult(AgentTools.failure("表单辅助不可用或内容受保护，未填写")));return
        }
        val source=pkg();val serial=formEditorSerial;val initial=readDraftHost()
        val deadline=SystemClock.elapsedRealtime()+5000
        agentFormSource=source;agentFormPending=true
        var completed=false
        var lease:FormAccessibilityService.Lease?=null
        var writing=false
        var focusProven=false
        fun scope()=!completed&&!serviceDestroyed&&FormAccessibilityService.connected===access&&agentFormPending&&agentFormSource==source&&pkg()==source&&
            prefs.flag("aiConsent")&&prefs.allowed(source)&&!prefs.flag("private")&&!prefs.excluded(source)
        fun finish(ok:Boolean,message:String){
            if(completed)return
            val updated=if(scope()&&active&&privacy().network)readDraftHost()else null
            val safe=updated!=null&&current()&&(focusProven||updated==initial)
            completed=true;agentFormCancel=null
            if(safe)adopt(updated!!)
            agentFormPending=false;agentFormSource=""
            if(ok)lease?.let(access::consumed)
            if(safe){mountAgentPrompt();done(AgentSession.ToolResult(if(ok)AgentTools.success(message)else AgentTools.failure(message)))}
            else {AgentSessions.cancelKeyboardIfRunning();done(AgentSession.ToolResult(AgentTools.failure("输入位置或授权已变化，已停止填写")))}
        }
        agentFormCancel={finish(false,"操作已停止，未继续填写")}
        fun poll(){
            val expected=lease?:return
            if(!scope()){finish(false,"应用或授权已变化，已停止填写");return}
            if(SystemClock.elapsedRealtime()>deadline){finish(false,"应用未就绪或拒绝聚焦，未填写");return}
            if(!active||currentInputConnection==null||(!expected.wasFocused&&formEditorSerial==serial)){
                main.postDelayed({poll()},25);return
            }
            if(!viewVisible){requestShowSelf(0);main.postDelayed({poll()},25);return}
            val info=currentInputEditorInfo
            if(!privacy().network||FormFieldRules.rejection(info?.inputType?:0,false,info?.hintText?.toString().orEmpty())!=null){finish(false,"目标输入框受隐私保护，未填写");return}
            if(writing)return
            writing=true
            access.verify(expected,::scope){proof->
                if(!scope()||proof.getOrDefault(false)!=true){finish(false,"目标字段或窗口已变化，未填写");return@verify}
                focusProven=true;val owner=currentInputConnection
                fun valid()=scope()&&active&&currentInputConnection===owner&&privacy().network
                writer.agentTarget(::valid){target->
                    if(target==null||!valid()||TextSafety.looksSecret(target.text)||
                        (expected.original!=null&&target.text!=expected.original)||
                        (expected.original==null&&!expected.replaceExisting&&target.text.isNotEmpty())){finish(false,"输入框内容已变化或已有文字，未覆盖");return@agentTarget}
                    writer.agentReplace(target,0,target.text.length,value,::valid){ok->finish(ok,if(ok)"已填写此字段"else"编辑器未确认，已停止此字段")}
                }
            }
        }
        access.focus(args.optString("snapshot"),args.optString("field"),source,args.optBoolean("replace_existing",false),::scope){result->
            result.onSuccess {lease=it;poll()}.onFailure {finish(false,it.message?:"未能聚焦此字段")}
        }
        main.postDelayed({if(!completed)finish(false,"表单操作超时，已停止")},5200)
    }
    private fun setAgentSetting(key:String,value:String):JSONObject {
        val item=AgentSettingCatalog.items.firstOrNull {it.key==key}?:return AgentTools.failure("设置不在可修改范围")
        val next=item.parse(value);val old=item.value(prefs)
        if(key=="spaceTouchpad"&&!prefs.setGesturePreference(key,next))return AgentTools.failure("此项与底栏工具冲突，请在设置中确认")
        else if(key!="spaceTouchpad")when(next){is Boolean->prefs.put(key,next);is Int->prefs.put(key,next);is String->prefs.put(key,next)}
        return AgentTools.success("${item.label}：$old → $next").put("key",key).put("before",old).put("after",next)
    }
    private fun captureAgentScreen(keepKeyboard:Boolean=false,done:(AgentSession.ToolResult)->Unit){
        if(writer.selected().isNotEmpty()){done(AgentSession.ToolResult(AgentTools.failure("请先取消选区再读取屏幕")));return}
        val info=currentInputEditorInfo?:return
        cancelCapture();agentCaptureDone=done;captureKeepsKeyboard=keepKeyboard
        captureEditor=CaptureEditor(pkg(),info.fieldId,info.inputType,writer.context(1000),writer.selected());captureResumed=false
        val ui=root?:return;val expected=captureEditor;val attempt=++captureAttempt;captureLayoutPending=true
        ui.prepareAgentCapture(keepKeyboard) {
            if(captureAttempt!=attempt||captureEditor!==expected)return@prepareAgentCapture
            captureLayoutPending=false
            if(expected==null||!captureMatches(expected)){val callback=agentCaptureDone;agentCaptureDone=null;cancelCapture();callback?.invoke(AgentSession.ToolResult(AgentTools.failure("输入位置已变化，截图已取消")));return@prepareAgentCapture}
            captureToken=ScreenCaptureBroker.begin(this,if(keepKeyboard)0 else ui.captureCropHeight(),onReady={resumeCapture()}){result->
                val original=captureEditor;val callback=agentCaptureDone;agentCaptureDone=null
                captureToken=null;captureEditor=null;captureResumed=false;captureLayoutPending=false
                if(original==null||!captureMatches(original)){result.getOrNull()?.fill(0);AgentSessions.keyboard.cancel();return@begin}
                if(assistantDraft==null){beginDraft("agent");pauseDraft()};mountAgentPrompt()
                callback?.invoke(result.fold({AgentSession.ToolResult(AgentTools.success("已读取本次屏幕"),image=it)},{AgentSession.ToolResult(AgentTools.failure(it.message?:"截图未完成"))}))
            };resumeCapture()
        }
    }
    private fun startVoiceWriting(prompt:String){withAiConsent {
        val ui=root?:return@withAiConsent
        if(prompt.isBlank()||assistantDraftFocused)return@withAiConsent
        if(assistantDraft!=null)closeDraft(false)
        cancelAi();cancelWork();clearAssociations();writer.finish();aiPanel=null;inkSpelling=emptyList()
        if(ui.panel!="voice"||voicePanel==null)voicePanel=VoicePanel(ui,{prefs.text("speechLanguage","keyboard")},{id->prefs.put("speechLanguage",id);prewarmSpeech()},{showVoice()},{stopSpeech()},stopAssistant={stopVoiceAssistant()})
        val stamp=gate.stamp();val ticket=++workGeneration
        workStamp=stamp;workAnchor=writer.context(1000);workSelection=writer.selected();workLive=true;workStreaming=true;workVoice=true;workLiveText="";workLiveLast=0
        voicePanel?.assistantWork("思考中…",prompt)
        voiceAgentRemove?.invoke();voiceAgent?.close()
        val session=voiceAgentFactory();voiceAgent=session
        voiceAgentRemove=session.listen {
            if(ticket!=workGeneration)return@listen
            val state=session.snapshot();val turn=state.getJSONArray("turns").optJSONObject(0)?:return@listen
            val text=turn.optString("text");val busy=state.optBoolean("busy")
            val error=state.optString("error")
            if(error.isNotBlank()){cancelWork();voicePanel?.idle(error);return@listen}
            voicePanel?.assistantWork(if(turn.optString("status")=="tool")"正在搜索…"else if(text.isBlank())"思考中…"else"正在写入…",prompt)
            if(text.isNotBlank()&&turn.optString("status")!="tool")publishLiveWork(ticket,stamp,text,!busy)
            else if(!busy){workVoice=false;workLive=false;workStreaming=false;voicePanel?.idle("回答完成，点击开始录音")}
        }
        session.send(prompt,aiConfig(),{validWork(ticket,stamp)},AgentTools(AgentPolicy.Surface.VOICE,prefs,aiConfig()))
    }}
    private fun triggerRules()=wakeRules().map {WakeTriggers.Rule(it.word,it.action)}
    private fun wakeRule():WakeTriggers.TextMatch? {
        if(!wakeEnabled()||nativePending>0||frame.raw.isEmpty())return null
        return WakeTriggers.text(frame.raw,frame.candidates.map {it.text},triggerRules())
    }
    private fun offerWake(){
        val rule=wakeRule()?.rule
        if(rule==null){root?.clearAiCandidate();return}
        val raw=frame.raw;val stamp=gate.stamp()
        root?.setKeywordEntry("${rule.word} · AI"){
            if(gate.accepts(stamp)&&frame.raw==raw&&wakeEnabled())command(4){invokeWake(rule.action)}
        }
    }

    override fun onCreate(){setTheme(R.style.ImeTheme);super.onCreate();AccessibilityCaptureService.initialize(this)
        prefs=AppPrefs(this);feedback=Feedback(this,prefs);engine=RimeEngine(this);local=LocalStore(this);aiWords=AiWordMemory(this);secrets=SecretStore(this);speech=OfflineSpeech(this)
        prefs.raw.registerOnSharedPreferenceChangeListener(preferenceListener)
        androidx.core.content.ContextCompat.registerReceiver(this,settingsActionReceiver,IntentFilter("me.djyx.modularime.SETTINGS_PREVIEW_ACTION"),androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        ResourcePreparation.listen(resourceListener);SpeechModel.listen(speechReadyListener);ResourcePreparation.refresh(this)
        getSystemService(ClipboardManager::class.java).addPrimaryClipChangedListener(clipboardChanged)
        // New history has a separate store; obsolete encrypted clip data is never migrated.
        localWorker.execute {runCatching {local.clearClips()}}
        main.post {recordClipboard()}
        if(prefs.number("aiRoutesRevision",0)<1){
            prefs.put("aiRoutesRevision",1)
        }
        if(prefs.number("layoutRevision",0)<2){
            prefs.put("rowHeight",54);prefs.put("keyFontSize",20);prefs.put("keyboardWidth",100);prefs.put("keyboardOffset",50);prefs.put("bottomMode","system");prefs.put("layoutRevision",2)
        }
        if(prefs.number("layoutRevision",0)<3){if(prefs.number("rowHeight",54)==54)prefs.put("rowHeight",52);prefs.put("flickMap","");prefs.put("gapDp",1);prefs.put("layoutRevision",3)}
        if(prefs.number("layoutRevision",0)<4){
            if(prefs.number("rowHeight",52) in setOf(52,54))prefs.put("rowHeight",Layouts.referenceRowHeight(resources.displayMetrics.widthPixels/resources.displayMetrics.density))
            prefs.put("layoutRevision",4)
        }
        associationEngine=AssociationEngine(this)
        localWorker.execute {
            val lexicons=runCatching {
                EnglishEngine(assets.open("english.txt").bufferedReader().use {it.readLines()}) to
                    EmojiLexicon(assets.open("emoji.tsv").bufferedReader().use {it.readLines()})
            }
            main.post {
                if(!serviceDestroyed)lexicons.onSuccess {(words,icons)->
                    english=words;emojis=icons;lexicalReady=true
                    emojiItems=emojis.all().distinctBy {it.replace("\uFE0F","")}
                    expressionValues=(emojiItems+kaomojiGroups.values.flatten()).toSet()
                    if(active&&viewVisible){if(root?.panel=="emoji")showEmoji()else if(mode==InputMode.EN26&&en.isNotEmpty())updateEnglish()else if(chinese()&&frame.raw.isNotEmpty()&&gate.accepts(frameStamp))requestAuxiliary(frame,frameStamp)}
                }.onFailure {lexicalFailed=true;if(root?.panel=="emoji")showEmoji()}
            }
            val result=runCatching {assets.open("rime/han_readings.tsv").bufferedReader().useLines {lines->
                PinyinReadingValidator(lines.mapNotNull {line->val parts=line.split('\t');if(parts.size==2)parts[0] to parts[1].split(',')else null}.toMap())
            }}.getOrNull()
            runCatching {personalLexicon.warmUp();externalLexicon.warmUp()}
            main.post {if(!serviceDestroyed){readings=result;if(active&&viewVisible&&chinese()&&frame.raw.isNotEmpty()&&gate.accepts(frameStamp))requestAuxiliary(frame,frameStamp)}}
        }
    }
    override fun onEvaluateFullscreenMode()=false
    override fun onEvaluateInputViewShown():Boolean {
        val normal=super.onEvaluateInputViewShown()
        return hardwareScreenRequested||hardwareActive||(::prefs.isInitialized&&prefs.flag("settingsAppearancePreview"))||normal
    }
    override fun onShowInputRequested(flags:Int,configChange:Boolean):Boolean {
        // Apps commonly mark a focus/show request EXPLICIT too. It is not proof
        // that the user chose the software keyboard over a peripheral menu.
        if(!configChange&&flags and InputMethod.SHOW_EXPLICIT!=0)hardwareDismissed=false
        if(!configChange&&flags and InputMethod.SHOW_FORCED!=0&&!hardwarePreviewTarget()){
            hardwareScreenRequested=true;hardwareDismissed=false
            if(hardwareActive){hardwareActive=false;resetHardwareCandidates();root?.hardwareMode=false;syncPreeditLocation();root?.keyboard(mode,shift,enterLabel());root?.frame(frame)}
        }
        val normal=super.onShowInputRequested(flags,configChange)
        return normal||hardwareScreenRequested||(hardwareActive&&!hardwareDismissed&&hasPhysicalEditor())
    }
    override fun onConfigurationChanged(newConfig:android.content.res.Configuration){
        super.onConfigurationChanged(newConfig)
        if(newConfig.keyboard==android.content.res.Configuration.KEYBOARD_NOKEYS){physicalObserved=false;hardwareScreenRequested=false;hardwareActive=false;resetHardwareCandidates();root?.hardwareMode=false;if(active&&nativeDemo==null)syncPreeditLocation()}
        else if(active&&!hardwareScreenRequested&&!pinnedScreenPreview()&&hasPhysicalEditor()){hardwareActive=true;root?.hardwareMode=true;main.post(::ensureHardwareWindow)}
        root?.setFloatingViewportHeight(resources.displayMetrics.heightPixels)
        root?.refreshTheme();root?.refreshLayoutGeometry();updateNavigationBar()
    }
    override fun onComputeInsets(outInsets:Insets){
        super.onComputeInsets(outInsets)
        val ui=nativeDemo?.keyboard?:root?:return;val location=IntArray(2);ui.getLocationInWindow(location)
        outInsets.contentTopInsets=location[1]+ui.solidTop
        outInsets.visibleTopInsets=outInsets.contentTopInsets
        outInsets.touchableInsets=Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(ui.touchRegion());outInsets.touchableRegion.translate(location[0],location[1])
    }
    override fun onCreateInputView():View {
        previewGeometryTask?.let(main::removeCallbacks);previewGeometryTask=null
        root?.dispose()
        val view=KeyboardRoot(this,prefs,feedback,::act);root=view;view.onHeightMotion=motionFrameRate::request
        view.onCandidatesEnd=::loadHorizontalCandidates
        view.onCandidateInteraction=::protectCandidateInteraction
        view.onGlobalInkStarted=::globalInkStarted;view.onGlobalInkStrokes=::globalInkStrokes;view.onGlobalInkFinished=::completeGlobalInk
        view.featureAvailability=::featureAvailable
        view.onFloatingGeometryChanged={window?.window?.decorView?.requestLayout()}
        view.addOnLayoutChangeListener {_,_,_,_,_,_,_,_,_->schedulePreviewGeometry(view)}
        view.hardwareMenuPreedit=terminalMenuPreedit();view.hardwareMode=hardwareActive;view.setFloatingViewportHeight(resources.displayMetrics.heightPixels)
        view.keyboard(mode,shift,enterLabel());view.frame(frame);return view
    }
    override fun onStartInput(attribute:EditorInfo?,restarting:Boolean){
        formEditorSerial++
        if(agentFormPending&&attribute?.packageName!=agentFormSource)agentFormCancel?.invoke()
        val formScreen=agentFormPending&&hardwareScreenRequested
        val identity=nativeIdentity(attribute)
        val resume=if(restarting&&active&&identity!=null&&identity==nativeEditorIdentity&&chinese()&&
            !privacy().sensitive&&(frame.raw.isNotEmpty()||nativePending>0)&&assistantDraft==null&&phraseDraft==null&&
            !voiceOwnsEditor()&&!inkOwnsEditor()&&captureEditor==null)
            writer.prepareNativeRestart(attribute!!.initialSelStart,attribute.initialSelEnd)else null
        nativeStartDisposition="restart=$restarting active=$active same=${identity!=null&&identity==nativeEditorIdentity} proof=${resume!=null}"
        super.onStartInput(attribute,restarting)
        nativeEditorIdentity=identity
        if(resume!=null){
            // Android restarts the SAME browser editor without onFinishInput. Keep only
            // its proven native continuation; every AI/capture revision still retires.
            val tail=writer.rebindNativeWordTail(selectedTail,resume)
            cancelAsyncWork(false,true);gate.edit()
            if(writer.resumeNativeRestart(resume)){
                nativeStartDisposition+=" resumed"
                selectedTail=tail;clipboardEditorEnded=false;refreshClipboardPolicy()
                nativeCommitAcknowledged=nativePending>0
                val stamp=gate.stamp();publishFrame(frame.copy(commit=""),stamp)
                showPendingPreedit();recordVoiceReadiness("editor-restart");root?.refreshAvailability();return
            }
        }
        nativeDemo?.stop()
        clipboardEditorEnded=false;refreshClipboardPolicy()
        hardwareActive=false;directKeysHidden=false;hardwarePreviewSeeded=false;nativePreeditClearPending=false;hardwareConsumed.clear();hardwareShift=null;resetHardwareCandidates();root?.hardwareMode=false;root?.hardwareAnchor(null)
        hardwareScreenRequested=formScreen;hardwareDismissed=false
        hardwareActive=!formScreen&&physicalKeyboardConnected()&&hasPhysicalEditor()&&!pinnedScreenPreview()
        root?.hardwareMenuPreedit=terminalMenuPreedit();root?.hardwareMode=hardwareActive
        active=true;cancelAsync(keepDraft=agentFormPending);aiDismissedAnchor=null;aiDismissedContext=null;lastInputWasInk=false;gate.newSession();writer.forget();writer.selectionChanged(attribute?.initialSelStart?:-1,attribute?.initialSelEnd?:-1);frame=EngineFrame();en="";selecting=false;toolOriginInk=false;shift=false;lastEngineError=""
        val cls=(attribute?.inputType?:0) and InputType.TYPE_MASK_CLASS
        mode=when {
            cls==InputType.TYPE_CLASS_NUMBER || cls==InputType.TYPE_CLASS_PHONE || cls==InputType.TYPE_CLASS_DATETIME->InputMode.NUMBERS
            privacy().sensitive&&!(hardwareActive&&cls==InputType.TYPE_NULL)->InputMode.EN26
            hardwarePreviewTarget()->InputMode.ZH26
            else->prefs.mode
        }
        if(mode in listOf(InputMode.ZH26,InputMode.ZH9,InputMode.EN26))previous=mode
        if(chinese()&&!privacy().sensitive&&attribute!=null)writer.rememberNativeStart(attribute)
        if(attribute?.privateImeOptions!=NativeDemoScope.EDITOR_OPTIONS)beginEngine()
        root?.keyboardForNewEditor(mode,shift,enterLabel());root?.frame(frame)
        recordVoiceReadiness("editor");root?.refreshAvailability()
        val focusStamp=gate.stamp();main.post {if(gate.sameEditor(focusStamp))ensureHardwareWindow()}
    }
    override fun onStartInputView(info:EditorInfo?,restarting:Boolean){super.onStartInputView(info,restarting)
        captureLayoutPending=false
        active=true;viewVisible=true;directKeysHidden=false;feedback.reload();root?.refreshTheme();root?.keyboard(mode,shift,enterLabel());root?.frame(frame)
        if(hardwarePreviewTarget()){hardwareActive=true;root?.hardwareMode=true;seedHardwarePreview()}
        recordVoiceReadiness("view");root?.refreshAvailability()
        if(info?.privateImeOptions==NativeDemoScope.EDITOR_OPTIONS&&prefs.flag("settingsPreviewTour")){
            startNativeDemo(prefs.text("settingsTourFeature"),prefs.number("settingsTourGeneration",0));return
        }
        val snapshot=prefs.text("excludedApps")+prefs.flag("private").toString()+prefs.flag("learning",true)+prefs.number("resetLearning",0)
        if(prefSnapshot.isNotEmpty() && prefSnapshot!=snapshot)restartInputState()
        recordClipboard()
        prewarmModels()
        if(chinese()&&engine.needsRestart())beginEngine()
        else if(gate.accepts(frameStamp)){
            // Hiding the view invalidates display tokens, while the same editor's ordered
            // Rime session and unfinished spelling remain alive. Reissue only the UI token.
            publishFrame(frame,frameStamp)
            requestAuxiliary(frame,frameStamp)
        }else if(chinese() && gate.sameEditor(frameStamp) && frame.raw.isNotEmpty()){
            // A late selection acknowledgement can advance the revision while hidden.
            // Read the existing ordered session instead of accepting an old display token.
            root?.frame(frame.copy(candidates=emptyList()))
            command(0)
        }else if(!chinese() && frame.raw.isEmpty()){
            publishFrame(frame,gate.stamp())
        }
        prefSnapshot=snapshot
        if(lastEngineError.isNotEmpty())root?.notice(lastEngineError)
        updateNavigationBar();requestGhostCursor();main.postDelayed(::resumeCapture,400);main.postDelayed(::offerVocabularyReview,450);scheduleAi()
    }
    override fun onWindowShown(){super.onWindowShown();directKeysHidden=false;root?.post {reconcileVisibleInputSurface();root?.syncNavigationInsets()};main.postDelayed(::resumeCapture,400);main.postDelayed({if(active&&viewVisible)scheduleAi()},250)}
    override fun onWindowHidden(){
        super.onWindowHidden();viewVisible=false
        // Closing a deliberately opened software keyboard returns future physical
        // typing to the compact menu. A view replacement alone must not do this.
        if(hardwareScreenRequested&&physicalKeyboardConnected()&&!pinnedScreenPreview()&&!agentFormPending){
            hardwareScreenRequested=false;hardwareActive=hasPhysicalEditor();root?.hardwareMode=hardwareActive
        }
    }
    private fun updateNavigationBar(){
        val color=root?.theme?.canvas?.toInt()?:return
        val light=androidx.core.graphics.ColorUtils.calculateLuminance(color)>.5
        val w=window?.window?:return
        w.navigationBarColor=color
        if(Build.VERSION.SDK_INT>=29)w.isNavigationBarContrastEnforced=false
        if(Build.VERSION.SDK_INT>=30)w.decorView.windowInsetsController?.setSystemBarsAppearance(
            if(light)WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS else 0,WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
    }
    private val motionFrameRate=MotionFrameRate {window?.window}
    override fun onFinishInputView(finishingInput:Boolean){vocabularyReminder.dismiss();
        nativeDemo?.stop()
        // Window visibility is not editor ownership: physical composition may continue
        // while the software keyboard is hidden. Keep the presentation for this focus.
        nativePreeditClearPending=false;resetHardwareCandidates()
        viewVisible=false;writer.clearAiUndo();cancelAsync(keepDraft=agentFormPending);if(chinese()&&writer.composing.isNotEmpty()&&!aiGhostShown){nativePreeditClearPending=true;writer.compose("")};writer.finish()
        // English preedit is already in the host and finish() finalizes it. Retaining en
        // would append a formerly displayed suggestion to those now committed letters.
        if(mode==InputMode.EN26 && en.isNotEmpty()){en="";frame=EngineFrame();frameStamp=gate.stamp()}
        super.onFinishInputView(finishingInput)
        if(!finishingInput)main.post(::reconcileVisibleInputSurface)
    }
    override fun onFinishInput(){nativeDemo?.stop();nativeEditorIdentity=null;clipboardEditorEnded=true;refreshClipboardPolicy();active=false;viewVisible=false;cancelAsync(keepDraft=agentFormPending);gate.newSession();engine.finish();writer.forget();ownFrameworkConnection=null;ownReadbackConnection=null;ownReaderToken=null;en="";frame=EngineFrame();super.onFinishInput()}
    override fun onDestroy(){agentRemove?.invoke();agentRemove=null;vocabularyReminder.dismiss();nativeDemo?.dispose();serviceDestroyed=true;agentFormCancel?.invoke();active=false;viewVisible=false;main.removeCallbacksAndMessages(null);writer.forget();prefs.raw.unregisterOnSharedPreferenceChangeListener(preferenceListener);runCatching {unregisterReceiver(settingsActionReceiver)};ResourcePreparation.remove(resourceListener);SpeechModel.remove(speechReadyListener);redrawTask?.let(main::removeCallbacks);previewGeometryTask?.let(main::removeCallbacks);getSystemService(ClipboardManager::class.java).removePrimaryClipChangedListener(clipboardChanged);cancelAsync();aiContextReader.close();inlineContextReader.close();auxiliary.close();local.close();localWorker.shutdown();clipboardRetry?.let(main::removeCallbacks);clipboardWorker.shutdown();associationEngine.close();disposeSpeech();completion.close();inlineCompletion.close();workClients.forEach {it.close()};cancelCapture();engine.close();ink.close();feedback.close();root?.dispose();super.onDestroy()}
    override fun onUpdateSelection(oldStart:Int,oldEnd:Int,newStart:Int,newEnd:Int,candidatesStart:Int,candidatesEnd:Int){
        super.onUpdateSelection(oldStart,oldEnd,newStart,newEnd,candidatesStart,candidatesEnd)
        if(nativeDemo!=null||phraseDraft!=null)return
        if(!active || (oldStart==newStart && oldEnd==newEnd))return
        val verifyNativeCommit=chinese()&&!privacy().sensitive
        if(verifyNativeCommit&&nativeEditorIdentity!=null&&nativeIdentity(currentInputEditorInfo)==nativeEditorIdentity&&
            !voiceOwnsEditor()&&!inkOwnsEditor()&&assistantDraft==null&&phraseDraft==null)
            writer.reconcileNativeConnection()?.let {selectedTail=writer.rebindNativeWordTail(selectedTail,it)}
        writer.trackCommitAcknowledgements(verifyNativeCommit)
        val ownCommit=writer.consumeCommitAck(newStart,newEnd,verify=verifyNativeCommit)
        val pendingCommit=verifyNativeCommit&&writer.nativeAcknowledgementPending
        val ownPreedit=!ownCommit&&!pendingCommit&&writer.consumeCompositionAck(newStart,newEnd,candidatesStart,candidatesEnd)
        // Only the explicit host→menu clearing operation can use its predicted clear
        // range. Ordinary live composition still requires content verification: an
        // equal-length foreign replacement must invalidate the native session.
        val ownNativePreedit=!ownCommit&&!pendingCommit&&!ownPreedit&&nativePreeditClearPending&&chinese()&&!voiceOwnsEditor()&&!inkOwnsEditor()&&
            (writer.consumeVerifiedNativeClearAck(newStart,newEnd,candidatesStart,candidatesEnd)||
                writer.composing.isEmpty()&&writer.consumeNativeCompositionAck(newStart,newEnd,candidatesStart,candidatesEnd))
        val ownInitialSelection=!ownCommit&&!pendingCommit&&!ownPreedit&&!ownNativePreedit&&verifyNativeCommit&&oldStart<0&&oldEnd<0&&newStart>=0&&newEnd>=0&&
            !voiceOwnsEditor()&&!inkOwnsEditor()&&writer.bindInitialNativeSelection(newStart,newEnd)
        val ownRestartSelection=!ownCommit&&!pendingCommit&&!ownPreedit&&!ownNativePreedit&&!ownInitialSelection&&verifyNativeCommit&&!voiceOwnsEditor()&&!inkOwnsEditor()&&writer.consumeNativeRestartAck(newStart,newEnd)
        val repeatedNativeSelection=!ownCommit&&!pendingCommit&&!ownPreedit&&!ownNativePreedit&&!ownInitialSelection&&!ownRestartSelection&&
            verifyNativeCommit&&!voiceOwnsEditor()&&!inkOwnsEditor()&&writer.acknowledgesRepeatedNativeSelection(newStart,newEnd)
        val pendingNativeSelection=verifyNativeCommit&&writer.nativeAcknowledgementPending&&!voiceOwnsEditor()&&!inkOwnsEditor()
        if(ownNativePreedit)nativePreeditClearPending=false
        nativeSelectionDisposition="commit=$ownCommit pending=$pendingNativeSelection composition=$ownPreedit clear=$ownNativePreedit initial=$ownInitialSelection restart=$ownRestartSelection repeat=$repeatedNativeSelection"
        writer.selectionChanged(newStart,newEnd)
        writer.validateEditHistory()
        speechExpressionCancellation?.let {generation->if(writer.consumeCompletionCancellationAck(generation,newStart,newEnd))return}
        inlineCancellationGeneration?.let {generation->if(writer.consumeCompletionCancellationAck(generation,newStart,newEnd))return}
        if(workLive&&workStreaming&&writer.consumeStreamAck(newStart,newEnd))return
        if((aiGhostShown||inlineCancellationGeneration!=null||speechExpressionAccepting)&&writer.defersCompletionAck(newStart,newEnd))return
        val previewQuery=aiQuery
        if(aiGhostShown&&writer.verifyHostGhostAck(newStart,newEnd){valid->
            if(!valid&&aiQuery===previewQuery){cancelAi();gate.edit()}
        })return
        if(aiGhostShown&&writer.ownsHostGhostAck(newStart,newEnd))return
        if(assistantDraft!=null&&assistantDraftFocused){
            if(assistantDraftFocused&&readDraftHost()==draftHost)return // Delayed acknowledgement of the host flush.
            if(assistantDraftFocused){pauseDraft();root?.keyboard(mode,shift,enterLabel());root?.frame(frame)}
        }
        cancelWork();if(captureResumed||(viewVisible&&captureEditor?.let {!captureMatches(it)}==true))cancelCapture()
        nativeCommitAcknowledged=(ownCommit||pendingNativeSelection||ownPreedit||ownNativePreedit||ownInitialSelection||ownRestartSelection||repeatedNativeSelection)&&chinese()&&!voiceOwnsEditor()&&!inkOwnsEditor()
        if(root?.panel=="edit"){nativeCommitAcknowledged=false;cancelAi();gate.edit();return}
        cancelAi();gate.edit()
        if(inkOwnsEditor()){
            // A preview/previous-character ACK cannot invalidate current handwriting.
            // Real caret relocation cancels recognition; no Rime frame owns this span.
            val nativeInkAck=writer.consumeNativeCompositionAck(newStart,newEnd,candidatesStart,candidatesEnd)
            if(!ownCommit&&!ownPreedit&&!nativeInkAck){
                cancelInkRequest();inkCanvas?.clearSilently()
                if(globalInk!=null)finishGlobalInk()else inkInput?.finishCurrent()
            }
            return
        }
        if(!ownCommit&&!pendingNativeSelection&&!ownPreedit&&!ownNativePreedit&&!ownInitialSelection&&!ownRestartSelection&&!repeatedNativeSelection&&((writer.composing.isNotEmpty() && (candidatesEnd<0 || newStart!=candidatesEnd || newEnd!=candidatesEnd)) || (chinese() && frame.raw.isNotEmpty() && oldStart>=0&&oldStart==oldEnd && newStart!=oldStart))) {
            // A real cursor relocation ends the previous composition, invalidating queued host writes.
            nativeSelectionDisposition+=" reset"
            restartInputState()
        }else {
            // Host acknowledgement still invalidates every AI revision above. The native
            // session keeps its next spelling, including commands already waiting on its queue.
            if(nativeCommitAcknowledged&&nativePending==0){
                nativeCommitAcknowledged=false
                val acknowledged=gate.stamp();publishFrame(frame,acknowledged);requestAuxiliary(frame,acknowledged)
                rebindAcknowledgedNativeBoard(acknowledged)
            }
            // Acknowledging our current English composing span still invalidates AI above.
            // Rebind local suggestions to that new revision; otherwise every asynchronous
            // lookup could be rejected after the host confirms the letters we just composed.
            if(mode==InputMode.EN26&&en.isNotEmpty()&&frame.raw==en&&writer.composing==en&&
                newStart==newEnd&&newEnd==candidatesEnd&&candidatesStart>=0&&candidatesEnd-candidatesStart==en.length){
                val acknowledged=gate.stamp();publishFrame(frame,acknowledged)
                expandedFrame?.takeIf {root?.panel=="candidates"&&it.raw==en}?.let {publishCandidateBoard(it,acknowledged)}
                requestAuxiliary(frame,acknowledged)
            }
            if(!predictionEligibility.matches(aiContext())){predictionEligibility.clear();inlineAnchor=null;clearAssociations()}
            scheduleAi()
        }
    }
    private fun rebindAcknowledgedNativeBoard(stamp:SessionStamp){
        if(root?.panel!="candidates"||!chinese())return
        val expanded=expandedFrame
        if(candidateLoading||expanded==null||expanded.raw!=frame.raw)expandedCandidates(true)
        else publishCandidateBoard(expanded,stamp)
    }
    private var cursorMonitoring=false
    private fun requestGhostCursor(){
        if(active&&viewVisible&&(hardwareActive||aiEditNotice.wantsCursor||prefs.flag("aiInputMode")&&privacy().network)){
            val flags=InputConnection.CURSOR_UPDATE_IMMEDIATE or InputConnection.CURSOR_UPDATE_MONITOR
            val connection=currentInputConnection?:run {aiEditNotice.cursorUnavailable();return}
            val detailed=if(hardwareActive&&Build.VERSION.SDK_INT>=33)runCatching {connection.requestCursorUpdates(flags,InputConnection.CURSOR_UPDATE_FILTER_EDITOR_BOUNDS or InputConnection.CURSOR_UPDATE_FILTER_INSERTION_MARKER)}.getOrDefault(false)else false
            cursorMonitoring=detailed||runCatching {connection.requestCursorUpdates(flags)}.getOrDefault(false)
            if(!cursorMonitoring)aiEditNotice.cursorUnavailable()
        }else if(cursorMonitoring){runCatching {currentInputConnection?.requestCursorUpdates(0)};cursorMonitoring=false}
    }
    override fun onUpdateCursorAnchorInfo(info:android.view.inputmethod.CursorAnchorInfo?){
        super.onUpdateCursorAnchorInfo(info)
        nativeDemo?.let {it.cursor(info);return}
        if(active&&viewVisible&&aiEditNotice.wantsCursor&&!privacy().sensitive){root?.undoCursor(info);aiEditNotice.cursorChanged()}
        if(hardwareActive)root?.hardwareAnchor(info)
        if(!active||!viewVisible||!aiGhostShown||!writer.hasGhost||writer.hasHostGhost)return
        if(info==null||info.selectionStart!=writer.ghostStart||info.selectionEnd!=writer.ghostStart){cancelAi();return}
        // Never cover text after the caret; a middle-of-text suggestion uses the IME preview strip.
        val atEnd=currentInputConnection?.getTextAfterCursor(1,0).isNullOrEmpty()
        root?.completionCursor(if(atEnd)info else null)
    }
    private var physicalDispatch=false
    override fun onKeyDown(keyCode:Int,event:KeyEvent?):Boolean {
        val previous=physicalDispatch;physicalDispatch=event!=null&&isPhysicalEvent(event)
        return try {dispatchKeyDown(keyCode,event)}finally{physicalDispatch=previous}
    }
    private fun dispatchKeyDown(keyCode:Int,event:KeyEvent?):Boolean {
        if(workVoice&&workStreaming){if(keyCode==KeyEvent.KEYCODE_ESCAPE)stopVoiceAssistant();return true}
        if(nativeDemo!=null){nativeDemo?.stop();return true}
        if(event!=null&&isPhysicalEvent(event)&&event.isCtrlPressed&&!event.isAltPressed&&!event.isMetaPressed&&keyCode==KeyEvent.KEYCODE_Z&&hasPhysicalEditor()&&!privacy().sensitive){
            hardwareShiftUsed=true;hardwareConsumed.add(keyCode);performEditorHistory(event.isShiftPressed,force=true);return true
        }
        if(phraseDraft!=null&&keyCode==KeyEvent.KEYCODE_BACK){cancelPhraseDraft();return true}
        if(phraseDraft!=null&&event!=null&&isPhysicalEvent(event)){
            // A local draft must never fall through to the application's physical-key handler.
            hardwareConsumed.add(keyCode)
            val id=when(keyCode){
                KeyEvent.KEYCODE_DEL->"backspace";KeyEvent.KEYCODE_ENTER->"enter";KeyEvent.KEYCODE_SPACE->"space"
                KeyEvent.KEYCODE_DPAD_LEFT->"left";KeyEvent.KEYCODE_DPAD_RIGHT->"right"
                KeyEvent.KEYCODE_DPAD_UP->"up";KeyEvent.KEYCODE_DPAD_DOWN->"down"
                KeyEvent.KEYCODE_ESCAPE->"phrase_cancel"
                else->when {
                    event.isCtrlPressed->when(keyCode){KeyEvent.KEYCODE_A->"select_all";KeyEvent.KEYCODE_C->"copy";KeyEvent.KEYCODE_V->"paste";KeyEvent.KEYCODE_X->"cut";else->""}
                    event.isAltPressed||event.isMetaPressed->""
                    event.unicodeChar in 33..126->event.unicodeChar.toChar().toString()
                    else->""
                }
            }
            if(id.isNotEmpty())act(id)
            return true
        }
        if(event!=null&&isPhysicalEvent(event)&&!hasPhysicalEditor()){
            // Only absent editors and explicitly raw key targets bypass the IME.
            // A focused text editor still needs CommitController, including plain English.
            hardwareShift=null;hardwareScreenRequested=false
            if(hardwareActive){hardwareActive=false;root?.hardwareMode=false;resetHardwareCandidates()}
            hideForDirectKeys()
            return false
        }
        if(hardwareShift!=null&&keyCode!=hardwareShift)hardwareShiftUsed=true
        if(event!=null&&isPhysicalEvent(event)&&keyCode in setOf(KeyEvent.KEYCODE_SHIFT_LEFT,KeyEvent.KEYCODE_SHIFT_RIGHT)){
            if(event.repeatCount==0){hardwareShift=keyCode;hardwareShiftUsed=event.isCtrlPressed||event.isAltPressed||event.isMetaPressed}
            return super.onKeyDown(keyCode,event)
        }
        if(event!=null&&physicalKey(keyCode,event)){hardwareConsumed.add(keyCode);return true}
        // Physical delete must discard a pending preview just like the on-screen key.
        // Letting the host edit a legacy composing span would bypass its owned range.
        if(keyCode==KeyEvent.KEYCODE_DEL&&active&&viewVisible&&aiGhostShown&&writer.hasGhost){act("backspace");return true}
        if(keyCode==KeyEvent.KEYCODE_BACK && root?.panel?.isNotEmpty()==true){backPanel();return true}
        if(keyCode==KeyEvent.KEYCODE_BACK&&hardwareActive&&viewVisible){hardwareDismissed=true;requestHideSelf(0);return true}
        return super.onKeyDown(keyCode,event)
    }
    override fun onKeyUp(keyCode:Int,event:KeyEvent?):Boolean {
        if(keyCode==hardwareShift){
            val toggle=event!=null&&isPhysicalEvent(event)&&!hardwareShiftUsed&&!event.isCanceled
            hardwareShift=null
            if(toggle){usePhysicalPresentation();toggleHardwareLanguage()}
            return super.onKeyUp(keyCode,event)
        }
        if(hardwareConsumed.remove(keyCode))return true
        return super.onKeyUp(keyCode,event)
    }
    // System/remote keyboard injection can use VIRTUAL_KEYBOARD without being a
    // soft IME event. Source + SOFT_KEYBOARD distinguish it without dropping text.
    private fun isPhysicalEvent(event:KeyEvent)=active&&event.flags and KeyEvent.FLAG_SOFT_KEYBOARD==0&&event.source and InputDevice.SOURCE_KEYBOARD==InputDevice.SOURCE_KEYBOARD
    private fun usePhysicalPresentation(){
        // Physical typing in an appearance editor must not remove the surface being
        // previewed. The dedicated peripheral preview and ordinary apps remain native menus.
        physicalObserved=true
        val menu=!hardwareScreenRequested&&!pinnedScreenPreview()
        val previous=hardwareActive
        hardwareActive=menu;root?.hardwareMenuPreedit=terminalMenuPreedit();root?.hardwareMode=menu
        if(previous&&!menu){resetHardwareCandidates();root?.frame(frame)}
    }
    private fun physicalKey(code:Int,event:KeyEvent):Boolean {
        if(!isPhysicalEvent(event))return false
        if(code==KeyEvent.KEYCODE_SPACE&&event.isCtrlPressed&&!event.isAltPressed&&!event.isMetaPressed){
            if(event.repeatCount==0){usePhysicalPresentation();toggleHardwareLanguage()};return true
        }
        // Preserve standard application shortcuts and shifted selection; only a bare Shift toggles language.
        if(event.isCtrlPressed||event.isAltPressed||event.isMetaPressed||event.isShiftPressed&&code in setOf(KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_MOVE_HOME,KeyEvent.KEYCODE_MOVE_END))return false
        if(code in setOf(KeyEvent.KEYCODE_SHIFT_LEFT,KeyEvent.KEYCODE_SHIFT_RIGHT,KeyEvent.KEYCODE_CAPS_LOCK,KeyEvent.KEYCODE_CTRL_LEFT,KeyEvent.KEYCODE_CTRL_RIGHT))return false
        val unicode=event.unicodeChar
        val composing=frame.raw.isNotEmpty()||en.isNotEmpty()||nativePending>0
        if(!composing&&!aiGhostShown&&code in setOf(KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_MOVE_HOME,KeyEvent.KEYCODE_MOVE_END,KeyEvent.KEYCODE_PAGE_UP,KeyEvent.KEYCODE_PAGE_DOWN))return false
        if(code !in setOf(KeyEvent.KEYCODE_TAB,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_DEL,KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_PAGE_UP,KeyEvent.KEYCODE_PAGE_DOWN,KeyEvent.KEYCODE_MOVE_HOME,KeyEvent.KEYCODE_MOVE_END,
            KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN)&&unicode<=0)return false
        val entering=!hardwareActive
        usePhysicalPresentation()
        if(!viewVisible){hardwareDismissed=false;showOwnedInputWindow()}
        root?.apply {hardwareMode=hardwareActive;setFloatingViewportHeight(resources.displayMetrics.heightPixels)}
        clearAssociations();cancelInline();if(entering&&hardwareActive)requestGhostCursor()
        if(entering&&hardwareActive&&frame.raw.isNotEmpty()){
            updateHardwareCandidates()
            // Keep the currently visible native page clickable while the absolute iterator loads.
            if(hardwareLoading&&nativePending==0){
                hardwareFrame=frame;hardwareSnapshot=CandidateSnapshot(frame.candidateVersion,gate.stamp(),mode,frame.raw,frame.candidates,false)
                root?.hardwareCandidates(frame)
            }
            syncPreeditLocation()
        }
        if(!hardwareActive&&composing){
            val nativeKey=when(code){
                KeyEvent.KEYCODE_TAB->0xff09
                KeyEvent.KEYCODE_DPAD_LEFT->0xff51;KeyEvent.KEYCODE_DPAD_UP->0xff52
                KeyEvent.KEYCODE_DPAD_RIGHT->0xff53;KeyEvent.KEYCODE_DPAD_DOWN->0xff54
                KeyEvent.KEYCODE_PAGE_UP->0xff55;KeyEvent.KEYCODE_PAGE_DOWN->0xff56
                KeyEvent.KEYCODE_MOVE_HOME->0xff50;KeyEvent.KEYCODE_MOVE_END->0xff57
                else->null
            }
            if(nativeKey!=null){command(1,nativeKey);return true}
            if(unicode in '1'.code..'9'.code){command(12,unicode);return true}
        }
        when(code){
            KeyEvent.KEYCODE_TAB->{if(aiGhostShown&&writer.hasGhost){act("accept_ai");return true};if(frame.raw.isNotEmpty()||nativePending>0){moveHardwareCandidate(if(event.isShiftPressed)-1 else 1);return true};return false}
            KeyEvent.KEYCODE_DEL->{if(!composing&&!aiGhostShown){changed();writer.delete()}else act("backspace");return true}
            KeyEvent.KEYCODE_ESCAPE->{if(frame.raw.isNotEmpty())act("clear")else cancelAi();return true}
            KeyEvent.KEYCODE_ENTER->{if(!composing&&!aiGhostShown)writer.enter(if(hasLocalDraft())null else currentInputEditorInfo)else act("enter");return true}
            KeyEvent.KEYCODE_PAGE_UP,KeyEvent.KEYCODE_PAGE_DOWN->{if(frame.raw.isEmpty()&&nativePending==0)return false;moveHardwareCandidate(if(code==KeyEvent.KEYCODE_PAGE_UP)-1 else 1,true);return true}
            KeyEvent.KEYCODE_MOVE_HOME,KeyEvent.KEYCODE_MOVE_END->{if(!chinese()||frame.raw.isEmpty())return false;command(8,if(code==KeyEvent.KEYCODE_MOVE_HOME)0 else frame.raw.length);return true}
            KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN->{
                if(frame.raw.isNotEmpty()||nativePending>0){
                    moveHardwareCandidate(if(code==KeyEvent.KEYCODE_DPAD_LEFT||code==KeyEvent.KEYCODE_DPAD_UP)-1 else 1);return true
                };return false
            }
        }
        if(unicode==' '.code){if(chinese()&&nativePending>0)act("space")else if(frame.raw.isNotEmpty()&&(hardwareFrame!=null||hardwareLoading))chooseHardwareCandidate(hardwareSelected)else act("space");return true}
        if(chinese()&&nativePending>0&&unicode in '1'.code..'9'.code){command(12,unicode);return true}
        if(frame.raw.isNotEmpty()&&unicode in '1'.code..'9'.code){
            chooseHardwareCandidate(unicode-'1'.code,unicode);return true
        }
        if(unicode in 'a'.code..'z'.code||unicode in 'A'.code..'Z'.code){
            val letter=unicode.toChar().toString()
            if(chinese())act(letter.lowercase())else if(mode==InputMode.EN26){
                // A physical keyboard's Shift/Caps state belongs to the event, not the screen toggle.
                changed();if(privacy().sensitive||!prefs.flag("hardwareEnglishWordMode")){writer.commit(letter);markCommitted()}
                else {en+=letter;updateEnglish()}
            }else return false
            return true
        }
        if(unicode>=32&&Character.isValidCodePoint(unicode)){act("literal:"+String(Character.toChars(unicode)));return true}
        return false
    }
    private fun handleGestureAction(id:String):Boolean {
        val ownedSpace=if(id.startsWith("cursor_space_select_begin:"))id.substringAfter(':').toLongOrNull()else null
        val gesture=if(ownedSpace!=null)"cursor_space_select_begin"else id
        when(gesture){
            "cursor_begin","cursor_select_begin","cursor_space_select_begin"->{
                cursorGesture?.let {it.ended=true;finishCursorGesture(it)}
                cancelAi();cancelWork();clearAssociations();finishGlobalInk()
                val state=CursorGesture(gate.stamp(),currentInputConnection,gesture!="cursor_begin");cursorGesture=state
                flushThen {
                    if(cursorGesture===state&&active&&gate.sameEditor(state.stamp)&&currentInputConnection===state.owner){
                        writer.finish()
                        writer.beginCursorGesture(state.selecting,ownedSpace){ready->
                            if(cursorGesture===state){if(!ready)finishCursorGesture(state)else {state.ready=true;drainCursor(state)}}
                        }
                    }
                };return true
            }
            "cursor_left","cursor_right","cursor_up","cursor_down"->{
                val state=cursorGesture?:return true
                if(state.moves.size<128)state.moves.add(when(id){"cursor_left"->KeyEvent.KEYCODE_DPAD_LEFT;"cursor_right"->KeyEvent.KEYCODE_DPAD_RIGHT;"cursor_up"->KeyEvent.KEYCODE_DPAD_UP;else->KeyEvent.KEYCODE_DPAD_DOWN})
                drainCursor(state);return true
            }
            "cursor_end"->{cursorGesture?.let {it.ended=true;drainCursor(it)};return true}
            "gesture_clear_preedit"->{
                if(globalInk!=null){inkInput?.choose("");finishGlobalInk()}
                if(frame.raw.isNotEmpty()||en.isNotEmpty())actInternal("clear")
                return true
            }
            "gesture_delete_all"->{
                if(!prefs.flag("doubleSwipeDeleteAll",false)||privacy().sensitive)return true
                cancelAi();cancelWork();finishGlobalInk()
                val session=gate.stamp();val owner=currentInputConnection
                val erase={if(active&&gate.sameEditor(session)&&currentInputConnection===owner){changed();writer.finish();if(!writer.clearEditor())root?.notice("编辑器未提供完整文本，未执行清空")}}
                if(chinese()&&frame.raw.isNotEmpty())command(4){erase()}else {if(en.isNotEmpty()){en="";writer.compose("");frame=EngineFrame();root?.frame(frame)};erase()}
                return true
            }
            "hold_voice_start"->{startHoldVoice();return true}
            "hold_voice_cancel_on"->{holdVoice?.overlay?.state(true);return true}
            "hold_voice_cancel_off"->{holdVoice?.overlay?.state(false);return true}
            "hold_voice_cancel"->{cancelHoldVoice();return true}
            "hold_voice_end"->{holdRequested=false;holdVoice?.let {it.released=true;it.overlay.finishing();stopSpeech();if(it.complete)finishHoldVoice(it)};return true}
        }
        return false
    }
    private fun drainCursor(state:CursorGesture){
        if(cursorGesture!==state||!state.ready||state.waiting||state.draining)return
        if(!active||!gate.sameEditor(state.stamp)||currentInputConnection!==state.owner){finishCursorGesture(state);return}
        state.draining=true
        try {
            while(cursorGesture===state&&!state.waiting&&state.moves.isNotEmpty()){
                state.waiting=true
                writer.moveCursor(state.moves.removeAt(0),state.selecting){accepted->
                    if(cursorGesture===state){state.waiting=false;if(!accepted)finishCursorGesture(state)else if(!state.draining)drainCursor(state)}
                }
            }
            if(state.ended&&state.moves.isEmpty()&&!state.waiting)finishCursorGesture(state)
        }finally {state.draining=false}
    }
    private fun finishCursorGesture(state:CursorGesture){if(cursorGesture===state){cursorGesture=null;writer.selectionMode(false);selecting=false;root?.updateSelection(false)}}
    private fun holdValid(run:HoldVoice)=holdVoice===run&&active&&viewVisible&&gate.sameEditor(run.stamp)&&currentInputConnection===run.owner&&!privacy().sensitive&&writer.context(160)==run.anchor&&
        (if(run.cursor!=null)writer.cursorRange()==run.cursor else gate.accepts(run.stamp))
    private fun startHoldVoice(){
        val ui=root?:return
        if(writer.hasPendingCompletion){ui.notice("正在确认上次文字，请稍后录音");return}
        if(privacy().sensitive){ui.notice("私密输入中禁用语音");return}
        if(!voiceReady()){ui.notice(speechUnavailableMessage());return}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){startActivity(Intent(this,MicrophonePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return}
        cancelHoldVoice();cancelAi();cancelWork();finishGlobalInk();holdRequested=true
        flushThen {
            if(!holdRequested||!active||!viewVisible||privacy().sensitive)return@flushThen
            writer.finish();speechRevision++;closeSpeech()
            val overlay=HoldVoiceOverlay(ui)
            val body=ui.keyboardContentView;val left=body.left;val top=body.top;val width=body.width;val h=body.height.coerceAtLeast(ui.dp(100))
            overlay.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
            overlay.layout(left,top,left+width,top+h);ui.overlay.add(overlay)
            val run=HoldVoice(currentInputConnection,gate.stamp(),writer.context(160),writer.cursorRange(),overlay,WakeTriggers.VoiceSession(if(wakeEnabled())WakeTriggers.voiceRules(triggerRules())else emptyList()));holdVoice=run
            startSpeech({text,done->
                if(holdValid(run)){
                    run.text=text;run.complete=done
                    val route=run.wake.update(text,done,wakeEnabled())
                    if(route is WakeTriggers.Route.Prompt&&route.first){feedback.tap(ui,"flick");overlay.status("小蓝已唤醒 · 松手后回答")}
                    if(done&&run.released)finishHoldVoice(run)
                }else if(holdVoice===run)cancelHoldVoice()
            },{text->if(holdValid(run))overlay.status(text)},{level->if(holdValid(run))overlay.level(level)},language=speechLanguage(),ended={
                if(holdValid(run)){run.complete=true;if(run.released)finishHoldVoice(run)}
            },holdToTalk=true)
        }
    }
    private fun finishHoldVoice(run:HoldVoice){
        if(!holdValid(run)){cancelHoldVoice();return}
        val routed=run.wake.update(run.text,true,wakeEnabled())
        val display=if(routed is WakeTriggers.Route.Transcribe)speechDisplay(routed.text)else ""
        holdVoice=null;holdRequested=false;root?.overlay?.remove(run.overlay);speechRevision++;closeSpeech()
        when(routed){
            is WakeTriggers.Route.Prompt->{if(routed.match.prompt.isNotBlank())startVoiceWriting(routed.match.prompt)else root?.notice("已识别小蓝，请同时说出你的问题或要求")}
            is WakeTriggers.Route.Transcribe->{if(routed.text.isNotBlank()){changed();writer.commit(display);markCommitted();addSpeechExpression(routed.text)}else root?.notice("未识别到语音")}
            WakeTriggers.Route.Wait->root?.notice("未识别到语音")
        }
    }
    private fun cancelHoldVoice(){holdRequested=false;holdVoice?.let {root?.overlay?.remove(it.overlay);holdVoice=null;speechRevision++;closeSpeech()}}
    private fun finishGlobalInk(){
        globalInkFinish?.let(main::removeCallbacks);globalInkFinish=null
        if(globalInk==null)return
        inkInput?.finishCurrent();globalInk=null;globalInkReady=false;globalInkWaiting=emptyList();inkInput=null;inkSpelling=emptyList();lastInputWasInk=false;root?.endGlobalInk();root?.frame(frame)
    }
    private fun completeGlobalInk(canvas:InkCanvas){
        if(globalInk!==canvas||canvas.isDrawing||!canvas.hasPreview)return
        finishGlobalInk();changed();markCommitted(CommitOrigin.INK);showAssociations()
    }
    private fun cancelGestureState(){
        globalInkFinish?.let(main::removeCallbacks);globalInkFinish=null
        cursorGesture?.let(::finishCursorGesture);cancelHoldVoice();globalInk?.clearSilently();globalInk=null;globalInkReady=false;globalInkWaiting=emptyList();root?.endGlobalInk()
    }
    private fun globalInkStarted(canvas:InkCanvas){
        globalInkFinish?.let(main::removeCallbacks);globalInkFinish=null
        if(globalInk===canvas){inkInput?.finishCurrent();inkSpelling=emptyList();changed();root?.frame(frame);return}
        if(privacy().sensitive){root?.endGlobalInk();root?.notice("私密输入中禁用手写");return}
        val language=if(mode==InputMode.EN26)"en-US"else"zh-Hans"
        if(!ResourcePreparation.inkJson().optBoolean(language)){root?.endGlobalInk();root?.notice("手写语言模型未就绪，请在 App 下载完成后使用");return}
        cancelAi();cancelWork();clearAssociations();closeSpeech();cancelInkRequest();inkRevision++
        globalInk=canvas;globalInkReady=false;globalInkWaiting=emptyList()
        val session=gate.stamp();val owner=currentInputConnection
        flushThen {
            if(globalInk!==canvas||!active||!gate.sameEditor(session)||currentInputConnection!==owner)return@flushThen
            writer.finish();inkInput=HandwritingSession(writer,canvas,::cancelInkRequest);globalInkReady=true
            if(globalInkWaiting.isNotEmpty())globalInkStrokes(canvas,globalInkWaiting)
        }
    }
    private fun globalInkStrokes(canvas:InkCanvas,strokes:List<List<InkProvider.Point>>){
        if(globalInk!==canvas)return
        globalInkFinish?.let(main::removeCallbacks);globalInkFinish=null
        cancelInkRequest();globalInkWaiting=strokes
        if(strokes.isEmpty()){
            if(!canvas.isDrawing&&canvas.snapshot().isEmpty())finishGlobalInk()
            return
        }
        if(!globalInkReady)return
        val session=gate.stamp();val ticket=inkRequest;val revision=inkRevision
        inkTask=Runnable {
            inkTask=null
            if(globalInk!==canvas||!active||!viewVisible||privacy().sensitive||ticket!=inkRequest)return@Runnable
            ink.recognize(strokes,if(mode==InputMode.EN26)"en-US"else"zh-Hans"){words,error->
                if(globalInk!==canvas||!active||!viewVisible||!gate.sameEditor(session)||revision!=inkRevision||ticket!=inkRequest||privacy().sensitive)return@recognize
                if(error!=null){finishGlobalInk();root?.notice(error);return@recognize}
                if(words.isEmpty()){finishGlobalInk();root?.notice("未识别到文字，请重新书写");return@recognize}
                inkSpelling=words;inkInput?.preview(words.first())
                globalInkFinish=Runnable {globalInkFinish=null;if(globalInk===canvas&&ticket==inkRequest)completeGlobalInk(canvas)}.also {main.postDelayed(it,700)}
                root?.candidateOnly(words){word->
                    if(globalInk===canvas&&ticket==inkRequest){
                        if(inkInput?.choose(word)?.submitted==true){finishGlobalInk();changed();markCommitted(CommitOrigin.INK);showAssociations()}
                        else root?.notice("编辑器未接收手写候选")
                    }
                }
            }
        }.also {main.postDelayed(it,450)}
    }
    private fun pkg()=currentInputEditorInfo?.packageName.orEmpty()
    private fun cloudSpeechSelected()=prefs.text("speechBackend","local")=="bailian"
    private fun verifiedCloudSpeechConfig():CloudSpeechProbe.Config? {
        val base=SpeechApiPreferences.base(prefs);val model=SpeechApiPreferences.model(prefs);val binding=SpeechApiPreferences.binding(prefs)
        val signature=SpeechApiPreferences.key(prefs)+"\u0000"+base+"\u0000"+model+"\u0000"+binding
        if(signature==cloudSpeechConfigSignature)return cloudSpeechConfig
        cloudSpeechConfigSignature=signature
        cloudSpeechConfig=if(binding.isBlank())null else runCatching {CloudSpeechProbe.Config(base,secrets.get(SpeechApiPreferences.key(prefs)),model).takeIf {CloudSpeechProbe.binding(it)==binding}}.getOrNull()
        return cloudSpeechConfig
    }
    private fun fallbackLocalSpeech(){
        if(cloudSpeechSelected())SpeechApiPreferences.invalidateActive(prefs)
        cloudSpeechConfigSignature="";cloudSpeechConfig=null;speech.prewarm(speechLanguage())
    }
    private fun voiceReady():Boolean {
        if(cloudSpeechSelected()){
            if(verifiedCloudSpeechConfig()!=null){if(privacy().network)return true}
            else fallbackLocalSpeech()
        }
        return ResourcePreparation.speech||SpeechModel.ready
    }
    private fun speechUnavailableMessage()=if(cloudSpeechSelected()&&verifiedCloudSpeechConfig()==null)"云语音配置已变化或未验证，请在设置重新验证；也可切回本地语音"else"离线语音模型未就绪，请在 App 下载完成后使用"
    private fun prewarmSpeech(){if(!privacy().sensitive&&(!cloudSpeechSelected()||!privacy().network||verifiedCloudSpeechConfig()==null))speech.prewarm(speechLanguage())}
    private fun stopSpeech(){speech.stop();cloudSpeech?.stop()}
    private fun closeSpeech(){speechUsesCloud=false;speech.close();cloudSpeech?.close()}
    private fun disposeSpeech(){cancelSpeechExpression();speechExpressionClient.close();speechExpressionReader.close();speech.dispose();cloudSpeech?.dispose();cloudSpeech=null}
    private fun startSpeech(result:(String,Boolean)->Unit,status:(String)->Unit,level:(Float)->Unit,language:String="auto",ended:()->Unit={},holdToTalk:Boolean=false){
        cancelSpeechExpression();speechExpressionFinal="";speechFinalTranscript=null;speechUsesCloud=false
        if(privacy().sensitive||!active||!viewVisible){status("当前输入框不允许语音识别");ended();return}
        if(!cloudSpeechSelected()||!privacy().network){speech.start(result,status,level,language,ended,holdToTalk);return}
        val config=verifiedCloudSpeechConfig()
        val binding=SpeechApiPreferences.binding(prefs)
        if(config==null||binding.isEmpty()||runCatching {CloudSpeechProbe.binding(config)==binding}.getOrDefault(false).not()){
            fallbackLocalSpeech();status("云语音配置已失效，已切回本地识别")
            speech.start(result,status,level,language,ended,holdToTalk);return
        }
        val owner=currentInputConnection;val epoch=gate.epoch
        fun allowed()=active&&viewVisible&&gate.epoch==epoch&&currentInputConnection===owner&&cloudSpeechSelected()&&
            SpeechApiPreferences.binding(prefs)==binding&&SpeechApiPreferences.base(prefs)==config.baseUrl&&privacy().network
        if(!allowed()){status("本次使用本地识别，云语音配置保持不变");speech.start(result,status,level,language,ended,holdToTalk);return}
        val cloud=cloudSpeech?:CloudSpeech(this).also {cloudSpeech=it}
        speechUsesCloud=true
        cloud.start(config,::allowed,result,status,level,language,ended,holdToTalk){message,audio,prior->
            speechUsesCloud=false
            fun localAllowed()=active&&viewVisible&&gate.epoch==epoch&&currentInputConnection===owner&&!privacy().sensitive
            if(!localAllowed()){audio?.fill(0f);ended();return@start}
            if(verifiedCloudSpeechConfig()==null||cloudSpeechSelected()&&privacy().network)fallbackLocalSpeech()else prewarmSpeech()
            root?.refreshAvailability()
            if(audio!=null&&(ResourcePreparation.speech||SpeechModel.ready)){
                speech.recover(audio,prior,language,::localAllowed,result,status,ended)
            }else {
                audio?.fill(0f)
                if(prior.isNotBlank())result(prior,true)
                status("$message · 已切回本地，已保留此前转写；点击开始可重新录音")
                ended()
            }
        }
    }
    private fun speechDisplay(raw:String)=if(!hasLocalDraft()&&speechUsesCloud&&prefs.flag("speechLively")&&prefs.text("speechExpressionEngine","llm")=="bailian")
        cloudSpeech?.displayTranscript(raw,prefs.text("speechExpressionStyle","emoji"))?:raw else raw
    private fun cancelSpeechExpression(){
        speechExpressionRevision++;speechExpressionClient.cancel();speechExpressionReader.cancel();speechExpressionAccepting=false
        if(speechExpressionCancellation!=null&&!writer.hasPendingCompletion){speechExpressionCancellation=null;writer.clearCompletionCancellationAcknowledgements()}
    }
    private fun stopVoiceAssistant(){cancelSpeechExpression();cancelWork();voicePanel?.idle("已停止，已保留已有文字")}
    private fun addSpeechExpression(raw:String,voice:VoicePanel?=voicePanel){
        if(!prefs.flag("speechLively")||hasLocalDraft()||raw.isBlank()||speechExpressionFinal==raw)return
        if(root?.panel=="voice"&&voice!=null)voicePanel=voice
        speechExpressionFinal=raw
        if(prefs.text("speechExpressionEngine","llm")=="bailian"){
            if(!speechUsesCloud)voice?.status("百炼原生表情当前不可用，已保留原文")
            return
        }
        if(!privacy().network||aiConfig().key.isBlank()){voice?.status("未获联网授权或未配置模型，已保留语音原文");return}
        if(TextSafety.looksSecret(raw)){voice?.status("本次语音不适合发送，已保留原文");return}
        val source=SpeechExpressionPolish.boundedSource(raw,AiContracts.MAX_RESULT_CHARS-1024)
        if(source.isBlank()){voice?.status("本次语音较长，已保留原文");return}
        val revision=++speechExpressionRevision;val session=gate.stamp();var stamp:SessionStamp?=null;val owner=currentInputConnection
        val style=prefs.text("speechExpressionStyle","emoji")
        fun valid()=active&&viewVisible&&revision==speechExpressionRevision&&gate.sameEditor(session)&&(stamp?.let(gate::accepts)?:true)&&currentInputConnection===owner&&privacy().network&&prefs.flag("speechLively")&&prefs.text("speechExpressionEngine","llm")=="llm"&&prefs.text("speechExpressionStyle","emoji")==style
        fun finish(message:String){speechExpressionAccepting=false;if(speechExpressionCancellation!=null&&!writer.hasPendingCompletion){speechExpressionCancellation=null;writer.clearCompletionCancellationAcknowledgements()};if(root?.panel=="voice")voice?.idle(message)else root?.notice(message)}
        voice?.assistantWork("正在添加语气表情…")
        speechExpressionReader.read(owner,writer.composing){capture->
            if(!valid())return@read
            if(capture==null||!capture.context.before.endsWith(TextSafety.tailCodePoints(source,EditorContext.BEFORE_POINTS))){finish("原文或位置已变化，已保留语音原文");return@read}
            stamp=gate.stamp()
            speechExpressionClient.requestWork(aiConfig(),CompletionClient.Work("",source,CompletionClient.Task.PROOFREAD,
                maxTokens=16384,thinking="disabled",maxChars=AiContracts.MAX_RESULT_CHARS,instruction=SpeechExpressionPolish.instruction(style))){event->
                if(!valid()){if(revision==speechExpressionRevision&&gate.sameEditor(session)&&currentInputConnection===owner)finish("原文或位置已变化，已保留语音原文");return@requestWork}
                when(event){
                    is CompletionClient.Event.Error->finish("${event.message} · 已保留语音原文")
                    is CompletionClient.Event.Text->if(event.done){
                        val decorated=SpeechExpressionPolish.decorate(source,event.text,style)
                        if(decorated==null){finish("模型改动了原词语，已保留语音原文");return@requestWork}
                        if(decorated==source){finish("语音已完成，保留原文更合适");return@requestWork}
                        speechExpressionReader.read(owner,writer.composing){current->
                            if(!valid())return@read
                            if(!sameAiContext(capture,current)){finish("原文或位置已变化，未添加表情");return@read}
                            speechExpressionAccepting=true
                            val cancellation=writer.beginCompletionCancellationAcknowledgements();speechExpressionCancellation=cancellation
                            writer.replaceTailContextual(source,decorated,capture.context,::valid){accepted->
                                speechExpressionAccepting=false
                                if(speechExpressionCancellation==cancellation){speechExpressionCancellation=null;writer.clearCompletionCancellationAcknowledgements()}
                                if(revision!=speechExpressionRevision||!gate.sameEditor(session)||currentInputConnection!==owner)return@replaceTailContextual
                                finish(if(accepted)"语音表情已添加，点击开始录音"else"编辑器未确认添加，已保留语音原文")
                            }
                        }
                    }
                }
            }
        }
    }
    private fun recordVoiceReadiness(source:String){
        val restricted=privacy().sensitive
        VoiceReadinessLog.changed(this,source,VoiceReadinessLog.State(voiceReady()&&!restricted,SpeechModel.ready,
            ResourcePreparation.speech,restricted,pkg()==packageName,currentInputEditorInfo?.privateImeOptions==NativeDemoScope.EDITOR_OPTIONS,ResourcePreparation.phase))
    }
    private fun featureAvailable(id:String):Boolean=when(id){
        "undo"->active&&!privacy().sensitive&&writer.editHistoryState.undo
        "redo"->active&&!privacy().sensitive&&writer.editHistoryState.redo
        "voice"->(voiceReady()&&!privacy().sensitive).also {recordVoiceReadiness("button")}
        "ink","ink_half","ink_full"->ResourcePreparation.inkJson().optBoolean(if(mode==InputMode.EN26)"en-US"else"zh-Hans")&&!privacy().sensitive
        else->true
    }
    private fun privacy()=PrivacyPolicy.evaluate(currentInputEditorInfo?.inputType?:0,currentInputEditorInfo?.imeOptions?:0,
        prefs.flag("private") || prefs.excluded(pkg()) || (pkg()==packageName&&currentInputEditorInfo?.privateImeOptions==NativeDemoScope.EDITOR_OPTIONS),prefs.flag("aiConsent"),prefs.allowed(pkg()))
        .let {if(hardwarePreviewTarget())it.copy(network=false,learn=false)else it}
    private fun personalLearning()=!hasLocalDraft() && privacy().learn && prefs.flag("learning",true)
    private fun recordVocabularyWord(word:String,source:String="local"){
        val allowed=personalLearning();if(!allowed)return
        val reset=prefs.number("resetLearning",0)
        localWorker.execute {if(reset==prefs.number("resetLearning",0)&&!prefs.flag("private")&&prefs.flag("learning",true))
            runCatching {VocabularyReviewStore(this).recordConfirmed(word,source,true)}}
    }
    private fun offerVocabularyReview(){
        if(serviceDestroyed||!active||!viewVisible||!prefs.flag("vocabularyReviewReminder",true)||!personalLearning()||frame.raw.isNotEmpty()||en.isNotEmpty()||hasLocalDraft()||root?.panel?.isNotEmpty()==true)return
        val editor=gate.stamp();val ui=root?:return
        localWorker.execute {
            val store=VocabularyReviewStore(this)
            val due=runCatching {store.due()}.getOrDefault(false)
            if(due)main.post {
                if(serviceDestroyed||!active||!viewVisible||root!==ui||!gate.accepts(editor)||!personalLearning()||frame.raw.isNotEmpty()||en.isNotEmpty())return@post
                vocabularyReminder.show(ui,{
                    localWorker.execute {runCatching {store.snooze()}}
                    cancelAsync();startActivity(Intent(this,MainActivity::class.java).putExtra("page","vocabulary").putExtra("vocabularyTab","review")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                },{localWorker.execute {runCatching {store.snooze()}}})
            }
        }
    }
    private fun learnConstructedWord(word:String,spelling:String){
        val allowed=personalLearning();if(!allowed)return
        val reset=prefs.number("resetLearning",0)
        localWorker.execute {
            if(reset!=prefs.number("resetLearning",0)||prefs.flag("private")||!prefs.flag("learning",true))return@execute
            runCatching {personalLexicon.warmUp();val fresh=!personalLexicon.contains(word,"zh")
                if(personalLexicon.learnConstructed(word,spelling,true,true)&&fresh)VocabularyReviewStore(this).recordAdded(listOf(word),"learned",true)}
        }
    }
    private fun recordPersonalUse(id:String,word:String){
        val allowed=personalLearning();if(!allowed)return
        aiWords.learn(word,true,true);rememberExpression(word);local.learnEnglish(word)
        recordVocabularyWord(word,"custom")
        val reset=prefs.number("resetLearning",0)
        localWorker.execute {if(reset==prefs.number("resetLearning",0)&&!prefs.flag("private")&&prefs.flag("learning",true))runCatching {personalLexicon.recordUse(id,true)}}
    }
    private fun rememberChoice(word:String,association:String?=null){
        val learn=personalLearning()
        if(association==null)aiWords.learn(word,true,learn)else aiWords.learnAssociation(association,word,true,learn)
        if(learn){rememberExpression(word);local.learnEnglish(word);recordVocabularyWord(word,if(association==null)"local"else"association")}
    }
    private fun rememberAiWord(exposure:AiWordHistory.Exposure?,word:String,rawSpelling:String?=null){
        if(aiWords.accept(exposure,word,true,personalLearning())){
            recordVocabularyWord(word,"ai")
            AiWordHistory.canonicalWord(word)?.let {local.learnEnglish(it);rememberExpression(it)}
            val rule=rawSpelling?.let {readings?.singleKeyRepairRule(it,word)}
            if(rule!=null&&correctionMemory.record(listOf(rule),personalLearning()))
                engine.updateCorrectionWeights(gate.stamp(),correctionMemory.nativeWeights(true))
        }
    }
    private fun chinese()=mode==InputMode.ZH26 || mode==InputMode.ZH9
    private fun beginEngine() {
        writer.trackCommitAcknowledgements(chinese()&&!privacy().sensitive)
        val request=++engineStartRequest
        engineAvailable=false;engineStarting=null;nativePending=0
        if(!chinese()){engine.finish();return}
        val s=gate.stamp();val reset=prefs.number("resetLearning",0)!=prefs.number("appliedLearningReset",0)
        engineStarting=s
        nativePending++
        engine.start(s,mode,personalLearning(),reset){result ->
            if(request!=engineStartRequest||!gate.sameEditor(s)||!active)return@start
            engineStarting=null
            nativePending=(nativePending-1).coerceAtLeast(0)
            result.onSuccess {engineAvailable=true;lastEngineError="";if(reset)prefs.put("appliedLearningReset",prefs.number("resetLearning",0));applyFrame(it,s);seedHardwarePreview()}
                .onFailure {engineAvailable=false;nativePending=0;lastEngineError="中文词库尚未就绪，请在蓝心 App 完成资源下载；现在可先使用英文。";root?.notice(lastEngineError)}
        }
    }
    private var grammarReloading=false
    private fun reloadGrammarIfIdle(){
        if(grammarReloading||!active||!chinese()||!engineAvailable||nativePending!=0||frame.raw.isNotEmpty()||en.isNotEmpty()||
            globalInk!=null||holdVoice!=null||hasLocalDraft()||root?.panel in setOf("ink","voice")||!ResourcePreparation.grammar||!engine.resourcesNeedReload())return
        grammarReloading=true
        engine.reloadResources {result->
            grammarReloading=false
            if(!serviceDestroyed&&active&&chinese()&&frame.raw.isEmpty()){
                if(result.isSuccess){engineAvailable=false;beginEngine()}
                else root?.notice("语法资源重载失败，已保留基础词库")
            }
        }
    }
    private fun restartInputState(){cancelAsync();writer.finish();writer.forgetCommitAcknowledgements();en="";frame=EngineFrame();gate.newSession();beginEngine();root?.keyboard(mode,shift,enterLabel());root?.frame(frame)}
    private fun changed():SessionStamp {cancelSupplementalMenu();vocabularyReminder.dismiss();cancelSpeechExpression();horizontalRequest++;horizontalLoading=false;candidateLoading=false;horizontalWaiters.clear();auxiliary.cancel();aiDismissedAnchor=null;aiDismissedContext=null;inlineAnchor=null;predictionEligibility.clear();root?.clearAiCandidate();cancelAi();cancelWork();if(captureEditor!=null)cancelCapture();return gate.edit()}
    private fun command(op:Int,value:Int=0,after:((EngineFrame)->Unit)?=null) {
        if(!canOrderNativeInput()){root?.notice(lastEngineError.ifEmpty {"中文引擎未就绪"});return}
        // Only an explicit whole candidate selection is spelling-specific evidence.
        // Flush/raw Enter and partial character selection must not teach a new mapping.
        val spellingChoice=if((op==2||op==11||op==1&&value==0x20)&&mode==InputMode.ZH26&&personalLearning()&&nativePending==0&&!selectedPhrase.pending&&
            AiSpelling.evidence(frame)?.confirmedPrefix.isNullOrEmpty()){
            val chosen=when(op){
                2->frame.candidates.firstOrNull {it.source==CandidateSource.NATIVE&&it.index==value}
                11->(if(hardwareActive)hardwareFrame else if(root?.panel=="candidates")expandedFrame else frame)?.candidates?.firstOrNull {it.source==CandidateSource.NATIVE&&it.index==value}
                1->if(value==0x20)frame.candidates.firstOrNull {it.source==CandidateSource.NATIVE&&it.index==0}else null
                else->null
            }
            chosen?.takeIf {frame.raw.isNotEmpty()&&it.consumedRaw==frame.raw.length}
                ?.let {SpellingChoiceIntent(frame.raw,it.text,prefs.number("resetLearning",0))}
        }else null
        val selectingNative=when(op){
            2,3,11->true
            1->value==0x20
            12->value==0x20||value in '1'.code..'9'.code
            else->false
        }&&chinese()&&personalLearning()
        val correction=if(mode==InputMode.ZH26&&personalLearning()&&nativePending==0){
            val chosen=when(op){
                2->frame.candidates.firstOrNull {it.source==CandidateSource.NATIVE&&it.index==value}
                11->(if(hardwareActive)hardwareFrame else if(root?.panel=="candidates")expandedFrame else frame)?.candidates?.firstOrNull {it.source==CandidateSource.NATIVE&&it.index==value}
                3->frame.candidates.firstOrNull {it.source==CandidateSource.NATIVE&&it.index==0}
                1->if(value==0x20)frame.candidates.firstOrNull {it.source==CandidateSource.NATIVE&&it.index==0}else null
                else->null
            }
            chosen?.let {CorrectionEvidence.intent(frame,it)}
        }else null
        val s=changed();nativePending++
        if(spellingChoice!=null){if(spellingChoiceIntents.size>=64)spellingChoiceIntents.remove(spellingChoiceIntents.keys.first());spellingChoiceIntents[s]=spellingChoice}
        if(selectingNative){if(selectionRequests.size>=64)selectionRequests.remove(selectionRequests.first());selectionRequests.add(s)}
        lastSpellingInputAt=SystemClock.uptimeMillis()
        pendingPreedit.enqueue(s,op,value,frame);showPendingPreedit()
        // Use the already projected raw input; do not wait for Rime to finish
        // before starting the separate, latest-only supplemental worker.
        if(eagerPreedit())pendingPreedit.preview()?.raw?.takeIf {it.isNotEmpty()}?.let {startSupplementalMenu(it,s)}
        if(correction!=null){if(correctionIntents.size>=32)correctionIntents.remove(correctionIntents.keys.first());correctionIntents[s]=correction}
        val receive:(Result<EngineFrame>)->Unit=receive@{result ->
            if(!active || !gate.sameEditor(s))return@receive
            nativePending=(nativePending-1).coerceAtLeast(0)
            result.onSuccess {f -> applyFrame(f,s);after?.invoke(f)}.onFailure {selectionRequests.remove(s);spellingChoiceIntents.remove(s);selectedPhrase.clear();selectedTail=null;root?.notice("本地引擎错误，请切换布局重新载入")}
        }
        if(eagerPreedit()&&op==1&&value in 'a'.code..'z'.code&&after==null)engine.commandTyping(s,value,physicalDispatch,receive)
        else if(op==1&&value in 'a'.code..'z'.code)engine.commandFromKeyboard(s,op,value,physicalDispatch,receive)
        else engine.command(s,op,value,receive)
    }
    private fun literalUmlautOnly(value:EngineFrame)=PreeditMapping.hasInvalidUmlautInput(value.raw)&&
        value.candidates.none {it.source==CandidateSource.NATIVE&&PreeditMapping.allowsChineseCandidate(value.raw,it)}
    private fun applyFrame(value:EngineFrame,stamp:SessionStamp) {
        pendingPreedit.acknowledge(stamp,value)
        if(value.displayDeferred)return // source ACK only; no invented menu/preedit/learning event
        val decision=privacy()
        writer.trackCommitAcknowledgements(chinese()&&!decision.sensitive)
        // Commits from older revisions in the SAME ordered native session must not be discarded.
        val intent=correctionIntents.remove(stamp)
        val requestedChoice=selectionRequests.remove(stamp)
        val spellingChoice=spellingChoiceIntents.remove(stamp)
        val learnPhrase=(requestedChoice||selectedPhrase.pending)&&chinese()&&personalLearning()
        val nativeChoice=requestedChoice&&learnPhrase
        if(!learnPhrase){selectedPhrase.clear();selectedTail=null}
        val learn=mode==InputMode.ZH26&&personalLearning()
        val rules=if(learn)correctionSession.advance(stamp.epoch,intent,value)else {correctionSession.clear();emptyList()}
        if(value.commit.isNotEmpty()){
            val reuse=personalLearning()&&aiWords.contains(value.commit)
            if(rules.isEmpty()&&!reuse&&!nativeChoice&&!selectedPhrase.pending)writer.commit(value.commit)
            else {
                val accepted=writer.commitObserved(value.commit)
                if(spellingChoice!=null&&value.raw.isEmpty()&&value.commit==spellingChoice.text&&
                    spellingChoice.reset==prefs.number("resetLearning",0))
                    aiWords.learnSpellingChoice(spellingChoice.raw,value.commit,accepted.verified,personalLearning())
                if(accepted.verified&&personalLearning()&&correctionMemory.record(rules,true))
                    engine.updateCorrectionWeights(gate.stamp(),correctionMemory.nativeWeights(true))
                val step=selectedPhrase.advance(stamp.epoch,frame.raw,value,nativeChoice,accepted.verified,learnPhrase,intent?.correctedSpelling)
                var completeWord=false
                if(step!=null){
                    val tail=writer.confirmedWordTail(step.text,if(step.continued)selectedTail else null,value.commit.length)
                    if(tail==null){selectedPhrase.clear();selectedTail=null}
                    else if(step.complete){selectedTail=null;rememberChoice(step.text);learnConstructedWord(step.text,step.spelling);completeWord=true}else selectedTail=tail
                }else if(!selectedPhrase.pending)selectedTail=null
                // A full native choice is already recorded by the completed-phrase path.
                // Do not count it again merely because the same word was remembered before.
                if(accepted.verified&&!completeWord){
                    if(nativeChoice){
                        val personal=personalLexicon.suggest(frame.raw,"zh").firstOrNull {it.word==value.commit}
                        if(personal!=null)recordPersonalUse(personal.id,value.commit)else rememberChoice(value.commit)
                    }else {
                        if(reuse)aiWords.reuse(value.commit,personalLearning())else if(rules.isNotEmpty())rememberChoice(value.commit)
                        if(rules.isEmpty()||reuse)recordVocabularyWord(value.commit,"rime")
                    }
                }
            }
        }else {selectedPhrase.advance(stamp.epoch,frame.raw,value,nativeChoice,false,learnPhrase);if(!selectedPhrase.pending)selectedTail=null}
        // Chinese preedit belongs to the transparent ghost, not to the host editor.
        val invalidUmlaut=mode==InputMode.ZH26&&PreeditMapping.hasInvalidUmlautInput(value.raw)
        val native=if(invalidUmlaut)value.candidates.filter {PreeditMapping.allowsChineseCandidate(value.raw,it)}else value.candidates
        val immediate=if(decision.sensitive&&native.isEmpty()&&value.raw.isNotEmpty())listOf(Candidate(value.raw,"原文",-1,CandidateSource.RAW))else native
        val acknowledgedNativeDisplay=nativeCommitAcknowledged&&nativePending==0&&gate.sameEditor(stamp)
        val displayStamp=if(acknowledgedNativeDisplay){
            nativeCommitAcknowledged=false;gate.stamp()
        }else stamp
        val supplement=supplementalMenu?.takeIf {it.stamp==displayStamp&&it.raw==value.raw&&it.items!=null&&supplementalCurrent(it)}
        val candidates=if(supplement==null)immediate else mergeSupplementalCandidates(immediate,supplement.items!!,supplement.weights,value.raw.length)
        publishFrame(value.copy(candidates=candidates,preedit=if(invalidUmlaut&&native.isEmpty())value.raw else value.preedit),displayStamp,
            holdCandidates=value.commit.isNotEmpty()&&value.raw.isEmpty()&&!decision.sensitive)
        if(supplement!=null)supplement.delivered=true
        if(acknowledgedNativeDisplay)rebindAcknowledgedNativeBoard(displayStamp)
        if(gate.accepts(displayStamp)){
            if(value.raw.isNotBlank()&&!decision.sensitive)requestAuxiliary(frame,displayStamp)
            offerWake()
            if(value.commit.isNotEmpty()&&value.raw.isEmpty()){markCommitted();showAssociations()}
            scheduleAi()
        }else if(nativePending==0){
            if(value.commit.isNotEmpty()&&value.raw.isEmpty()){clearAssociations();root?.frame(frame)}
            scheduleAi()
        }
        renderDraft()
        if(value.raw.isEmpty()&&nativePending==0)main.post(::reloadGrammarIfIdle)
    }
    private fun requestAuxiliary(value:EngineFrame,stamp:SessionStamp){
        if(!active||!viewVisible||voiceOwnsEditor()||inkOwnsEditor()||!gate.accepts(stamp)||value.raw.isBlank()||privacy().sensitive)return
        if(hardwareActive&&hardwareNavigated)return
        if(screenSupplementalMenu()){
            val menu=startSupplementalMenu(value.raw,stamp)?:return
            menu.nativeVersion=frame.candidateVersion
            deliverSupplementalMenuWhenIdle(menu)
            return
        }
        val lookupMode=mode;val learn=personalLearning();val version=frame.candidateVersion
        val words=english;val icons=emojis;val pinyin=readings
        val learningReset=prefs.number("resetLearning",0)
        val expressions=if(learn&&prefs.number("paletteLearningReset",0)==learningReset)prefs.text("expressionUsage")else ""
        val personal=if(learn&&lookupMode==InputMode.EN26)personalLexicon.suggest(value.raw,"en")else emptyList()
        // Capture all editor-dependent decisions and engine references before leaving main.
        auxiliary.submitCancellable({obsolete->
            val deadline=android.os.SystemClock.uptimeMillis()+500
            val cancelled={obsolete()||android.os.SystemClock.uptimeMillis()>=deadline}
            if(cancelled())return@submitCancellable emptyList<Candidate>()
            val weights=CandidateWeights.merge(aiWords.weights(learn),PaletteUsage(expressions).weights())
            if(lookupMode==InputMode.EN26){
                val suggestions=words.suggest(value.raw,if(learn)local.englishCounts()else emptyMap())
                val remembered=aiWords.english(value.raw,learn)
                val englishItems=(suggestions.take(1)+remembered+suggestions.drop(1)).distinct().take(6).map {text->
                    Candidate(text,source=if(text==value.raw)CandidateSource.RAW else if(text in remembered)CandidateSource.MEMORY else CandidateSource.ENGLISH)
                }
                val items=(personal.map {Candidate(it.word,if(personalLexicon.sourceOf(it.id) in setOf("learned","ai"))"个人学习"else"个人词库",source=CandidateSource.MEMORY)}+englishItems+icons.search(value.raw,4,weights).map {Candidate(it,source=CandidateSource.EMOJI)})
                CandidateWeights.rank(items.distinctBy {it.text},weights,1).mapIndexed {index,candidate->candidate.copy(index=index)}
            }else mixedCandidates(value,lookupMode,learn,words,icons,pinyin,weights,cancelled)
        }){result->
            if(!active||!viewVisible||voiceOwnsEditor()||inkOwnsEditor()||!gate.accepts(stamp)||mode!=lookupMode||privacy().sensitive||personalLearning()!=learn||prefs.number("resetLearning",0)!=learningReset||frame.candidateVersion!=version||frame.raw!=value.raw)return@submitCancellable
            result.onSuccess {publishAuxiliaryResult(value.copy(candidates=it),stamp)}
        }
    }
    private fun publishAuxiliaryResult(value:EngineFrame,stamp:SessionStamp){
        if(voiceOwnsEditor()||inkOwnsEditor())return
        val expanded=expandedSnapshot
        val refreshExpanded=mode==InputMode.EN26 && root?.panel=="candidates" && expanded?.mode==InputMode.EN26 &&
            expanded.stamp==stamp && expanded.raw==value.raw
        publishFrame(value,stamp)
        // Chinese expanded pages are native iterators; auxiliary results must never replace them.
        if(refreshExpanded)publishCandidateBoard(frame,stamp)
        refreshRightAi()
    }
    /** Runs only on the auxiliary worker; no editor or UI state is read here. */
    private fun mixedCandidates(value:EngineFrame,lookupMode:InputMode,learn:Boolean,wordsEngine:EnglishEngine,icons:EmojiLexicon,pinyin:PinyinReadingValidator?,weights:Map<String,Double> = emptyMap(),cancelled:()->Boolean={false}):List<Candidate>{
        val native=value.candidates.filter {it.source==CandidateSource.NATIVE}
        val extras=lookupSupplementalCandidates(value.raw,lookupMode,learn,wordsEngine,icons,pinyin,weights,cancelled)
        return if(cancelled())native else mergeSupplementalCandidates(native,extras,weights,value.raw.length)
    }
    private fun lookupSupplementalCandidates(raw:String,lookupMode:InputMode,learn:Boolean,wordsEngine:EnglishEngine,icons:EmojiLexicon,pinyin:PinyinReadingValidator?,weights:Map<String,Double>,cancelled:()->Boolean):List<Candidate>{
        if(cancelled())return emptyList()
        val query=raw.replace("'","")
        val words=if(lookupMode==InputMode.ZH26&&query.length>=3)listOfNotNull(wordsEngine.exact(query))
            .map {Candidate(it,"English",source=CandidateSource.ENGLISH)}else emptyList()
        val emoji=icons.search(query,1,weights).map {Candidate(it,"Emoji",source=CandidateSource.EMOJI)}
        val remembered=if(lookupMode==InputMode.ZH26)aiWords.pinyinMatches(raw,pinyin,learn,cancelled)
            .map {Candidate(it.word,"记忆",source=CandidateSource.MEMORY,exactMatch=it.exact)}else emptyList()
        if(cancelled())return emptyList()
        val imported=if(lookupMode==InputMode.ZH26)externalLexicon.suggest(raw,"zh",learn,6)
            .map {Candidate(it.word,"外部词库：${it.sourceName}",source=CandidateSource.MEMORY,exactMatch=LocalLexiconIndex.matchesWholeCode(raw,it.code))}else emptyList()
        return (remembered+imported+words+emoji)
            .mapIndexed {index,candidate->candidate.copy(index=-1-index)}
    }
    private fun mergeSupplementalCandidates(native:List<Candidate>,extras:List<Candidate>,weights:Map<String,Double>,rawLength:Int):List<Candidate> =
        CandidateWeights.rankLocal(CandidateWeights.mergeRecall(native.take(2)+extras+native.drop(2),rawLength),weights,rawLength=rawLength)
    private fun screenSupplementalMenu()=chinese()&&!hardwareActive&&nativeDemo==null&&root?.panel==""
    private fun supplementalCurrent(menu:SupplementalMenu)=supplementalMenu===menu&&active&&viewVisible&&screenSupplementalMenu()&&
        !voiceOwnsEditor()&&!inkOwnsEditor()&&gate.accepts(menu.stamp)&&mode==menu.mode&&!privacy().sensitive&&
        personalLearning()==menu.learn&&prefs.number("resetLearning",0)==menu.reset
    private fun startSupplementalMenu(raw:String,stamp:SessionStamp):SupplementalMenu? {
        if(raw.isBlank()||!active||!viewVisible||!screenSupplementalMenu()||voiceOwnsEditor()||inkOwnsEditor()||!gate.accepts(stamp)||privacy().sensitive)return null
        val learn=personalLearning();val reset=prefs.number("resetLearning",0)
        supplementalMenu?.takeIf {it.raw==raw&&it.stamp==stamp&&it.mode==mode&&it.learn==learn&&it.reset==reset&&
            (it.delivered||it.touched||it.words===english&&it.icons===emojis&&it.readings===readings)}?.let {return it}
        cancelSupplementalMenu()
        val menu=SupplementalMenu(raw,stamp,mode,learn,reset,english,emojis,readings);supplementalMenu=menu
        // Once the user touches or scrolls the menu, preserve that selection surface.
        root?.onCandidateInteraction=::protectCandidateInteraction
        val expressions=if(learn&&prefs.number("paletteLearningReset",0)==reset)prefs.text("expressionUsage")else ""
        auxiliary.submitCancellable({obsolete->
            val deadline=SystemClock.uptimeMillis()+500
            val cancelled={obsolete()||SystemClock.uptimeMillis()>=deadline}
            val weights=CandidateWeights.merge(aiWords.weights(learn),PaletteUsage(expressions).weights())
            lookupSupplementalCandidates(raw,menu.mode,learn,menu.words,menu.icons,menu.readings,weights,cancelled) to weights
        }){result->
            if(!supplementalCurrent(menu))return@submitCancellable
            result.onSuccess {(items,weights)->menu.items=items;menu.weights=weights;deliverSupplementalMenuWhenIdle(menu)}
        }
        return menu
    }
    private fun deliverSupplementalMenuWhenIdle(menu:SupplementalMenu){
        if(!supplementalCurrent(menu)||menu.delivered||menu.touched||menu.items==null||menu.nativeVersion==null)return
        if(frame.raw!=menu.raw||frame.candidateVersion!=menu.nativeVersion)return
        supplementalDelivery?.let(main::removeCallbacks);supplementalDelivery=null
        val remaining=(lastSpellingInputAt+supplementalQuietMillis-SystemClock.uptimeMillis()).coerceAtLeast(0)
        if(remaining>0){supplementalDelivery=Runnable {supplementalDelivery=null;deliverSupplementalMenuWhenIdle(menu)}.also {main.postDelayed(it,remaining)};return}
        menu.delivered=true
        val merged=mergeSupplementalCandidates(frame.candidates.filter {it.source==CandidateSource.NATIVE},menu.items!!,menu.weights,menu.raw.length)
        // Skip identical results without invalidating a held candidate binding.
        val ranked=rankLearnedChoices(merged,menu.raw)
        if(ranked==frame.candidates)return
        publishRankedFrame(frame.copy(candidates=ranked),menu.stamp);refreshRightAi()
    }
    private fun updateEnglish(){
        writer.compose(en)
        val stamp=gate.stamp()
        publishFrame(EngineFrame(raw=en,preedit="",preview=en,candidates=if(en.isBlank()||privacy().sensitive)emptyList()else listOf(Candidate(en,source=CandidateSource.RAW))),stamp)
        requestAuxiliary(frame,stamp);scheduleAi();renderDraft()
    }
    private fun commitEnglish(text:String=en){if(text.isNotEmpty()){val accepted=writer.commitObserved(text);if(accepted.verified)rememberChoice(text)};en="";frame=EngineFrame();root?.frame(frame);if(text.isNotEmpty())markCommitted()}
    private fun flushThen(callback:(String)->Unit) {
        if(chinese()) {
            if(!canOrderNativeInput()){if(frame.raw.isEmpty()&&nativePending==0)callback("")else root?.notice(lastEngineError.ifEmpty {"中文引擎尚未就绪"});return}
            command(if(literalUmlautOnly(frame))7 else 3){callback(it.commit)}
        }else {changed();val text=en;commitEnglish();callback(text)}
    }
    private fun flushForAi(callback:()->Unit){
        val current=gate.stamp();val expected=current.copy(revision=current.revision+1)
        flushThen {if(active&&viewVisible&&gate.accepts(expected))callback()}
    }
    private fun insert(text:String,accepted:()->Unit={}){if(text.isEmpty())return;flushThen {
        if(writer.commitChecked(text))accepted()else root?.notice("编辑器未完整接收内容，请检查输入框")
        markCommitted(CommitOrigin.TOOL);scheduleAi()
    }}
    private fun setMode(new:InputMode){
        lastInputWasInk=false
        if(chinese() && !canOrderNativeInput()){setModeWithoutEngine(new);return}
        flushThen {
        cancelAsync(keepDraft=hasLocalDraft());gate.newSession();mode=new;en="";frame=EngineFrame()
        if(new in listOf(InputMode.ZH26,InputMode.ZH9,InputMode.EN26)){previous=new;prefs.mode=new}
        beginEngine();root?.keyboard(mode,shift,enterLabel());root?.frame(frame);prewarmModels()
    }}
    private fun setModeWithoutEngine(new:InputMode){ // Recovery path when native initialization failed.
        writer.finish();gate.newSession();mode=new;frame=EngineFrame();en="";previous=new;prefs.mode=new;beginEngine();root?.keyboard(mode,shift,enterLabel());prewarmModels()
    }
    private fun enterLabel():String=if(hasLocalDraft()||chinese())"↵"else when((currentInputEditorInfo?.imeOptions?:0) and EditorInfo.IME_MASK_ACTION){
        EditorInfo.IME_ACTION_SEARCH->"搜索";EditorInfo.IME_ACTION_SEND->"发送";EditorInfo.IME_ACTION_GO->"前往";EditorInfo.IME_ACTION_NEXT->"下一项";EditorInfo.IME_ACTION_DONE->"完成";else->"↵"
    }
    private fun cancelInline(){
        // Invalidating the choice must not forget the exact ACKs of an already
        // dispatched removal: a queued real key still waits for that cleanup.
        if(!writer.hasPendingCompletion){inlineCancellationGeneration=null;writer.clearCompletionCancellationAcknowledgements()}
        inlineGeneration++;inlineContextReader.cancel();inlineContextCapture=null;inlineTask?.let(main::removeCallbacks);inlineTask=null;inlineCompletion.cancel();inlineText="";inlineQuery=null;inlineExposure=null;refreshRightAi()
    }
    private fun cancelAi(clearInline:Boolean=true)=cancelAi(clearInline,null)
    private fun cancelAi(clearInline:Boolean,afterPreviewCancellation:((Boolean)->Unit)?){
        val clearGhost=aiGhostShown||writer.hasPendingCompletion
        aiGeneration++;aiContextReader.cancel();aiContextCapture=null
        root?.completionPreview("");root?.setGhostAvailable(false);aiProofreading=false;aiConfirmedPrefix="";aiTask?.let(main::removeCallbacks);aiTask=null;completion.cancel();aiText="";aiReady=false;aiQuery=null;aiExposure=null;root?.clearAi()
        if(clearInline)cancelInline()
        if(clearGhost)writer.cancelCompletionPreview {cleared->
            aiGhostShown=writer.hasGhost
            root?.setGhostAvailable(aiGhostShown&&!writer.hasPendingCompletion)
            if(!cleared&&active&&viewVisible)root?.notice("编辑器已变更或拒绝撤销，请检查预览文字")
            replayCompletionActions()
            afterPreviewCancellation?.invoke(cleared)
        }else afterPreviewCancellation?.invoke(!writer.hasGhost)
    }
    private fun deferCompletionAction(request:String){
        deferredCompletionActions.addLast(DeferredCompletionAction(request,currentInputConnection,gate.epoch))
        cancelAi()
    }
    private fun replayCompletionActions(){
        if(writer.hasPendingCompletion||completionReplayPosted||deferredCompletionActions.isEmpty())return
        completionReplayPosted=true
        main.post {
            completionReplayPosted=false
            val replayEpoch=gate.epoch
            while(!writer.hasPendingCompletion&&deferredCompletionActions.isNotEmpty()){
                val action=deferredCompletionActions.removeFirst()
                if(active&&viewVisible&&replayEpoch==action.epoch&&currentInputConnection===action.owner)act(action.request)
            }
        }
    }
    private fun cancelAsync(keepDraft:Boolean=false)=cancelAsyncWork(keepDraft,false)
    private fun cancelAsyncWork(keepDraft:Boolean,keepNative:Boolean){
        cancelSupplementalMenu()
        stopAgentRuns();optionPending=false;optionRequest++;vocabularyReminder.dismiss();cancelSpeechExpression()
        if(!keepNative){pendingPreedit.clear();correctionIntents.clear();correctionSession.clear();selectionRequests.clear();spellingChoiceIntents.clear();selectedPhrase.clear();selectedTail=null}
        horizontalRequest++;horizontalLoading=false;candidateLoading=false;horizontalWaiters.clear();resetHardwareCandidates();nativeCommitAcknowledged=false;cancelGestureState();auxiliary.cancel()
        candidateSnapshot=null;expandedSnapshot=null;expandedFrame=null;clipboardRequest++;clipboardSelecting=false;clipboardSelected.clear()
        clearAssociations();predictionEligibility.clear();inlineAnchor=null;root?.clearAiCandidate();inkSpelling=emptyList();cancelAi();cancelWork()
        if(captureResumed||(captureEditor!=null&&captureToken==null))cancelCapture()
        if(assistantDraft!=null&&!keepDraft)closeDraft(false)
        if(phraseDraft!=null&&!keepDraft)closePhraseDraft(false)
        speechRevision++;closeSpeech();cancelInkRequest();inkRevision++;inkCanvas?.clearSilently();inkCanvas=null;inkInput=null
    }
    private fun aiContext()=TextSafety.tailCodePoints(writer.context(160),80)
    private fun markCommitted(origin:CommitOrigin=CommitOrigin.KEYBOARD){
        val context=aiContext()
        predictionEligibility.onCommit(origin,context,!hasLocalDraft()&&!privacy().sensitive)
        val eligible=predictionEligibility.matches(context)
        inlineAnchor=if(eligible)context else null
        if(eligible)scheduleAi()else {cancelInline();clearAssociations();root?.frame(frame)}
    }
    private fun refreshRightAi(){
        val ui=root?:return
        val local=frame.candidates.map {it.text}+associationItems+inkSpelling
        val spell=if(aiProofreading&&aiReady)aiText else ""
        if(hardwareActive){
            ui.clearAi()
            if(wakeRule()==null){
                if(frame.raw.isNotEmpty()&&spell.isNotEmpty()&&AiSuggestionRules.distinct(listOf(spell),local).isNotEmpty()){
                    ui.setAiCandidate(spell){act("accept_spelling")};aiWords.shown(aiExposure,active&&viewVisible&&personalLearning())
                }else ui.clearAiCandidate()
            }
            return
        }
        if(spell.isNotEmpty()&&AiSuggestionRules.distinct(listOf(spell),local).isNotEmpty()){
            ui.aiText(spell,true,"spell");aiWords.shown(aiExposure,active&&viewVisible&&personalLearning())
        }
        else if(!aiProofreading&&frame.raw.isEmpty()&&inkSpelling.isEmpty()&&inlineText.isNotEmpty()&&inlineAnchor==aiContext()&&
            AiSuggestionRules.distinct(listOf(inlineText),local).isNotEmpty()&&!(aiGhostShown&&AiSuggestionRules.coveredByGhost(inlineText,aiText))){
            ui.aiText(inlineText,true,"inline");aiWords.shown(inlineExposure,active&&viewVisible&&personalLearning())
        }
        else ui.clearAi()
    }
    private fun aiSurface()=root?.panel in listOf("","ink")
    // Selection is checked by the asynchronous context capture after debounce.
    private fun aiCanRun()=active&&viewVisible&&privacy().network&&!hasLocalDraft()&&!workStreaming&&cursorGesture==null&&!voiceOwnsEditor()&&globalInk==null&&aiSurface()
    private fun scheduleInline(){
        // No host context read before the pause, including the own-app WebView case.
        if(hardwareActive||!prefs.flag("aiInline")||frame.raw.isNotEmpty()||en.isNotEmpty()||inkSpelling.isNotEmpty())return
        if(inlineAnchor==null||inlineTask!=null||inlineQuery?.stamp==gate.stamp())return
        val s=gate.stamp();val generation=inlineGeneration
        val task=Runnable {
            inlineTask=null
            if(!aiCanRun()||!gate.accepts(s)||generation!=inlineGeneration)return@Runnable
            if(aiConfig().key.isBlank())return@Runnable
            inlineContextReader.read(currentInputConnection,writer.composing){capture->
                if(capture==null||!aiCanRun()||!gate.accepts(s)||generation!=inlineGeneration||currentInputConnection!==capture.owner)return@read
                val context=capture.context;val anchor=TextSafety.tailCodePoints(context.before,80)
                if(context.before.isBlank()||inlineAnchor!=anchor||!predictionEligibility.matches(anchor))return@read
                val query=CompletionClient.Query(s,context.before,"",if(mode==InputMode.EN26)"en"else"zh",afterContext=context.after,documentContext=context.document)
                inlineQuery=query;inlineContextCapture=capture
                inlineCompletion.requestWork(aiConfig(),CompletionClient.Work(context.before,"",CompletionClient.Task.PHRASE,query.language,maxTokens=4096,thinking=thinkingPolicy().passiveThinking(prefs.text("aiAssociationThinking","disabled")),maxChars=40,domainKeywords=prefs.text("aiKeywords"),afterContext=context.after,documentContext=context.document)){event->
                    if(!aiCanRun()||!gate.accepts(s)||generation!=inlineGeneration||inlineQuery!==query)return@requestWork
                    if(event is CompletionClient.Event.Text&&event.done){
                        inlineContextReader.read(currentInputConnection,writer.composing){current->
                            if(inlineQuery!==query||generation!=inlineGeneration||!gate.accepts(s)||!aiCanRun())return@read
                            if(!sameAiContext(capture,current)){cancelInline();return@read}
                            // PHRASE remains a standalone word after removing any text
                            // already present to the right of a middle-of-field caret.
                            inlineText=AiSuggestionRules.phrase(context.insertion(event.text),query.language).orEmpty()
                            inlineExposure=if(inlineText.isNotEmpty())aiWords.exposure(AiWordHistory.Kind.INLINE)else null;refreshRightAi()
                        }
                    }else if(event is CompletionClient.Event.Error){inlineQuery=null;inlineContextCapture=null;inlineText="";inlineExposure=null;refreshRightAi()}
                }
            }
        };inlineTask=task;main.postDelayed(task,prefs.number("aiInlineDelay",500).coerceIn(200,3000).toLong())
    }
    private fun sameAiContext(expected:EditorContextReader.Capture,current:EditorContextReader.Capture?)=
        current!=null&&currentInputConnection===expected.owner&&current.owner===expected.owner&&expected.context.matches(current.context)
    private fun acceptInline(){
        val q=inlineQuery?:return;val text=inlineText;val exposure=inlineExposure
        val capture=inlineContextCapture?:return
        if(inlineCancellationGeneration!=null||text.isEmpty()||!aiCanRun()||!gate.accepts(q.stamp)||frame.raw.isNotEmpty()||en.isNotEmpty())return
        val generation=inlineGeneration;val cancellation=writer.beginCompletionCancellationAcknowledgements()
        inlineCancellationGeneration=cancellation
        fun valid()=inlineCancellationGeneration==cancellation&&inlineGeneration==generation&&inlineQuery===q&&
            aiCanRun()&&gate.accepts(q.stamp)&&currentInputConnection===capture.owner&&frame.raw.isEmpty()&&en.isEmpty()
        // Keep this exact user selection through our own asynchronous ghost removal.
        // Any typing, foreign selection, privacy/session change or failed removal cancels it.
        cancelAi(clearInline=false){cleared->
            if(!valid()){
                if(inlineCancellationGeneration==cancellation){inlineCancellationGeneration=null;writer.clearCompletionCancellationAcknowledgements()}
                return@cancelAi
            }
            if(!cleared||writer.hasGhost){cancelInline();predictionEligibility.clear();gate.edit();return@cancelAi}
            inlineContextReader.read(currentInputConnection,writer.composing){current->
                if(!valid())return@read
                if(writer.hasGhost||!sameAiContext(capture,current)){cancelInline();predictionEligibility.clear();gate.edit();return@read}
                writer.commitContextual(text,capture.context,::valid){accepted->
                    val sameEditor=active&&viewVisible&&gate.sameEditor(q.stamp)&&currentInputConnection===capture.owner
                    if(inlineCancellationGeneration==cancellation||inlineQuery===q)cancelInline()
                    if(!sameEditor)return@commitContextual
                    gate.edit()
                    if(accepted.verified){
                        rememberAiWord(exposure,text);markCommitted(CommitOrigin.AI_PHRASE);showAssociations()
                    }else {predictionEligibility.clear();root?.notice("光标或原文已变化，未采用建议")}
                }
            }
        }
    }
    private fun scheduleAi(force:Boolean=false) {
        aiTask?.let(main::removeCallbacks);aiTask=null
        // An unaccepted visible/pending ghost owns this anchor, including phrase prediction.
        // Only an explicit refresh after its safe cancellation can request another result.
        if(writer.hasPendingCompletion||aiGhostShown&&!force)return
        val inkBase=if(root?.panel=="ink")inkSpelling.firstOrNull().orEmpty()else""
        val spelling=frame.raw.isNotEmpty()&&chinese()||inkBase.isNotEmpty()
        val inlineEnabled=!hardwareActive&&prefs.flag("aiInline")&&frame.raw.isEmpty()&&en.isEmpty()&&inkSpelling.isEmpty()
        val inputEnabled=if(spelling)prefs.flag("aiProofread")else prefs.flag("aiInputMode")&&en.isEmpty()
        // Disabled features and active typing only touch cheap state. Context and
        // selection reads begin after debounce, outside the IME dispatch thread.
        if((!inlineEnabled&&!inputEnabled)||!aiCanRun())return
        if(inlineEnabled)scheduleInline()
        if(!inputEnabled)return
        if(writer.hasPendingCompletion)return
        if(aiGhostShown&&!force)return
        val s=gate.stamp()
        if(!force&&aiQuery?.stamp==s&&aiProofreading==spelling)return
        val generation=++aiGeneration;aiContextReader.cancel()
        val evidence=if(spelling&&inkBase.isEmpty())AiSpelling.evidence(frame)?:return else null
        val base=if(inkBase.isNotEmpty())inkBase else if(spelling)frame.preview else ""
        val task=Runnable {
            aiTask=null
            if(!aiCanRun()||!gate.accepts(s)||generation!=aiGeneration||nativePending>0)return@Runnable
            if(aiConfig().key.isBlank())return@Runnable
            aiContextReader.read(currentInputConnection,writer.composing){capture->
                if(capture==null||!aiCanRun()||!gate.accepts(s)||generation!=aiGeneration||nativePending>0||currentInputConnection!==capture.owner)return@read
                val context=capture.context
                if(context.before.isBlank()&&!spelling)return@read
                val dismissed=aiDismissedContext?.matches(context)?: (TextSafety.tailCodePoints(context.before,80)==aiDismissedAnchor)
                if(!force&&!spelling&&dismissed)return@read
                val query=CompletionClient.Query(s,context.before,base,if(mode==InputMode.EN26)"en"else"zh",afterContext=context.after,documentContext=context.document)
                aiQuery=query;aiContextCapture=capture;aiProofreading=spelling;aiConfirmedPrefix=evidence?.confirmedPrefix.orEmpty()
                // One attempt per exact insertion context. A right-side change is a
                // different context even when its caret/prefix remain unchanged.
                if(!spelling){aiDismissedAnchor=TextSafety.tailCodePoints(context.before,80);aiDismissedContext=context}
                // The raw unconfirmed syllables remain the primary spelling evidence.
                val input=if(inkBase.isNotEmpty())inkSpelling.take(6).joinToString("、")else""
                completion.requestWork(aiConfig(),CompletionClient.Work(context.before+aiConfirmedPrefix,input,if(spelling)CompletionClient.Task.SPELL else CompletionClient.Task.COMPLETE,query.language,maxTokens=4096,thinking=thinkingPolicy().passiveThinking(prefs.text(if(spelling)"aiSpellingThinking"else"aiCompletionThinking","disabled")),maxChars=if(spelling)160 else prefs.number("aiLength",60).coerceIn(20,300),domainKeywords=prefs.text("aiKeywords"),rawSpelling=if(inkBase.isNotEmpty())inkBase else evidence?.raw.orEmpty(),afterContext=context.after,documentContext=context.document)){event->
                    if(!aiCanRun()||!gate.accepts(s)||generation!=aiGeneration||aiQuery!==query)return@requestWork
                    if(event is CompletionClient.Event.Text&&event.done){
                        aiContextReader.read(currentInputConnection,writer.composing){current->
                            if(!aiCanRun()||!gate.accepts(s)||generation!=aiGeneration||aiQuery!==query)return@read
                            if(!sameAiContext(capture,current)){cancelAi();gate.edit();return@read}
                            val valid=!spelling||evidence==null||mode==InputMode.ZH9||readings?.matchesWithSingleKeyRepair(evidence.raw,event.text)==true
                            aiText=if(!valid)""else if(spelling)event.text else
                                AiSuggestionRules.completion(context.insertion(event.text),prefs.number("aiLength",60).coerceIn(20,300),context.before).orEmpty()
                            aiReady=valid&&aiText.isNotEmpty()
                            aiExposure=if(spelling&&aiReady)aiWords.exposure(AiWordHistory.Kind.SPELL)else null
                            if(!spelling&&aiReady){
                                val previewText=aiText
                                writer.previewCompletion(previewText,prefs.text("aiPreviewMode","composing")=="composing",
                                    {aiQuery===query&&gate.accepts(s)&&aiCanRun()&&currentInputConnection===capture.owner},context){shown->
                                    if(aiQuery!==query)return@previewCompletion
                                    aiGhostShown=shown
                                    root?.setGhostAvailable(shown)
                                    if(shown&&!writer.hasHostGhost){root?.completionPreview(previewText);requestGhostCursor()}
                                    if(!shown)gate.edit()
                                    refreshRightAi()
                                }
                                if(writer.hasPendingCompletion){aiGhostShown=true;root?.setGhostAvailable(false)}
                            }
                            refreshRightAi()
                        }
                    }else if(event is CompletionClient.Event.Error){root?.clearAi();aiReady=false;if(force)root?.notice(event.message)}
                }
            }
        };aiTask=task;main.postDelayed(task,if(force)0 else prefs.number(if(spelling)"aiSpellDelay"else"aiDelay",if(spelling)1000 else 500).coerceIn(200,3000).toLong())
    }
    private fun acceptAi(){
        if(aiGhostShown&&writer.hasGhost){
            writer.acceptCompletionPreview {accepted->
                if(!accepted){cancelAi();root?.notice("光标或原文已变化，未采用");return@acceptCompletionPreview}
                aiGhostShown=false;cancelAi();gate.edit();aiDismissedContext=null;aiDismissedAnchor=aiContext();markCommitted(CommitOrigin.AI_GHOST);replayCompletionActions()
            }
            if(writer.hasPendingCompletion)root?.setGhostAvailable(false)
            return
        }
        val q=aiQuery?:return
        val capture=aiContextCapture?:return
        if(!aiProofreading||!aiReady||!gate.accepts(q.stamp)||!aiCanRun()||nativePending>0)return
        aiContextReader.read(currentInputConnection,writer.composing){current->
            if(aiQuery!==q||!aiProofreading||!aiReady||!gate.accepts(q.stamp)||!aiCanRun()||nativePending>0)return@read
            if(!sameAiContext(capture,current)){cancelAi();gate.edit();return@read}
            acceptSpelling(capture)
        }
    }
    private fun acceptSpelling(capture:EditorContextReader.Capture){
        val text=aiConfirmedPrefix+aiText;val adoptedWord=aiText;val exposure=aiExposure
        val adoptedRaw=if(root?.panel=="ink")null else AiSpelling.evidence(frame)?.raw
        if(root?.panel=="ink"&&inkSpelling.isNotEmpty()){
            cancelAi()
            val accepted=inkInput?.choose(text,aiEdit=true)
            if(accepted?.submitted==true){
                if(accepted.verified)rememberAiWord(exposure,adoptedWord);inkSpelling=emptyList();gate.edit();markCommitted(CommitOrigin.AI_SPELL);showAssociations()
            }else root?.notice("编辑器未接收建议，请检查输入框")
            return
        }
        if(!chinese()||frame.raw.isEmpty())return
        val s=changed();nativePending++
        engine.command(s,4){result->
            if(!active||!gate.sameEditor(s))return@command
            nativePending=(nativePending-1).coerceAtLeast(0)
            result.onSuccess {value->
                val unchanged=gate.accepts(s)&&viewVisible&&privacy().network
                applyFrame(value,s)
                if(unchanged&&gate.accepts(s)){
                    aiContextReader.read(currentInputConnection,writer.composing){current->
                        if(!gate.accepts(s)||!aiCanRun()||!sameAiContext(capture,current))return@read
                        val accepted=writer.commitObserved(text,capture.context,aiEdit=true)
                        if(accepted.submitted){
                            if(accepted.verified)rememberAiWord(exposure,adoptedWord,adoptedRaw);markCommitted(CommitOrigin.AI_SPELL);showAssociations()
                        }else root?.notice("编辑器未接收建议，请检查输入框")
                    }
                }
            }
        }
    }
    private fun backPanel(){
        if(assistantDraft!=null&&draftKind=="agent"&&root?.panel in setOf("agent","agent_menu")){if(root?.panel=="agent")beginAgentPrompt()else restoreDraftKeyboard();return}
        optionPending=false;optionRequest++;cancelAi();cancelWork();cancelCapture();if(writer.hasGhost){root?.notice("编辑器拒绝撤销，请先处理预览文字");return};inkSpelling=emptyList();speechRevision++;closeSpeech();cancelInkRequest();inkRevision++;inkCanvas?.clearSilently();inkCanvas=null;inkInput=null;writer.finish();selecting=false;writer.selectionMode(false)
        if(toolOriginInk && root?.panel!="ink"){toolOriginInk=false;showInk();return}
        toolOriginInk=false;root?.keyboard(mode,shift,enterLabel());root?.frame(frame);updateNavigationBar();renderDraft()}
    private fun act(request:String){agentFormCancel?.invoke();vocabularyReminder.dismiss();
        reconcileVisibleInputSurface()
        val tap=if(request.startsWith("space_tap:"))request.substringAfter(':').toLongOrNull()else null
        val id=if(tap!=null)"space"else request
        // Synchronous controls and physical keys belong to the focused editor.
        // View callbacks may lag a hide/show; async AI/lookups still require visibility.
        if(!active)return
        val localAgent=assistantDraft!=null&&draftKind=="agent"
        if(localAgent&&AgentSessions.keyboard.busy&&id !in setOf("agent","capture_cancel","back_panel")&&!id.startsWith("agent_")){
            if(id in setOf("hide","ai_prompt_cancel"))AgentSessions.keyboard.cancel()
            else {root?.notice("正在回答，可先停止本轮");return}
        }
        if(localAgent&&!assistantDraftFocused&&!AgentSessions.keyboard.busy&&(id.length==1||id in setOf("space","backspace","enter","apostrophe")||id.startsWith("literal:")))resumeDraft()
        if(root?.panel=="agent"&&!id.startsWith("agent_")&&id !in setOf("agent","ai_prompt_option","ai_prompt_send","back_panel")){
            AgentSessions.cancelKeyboardIfRunning();if(draftKind=="agent"&&assistantDraft!=null)closeDraft()
        }
        if(workVoice&&workStreaming&&id !in setOf("ai_stop","hide"))return
        if(id!="accept_phrase"&&(writer.hasPendingCompletion || (aiGhostShown&&writer.hasHostGhost&&currentInputConnection is AsyncEditorSnapshot&&
            id !in setOf("enter","accept_ai","backspace","dismiss_ai")))){deferCompletionAction(request);return}
        if(phraseDraft!=null){
            if(phraseDraft?.busy==true)return
            if(id=="phrase_save"){savePhraseDraft();return}
            if(id=="phrase_cancel"||id=="hide"){cancelPhraseDraft();return}
            if(id in setOf("agent","menu","ai","ai_key","ai_mode","ai_prompt","ai_capture","ai_process","ai_settings","settings","theme","toolbar","bottom_adjust","resize","private","ime","haptics","night")||id.startsWith("ai_")){
                root?.notice("请先保存或取消常用语");return
            }
        }
        if(handleGestureAction(id))return
        if(id=="close_associations"){
            inlineAnchor=null;cancelInline();clearAssociations()
            if(root?.panel=="ink")root?.inkToolbar()else root?.frame(frame)
            return
        }
        if(id=="accept_phrase"){feedback.tap(root?:return,"candidate");acceptInline();return}
        if(id=="undo"||id=="redo"){performEditorHistory(id=="redo");return}
        if(id=="accept_spelling"){feedback.tap(root?:return,"candidate");if(aiProofreading)acceptAi();return}
        if(id.startsWith("agent_settings:")){
            val page=id.substringAfter(':');if(page in AgentSettingCatalog.pages){cancelAsync();startActivity(Intent(this,MainActivity::class.java).putExtra("page","settings").putExtra("settingPage",page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))};return
        }
        if(id.startsWith("ai_settings:")){aiSettings(id.substringAfter(':'));return}
        when(id){
            "capture_cancel"->{val agent=agentCaptureDone!=null;cancelCapture();if(agent){if(assistantDraft!=null&&draftKind=="agent")mountAgentPrompt()else showAgentConversation()}else {showAi("reply");aiPanel?.status("已取消截图")};return}
            "agent"->{withAiConsent {flushForAi {beginAgentPrompt()}};return}
            "agent_prompt"->{beginAgentPrompt();return}
            "agent_history"->{flushThen {showAgentConversation()};return}
            "agent_previous"->{val turns=AgentSessions.keyboard.snapshot().getJSONArray("turns");agentPresentation.anchorTurn=turns.optJSONObject(turns.length()-2)?.optString("id").orEmpty();agentPresentation.followHistory=false;flushThen {showAgentConversation()};return}
            "agent_more"->{flushThen {showAgentMenu()};return}
            "agent_collapse"->{agentPresentation.mode=AgentPanel.Mode.COLLAPSED;mountAgentPrompt();return}
            "agent_expand"->{if(resources.configuration.screenHeightDp<660)showAgentConversation()else {agentPresentation.mode=AgentPanel.Mode.PREVIEW;mountAgentPrompt()};return}
            "agent_apply"->{flushThen {applyAgentAnswer()};return}
            "agent_copy"->{copyAgentAnswer();return}
            "agent_undo"->{flushThen {undoAgentAnswer()};return}
            "agent_new"->{FormAccessibilityService.connected?.forget();AgentSessions.keyboard.newConversation();agentPresentation.reset();writer.clearAiUndo();if(draftKind=="agent")assistantDraft?.text?.clear();beginAgentPrompt();return}
            "agent_stop"->{AgentSessions.keyboard.cancel();agentHostEditActive=false;if(assistantDraft!=null&&draftKind=="agent")mountAgentPrompt()else showAgentConversation();return}
            "ai_key"->{aiKey();return}
            "ai"->{withAiConsent {flushForAi {showAi()}};return}
            "ai_settings"->{aiSettings(aiScenario);return}
            "ai_default"->{chooseDefaultScenario();return}
            "ai_capture"->{captureReply();return}
            "ai_prompt"->{beginDraft();return}
            "ai_process"->{processText();return}
            "ai_quick_translate"->{beginDraft("translate");return}
            "quick_translate"->{beginDraft("translate");return}
            "quick_write"->{beginDraft("write");return}
            "ai_prompt_option"->{draftOptions();return}
            "ai_prompt_option_back"->{restoreDraftKeyboard();return}
            "ai_prompt_clear"->{clearDraft();return}
            "ai_stop"->{optionPending=false;optionRequest++;cancelSpeechExpression();val live=workLive;val removed=cancelWork();cancelCapture();val message=if(live)"已停止，已保留写入的文字"else if(removed)"已停止，未完成的内容已撤销"else"编辑器拒绝撤销，请检查预览文字";if(live)liveWritingStatus(message)else {draftStatus="";renderDraft();aiPanel?.status(message)};return}
            "ai_mode"->{
                fun toggle(){prefs.put("aiInputMode",!prefs.flag("aiInputMode"));cancelAi(false);backPanel();root?.notice(if(prefs.flag("aiInputMode"))"AI 输入已开启：点笔采用，长按刷新"else"AI 输入已关闭");scheduleAi()}
                if(prefs.flag("aiInputMode"))toggle()else withAiConsent {toggle()};return
            }
            "ai_prompt_cancel"->{if(draftKind=="agent")AgentSessions.cancelKeyboardIfRunning();closeDraft();backPanel();return}
            "ai_prompt_send"->{if(assistantDraft!=null&&!assistantDraftFocused)resumeDraft();submitDraft();return}
            "ai_refresh"->{aiDismissedAnchor=null;aiDismissedContext=null;cancelAi(false);scheduleAi(true);return}
        }
        if(writer.hasGhost&&aiGhostShown){
            if(id=="enter"||id=="accept_ai"){acceptAi();return}
            if(id=="backspace"||id=="dismiss_ai"){aiDismissedContext=aiContextCapture?.context;aiDismissedAnchor=aiContext();cancelAi();gate.edit();root?.frame(frame);return}
            cancelAi();if(writer.hasGhost){root?.notice("请先处理当前预览文字");return}
        }
        if(workStamp!=null){cancelWork()}
        if(writer.hasGhost){root?.notice("编辑器拒绝撤销，请先处理预览文字");return}
        try {spaceTapToken=tap;actInternal(id)}finally {spaceTapToken=null;renderDraft()}
    }
    private fun actInternal(id:String) {
        if(!active)return
        val ui=root?:return
        val tap=spaceTapToken?.takeUnless {privacy().sensitive}
        fun commitSpace(){if(tap!=null)writer.commitTapSpace(tap)else writer.commit(" ")}
        if(globalInk!=null){
            if(id=="backspace"){
                changed();inkInput?.backspace()?:writer.delete();inkSpelling=emptyList()
                if(globalInk?.snapshot()?.isEmpty()==true)finishGlobalInk()
                ui.frame(frame);return
            }
            finishGlobalInk()
        }
        if(id=="close_associations"){inlineAnchor=null;cancelInline();clearAssociations();if(ui.panel=="ink")ui.inkToolbar()else ui.frame(frame);return}
        val hadAssociations=associationItems.isNotEmpty();clearAssociations()
        if(hadAssociations){
            val composingKey=chinese()&&(id=="apostrophe"||id.length==1&&(id[0] in 'a'..'z'||mode==InputMode.ZH9&&id[0] in '1'..'9'))
            if(composingKey)ui.transitionCandidates()else if(ui.panel=="ink")ui.inkToolbar()else ui.frame(frame)
        }
        if(ui.panel=="edit" && id in listOf("backspace","enter","cut","paste")){selecting=false;writer.selectionMode(false);ui.updateSelection(false)}
        if(ui.panel=="ink"){
            when(id){
                "backspace"->{inkSpelling=emptyList();changed();inkInput?.backspace()?:writer.delete();ui.inkToolbar();return}
                "space","enter","comma","period"->{inkSpelling=emptyList();writer.finish();inkCanvas?.clearSilently();cancelInkRequest();changed();when(id){"space"->commitSpace();"enter"->writer.enter(if(hasLocalDraft())null else currentInputEditorInfo);"comma"->writer.commit("，");else->writer.commit("。")};ui.inkToolbar();return}
                "ink_toggle"->{writer.finish();inkExpanded=phraseDraft==null&&!inkExpanded;showInk();return}
                "language"->{writer.finish();mode=if(mode==InputMode.EN26)InputMode.ZH26 else InputMode.EN26;showInk();return}
                "symbols","emoji","menu","edit","clipboard"->{toolOriginInk=true;writer.finish();cancelInkRequest();inkRevision++;ui.resetGhosts()}
                "numbers"->{toolOriginInk=false;writer.finish()}
            }
        }
        when {
            id=="hardware_screen"->{hardwareScreenRequested=true;hardwareDismissed=false;hardwareActive=false;root?.hardwareMode=false;resetHardwareCandidates();syncPreeditLocation();ui.keyboard(mode,shift,enterLabel());ui.frame(frame);if(window!=null){requestShowSelf(0);updateInputViewShown()};return}
            id=="hardware_language"->{toggleHardwareLanguage();return}
            id=="hardware_word"->{changed();commitEnglish();prefs.put("hardwareEnglishWordMode",!prefs.flag("hardwareEnglishWordMode"));updateEnglish();return}
            id.startsWith("hardware_page:")->{moveHardwareCandidate(id.substringAfter(':').toIntOrNull()?:return,true);return}
            id.startsWith("hardware_tool:")->{hardwareScreenRequested=true;hardwareDismissed=false;hardwareActive=false;root?.hardwareMode=false;resetHardwareCandidates();root?.keyboard(mode,shift,enterLabel());if(window!=null){requestShowSelf(0);updateInputViewShown()};act(id.substringAfter(':'));return}
            id.startsWith("preedit_caret:")->{if(chinese())command(8,id.substringAfter(':').toIntOrNull()?:return);return}
            id.startsWith("literal:")->{insert(id.removePrefix("literal:"));return}
            id.startsWith("pair:")->{val pair=id.removePrefix("pair:");flushThen {writer.pair(pair.take(1),pair.drop(1));rememberSymbol(pair);if(!symbolsLocked)backPanel()};return}
            id.startsWith("symbol_tab:")->{symbolCategory=id.substringAfter(':');showSymbols();return}
            id.startsWith("symbol:")->{flushThen {writer.commit(id.substringAfter(':'));rememberSymbol(id.substringAfter(':'));if(!symbolsLocked)backPanel()};return}
            id.startsWith("candidate:")->{
                val snapshot=(if(hardwareActive)hardwareSnapshot else if(ui.panel=="candidates")expandedSnapshot else candidateSnapshot)?:return
                val selected=snapshot.select(id,gate.stamp(),mode,frame.raw)?:return
                if(chinese()){
                    if(nativePending>0 || !engineAvailable){ui.notice("候选更新中，请稍后选择");return}
                    // The accepted touch owns this immutable selection. Release its old hit targets
                    // now: the ordered native queue may still be busy with resource preparation.
                    candidateSnapshot=null;expandedSnapshot=null;hardwareSnapshot=null;hardwareRequest++;hardwareLoading=false
                    if(snapshot.expanded&&!hardwareActive)ui.candidateBoard(frame.copy(candidates=emptyList(),hasNext=false))
                    else ui.transitionCandidates(selected.text)
                    if(selected.source!=CandidateSource.NATIVE){
                        if(selected.source==CandidateSource.MEMORY){
                            val before=gate.stamp();val owner=currentInputConnection
                            val learningRaw=snapshot.raw.takeIf {mode==InputMode.ZH26&&!selectedPhrase.pending&&AiSpelling.evidence(frame)?.confirmedPrefix.isNullOrEmpty()}
                            val learningReset=prefs.number("resetLearning",0)
                            val personal=if(selected.comment in setOf("个人词库","个人学习"))personalLexicon.suggest(snapshot.raw,"zh").firstOrNull {it.word==selected.text}else null
                            command(4){
                                // A local manual selection has ordered commit semantics. A later
                                // key in this editor cannot cancel the word that was just chosen.
                                if(gate.sameEditor(before)&&active&&viewVisible&&currentInputConnection===owner){
                                    val accepted=writer.commitObserved(selected.text)
                                    if(accepted.submitted){
                                        if(accepted.verified){
                                            if(personal!=null)recordPersonalUse(personal.id,selected.text)else rememberChoice(selected.text)
                                            if(learningRaw!=null&&learningReset==prefs.number("resetLearning",0))
                                                aiWords.learnSpellingChoice(learningRaw,selected.text,true,personalLearning())
                                        };backPanel();markCommitted();showAssociations()
                                    }else ui.notice("编辑器未接收候选，请检查输入框")
                                }
                            }
                        }else command(4){val accepted=writer.commitObserved(selected.text);if(accepted.verified)rememberChoice(selected.text);backPanel();scheduleAi()}
                    }else command(if(snapshot.expanded||selected.nativeAbsolute)11 else 2,selected.index){
                        if(ui.panel=="candidates"){if(it.raw.isEmpty())backPanel()else expandedCandidates(true)}
                        }
                }else {
                    val personal=if(selected.comment in setOf("个人词库","个人学习"))personalLexicon.suggest(snapshot.raw,"en").firstOrNull {it.word==selected.text}else null
                    changed()
                    if(personal!=null){val accepted=writer.commitObserved(selected.text);if(accepted.verified)recordPersonalUse(personal.id,selected.text);if(accepted.submitted){en="";frame=EngineFrame();ui.frame(frame);markCommitted()}}
                    else commitEnglish(selected.text)
                    if(ui.panel=="candidates")backPanel();scheduleAi()
                }
                return
            }
            id.startsWith("mode:")->{val new=runCatching {InputMode.valueOf(id.substringAfter(':'))}.getOrNull()?:return;if(chinese()&&!canOrderNativeInput())setModeWithoutEngine(new)else setMode(new);return}
        }
        when(id) {
            "ink_half"->{inkExpanded=false;flushThen {showInk()}}
            "ink_full"->{inkExpanded=phraseDraft==null;flushThen {showInk()}}
            "ink_color"->showInkColors()
            "backspace"->{if(chinese())command(1,0xff08) {if(!it.handled)writer.delete()}else {changed();if(en.isNotEmpty()){en=en.dropLast(1);updateEnglish()}else writer.delete()}}
            "clear"->{if(chinese())command(4)else {changed();en="";writer.compose("");updateEnglish()}}
            "space"->{
                if(chinese()&&literalUmlautOnly(frame))command(7)
                else if(chinese()){
                    val first=frame.candidates.firstOrNull();val snapshot=candidateSnapshot
                    val action=if(first!=null&&snapshot!=null)"candidate:${snapshot.version}:${first.index}"else ""
                    // Space confirms the displayed learned first choice through the same
                    // immutable selection path as a tap. Pending native keys keep FIFO order.
                    if(!hardwareActive&&nativePending==0&&engineAvailable&&first!=null&&snapshot!=null&&
                        (first.source==CandidateSource.MEMORY||first.source==CandidateSource.NATIVE&&first.index!=0)&&
                        snapshot.select(action,gate.stamp(),mode,frame.raw)==first)actInternal(action)
                    else command(1,0x20){if(!it.handled)commitSpace()}
                }else {changed();commitEnglish();commitSpace();markCommitted()}
            }
            "enter"->{
                if(chinese())command(7){if(it.commit.isEmpty())writer.enter(if(hasLocalDraft())null else currentInputEditorInfo)}
                else if(en.isNotEmpty()){changed();commitEnglish()}else writer.enter(if(hasLocalDraft())null else currentInputEditorInfo)
            }
            "comma"->insert(if(mode==InputMode.EN26)","else"，")
            "period"->insert(if(mode==InputMode.EN26)"."else"。")
            "apostrophe"->{if(chinese())command(1,39)else insert("'")}
            "shift"->{shift=!shift;ui.keyboard(mode,shift,enterLabel());ui.frame(frame)}
            "english_word"->{changed();commitEnglish();prefs.put("englishWordMode",!prefs.flag("englishWordMode"));ui.keyboard(mode,shift,enterLabel());ui.notice(if(prefs.flag("englishWordMode"))"单词模式已开启"else"单词模式已关闭")}
            "symbols"->{symbolCategory="常用";symbolsLocked=false;showSymbols()}
            "symbol_lock"->{symbolsLocked=true;showSymbols()}
            "kaomoji"->{emojiCategory="颜·开心";showEmoji()}
            "panel_delete"->{changed();writer.finish();writer.delete()}
            "numbers"->setMode(InputMode.NUMBERS)
            "return"->setMode(previous)
            "zh26"->setMode(InputMode.ZH26)
            "language"->{val new=if(mode==InputMode.EN26)InputMode.ZH26 else InputMode.EN26;if(chinese()&&!canOrderNativeInput())setModeWithoutEngine(new)else setMode(new)}
            "layout"->showInputModes()
            "hide"->{if(prefs.flag("settingsAppearancePinned"))ui.notice("外观预览期间保持键盘展开")else {hardwareDismissed=true;cancelAsync();requestHideSelf(0)}}
            "ime"->getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            "back_panel"->backPanel()
            "menu"->{cancelAi();ui.grid("工具","menu",Layouts.actions.filterKeys {it!="menu"}.map {it.value to it.key},4,true)}
            "candidates"->{cancelAi();expandedCandidates(true)}
            "candidate_load"->{expandedCandidates(false)}
            "page_next"->{command(5){act("candidates")}}
            "page_previous"->{command(6){act("candidates")}}
            "emoji"->{emojiCategory="常用";showEmoji()}
            "clipboard"->showClipboard()
            "phrases"->showPhrases()
            "edit"->{cancelAi();ui.editPad(selecting)}
            "select"->{selecting=!selecting;writer.selectionMode(selecting);ui.updateSelection(selecting)}
            "left","right","up","down"->flushThen {writer.move(when(id){"left"->KeyEvent.KEYCODE_DPAD_LEFT;"right"->KeyEvent.KEYCODE_DPAD_RIGHT;"up"->KeyEvent.KEYCODE_DPAD_UP;else->KeyEvent.KEYCODE_DPAD_DOWN},selecting)}
            "select_all","copy","cut","paste"->flushThen {
                if(privacy().sensitive && id in listOf("copy","cut","paste")){ui.notice("私密输入中禁用剪贴板操作");return@flushThen}
                if(!writer.menu(when(id){"select_all"->android.R.id.selectAll;"copy"->android.R.id.copy;"cut"->android.R.id.cut;else->android.R.id.paste}))ui.notice("当前编辑器不支持此操作")
            }
            "settings"->{cancelAsync();startActivity(Intent(this,MainActivity::class.java).putExtra("editorPackage",pkg()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
            "resize"->{cancelAi();ui.adjustKeyboard()}
            "haptics"->showHaptics()
            "toolbar"->showToolbar()
            "bottom_adjust"->{cancelAi();ui.adjustBottomToolbar()}
            "night"->{val enabled=!ui.theme.dark;prefs.put("colorMode",if(enabled)"dark"else"light");ui.refreshTheme();backPanel();ui.notice(if(enabled)"夜间模式已开启"else"夜间模式已关闭")}
            "theme"->{cancelAsync();startActivity(Intent(this,MainActivity::class.java).putExtra("page","appearance").putExtra("editorPackage",pkg()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))}
            "private"->{prefs.put("private",!prefs.flag("private"));restartInputState();ui.notice(if(prefs.flag("private"))"已开启私密输入"else"已关闭私密输入")}
            "ai"->{backPanel();if(!privacy().network)ui.notice("先在设置中开启云端授权，并添加当前应用包名：${pkg()}")else scheduleAi(true)}
            "accept_ai"->acceptAi()
            "dismiss_ai"->{aiDismissedContext=aiContextCapture?.context;aiDismissedAnchor=aiContext();cancelAi()}
            "voice"->flushThen {showVoice()}
            "ink"->flushThen {showInk()}
            else -> if(id.length==1) {
                if(chinese()) {
                    if(!canOrderNativeInput())ui.notice(lastEngineError.ifEmpty {"引擎初始化中"})else command(1,id[0].code)
                }else if(mode==InputMode.EN26 && id[0].isLetter()) {
                    changed();val letter=if(shift)id.uppercase()else id
                    if(privacy().sensitive || !prefs.flag("englishWordMode"))writer.commit(letter)else {en+=letter;updateEnglish()}
                }else insert(id)
            }
        }
    }
    private fun showInputModes(){cancelAi();root?.inputModes(if(toolOriginInk){if(inkExpanded)"ink_full"else"ink_half"}else"mode:${mode.name}")}
    private var clipboardTab="剪贴板"
    private var clipboardSelecting=false
    private val clipboardSelected=linkedSetOf<String>()
    @Volatile private var clipboardPolicyRevision=0L
    private var clipboardDenied:Boolean?=null
    private var clipboardEditorEnded=false
    private var clipboardRetry:Runnable?=null
    @Volatile private var clipboardSaveFailed=false
    private data class ClipboardTile(val key:String,val preview:String,val pinned:Boolean=false)
    private val clipboardChanged=ClipboardManager.OnPrimaryClipChangedListener {
        if(Looper.myLooper()==main.looper)recordClipboard(fromChange=true)
        else main.post {recordClipboard(fromChange=true)}
    }
    private fun clipboardReadAllowed():Boolean {
        if(serviceDestroyed||!prefs.flag("clipboardHistory",true)||prefs.flag("private"))return false
        if(getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked)return false
        if(prefs.excluded(pkg()))return false
        val info=currentInputEditorInfo
        if(!clipboardEditorEnded&&info!=null){
            if(info.packageName==packageName&&info.privateImeOptions==NativeDemoScope.EDITOR_OPTIONS)return false
            // A browser/reader without an editable field can still bind a TYPE_NULL key
            // target. That is not a password field; explicit no-learning still takes priority.
            if(info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING!=0)return false
            if(info.inputType and InputType.TYPE_MASK_CLASS!=InputType.TYPE_NULL&&privacy().sensitive)return false
        }
        val component=ComponentName.unflattenFromString(android.provider.Settings.Secure.getString(contentResolver,android.provider.Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty())
        return component?.packageName==packageName
    }
    /** Only metadata crosses a denied -> allowed boundary, even if Binder notifications are late. */
    private fun suppressCurrentClipboardToken(){
        runCatching {getSystemService(ClipboardManager::class.java).primaryClipDescription?.timestamp}.getOrNull()?.let {
            prefs.raw.edit().putLong("clipboardSuppressedToken",it).apply()
        }
    }
    private fun refreshClipboardPolicy(allowed:Boolean=clipboardReadAllowed(),fromChange:Boolean=false){
        val denied=!allowed
        if((denied&&(clipboardDenied!=true||fromChange))||(!denied&&clipboardDenied==true))suppressCurrentClipboardToken()
        if(clipboardDenied!=denied){clipboardDenied=denied;clipboardPolicyRevision++}
    }
    /** The default IME exception can receive new copies even while its view is hidden. */
    private fun recordClipboard(refresh:Boolean=true,fromChange:Boolean=false){
        if(fromChange){clipboardRetry?.let(main::removeCallbacks);clipboardRetry=null}
        captureClipboard(refresh,fromChange,0)
    }
    private fun retryClipboard(refresh:Boolean,fromChange:Boolean,attempt:Int){
        if(!fromChange||attempt>=3||serviceDestroyed)return
        val policy=clipboardPolicyRevision
        val task=Runnable {clipboardRetry=null;if(!serviceDestroyed&&policy==clipboardPolicyRevision)captureClipboard(refresh,fromChange,attempt+1)}
        clipboardRetry=task;main.postDelayed(task,longArrayOf(40,120,300)[attempt])
    }
    private fun captureClipboard(refresh:Boolean,fromChange:Boolean,attempt:Int){
        val clipboard=getSystemService(ClipboardManager::class.java)
        val allowed=clipboardReadAllowed();refreshClipboardPolicy(allowed,fromChange)
        if(!allowed)return
        val description=runCatching {clipboard.primaryClipDescription}.getOrNull()
            ?:run {retryClipboard(refresh,fromChange,attempt);return}
        if(description.timestamp==prefs.raw.getLong("clipboardSuppressedToken",-1)||
            description.extras?.getBoolean("android.content.extra.IS_SENSITIVE",false)==true)return
        val clip=runCatching {clipboard.primaryClip}.getOrNull()
            ?:run {retryClipboard(refresh,fromChange,attempt);return}
        if(clip.description.timestamp!=description.timestamp){retryClipboard(refresh,fromChange,attempt);return}
        if(clip.description.timestamp==prefs.raw.getLong("clipboardSuppressedToken",-1)||
            clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE",false)==true)return
        val parts=runCatching {ClipboardText.snapshot(clip)}.getOrNull()?:return
        val token=clip.description.timestamp;val generation=prefs.number("clipboardGeneration",0)
        // This snapshot was accepted under the copy-time policy. Finishing an editor or
        // switching IMEs must not throw it away. Only explicit history/private/clear policy
        // can cancel it; recheck under the storage lock to avoid resurrecting cleared data.
        clipboardWorker.execute {
            val current={prefs.flag("clipboardHistory",true)&&!prefs.flag("private")&&generation==prefs.number("clipboardGeneration",0)}
            val result=runCatching {if(!current())false else ClipboardHistory(this).record(ClipboardText.plain(parts),token,true,isCurrent=current)}
            clipboardSaveFailed=result.isFailure
            if(result.isFailure)main.post {if(!serviceDestroyed&&active&&viewVisible&&root?.panel=="clipboard")root?.notice("这次复制未能保存，本地存储暂时不可用")}
            val changed=result.getOrDefault(false)
            if(changed&&refresh)main.post {if(!serviceDestroyed&&active&&viewVisible&&root?.panel=="clipboard"&&clipboardTab=="剪贴板"&&!privacy().sensitive)showClipboard(false)}
        }
    }
    private fun clipboardWork(work:()->Unit){
        clipboardWorker.execute {val result=runCatching(work);main.post {if(active&&viewVisible&&root?.panel?.startsWith("clipboard")==true){result.onFailure {root?.notice(it.message?:"本地存储不可用")};showClipboard(false)}}}
    }
    private fun showClipboard(captureCurrent:Boolean=true){val ui=root?:return;cancelAi();ui.clearAiCandidate()
        if(privacy().sensitive){ui.notice("私密或敏感输入框禁用剪贴板面板");return}
        if(clipboardSaveFailed)ui.notice("上次复制未能保存，将尝试重新读取当前剪贴板")
        if(captureCurrent)recordClipboard(false)
        if(ui.panel !in setOf("clipboard","clipboard_actions")){clipboardSelecting=false;clipboardSelected.clear()}
        val request=++clipboardRequest;val stamp=gate.stamp();val selected=clipboardTab
        val box=ui.panel("","clipboard")
        ui.clipboardHeader(selected,if(selected=="常用语"&&!clipboardSelecting)({editPhrase(null)})else null){clipboardTab=it;clipboardSelecting=false;clipboardSelected.clear();showClipboard()}
        val content=FrameLayout(this)
        val grid=ListView(this).apply {divider=null;dividerHeight=0;setPadding(ui.dp(3),ui.dp(5),ui.dp(3),ui.dp(5));clipToPadding=false;setSelector(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))}
        val emptyStatus=ui.label("正在读取…",13f).apply {gravity=Gravity.TOP;setPadding(ui.dp(12),ui.dp(12),ui.dp(12),0)}
        content.addView(grid,FrameLayout.LayoutParams(-1,-1));content.addView(emptyStatus,FrameLayout.LayoutParams(-1,-1));grid.emptyView=emptyStatus
        box.addView(content,LinearLayout.LayoutParams(-1,0,1f))
        val selectingItems=clipboardSelecting
        val footer=LinearLayout(this)
        var firstAction:TextView?=null;var secondAction:TextView?=null;var deleteSelected:TextView?=null
        var pinnedItems=emptySet<String>()
        var loaded=false;var consumed=false
        fun currentPanel()=!consumed&&request==clipboardRequest&&gate.sameEditor(stamp)&&active&&viewVisible&&!privacy().sensitive&&ui.panel=="clipboard"&&selected==clipboardTab
        fun allPinned()=clipboardSelected.isNotEmpty()&&clipboardSelected.all {it in pinnedItems}
        fun finishSelection(){consumed=true;clipboardSelecting=false;clipboardSelected.clear();grid.alpha=.5f;footer.alpha=.5f}
        fun updateSelectionActions(){
            val hasSelection=loaded&&currentPanel()&&clipboardSelected.isNotEmpty()
            for(v in listOfNotNull(firstAction,deleteSelected)){v.isEnabled=hasSelection;v.alpha=if(hasSelection)1f else .4f}
            secondAction?.apply {isEnabled=hasSelection&&(selected!="常用语"||clipboardSelected.size==1);alpha=if(isEnabled)1f else .4f}
            if(selected=="常用语")firstAction?.text=if(allPinned())"取消置顶"else"置顶"
            firstAction?.contentDescription=firstAction?.text.toString()+" ${clipboardSelected.size} 项"
            secondAction?.contentDescription=if(selected=="常用语"&&clipboardSelected.size!=1)"编辑，请仅选择一条常用语"else secondAction?.text
            deleteSelected?.contentDescription="删除 ${clipboardSelected.size} 项"
        }
        fun readSelection(complete:(List<String>)->Unit){
            val keys=clipboardSelected.toList();finishSelection()
            clipboardWorker.execute {
                val result=runCatching {if(selected=="剪贴板")keys.map {ClipboardHistory(this).text(it)}else keys}
                main.post {if(request==clipboardRequest&&gate.sameEditor(stamp)&&active&&viewVisible&&!privacy().sensitive&&ui.panel=="clipboard"){
                    result.onSuccess(complete).onFailure {ui.notice("条目已变更，请刷新后重试");showClipboard(false)}
                }}
            }
        }
        if(selectingItems){
            fun control(title:String,click:()->Unit)=ui.button(title){if(currentPanel()&&(loaded||title=="返回"))click()}.apply {textSize=13f;setPadding(0,0,0,0);footer.addView(this,LinearLayout.LayoutParams(0,-1,1f))}
            if(selected=="剪贴板"){
                firstAction=control("添加常用语"){readSelection {chosen->clipboardWork {PhraseStore(this).addAll(chosen)}}}
                secondAction=control("复制"){readSelection {chosen->
                    runCatching {getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("",chosen.joinToString("\n")))}
                        .onSuccess {ui.notice("已复制")}.onFailure {ui.notice("系统剪贴板暂时无法接收这些内容")}
                    showClipboard(false)
                }}
            }else {
                firstAction=control("置顶"){
                    val chosen=clipboardSelected.toList();val pin=!allPinned();finishSelection()
                    clipboardWork {PhraseStore(this).setPinned(chosen,pin)}
                }
                secondAction=control("编辑"){
                    val chosen=clipboardSelected.singleOrNull()?:return@control
                    finishSelection();editPhrase(chosen)
                }
            }
            deleteSelected=control("删除条目"){
                val chosen=clipboardSelected.toSet();finishSelection()
                clipboardWork {if(selected=="剪贴板")ClipboardHistory(this).remove(chosen)else PhraseStore(this).removeAll(chosen)}
            }
            control("返回"){finishSelection();showClipboard(false)}
            box.addView(footer,LinearLayout.LayoutParams(-1,ui.dp(42)));updateSelectionActions()
        }
        clipboardWorker.execute {
            val result=runCatching {
                if(selected=="常用语")PhraseStore(this).rankedEntries().map {ClipboardTile(it.text,TextSafety.headCodePoints(it.text,180),it.pinned)}
                else ClipboardHistory(this).entries().map {ClipboardTile(it.id,it.preview)}
            }
            main.post {
                if(request!=clipboardRequest||!gate.sameEditor(stamp)||!active||!viewVisible||privacy().sensitive||ui.panel!="clipboard"||selected!=clipboardTab)return@post
                val items=result.getOrDefault(emptyList())
                loaded=result.isSuccess;pinnedItems=items.filter {it.pinned}.map {it.key}.toSet();clipboardSelected.retainAll(items.map {it.key}.toSet());updateSelectionActions()
                emptyStatus.text=if(result.isFailure)"无法读取本地内容，请稍后重试"else if(selected=="常用语")"添加经常使用的文字，单条可含 1 万字"else"尚无剪贴板历史；新复制的文字会保存在本机"
                val groups=items.chunked(3)
                grid.adapter=object:BaseAdapter(){
                    override fun getCount()=groups.size
                    override fun getItem(position:Int)=groups[position]
                    override fun getItemId(position:Int)=position.toLong()
                    override fun getView(position:Int,recycled:View?,parent:ViewGroup?):View {
                    if(recycled?.tag==position)return recycled
                    val entries=groups[position]
                    val row=LinearLayout(this@ModularImeService).apply {tag=position}
                    repeat(3){column->
                        val entry=entries.getOrNull(column)
                        if(entry==null)row.addView(Space(this@ModularImeService),LinearLayout.LayoutParams(0,ui.dp(132),1f))
                        else {
                            val tile=LinearLayout(this@ModularImeService).apply {orientation=LinearLayout.VERTICAL;setPadding(ui.dp(10),ui.dp(10),ui.dp(10),ui.dp(8));ui.surface(this,8);isClickable=true;isFocusable=true}
                            tile.addView(ui.label(entry.preview,14f).apply {setPadding(0,0,0,0);gravity=Gravity.TOP;maxLines=5;ellipsize=android.text.TextUtils.TruncateAt.END},LinearLayout.LayoutParams(-1,0,1f))
                            if(selectingItems)ui.selectionCard(tile,entry.key in clipboardSelected)
                            tile.contentDescription=TextSafety.headCodePoints(entry.preview,60)+(if(selectingItems)if(entry.key in clipboardSelected)"，已勾选"else"，未勾选"else"，长按管理")
                            if(entry.pinned)tile.addView(ui.label("已置顶",10f).apply {setPadding(0,ui.dp(5),0,0);setTextColor(ui.theme.muted.toInt())})
                            tile.setOnClickListener {
                                if(!currentPanel()||(selectingItems&&!clipboardSelecting)){return@setOnClickListener}
                                feedback.tap(tile)
                                if(selectingItems){
                                    if(!clipboardSelected.add(entry.key))clipboardSelected.remove(entry.key)
                                    ui.selectionCard(tile,entry.key in clipboardSelected)
                                    tile.contentDescription=TextSafety.headCodePoints(entry.preview,60)+if(entry.key in clipboardSelected)"，已勾选"else"，未勾选"
                                    updateSelectionActions()
                                }else {
                                    val learn=privacy().learn&&prefs.flag("learning",true)
                                    clipboardWorker.execute {
                                        val text=runCatching {if(selected=="常用语")entry.key else ClipboardHistory(this@ModularImeService).text(entry.key)}
                                        main.post {if(currentPanel())text.onSuccess {value->insert(value){if(selected=="常用语")clipboardWorker.execute {runCatching {PhraseStore(this@ModularImeService).recordUse(value,learn)}}}}.onFailure {ui.notice("条目已变更，请刷新后重试")}}
                                    }
                                }
                            }
                            tile.setOnLongClickListener {if(!currentPanel())return@setOnLongClickListener true
                                feedback.tap(tile,"flick");clipboardSelecting=true;clipboardSelected.add(entry.key);showClipboard(false);true}
                            row.addView(tile,LinearLayout.LayoutParams(0,ui.dp(132),1f).apply {setMargins(ui.dp(4),ui.dp(4),ui.dp(4),ui.dp(4))})
                        }
                    }
                    return row
                    }
                }
            }
        }
    }
    private fun showPhrases(){clipboardTab="常用语";showClipboard()}
    private fun editPhrase(original:String?){
        val ui=root?:return
        if(phraseDraft!=null){ui.notice("请先保存或取消当前常用语");return}
        if(privacy().sensitive){ui.notice("私密输入中禁用常用语编辑");return}
        // Resolve only pre-existing host composition before changing the local write target.
        flushThen {
            cancelAsync();writer.finish();writer.forget();gate.newSession();engine.finish()
            frame=EngineFrame();en="";hardwareActive=false;ui.hardwareMode=false;toolOriginInk=false
            phraseDraft=PhraseDraftEditor(ui,original,{act("phrase_cancel")},{act("phrase_save")}){
                if(phraseDraft?.busy!=true){
                    cancelAsync(keepDraft=true);writer.finish();writer.forget();gate.newSession();engine.finish()
                    frame=EngineFrame();en="";beginEngine();ui.frame(frame)
                }
            }
            ui.phraseEditor(phraseDraft);beginEngine();ui.keyboard(mode,shift,enterLabel());ui.frame(frame)
        }
    }
    private fun closePhraseDraft(restart:Boolean=true){
        if(phraseDraft==null)return
        gate.newSession();engine.finish();writer.finish();phraseDraft=null;root?.phraseEditor(null)
        writer.forget();frame=EngineFrame();en=""
        if(restart)beginEngine()
    }
    private fun cancelPhraseDraft(){
        val draft=phraseDraft?:return
        if(draft.busy)return
        val cancel={cancelAsync(keepDraft=true);closePhraseDraft();clipboardSelecting=false;showPhrases()}
        if(draft.dirty)root?.confirmChange("放弃修改？","尚未保存的常用语将被丢弃。","放弃",cancel)else cancel()
    }
    private fun savePhraseDraft(){
        val draft=phraseDraft?:return
        if(draft.busy)return
        // Finalize ink/voice locally, then consume any outstanding ordered Rime spelling.
        flushThen {
            if(phraseDraft!==draft)return@flushThen
            backPanel();writer.finish()
            val value=draft.value
            runCatching {PhraseStore.validate(listOf(value))}.exceptionOrNull()?.let {root?.notice(it.message?:"常用语内容无效");return@flushThen}
            draft.busy=true
            localWorker.execute {
                val result=runCatching {val store=PhraseStore(this);if(draft.original==null)store.add(value)else store.update(draft.original,value)}
                main.post {
                    if(phraseDraft!==draft)return@post
                    draft.busy=false
                    result.onSuccess {cancelAsync(keepDraft=true);closePhraseDraft();clipboardSelecting=false;showPhrases();root?.notice("常用语已保存")}
                        .onFailure {root?.notice("保存失败，请重试；草稿已保留")}
                }
            }
        }
    }
    private fun showEmoji(){val ui=root?:return;cancelAi()
        if(!lexicalReady){ui.panel("表情","emoji").addView(ui.label(if(lexicalFailed)"表情词库暂时不可用"else"正在载入表情词库…",14f));return}
        val all=emojiItems
        val learn=personalLearning()
        val usage=(if(learn)paletteUsage("expressionUsage")else PaletteUsage()).apply {retainKeys(expressionValues)}
        val weights=CandidateWeights.merge(aiWords.weights(learn),if(learn)usage.weights()else emptyMap())
        val items=when(emojiCategory){
            // Filter old tone variants before the top-N limit, so they cannot crowd
            // valid default Emoji or kaomoji out of the frequently-used page.
            "常用"->(usage.ranked(listOf("😊","😂","🤣","🥰","😍","👍","❤️","🎉","🙏"))+weights.keys.filter {it in expressionValues})
                .distinct().sortedByDescending {weights[it]?:0.0}.take(60)
            "花样"->all.filter {it.contains("\u200d")}
            "手势"->all.filter {it.codePointAt(0) in 0x1f440..0x1f450 || it.codePointAt(0) in 0x1f590..0x1f596 || it.codePointAt(0) in 0x1f90c..0x1f90f || it.codePointAt(0) in 0x1faf0..0x1faff}
            "心形"->all.filter {it.codePointAt(0) in 0x1f493..0x1f49f || it.codePointAt(0) in listOf(0x2764,0x2763,0x1f90d,0x1f90e,0x1f9e1,0x1fa75,0x1fa76,0x1fa77)}
            "运动"->all.filter {it.codePointAt(0) in 0x1f3a0..0x1f3cf || it.codePointAt(0) in 0x26bd..0x26be || it.codePointAt(0) in 0x1f93a..0x1f94f}
            "植物"->all.filter {it.codePointAt(0) in 0x1f330..0x1f344 || it.codePointAt(0) in 0x1fab4..0x1fabb}
            "物品"->all.filter {it.codePointAt(0) in 0x1f4a0..0x1f4ff || it.codePointAt(0) in 0x1f9f0..0x1f9ff}
            "符号"->all.filter {it.codePointAt(0) in 0x2000..0x2bff || it.codePointAt(0) in 0x1f500..0x1f567}
            "旗帜"->all.filter {it.codePointAt(0) in 0x1f1e6..0x1f1ff || it.codePointAt(0) in 0x1f3f3..0x1f3f4}
            "黄脸"->all.filter {it.codePointAt(0) in 0x1f600..0x1f64f || it.codePointAt(0) in 0x1f910..0x1f92f || it.codePointAt(0) in 0x1f970..0x1f97a}
            "动物"->all.filter {it.codePointAt(0) in 0x1f400..0x1f43e || it.codePointAt(0) in 0x1f980..0x1f9ae}
            "美食"->all.filter {it.codePointAt(0) in 0x1f32d..0x1f37f || it.codePointAt(0) in 0x1f950..0x1f96f}
            "交通"->all.filter {it.codePointAt(0) in 0x1f680..0x1f6ff || it.codePointAt(0) in 0x1f3d4..0x1f3f0}
            else->all
        }
        val displayItems=kaomojiGroups[emojiCategory]?:items
        ui.emojiBoard(emojiCategory,listOf("常用","花样","黄脸","动物","手势","心形","运动","交通","美食","植物","物品","符号","旗帜","全部")+kaomojiGroups.keys,displayItems,kaomojiGroups.values.flatten().toSet(),{value->
            flushThen {val accepted=writer.commitObserved(value);if(accepted.verified)rememberChoice(value);scheduleAi()}
        },{emojiCategory=it;showEmoji()})
    }
    private fun paletteUsage(key:String):PaletteUsage {
        val reset=prefs.number("resetLearning",0)
        if(prefs.number("paletteLearningReset",0)!=reset){
            prefs.put("expressionUsage","");prefs.put("symbolUsage","");prefs.put("paletteLearningReset",reset)
        }
        return PaletteUsage(prefs.text(key))
    }
    private fun rememberExpression(value:String){if(value in expressionValues)rememberPalette("expressionUsage",value)}
    private fun rememberSymbol(value:String)=rememberPalette("symbolUsage",value)
    private fun rememberPalette(key:String,value:String){
        val usage=paletteUsage(key)
        if(usage.record(value,personalLearning()))prefs.put(key,usage.serialize())
    }
    private fun showSymbols(){val ui=root?:return;cancelAi()
        val symbols=when(symbolCategory){
            "常用"->paletteUsage("symbolUsage").ranked(listOf("#","（）","“”",":","*","/","+","!","《》",";","=","-","！","_","[]","()","?","%"))
            "邮箱"->listOf("@",".com",".cn",".net",".org","gmail.com","outlook.com","qq.com","163.com","126.com","-","_")
            "数字"->"0123456789０１２３４５６７８９一二三四五六七八九十百千万亿".map {it.toString()}
            "数学"->"＋－×÷＝≠≈≡≤≥±∞∑∏√∫∂∈∉∩∪∅∧∨¬∀∃⊂⊃⊆⊇∠⊥∥°′″".map {it.toString()}
            "序号"->"①②③④⑤⑥⑦⑧⑨⑩⑪⑫⑬⑭⑮⑯⑰⑱⑲⑳ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ".map {it.toString()}
            "拼音"->"āáǎàēéěèīíǐìōóǒòūúǔùüǖǘǚǜńňǹɑɡ".map {it.toString()}
            "日文"->"あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわをんアイウエオカキクケコサシスセソタチツテトナニヌネノハヒフヘホマミムメモヤユヨラリルレロワヲン".map {it.toString()}
            "音标"->listOf("iː","ɪ","e","æ","ɑː","ɒ","ɔː","ʊ","uː","ʌ","ɜː","ə","eɪ","aɪ","ɔɪ","əʊ","aʊ","ɪə","eə","ʊə","θ","ð","ʃ","ʒ","ŋ","tʃ","dʒ","ˈ","ˌ")
            "希腊"->"ΑΒΓΔΕΖΗΘΙΚΛΜΝΞΟΠΡΣΤΥΦΧΨΩαβγδεζηθικλμνξοπρστυφχψω".map {it.toString()}
            "拉丁"->"ÀÁÂÃÄÅÆÇÈÉÊËÌÍÎÏÐÑÒÓÔÕÖØÙÚÛÜÝÞßàáâãäåæçèéêëìíîïðñòóôõöøùúûüýþÿ".map {it.toString()}
            "制表"->"─━│┃┌┐└┘├┤┬┴┼┏┓┗┛┣┫┳┻╋═║╔╗╚╝╠╣╦╩╬".map {it.toString()}
            "箭头"->"←↑→↓↔↕↖↗↘↙⇐⇑⇒⇓⇔⇕↩↪↶↷".map {it.toString()}
            "货币"->"¥￥$€£¢₩₽₹฿₫₺₴₱₦₿".map {it.toString()}
            "英文"->listOf("!","?",",",".",";",":","@","#","$","%","&","*","+","-","/","_","=","\\","|","~","()","[]","{}","<>","\"\"","''")
            "网址"->listOf("https://","http://","www.",".com",".cn",".net",".org","/","@",".","-","_")
            else->listOf("，","。","？","！","、","：","；","…","——","·","（）","【】","《》","“”","‘’","￥","「」","『』","〈〉")
        }
        val pairs=setOf("()","[]","{}","<>","\"\"","''","（）","【】","《》","“”","‘’","「」","『』","〈〉")
        ui.symbolBoard(symbolCategory,symbolsLocked,listOf("常用","中文","英文","网址","邮箱","数字","数学","序号","拼音","日文","音标","希腊","拉丁","制表","箭头","货币"),symbols.map {it to (if(it in pairs)"pair:$it"else"symbol:$it")})
    }
    private fun showHaptics(){val ui=root?:return;cancelAi();val box=ui.panel("音效与振动","haptics",340)
        box.addView(Switch(this).apply {text="按键音效";isChecked=prefs.flag("sound");setTextColor(ui.theme.label.toInt());setOnCheckedChangeListener {_,v->prefs.put("sound",v);feedback.reload()}},LinearLayout.LayoutParams(-1,ui.dp(40)))
        val tones=HorizontalScrollView(this);val toneRow=LinearLayout(this);tones.addView(toneRow);box.addView(tones,LinearLayout.LayoutParams(-1,ui.dp(42)))
        Feedback.presets.forEach {(id,label)->toneRow.addView(ui.button((if(prefs.text("soundPreset","system")==id)"✓ "else"")+label){prefs.put("soundPreset",id);feedback.reload();showHaptics()},LinearLayout.LayoutParams(ui.dp(76),-1))}

        val enabled=Switch(this).apply {text="按键振动";isChecked=prefs.flag("haptic",true);setTextColor(ui.theme.label.toInt());setOnCheckedChangeListener {_,v->prefs.put("haptic",v)}};box.addView(enabled)
        val group=RadioGroup(this);val policy=prefs.text("vibrationPolicy","follow_dnd")
        listOf("始终振动" to "always","跟随系统勿扰" to "follow_dnd").forEach {(label,value)->group.addView(RadioButton(this).apply {text=label;setTextColor(ui.theme.label.toInt());isChecked=policy==value;setOnClickListener {prefs.put("vibrationPolicy",value)}})};box.addView(group)
        val duration=ui.label("振动时长 · "+prefs.number("vibrationMs",8)+" ms",13f);box.addView(duration)
        box.addView(SeekBar(this).apply {max=40;progress=prefs.number("vibrationMs",8);setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onStartTrackingTouch(s:SeekBar){};override fun onStopTrackingTouch(s:SeekBar){feedback.tap(s)};override fun onProgressChanged(s:SeekBar,v:Int,from:Boolean){if(from){prefs.put("vibrationMs",v);duration.text="振动时长 · $v ms"}}})})
    }
    private fun showToolbar(){val ui=root?:return;cancelAi();ToolbarEditor(ui){backPanel()}}
    private fun showVoice(){val ui=root?:return;inkSpelling=emptyList();auxiliary.cancel();clearAssociations();predictionEligibility.clear();inlineAnchor=null;cancelAi()
        if(privacy().sensitive){ui.notice("私密输入中禁用语音服务");return}
        if(!voiceReady()){ui.notice(speechUnavailableMessage());return}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){startActivity(Intent(this,MicrophonePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return}
        speechRevision++;closeSpeech();cancelInkRequest();inkRevision++;inkCanvas?.clearSilently();inkCanvas=null;inkInput=null;writer.finish();ui.resetGhosts()
        lateinit var voice:VoicePanel
        var pendingPrompt:WakeTriggers.Rule?=null
        fun begin(){
            if(writer.hasPendingCompletion){voice.status("正在确认上次文字，请稍后录音");return}
            cancelWork();val ticket=++speechRevision;val session=gate.stamp();val anchor=writer.context(160)
            val continued=pendingPrompt
            val wake=WakeTriggers.VoiceSession(if(wakeEnabled())WakeTriggers.voiceRules(triggerRules())else emptyList())
            fun valid()=active&&viewVisible&&gate.sameEditor(session)&&ticket==speechRevision&&ui.panel=="voice"&&!privacy().sensitive
            voice.began()
            startSpeech({value,done->if(valid()){
                if(writer.context(160)!=anchor){speechRevision++;closeSpeech();writer.finish();voice.ended();voice.status("光标已变化，点击开始重新录音");return@startSpeech}
                val routed=if(continued!=null&&wakeEnabled())WakeTriggers.Route.Prompt(WakeTriggers.Match(continued,value.trim()),false,done)else wake.update(value,done,wakeEnabled())
                consumeVoiceRoute(routed,done,voice){pendingPrompt=it}

            }},{msg->if(valid())voice.status(msg)},{level->if(valid())voice.level(level)},language=speechLanguage(),ended={if(valid())finishVoiceRecognition(voice)})
        }
        voice=VoicePanel(ui,{prefs.text("speechLanguage","keyboard")},{id->prefs.put("speechLanguage",id);prewarmSpeech()},{begin();if(pendingPrompt!=null)voice.assistantPrompt("")},{stopSpeech()},{pendingPrompt=null;speechRevision++;closeSpeech();writer.finish();voice.transcription()},{stopVoiceAssistant()})
        voicePanel=voice
        begin()
    }
    private fun finishVoiceRecognition(voice:VoicePanel){
        if(workVoice&&workStreaming||voice.working)return
        // A final transcription already finished its composition. Error/stop completion
        // still finalizes a partial once, without another host mutation on ended().
        if(writer.composing.isNotEmpty())writer.finish()
        voice.ended();renderDraft()
    }
    /** Called only after the recorder's editor/revision/privacy guard; instructions never compose. */
    private fun consumeVoiceRoute(route:WakeTriggers.Route,done:Boolean,voice:VoicePanel,pending:(WakeTriggers.Rule?)->Unit){
        when(route){
            is WakeTriggers.Route.Transcribe->{
                if(done&&speechFinalTranscript==route.text)return
                if(done)speechFinalTranscript=route.text
                voice.transcription()
                if(route.text.isNotBlank()||done)writer.compose(speechDisplay(route.text))
                renderDraft();if(done){
                    if(writer.composing.isNotEmpty())writer.finish()
                    addSpeechExpression(route.text,voice)
                    if(assistantDraft!=null){
                        renderDraft()
                    }
                }
            }
            WakeTriggers.Route.Wait->{if(writer.composing.isNotEmpty())writer.compose("")}
            is WakeTriggers.Route.Prompt->{
                if(writer.composing.isNotEmpty())writer.compose("")
                voice.assistantPrompt(route.match.prompt)
                if(route.first)root?.let {feedback.tap(it,"flick")}
                if(route.done){
                    voicePanel=voice
                    writer.finish();voice.ended();speechRevision++;closeSpeech()
                    if(route.match.prompt.isBlank()){pending(route.match.rule);voice.awaitPrompt()}
                    else {pending(null);startVoiceWriting(route.match.prompt)}
                }
            }
        }
    }
    private fun showInk(){lastInputWasInk=true;inkSpelling=emptyList();val ui=root?:return;cancelAi();closeSpeech();cancelInkRequest();inkCanvas?.clearSilently();val ticket=++inkRevision
        if(privacy().sensitive){ui.notice("私密输入中暂不启用手写学习以外的识别后端");return}
        val lang=if(mode==InputMode.EN26)"en-US"else"zh-Hans"
        if(!ResourcePreparation.inkJson().optBoolean(lang)){ui.notice("手写模型未就绪，请在 App 下载完成后使用");return}
        writer.finish();ui.resetGhosts()
        val box=ui.panel("手写","ink",if(inkExpanded)64 else ui.keyboardHeight()+32);ui.inkToolbar()
        val status=ui.label("检查手写语言模型…",12f);box.addView(status,LinearLayout.LayoutParams(-1,ui.dp(20)))
        val inkColor=prefs.inkColor()
        val canvas=InkCanvas(this,inkColor,{inkInput?.finishCurrent();inkSpelling=emptyList();changed()},prefs.flag("animations",true)){strokes ->
            cancelInkRequest();clearAssociations();ui.inkToolbar()
            if(strokes.isNotEmpty()){
                val s=gate.stamp();val request=inkRequest;val work=Runnable {
                    if(ticket!=inkRevision || request!=inkRequest || ui.panel!="ink")return@Runnable
                    inkTask=null
                    ink.recognize(strokes,lang){words,error->
                        if(active&&viewVisible&&gate.sameEditor(s)&&ticket==inkRevision&&request==inkRequest&&ui.panel=="ink") {
                            status.text=error?:"停笔预览 · 选词替换当前字"
                            inkSpelling=words
                            if(words.isNotEmpty())inkInput?.preview(words.first())
                            ui.candidateOnly(words){word->if(ticket==inkRevision && request==inkRequest){
                                if(inkInput?.choose(word)?.submitted==true){
                                    inkSpelling=emptyList();changed();markCommitted(CommitOrigin.INK);showAssociations();renderDraft()
                                }else ui.notice("编辑器未接收手写候选，请检查输入框")
                            }}
                            if(wakeEnabled()){
                                val wakeContext=writer.context(28)
                                WakeTriggers.text("",words,triggerRules(),wakeContext)?.let {entry->
                                ui.setKeywordEntry("${entry.rule.word} · AI"){
                                    if(ticket==inkRevision&&request==inkRequest&&wakeEnabled()){
                                        if(writer.context(28)!=wakeContext){ui.notice("输入位置已变化，请重新选择");return@setKeywordEntry}
                                        inkInput?.choose("")
                                        if(entry.eraseTail.isNotEmpty()&&!writer.replaceTail(entry.eraseTail,"")){ui.notice("编辑器未接收唤醒词操作，请重试");return@setKeywordEntry}
                                        inkSpelling=emptyList();changed();invokeWake(entry.rule.action)
                                    }
                                }
                            }}
                            scheduleAi()
                        }
                    }
                };inkTask=work;main.postDelayed(work,450)
            }
        };canvas.splitGapPercent=if(ui.splitLayout&&!inkExpanded)prefs.number("splitGap",18)else 0
        inkCanvas=canvas;inkInput=HandwritingSession(writer,canvas,::cancelInkRequest)
        if(inkExpanded)ui.fullscreenInk(canvas)else {
            val area=LinearLayout(this);box.addView(area,LinearLayout.LayoutParams(-1,0,1f));area.addView(canvas,LinearLayout.LayoutParams(0,-1,1f))
            val side=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL};area.addView(side,LinearLayout.LayoutParams(ui.dp(46),-1))
            side.addView(ui.actionKey("删除","backspace","backspace"),LinearLayout.LayoutParams(-1,0,1f))
            listOf("，","。","？","！").forEach {mark->side.addView(ui.button(mark){writer.finish();canvas.clearSilently();cancelInkRequest();changed();writer.commit(mark);ui.inkToolbar()},LinearLayout.LayoutParams(-1,0,1f))}
        }
        val row=if(ui.splitLayout)me.djyx.modularime.ui.SplitPanelRow(ui,8)else LinearLayout(this)
        val controls=if(ui.splitLayout)listOf(Triple("符","symbols",""),Triple("123","numbers",""),Triple(if(inkExpanded)"全/半"else"半/全","ink_toggle",""),Triple("","space","space"),Triple("","space","space"),Triple("。","period",""),Triple("中/英","language",""),Triple("","enter","enter"))
            else listOf(Triple("符","symbols",""),Triple("123","numbers",""),Triple(if(inkExpanded)"全/半"else"半/全","ink_toggle",""),Triple("","space","space"),Triple("中/英","language",""),Triple("","enter","enter"))
        controls.forEach {(label,id,icon)->
            val key=ui.actionKey(label,id,icon)
            if(row is me.djyx.modularime.ui.SplitPanelRow)row.cell(key)else row.addView(key,LinearLayout.LayoutParams(0,-1,if(id=="space")1.6f else 1f))
            if(id=="ink_toggle")key.setOnLongClickListener {showInkColors();true}
        };box.addView(row,LinearLayout.LayoutParams(-1,ui.dp(48)))
        status.setOnClickListener {showInkColors()};status.contentDescription="手写状态，点击设置笔迹颜色"
        ink.ready(lang){ready->if(ticket==inkRevision)status.text=if(ready)"${if(lang=="zh-Hans")"中文"else"English"}手写 · 笔迹颜色"else"请在设置 → 手写下载语言模型"}
    }
    private fun showInkColors(){val ui=root?:return
        cancelInkRequest();inkRevision++;writer.finish();ui.resetGhosts();val box=ui.panel("笔迹颜色","ink_color",300)
        val initial=prefs.inkColor()
        val values=intArrayOf(android.graphics.Color.red(initial),android.graphics.Color.green(initial),android.graphics.Color.blue(initial))
        val preview=ui.label("写下你的颜色",24f).apply {gravity=Gravity.CENTER;setTextColor(initial)};box.addView(preview,LinearLayout.LayoutParams(-1,ui.dp(60)))
        val channels=listOf("红","绿","蓝")
        channels.forEachIndexed {index,name->
            val row=LinearLayout(this);val label=ui.label("$name · "+values[index],12f);row.addView(label,LinearLayout.LayoutParams(ui.dp(75),-1))
            row.addView(SeekBar(this).apply {max=255;progress=values[index];setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onStartTrackingTouch(s:SeekBar){}
                override fun onStopTrackingTouch(s:SeekBar){}
                override fun onProgressChanged(s:SeekBar,v:Int,from:Boolean){if(from){values[index]=v;label.text="$name · $v";preview.setTextColor(android.graphics.Color.rgb(values[0],values[1],values[2]))}}
            })},LinearLayout.LayoutParams(0,-1,1f));box.addView(row,LinearLayout.LayoutParams(-1,ui.dp(45)))
        }
        box.addView(ui.button("跟随主题"){prefs.put("inkColor","auto");showInk()},LinearLayout.LayoutParams(-1,ui.dp(44)))
        box.addView(ui.button("完成"){prefs.put("inkColor","#%06X".format(android.graphics.Color.rgb(values[0],values[1],values[2]) and 0xffffff));showInk()},LinearLayout.LayoutParams(-1,ui.dp(44)))
    }
}
