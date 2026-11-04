package me.djyx.modularime.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.*
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.AppearancePreferences
import java.io.File

/** Three geometry-independent areas: transparent ghosts, fixed candidate/toolbar slot, keyboard. */
class KeyboardRoot(context:Context,val prefs:AppPrefs,val feedback:Feedback,val action:(String)->Unit):LinearLayout(context) {
    val d=resources.displayMetrics.density
    var theme=prefs.theme();private set
    private val ghosts=CompositionOverlay(context,action)
    private val completion=CompletionPreview(this)
    private var completionText=""
    fun completionPreview(text:String){completionText=text;completion.clear();ghosts.completionText(text)}
    fun completionCursor(info:android.view.inputmethod.CursorAnchorInfo?){ghosts.completionText(if(completion.show(completionText,info))""else completionText)}
    override fun onDetachedFromWindow(){viewTreeObserver.removeOnPreDrawListener(hardwarePreDraw);completionPreview("");heightMotion.cancel();joystickOwner?.let {showCursorJoystick(it,false)};super.onDetachedFromWindow()}
    val preedit get()=ghosts.preedit
    val ai get()=ghosts.ai
    private val slot=FrameLayout(context)
    val candidateContentView:View get()=slot
    /** Screen IME badges align with the composition lane; hardware uses its compact menu anchor. */
    val aiNoticeAnchorView:View get()=if(hardwareMode||fullInk)slot else ghosts
    var aiNoticeCaret:android.graphics.Rect?=null;private set
    fun undoCursor(info:android.view.inputmethod.CursorAnchorInfo?){
        val visible=info!=null&&info.selectionStart>=0&&info.selectionStart==info.selectionEnd&&
            info.insertionMarkerFlags and android.view.inputmethod.CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION!=0
        val points=if(visible)floatArrayOf(info!!.insertionMarkerHorizontal,info.insertionMarkerTop,info.insertionMarkerHorizontal,info.insertionMarkerBottom)else null
        if(points!=null)info!!.matrix.mapPoints(points)
        val next=points?.takeIf {it.all {p->p.isFinite()&&kotlin.math.abs(p)<1_000_000}&&it[3]>it[1]}?.let {
            android.graphics.Rect(it[0].toInt(),it[1].toInt(),it[2].toInt(),it[3].toInt())
        }
        if(aiNoticeCaret!=next){aiNoticeCaret=next;invalidate()}
    }
    private val hardwareMenu by lazy {HardwareCandidateMenu(this)}
    private var hardwareLanguage=InputMode.ZH26
    var hardwareMenuPreedit=false
    private var hardwareDisplay=EngineFrame()
    private var hardwareSelection=0
    private var hardwarePrevious=false
    private var hardwareNext=false
    fun hardwareCandidates(value:EngineFrame,selected:Int=0,previous:Boolean=false,next:Boolean=value.hasNext){
        if(!hardwareMode)return
        hardwareDisplay=value;hardwareSelection=selected;hardwarePrevious=previous;hardwareNext=next
        hardwareMenu.bind(value,selected,previous,next,hardwareLanguage,aiCandidateText){aiCandidateTap?.invoke()};mountSlot(hardwareMenu)
        applySurfaceVisibility();requestLayout();onFloatingGeometryChanged()
    }
    private val body=FrameLayout(context)
    val keyboardContentView:View get()=body
    private val accessory=LinearLayout(context)
    private var phraseEditor:View?=null
    private var assistantEditor:View?=null
    fun assistantEditor(view:View?){
        if(assistantEditor===view)return
        assistantEditor?.let(::removeView);assistantEditor=view
        if(view!=null)addView(view,1,LayoutParams(-1,-2))
        applyWidth();requestLayout()
    }
    fun phraseEditor(view:View?){
        phraseEditor?.let(::removeView);phraseEditor=view
        if(view!=null)addView(view,1,LayoutParams(-1,dp(134)))
        applyWidth();requestLayout()
    }
    private var joystickOwner:View?=null
    private val joystickPaint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private var joystickFromX=0f;private var joystickFromY=0f;private var joystickX=0f;private var joystickY=0f
    private val joystickOverlay=object:View(context){override fun onDraw(canvas:android.graphics.Canvas){
        joystickPaint.color=theme.accent.toInt();joystickPaint.style=android.graphics.Paint.Style.STROKE;joystickPaint.strokeWidth=1.5f*d;joystickPaint.alpha=175
        canvas.drawCircle(joystickFromX,joystickFromY,9*d,joystickPaint);canvas.drawLine(joystickFromX,joystickFromY,joystickX,joystickY,joystickPaint)
        joystickPaint.style=android.graphics.Paint.Style.FILL;joystickPaint.alpha=50;canvas.drawCircle(joystickX,joystickY,15*d,joystickPaint);joystickPaint.alpha=255;canvas.drawCircle(joystickX,joystickY,4*d,joystickPaint)
    }}.apply {importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO;isClickable=false}
    internal val joystickIndicatorVisible get()=joystickOwner!=null
    /** Root overlay draws after key caps, including a space drag that crosses another row. */
    internal fun showCursorJoystick(source:View,active:Boolean,startX:Float=0f,startY:Float=0f,x:Float=0f,y:Float=0f):Boolean {
        if(!active){if(joystickOwner===source){overlay.remove(joystickOverlay);joystickOwner=null};return false}
        var parent=source.parent
        while(parent!==this&&parent is View)parent=parent.parent
        if(parent!==this||width<=0||height<=0)return false
        val rect=android.graphics.Rect(0,0,source.width,source.height);offsetDescendantRectToMyCoords(source,rect)
        joystickFromX=rect.left+startX;joystickFromY=rect.top+startY;joystickX=rect.left+x;joystickY=rect.top+y
        if(joystickOwner==null)overlay.add(joystickOverlay)
        joystickOwner=source;joystickOverlay.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));joystickOverlay.layout(0,0,width,height);joystickOverlay.invalidate();return true
    }
    private var accessorySignature=""
    private var canvas:LinearLayout?=null
    private var typingExtraWidthPx=0
    private val spacingBackdrop=android.graphics.Rect()
    private val spacingBackdropPaint=android.graphics.Paint()
    private var spacingBackdropPhoto:KeyboardImageDrawable?=null
    /** Compact key spacing leaves gutters inside the original keyboard footprint. */
    private fun spacingBackdropBounds(out:android.graphics.Rect):Boolean {
        out.setEmpty()
        if(canvas==null||typingExtraWidthPx>=0||hardwareMode||captureCompact||body.visibility!=VISIBLE||body.width<=0||body.height<=0)return false
        out.set(body.left+typingExtraWidthPx/2,body.top,
            body.right-(typingExtraWidthPx-typingExtraWidthPx/2),body.bottom)
        return !out.isEmpty
    }
    override fun dispatchDraw(target:android.graphics.Canvas){
        if(spacingBackdropBounds(spacingBackdrop)){
            spacingBackdropPaint.color=theme.canvas.toInt()
            target.drawRect(spacingBackdrop.left.toFloat(),body.top.toFloat(),body.left.toFloat(),body.bottom.toFloat(),spacingBackdropPaint)
            target.drawRect(body.right.toFloat(),body.top.toFloat(),spacingBackdrop.right.toFloat(),body.bottom.toFloat(),spacingBackdropPaint)
            spacingBackdropPhoto?.let {photo->
                val saved=target.save()
                target.clipOutRect(body.left.toFloat(),body.top.toFloat(),body.right.toFloat(),body.bottom.toFloat())
                photo.bounds=spacingBackdrop;photo.draw(target);target.restoreToCount(saved)
            }
        }
        super.dispatchDraw(target)
    }
    var hardwareMode=false
        set(value){if(field!=value){field=value;if(value)panel="";applySurfaceVisibility();applyWidth();renderAccessory();frame(lastFrame);requestLayout();onFloatingGeometryChanged()}}
    var featureAvailability:(String)->Boolean={true}
        set(value){field=value;refreshAvailability()}
    private val gatedActions=setOf("voice","ink","ink_half","ink_full","undo","redo")
    fun refreshAvailability(){
        updateAvailability(this)
        // A cached toolbar may be detached while candidates are shown when models become ready.
        toolbarRow?.takeIf {it.parent==null}?.let(::updateAvailability)
    }
    private fun updateAvailability(view:View){
        val id=if(view is KeyView)view.spec.action else view.tag as? String
        if(id in gatedActions){val enabled=featureAvailability(id!!)
            if(id in setOf("undo","redo")){if(view is KeyView)view.setActionAvailable(enabled)else {view.isEnabled=true;view.alpha=if(enabled)1f else .35f}}
            else {if(!enabled&&view is KeyView){view.gestureCleanup?.invoke();view.resetTransientState()};view.isEnabled=enabled;view.alpha=if(enabled)1f else .35f}
        }
        if(view is android.view.ViewGroup)for(i in 0 until view.childCount)updateAvailability(view.getChildAt(i))
    }
    private var hardwareCaretX=Float.NaN
    private var hardwareCaretTop=Float.NaN
    private var hardwareCaretBottom=Float.NaN
    private var hardwareEditorBounds:android.graphics.RectF?=null
    private val hardwareOrigin=IntArray(2)
    private val hardwareViewport=android.graphics.Rect()
    private val hardwarePreDraw=android.view.ViewTreeObserver.OnPreDrawListener {
        // Ancestor/window movement can happen without another cursor notification or a
        // child layout. Reproject the screen anchor just before this frame is drawn.
        if(hardwareMode)positionHardwareCandidates(notify=true)
        true
    }
    fun hardwareAnchor(info:android.view.inputmethod.CursorAnchorInfo?){
        val visible=info!=null&&info.insertionMarkerFlags and android.view.inputmethod.CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION!=0&&info.insertionMarkerHorizontal.isFinite()&&info.insertionMarkerTop.isFinite()&&info.insertionMarkerBottom.isFinite()
        val editor=if(android.os.Build.VERSION.SDK_INT>=33)info?.editorBoundsInfo?.editorBounds else null
        hardwareEditorBounds=editor?.takeUnless {it.isEmpty}?.let {android.graphics.RectF(it).apply {info!!.matrix.mapRect(this)}}
        if(info==null||!visible&&(editor==null||editor.isEmpty)){hardwareCaretX=Float.NaN;hardwareCaretTop=Float.NaN;hardwareCaretBottom=Float.NaN;requestLayout();return}
        val points=if(visible)floatArrayOf(info.insertionMarkerHorizontal,info.insertionMarkerTop,info.insertionMarkerHorizontal,info.insertionMarkerBottom)
            else floatArrayOf(editor!!.left,editor.top,editor.left,editor.bottom)
        info.matrix.mapPoints(points)
        // Keep screen coordinates: the IME may still be expanding from its docked size.
        hardwareCaretX=points[0];hardwareCaretTop=minOf(points[1],points[3]);hardwareCaretBottom=maxOf(points[1],points[3])
        requestLayout();onFloatingGeometryChanged()
    }
    private fun positionHardwareCandidates(notify:Boolean=false){
        if(width<=0||height<=0)return
        getLocationOnScreen(hardwareOrigin)
        hardwareViewport.set(0,0,width,height)
        if(isAttachedToWindow){
            val visible=android.graphics.Rect();getWindowVisibleDisplayFrame(visible)
            visible.offset(-hardwareOrigin[0],-hardwareOrigin[1])
            if(!visible.isEmpty)hardwareViewport.intersect(visible)
            // VisibleDisplayFrame is not sufficient on edge-to-edge IME windows.
            if(android.os.Build.VERSION.SDK_INT>=30){
                val bars=rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                if(bars!=null){
                    val windowOrigin=IntArray(2);rootView.getLocationOnScreen(windowOrigin)
                    val safe=android.graphics.Rect(windowOrigin[0]+bars.left-hardwareOrigin[0],windowOrigin[1]+bars.top-hardwareOrigin[1],
                        windowOrigin[0]+rootView.width-bars.right-hardwareOrigin[0],windowOrigin[1]+rootView.height-bars.bottom-hardwareOrigin[1])
                    if(!safe.isEmpty)hardwareViewport.intersect(safe)
                }
            }
        }
        val bounds=hardwareViewport
        var anchorTop=hardwareCaretTop-hardwareOrigin[1]-bounds.top
        var anchorBottom=hardwareCaretBottom-hardwareOrigin[1]-bounds.top
        // Prefer clearing the whole compact input box (including padding). A large
        // document/textarea instead follows the active line; never anchor to its far edge.
        hardwareEditorBounds?.let {editor->
            val top=editor.top-hardwareOrigin[1]-bounds.top;val bottom=editor.bottom-hardwareOrigin[1]-bounds.top
            val fitsAbove=top-slot.measuredHeight-dp(6)>=dp(8)
            val fitsBelow=bottom+slot.measuredHeight+dp(6)<=bounds.height()-dp(8)
            if(editor.height()<=maxOf(slot.measuredHeight,dp(120))&&top<=anchorTop&&bottom>=anchorBottom&&(fitsAbove||fitsBelow)){
                anchorTop=top;anchorBottom=bottom
            }
        }
        val placement=HardwareCandidates.place(bounds.width(),bounds.height(),slot.measuredWidth,slot.measuredHeight,
            hardwareCaretX-hardwareOrigin[0]-bounds.left,anchorTop,anchorBottom,dp(8),dp(6))
        val x=placement.x+bounds.left;val y=placement.y+bounds.top
        val moved=slot.left!=x||slot.top!=y||slot.width!=slot.measuredWidth||slot.height!=slot.measuredHeight
        if(moved){slot.layout(x,y,x+slot.measuredWidth,y+slot.measuredHeight);if(notify)onFloatingGeometryChanged()}
    }
    private fun hardwareCandidatesVisible()=HardwareCandidates.showIdle(prefs.text("hardwareIdleIndicator","always"))||lastFrame.raw.isNotEmpty()||aiCandidateText.isNotEmpty()
    private fun applySurfaceVisibility(){
        if(hardwareMode||!prefs.hasBackground()||!prefs.flag("backgroundToolbar")||imageCache==null)
            slot.setBackgroundColor(if(hardwareMode)Color.TRANSPARENT else theme.candidate.toInt())
        ghosts.visibility=if(hardwareMode)GONE else VISIBLE
        body.visibility=if(hardwareMode)GONE else VISIBLE
        accessory.visibility=if(hardwareMode)GONE else VISIBLE
        floatingHandle.visibility=if(floatingMode)VISIBLE else GONE
        slot.visibility=if(!hardwareMode||hardwareCandidatesVisible())VISIBLE else INVISIBLE
    }
    private var globalInk:GlobalInkArea?=null
    var onGlobalInkStarted:(InkCanvas)->Unit={}
    var onGlobalInkStrokes:(InkCanvas,List<List<me.djyx.modularime.handwriting.InkProvider.Point>>)->Unit={_,_->}
    var onGlobalInkFinished:(InkCanvas)->Unit={}
    fun endGlobalInk(){globalInk?.endInk()}
    val floatingMode get()=prefs.text("layout","full")=="floating"&&!hardwareMode&&!captureCompact&&!fullInk
    val splitLayout get()=prefs.text("layout","full")=="split"&&!hardwareMode
    var onFloatingGeometryChanged:()->Unit={}
    private var floatingViewport=0
    private var floatingAdjusting=false
    private var floatTop=0
    private var dragStartX=50;private var dragStartY=0;private var resizeStartWidth=70;private var resizeStartHeight=100
    private var resizeLeft=0;private var resizeTop=0
    private var floatingLive:MutableMap<String,Int>?=null
    private fun floatValue(key:String,default:Int)=floatingLive?.get(key)?:prefs.number(key,default)
    private fun floatPosition(key:String,default:Int)=floatingLive?.get(key)?:prefs.number(key+"Fine",prefs.number(key,default)*100)
    private fun beginFloating(){floatingLive=mutableMapOf("floatX" to prefs.number("floatXFine",prefs.number("floatX",50)*100),"floatY" to prefs.number("floatYFine",prefs.number("floatY",0)*100),"floatWidth" to prefs.number("floatWidth",70),"floatHeight" to prefs.number("floatHeight",100))}
    private fun endFloating(){
        val values=floatingLive?:return
        // Persist once after the gesture, not several preference callbacks per move.
        prefs.raw.edit().apply {values.forEach {(key,value)->
            if(key=="floatX"||key=="floatY"){putInt(key+"Fine",value);putInt(key,value/100)}else putInt(key,value)
        }}.apply()
        floatingLive=null;requestLayout();onFloatingGeometryChanged()
    }
    private val floatingMoveHandle=FloatingKeyboardHandle(context,{
        beginFloating();dragStartX=floatPosition("floatX",50);dragStartY=floatPosition("floatY",0)
    },{dx,dy->moveFloating(dx,dy)},{setFloatingAdjusting(!floatingAdjusting)},::endFloating)
    private val floatingResize=FloatingKeyboardResize(context,{
        beginFloating();resizeStartWidth=floatValue("floatWidth",70);resizeStartHeight=floatValue("floatHeight",100);resizeLeft=slot.left;resizeTop=floatTop
    },{dx,dy->resizeFloating(dx,dy)},::endFloating)
    private val floatingHandle=FrameLayout(context).apply {
        addView(floatingMoveHandle,FrameLayout.LayoutParams(-1,-1))
        addView(floatingResize,FrameLayout.LayoutParams(dp(32),-1,Gravity.RIGHT))
    }
    fun setFloatingViewportHeight(value:Int){if(floatingViewport!=value){floatingViewport=value;requestLayout()}}
    fun refreshLayoutGeometry(){applyWidth();renderAccessory();if(canvas!=null)body.layoutParams.height=typingHeightPx();requestLayout();onFloatingGeometryChanged()}
    fun setFloatingAdjusting(value:Boolean){
        floatingAdjusting=value
        floatingResize.alpha=if(value)1f else .45f
        body.foreground=if(floatingMode&&value)GradientDrawable().apply {setColor(Color.TRANSPARENT);setStroke(dp(1),theme.accent.toInt())}else null
        floatingMoveHandle.adjusting=value;floatingMoveHandle.invalidate();requestLayout()
    }
    private fun floatingContentHeight()=listOfNotNull(ghosts,floatingHandle,phraseEditor,assistantEditor,slot,body,accessory).filter {it.visibility!=GONE}.sumOf {it.measuredHeight}
    private fun moveFloating(dx:Float,dy:Float){
        val spareX=(width-slot.width).coerceAtLeast(1)
        val spareY=(height-floatingContentHeight()).coerceAtLeast(1)
        floatingLive?.put("floatX",(dragStartX+dx*10000/spareX).toInt().coerceIn(0,10000))
        floatingLive?.put("floatY",(dragStartY-dy*10000/spareY).toInt().coerceIn(0,10000))
        applyWidth();requestLayout();onFloatingGeometryChanged()
    }
    private fun resizeFloating(dx:Float,dy:Float){
        val values=floatingLive?:return
        values["floatWidth"]=(resizeStartWidth+dx*100/floatingBaseWidth()).toInt().coerceIn(45,90)
        values["floatHeight"]=(resizeStartHeight+dy*100/dp(rowHeight()*4).coerceAtLeast(1)).toInt().coerceIn(65,125)
        val newWidth=floatingBaseWidth()*values.getValue("floatWidth")/100
        val newHeight=floatingContentHeight()-body.measuredHeight+dp(baseKeyboardHeight())
        values["floatX"]=(resizeLeft*10000/(width-newWidth).coerceAtLeast(1)).coerceIn(0,10000)
        values["floatY"]=(10000-resizeTop*10000/(height-newHeight).coerceAtLeast(1)).coerceIn(0,10000)
        refreshLayoutGeometry()
    }
    private val imageWorker=java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main=android.os.Handler(android.os.Looper.getMainLooper())
    private var imageTicket=0L
    private var disposed=false
    private var imageStamp=-1L
    private var imageLoadingStamp=-1L
    private var imageCache:KeyboardBackground?=null
    fun dispose(){completionPreview("");joystickOwner?.let {showCursorJoystick(it,false)};disposed=true;imageTicket++;heightMotion.cancel();imageWorker.shutdown();imageCache=null;main.removeCallbacksAndMessages(null)}
    var onHeightMotion: (Boolean)->Unit = {}
    private val heightMotion=HeightMotion(this){onHeightMotion(it)}
    var captureCompact=false;private set
    private var heightRevision=0L
    private fun animateHeights(targets:List<Pair<View,Int>>,animate:Boolean=true,done:()->Unit={}){
        heightRevision++;val revision=heightRevision
        heightMotion.to(targets,animate&&prefs.flag("animations",true)){if(!disposed&&revision==heightRevision)done()}
    }
    /** Resize the actual IME window, so adjustResize hosts reveal their conversation. */
    fun collapseForCapture(done:()->Unit){
        captureCompact=true;panel="capture";assistantEditor?.visibility=GONE;ghosts.collapseForCapture(true);clearAi();ghosts.frame(EngineFrame());slot.removeAllViews()
        val bar=LinearLayout(context)
        bar.addView(label("正在准备截图…",14f),LayoutParams(0,-1,1f))
        bar.addView(actionKey("取消截图","capture_cancel","return"),LayoutParams(dp(48),-1))
        slot.addView(bar,FrameLayout.LayoutParams(-1,-1))
        animateHeights(listOf(body to 0,ghosts to 0,accessory to 0)){val settled=heightRevision;postDelayed({if(captureCompact&&!disposed&&settled==heightRevision)done()},120)}
    }
    fun prepareAgentCapture(keepKeyboard:Boolean,done:()->Unit){
        if(!keepKeyboard){collapseForCapture(done);return}
        // Wait for two real layout frames without changing IME size or crop coverage.
        postOnAnimation {postOnAnimation {if(!disposed)done()}}
    }
    private fun leaveCapture(){if(captureCompact){captureCompact=false;assistantEditor?.visibility=VISIBLE;ghosts.collapseForCapture(false);resetGhosts();renderAccessory()}}
    fun captureCropHeight():Int {
        val xy=IntArray(2);slot.getLocationOnScreen(xy)
        val bottom=if(android.os.Build.VERSION.SDK_INT>=30)context.getSystemService(android.view.WindowManager::class.java).currentWindowMetrics.bounds.bottom else resources.displayMetrics.heightPixels
        return (bottom-xy[1]).coerceAtLeast(height)
    }
    var panel="";private set
    var lastFrame=EngineFrame();private set
    private var mode=InputMode.ZH26;private var shift=false;private var enter="完成"
    private var keyboardBinding:List<Any>?=null
    private var navigationInset=0
    private val tabOffsets=mutableMapOf<String,Int>()
    private var symbolScroll=0
    private data class SymbolBoard(val category:String,val locked:Boolean,val categories:List<String>,val items:List<Pair<String,String>>)
    private var symbols:SymbolBoard?=null
    private val symbolOffsets=mutableMapOf<String,Int>()
    private var fullInk=false
    private var selectionButton:TextView?=null
    private var aiGhostAvailable=false
    private var aiCandidateText=""
    private var aiCandidateFirst=false
    private var aiCandidateTap:(()->Unit)?=null
    private var candidateSlot:(()->Unit)?=null
    private val candidateLayer=FrameLayout(context)
    private val candidateRow=LinearLayout(context).apply {orientation=HORIZONTAL}
    var onCandidatesEnd:()->Unit={}
    var onCandidateInteraction:()->Unit={}
    private val candidateScroll=object:HorizontalScrollView(context){
        override fun dispatchTouchEvent(event:android.view.MotionEvent):Boolean {
            if(event.actionMasked==android.view.MotionEvent.ACTION_DOWN)onCandidateInteraction()
            return super.dispatchTouchEvent(event)
        }
    }.apply {
        isHorizontalScrollBarEnabled=false;addView(candidateRow)
        setOnScrollChangeListener {_,x,_,oldX,_->
            if(x>oldX&&x+width>=candidateRow.width-dp(80)&&panel.isEmpty())onCandidatesEnd()
        }
    }
    private val candidateLabels=mutableListOf<CandidateLabel>()
    private var candidateEnd:View?=null
    private var candidateEndKind=""
    private var candidateBinding=0L
    private var candidateRaw=""
    private var toolbarRow:LinearLayout?=null
    private var toolbarSignature=""
    private data class Cell(val text:String,val color:Int,val description:String,val tap:()->Unit,val hold:()->Unit,val ai:Boolean=false,val corrected:Boolean=false)
    /** Rebinding while a finger is down must never retarget its eventual click. */
    private inner class CandidateLabel:androidx.appcompat.widget.AppCompatTextView(context) {
        var cell:Cell?=null
        // Rendering survives revocation of the old action while decoding.
        private var paintedCorrection=false
        var binding=0L
        private var downBinding:Long?=null
        private var star:android.graphics.drawable.Drawable?=null
        private val correctionPaint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {style=android.graphics.Paint.Style.STROKE}
        override fun onDraw(canvas:android.graphics.Canvas){
            super.onDraw(canvas)
            if(paintedCorrection){
                val x=width-dp(6).toFloat();val y=height/2f+dp(5);val radius=dp(3).toFloat()
                correctionPaint.color=currentTextColor;correctionPaint.strokeWidth=resources.displayMetrics.density*.8f
                canvas.drawCircle(x,y,radius,correctionPaint)
                canvas.drawLine(x-radius*.5f,y,x-radius*.1f,y+radius*.4f,correctionPaint)
                canvas.drawLine(x-radius*.1f,y+radius*.4f,x+radius*.55f,y-radius*.4f,correctionPaint)
            }
        }
        init {
            textSize=21f;gravity=Gravity.CENTER_VERTICAL;isClickable=true;isFocusable=true
            setPadding(dp(12),0,dp(12),0)
            setOnTouchListener {_,event->
                if(event.actionMasked==android.view.MotionEvent.ACTION_DOWN)downBinding=binding
                else if(event.actionMasked==android.view.MotionEvent.ACTION_CANCEL)downBinding=null
                false
            }
            setOnClickListener {val valid=downBinding==null||downBinding==binding;downBinding=null;if(valid)cell?.let {feedback.tap(this,"candidate");it.tap()}}
            setOnLongClickListener {val valid=downBinding==null||downBinding==binding;downBinding=null;if(valid)cell?.hold?.invoke();true}
            setOnHoverListener {_,event->
                if(hardwareMode){
                    val hover=event.actionMasked!=android.view.MotionEvent.ACTION_HOVER_EXIT
                    background=if(hover)GradientDrawable().apply {cornerRadius=dp(4).toFloat();setColor((theme.accent.toInt() and 0xffffff) or 0x20000000)}else null
                    val color=if(hover)theme.accent else cell?.color?.toLong()?.and(0xffffffffL)?:theme.label
                    setTextColor(ThemeContrast.readable(color,listOf(theme.candidate),4.5).toInt())
                };false
            }
        }
        override fun onDetachedFromWindow(){downBinding=null;super.onDetachedFromWindow()}
        fun bind(value:Cell,revision:Long){
            val markerChanged=paintedCorrection!=value.corrected
            paintedCorrection=value.corrected
            typeface=android.graphics.Typeface.create(if(prefs.texture()==KeyboardTexture.LAN)"serif"else"sans-serif",android.graphics.Typeface.NORMAL)
            cell=value;binding=revision;isEnabled=true;visibility=VISIBLE
            if(text.toString()!=value.text)text=value.text
            val color=ThemeContrast.readable(value.color.toLong() and 0xffffffffL,listOf(theme.candidate),4.5).toInt()
            if(currentTextColor!=color)setTextColor(color)
            if(contentDescription!=value.description)contentDescription=value.description
            if(value.ai){
                if(star==null)star=context.getDrawable(me.djyx.modularime.R.drawable.lucide_sparkles)!!.mutate().apply {setBounds(0,0,dp(15),dp(15))}
                star!!.setTint(value.color)
            }
            val icon=if(value.ai)star else null
            if(compoundDrawables[0]!==icon){setCompoundDrawables(icon,null,null,null);compoundDrawablePadding=if(icon==null)0 else dp(4)}
            if(markerChanged)invalidate()
        }
    }
    fun touchRegion():android.graphics.Region {
        if(hardwareMode)return if(slot.visibility==VISIBLE)android.graphics.Region(slot.left,slot.top,slot.right,slot.bottom)else android.graphics.Region()
        val region=android.graphics.Region()
        for(view in listOfNotNull(slot,body,accessory,floatingHandle,phraseEditor,assistantEditor))if(view.visibility==VISIBLE&&view.width>0&&view.height>0)region.op(view.left,view.top,view.right,view.bottom,android.graphics.Region.Op.UNION)
        if(spacingBackdropBounds(spacingBackdrop))region.op(spacingBackdrop,android.graphics.Region.Op.UNION)
        if(fullInk)region.op(0,0,width,solidTop,android.graphics.Region.Op.UNION)
        else ghosts.touchRects().forEach {rect->rect.offset(ghosts.left,ghosts.top+ghosts.translationY.toInt());region.op(rect,android.graphics.Region.Op.UNION)}
        return region
    }
    val solidTop:Int get()=if(floatingMode||hardwareMode)height else ghosts.bottom
    fun rowHeight()=prefs.number("rowHeight",62).coerceIn(40,76)
    private fun shortLandscape()=resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE&&resources.configuration.screenHeightDp<600
    private fun baseKeyboardHeight():Int {
        val normal=minOf(rowHeight()*4*(if(floatingMode)floatValue("floatHeight",100).coerceIn(65,125)else 100)/100,maxOf(140,(resources.displayMetrics.heightPixels/d).toInt()-190))
        return if(shortLandscape())minOf(normal,140)else normal
    }
    private fun spacingPx(key:String)=KeySpacingGeometry.deltaPx(AppearancePreferences.keyGapDp(prefs,key),d)
    fun keyboardHeight()=baseKeyboardHeight()+3*(AppearancePreferences.keyGapDp(prefs,"keyGapVerticalDp")-KeySpacingGeometry.REFERENCE_DP)
    private fun typingHeightPx()=dp(baseKeyboardHeight())+3*spacingPx("keyGapVerticalDp")
    fun dp(n:Int)=(n*d+.5f).toInt()
    init {
        orientation=VERTICAL;setBackgroundColor(Color.TRANSPARENT);setChildrenDrawingOrderEnabled(true)
        ghosts.setBackgroundColor(Color.TRANSPARENT)
        addView(ghosts,LayoutParams(-1,dp(40)));addView(slot,LayoutParams(-1,dp(42)));addView(body,LayoutParams(-1,dp(248)));addView(accessory,LayoutParams(-1,dp(36)))
        addView(floatingHandle,LayoutParams(-1,dp(24)));floatingHandle.visibility=GONE
        refreshTheme()
        setOnApplyWindowInsetsListener {_,insets->
            applyNavigationInsets(insets);insets
        }
    }
    override fun onAttachedToWindow(){
        super.onAttachedToWindow();viewTreeObserver.addOnPreDrawListener(hardwarePreDraw);requestApplyInsets()
        post {syncNavigationInsets()}
    }
    fun syncNavigationInsets(){rootWindowInsets?.let {applyNavigationInsets(it,true)}}
    private fun applyNavigationInsets(insets:WindowInsets,fromRoot:Boolean=false){
        fun bottom(value:WindowInsets)=if(android.os.Build.VERSION.SDK_INT>=30)value.getInsets(WindowInsets.Type.navigationBars()).bottom else value.systemWindowInsetBottom
        var reserved=if(fromRoot)0 else bottom(insets)
        // InputMethodService can consume child insets. Recover only the part of the
        // root navigation inset that actually overlaps this keyboard, not a fixed extra row.
        rootWindowInsets?.let {rootInsets->
            if(isLaidOut){
                val ours=IntArray(2);val outer=IntArray(2);getLocationInWindow(ours);rootView.getLocationInWindow(outer)
                val nav=bottom(rootInsets)
                val overlap=(ours[1]+height-(outer[1]+rootView.height-nav)).coerceIn(0,nav)
                reserved=maxOf(reserved,overlap)
            }
        }
        if(reserved!=navigationInset){navigationInset=reserved;renderAccessory()}
    }
    fun refreshTheme(){
        theme=prefs.theme();slot.setBackgroundColor(theme.candidate.toInt());body.setBackgroundColor(theme.canvas.toInt());accessory.setBackgroundColor(prefs.bottomBarColor())
        fun visit(view:View){if(view is KeyView)view.updateAppearance(theme);if(view is android.view.ViewGroup)for(i in 0 until view.childCount)visit(view.getChildAt(i))}
        visit(body);visit(slot);floatingMoveHandle.color=theme.muted.toInt();floatingResize.color=theme.accent.toInt();renderAccessory()
        // A same-size key-cap change must rebuild the cached Glass photograph mask too.
        loadBackground()
        if(panel.isEmpty())renderCandidateSlot()
        else if(panel=="symbols")symbols?.let {symbolBoard(it.category,it.locked,it.categories,it.items)}
        invalidate()
    }
    fun renderAccessory(){
        if(captureCompact||hardwareMode){if(hardwareMode)accessory.visibility=GONE;return}
        accessory.orientation=HORIZONTAL;accessory.gravity=Gravity.CENTER_VERTICAL
        // The system may draw IME navigation INSIDE our window on edge-to-edge OEMs.
        // Reserve its own strip even when no custom accessories are selected.
        accessory.visibility=VISIBLE
        val custom=prefs.text("bottomMode","system")!="system"
        val systemHeight=if(floatingMode)0 else if(custom)navigationInset else maxOf(dp(42),navigationInset)
        val margin=prefs.number("bottomMargin",16).coerceIn(0,64)
        val barHeight=prefs.number("bottomHeight",54).coerceIn(42,96).let {if(shortLandscape())minOf(it,42)else it}
        accessory.setPadding(if(custom)dp(margin)else 0,0,if(custom)dp(margin)else 0,if(custom)(if(floatingMode)0 else navigationInset)+dp(6)else 0)
        val targetHeight=systemHeight+if(custom)dp(barHeight)else 0
        if(accessory.layoutParams.height!=targetHeight)accessory.layoutParams=LayoutParams(-1,targetHeight)
        val actions=prefs.actionList("bottomActions",listOf("ime","hide"),6)
        val touchpad=prefs.bottomTouchpad()
        val signature="$custom:$actions:$touchpad:${prefs.touchpadMode()}:$theme:${prefs.texture()}:${prefs.bottomBarColor()}"
        if(panel=="bottom_adjust")fitBottomAdjustment()
        if(signature==accessorySignature){for(i in 0 until accessory.childCount)accessory.getChildAt(i).invalidate();return}
        accessorySignature=signature;accessory.removeAllViews()
        if(!custom)return
        actions.forEachIndexed {i,id ->
            if(actions.size==2 && i==1)accessory.addView(if(touchpad)CursorTouchpad(this,true,action)else Space(context),LayoutParams(0,if(touchpad)-1 else 1,1f))
            val bar=ThemeContrast.readable(theme.muted,listOf(prefs.bottomBarColor().toLong() and 0xffffffffL),4.5)
            accessory.addView(keyView(KeySpec(Layouts.actions[id].orEmpty(),id,icon=id),theme.copy(label=bar,muted=bar)).apply {accessoryIcon=true},LayoutParams(if(actions.size==2||touchpad)dp(54)else 0,-1,if(actions.size==2||touchpad)0f else 1f))
        }
        if(touchpad&&actions.size==1)accessory.addView(CursorTouchpad(this,true,action),LayoutParams(0,-1,1f))
    }
    fun keyboard(mode:InputMode,shift:Boolean=false,enter:String="完成")=bindKeyboard(mode,shift,enter,false)
    fun keyboardForNewEditor(mode:InputMode,shift:Boolean=false,enter:String="完成")=bindKeyboard(mode,shift,enter,true)
    private fun bindKeyboard(mode:InputMode,shift:Boolean,enter:String,forceRebuild:Boolean) {
        hardwareLanguage=mode
        val reuseKeyboard=panel.isEmpty()&&!captureCompact
        val animate=panel in setOf("clipboard","clipboard_actions","emoji","symbols","assistant","capture","toolbar","bottom_adjust","menu")
        leaveCapture()
        panel="";this.mode=mode;this.shift=shift;this.enter=enter
        floatingHandle.visibility=if(floatingMode)VISIBLE else GONE
        renderAccessory()
        resetGhosts()
        val keyRows=Layouts.rows(mode,shift,enter,Layouts.hints(prefs.text(if(mode==InputMode.EN26)"flickMapEnglish"else"flickMap"),mode)).mapIndexed {index,original->
            val split=if(prefs.text("layout","full")=="split")SplitKeyboard.row(mode,index,original)else null
            (split?.keys?:original) to (split?.left?.size?:0)
        }
        val spacingX=spacingPx("keyGapHorizontalDp");val spacingY=spacingPx("keyGapVerticalDp")
        val binding=listOf(mode,shift,enter,keyRows,prefs.flag("englishWordMode"),spacingX,spacingY,prefs.number("splitGap",18),
            prefs.number("keyWidthPercent",100),prefs.number("keyHeightPercent",100),typingHeightPx())
        // Repeated lifecycle/appearance binding must not remove a finger's DOWN target.
        // A different editor explicitly forces a rebuild; real layout changes do too.
        if(reuseKeyboard&&!forceRebuild&&canvas!=null&&keyboardBinding==binding){
            applySurfaceVisibility();applyWidth();loadBackground();frame(lastFrame);return
        }
        keyboardBinding=binding
        globalInk?.endInk();globalInk=null
        body.removeAllViews()
        val steps=keyRows.map {KeySpacingGeometry.steps(it.first)}
        typingExtraWidthPx=(if(spacingX<0)steps.min()else steps.max())*spacingX
        val rows=object:LinearLayout(context){
            override fun onMeasure(widthSpec:Int,heightSpec:Int){
                // Weighted LinearLayout ignores a negative margin on a zero-height
                // child in its first pass. Fix the reference row heights first so
                // reducing spacing cannot accidentally shrink the caps as well.
                var remaining=(MeasureSpec.getSize(heightSpec)-(childCount-1)*spacingY).coerceAtLeast(0)
                for(i in 0 until childCount){
                    val share=remaining/(childCount-i);remaining-=share
                    (getChildAt(i).layoutParams as LayoutParams).apply {height=share;weight=0f}
                }
                super.onMeasure(widthSpec,heightSpec)
            }
        }.apply {orientation=VERTICAL;isMotionEventSplittingEnabled=true}
        animateHeights(listOf(body to typingHeightPx()),animate)
        if(mode==InputMode.ZH26||mode==InputMode.EN26){
            val area=GlobalInkArea(context,prefs,feedback,{onGlobalInkStarted(it)},{ink,strokes->onGlobalInkStrokes(ink,strokes)}).apply {allowFingerInk=mode==InputMode.ZH26;onCharacterComplete={onGlobalInkFinished(it)}}
            area.addView(rows,FrameLayout.LayoutParams(-1,-1));body.addView(area,FrameLayout.LayoutParams(-1,-1));globalInk=area
        }else body.addView(rows,FrameLayout.LayoutParams(-1,-1))
        canvas=rows
        keyRows.forEachIndexed {index,(specs,splitAt)->
            val row=TypingRow(context,specs,splitAt,prefs.number("splitGap",18),prefs.number("keyWidthPercent",100),prefs.number("keyHeightPercent",100),spacingX,typingExtraWidthPx)
            specs.forEach {spec->row.addView(keyView(spec).apply {
                typingKey=true
                isSelected=(spec.action=="shift"&&shift)||(spec.action=="english_word"&&prefs.flag("englishWordMode"))
                if(spec.action=="shift")contentDescription=if(shift)"Shift，大写已开启"else"Shift，小写"
                if(spec.action=="english_word")contentDescription=if(isSelected)"单词模式，已开启"else"单词模式，已关闭"
            })}
            rows.addView(row,LayoutParams(-1,0,1f).apply {if(index>0)topMargin=spacingY})
        };applySurfaceVisibility();applyWidth();loadBackground();setFloatingAdjusting(floatingAdjusting);frame(lastFrame)
    }
    private fun backgroundRect(view:View,trimBottom:Int=0):BackgroundCoverage.Box {
        val rect=android.graphics.Rect(0,0,view.width,(view.height-trimBottom).coerceAtLeast(0))
        if(view!==this&&view.parent!=null)runCatching {offsetDescendantRectToMyCoords(view,rect)}
        return BackgroundCoverage.Box(rect.left.toFloat(),rect.top.toFloat(),rect.right.toFloat(),rect.bottom.toFloat())
    }
    private fun keyboardBackdropBox()=if(spacingBackdropBounds(spacingBackdrop))BackgroundCoverage.Box(spacingBackdrop.left.toFloat(),spacingBackdrop.top.toFloat(),spacingBackdrop.right.toFloat(),spacingBackdrop.bottom.toFloat())else backgroundRect(body)
    private fun backgroundViewport()=BackgroundCoverage.viewport(keyboardBackdropBox(),backgroundRect(slot),backgroundRect(accessory,if(floatingMode)0 else navigationInset),prefs::flag)
    /** Independent area sizes let the next crop use a newly selected coverage immediately. */
    fun backgroundMeasurements():Map<String,Int> = mapOf(
        "settingsPreviewWidthPx" to keyboardBackdropBox().width.toInt(),"settingsPreviewHeightPx" to body.height,
        "settingsPreviewToolbarWidthPx" to slot.width,"settingsPreviewToolbarHeightPx" to slot.height,
        "settingsPreviewBottomWidthPx" to accessory.width,"settingsPreviewBottomHeightPx" to (accessory.height-if(floatingMode)0 else navigationInset).coerceAtLeast(0))
    private fun imageDrawable(image:KeyboardBackground,view:View,clip:(()->android.graphics.RectF)?=null,caps:()->List<android.graphics.RectF> = {emptyList()}):KeyboardImageDrawable =
        KeyboardImageDrawable(image,prefs.number("imageOpacity",60),prefs.number("imageScale",100),prefs.texture(),viewport={
            val area=backgroundViewport();val origin=backgroundRect(view)
            android.graphics.RectF(area.left-origin.left,area.top-origin.top,area.right-origin.left,area.bottom-origin.top)
        },clip=clip,caps=caps).apply {resourcesDensity=d}
    private fun clearImageSurfaces(){
        spacingBackdropPhoto=null;invalidate()
        canvas?.background=null
        slot.setBackgroundColor(if(hardwareMode)Color.TRANSPARENT else theme.candidate.toInt())
        accessory.setBackgroundColor(prefs.bottomBarColor())
    }
    private fun applyBackground(image:KeyboardBackground){
        if(hardwareMode){clearImageSurfaces();return}
        spacingBackdropPhoto=if(canvas!=null&&prefs.flag("backgroundKeyboard",true))imageDrawable(image,this)else null
        invalidate()
        val rows=canvas
        if(rows!=null)rows.background=if(!prefs.flag("backgroundKeyboard",true))null else imageDrawable(image,rows,caps={
            val caps=mutableListOf<android.graphics.RectF>()
            for(i in 0 until rows.childCount){val row=rows.getChildAt(i) as? android.view.ViewGroup?:continue
                for(j in 0 until row.childCount){val key=row.getChildAt(j) as? KeyView?:continue;if(key.spec.action=="spacer")continue
                    val rect=key.surfaceBounds();rect.offset((row.left+key.left).toFloat(),(row.top+key.top).toFloat());caps.add(rect)
                }
            };caps
        })
        slot.background=if(prefs.flag("backgroundToolbar"))android.graphics.drawable.LayerDrawable(arrayOf(
            android.graphics.drawable.ColorDrawable(theme.candidate.toInt()),imageDrawable(image,slot)))
            else android.graphics.drawable.ColorDrawable(theme.candidate.toInt())
        accessory.background=if(prefs.flag("backgroundBottomBar"))android.graphics.drawable.LayerDrawable(arrayOf(
            android.graphics.drawable.ColorDrawable(prefs.bottomBarColor()),imageDrawable(image,accessory,clip={
                android.graphics.RectF(0f,0f,accessory.width.toFloat(),(accessory.height-if(floatingMode)0 else navigationInset).coerceAtLeast(0).toFloat())
            })))else android.graphics.drawable.ColorDrawable(prefs.bottomBarColor())
    }
    private fun loadBackground(){
        if(!prefs.hasBackground()||disposed){clearImageSurfaces();return}
        val file=File(context.filesDir,"keyboard-background");val stamp=(file.lastModified()*31+file.length())*31+prefs.number("backgroundRevision",0)
        val cached=imageCache
        if(cached!=null&&stamp==imageStamp){applyBackground(cached);return}
        if(imageLoadingStamp==stamp)return
        imageLoadingStamp=stamp;val ticket=++imageTicket
        val targetWidth=resources.displayMetrics.widthPixels;val targetHeight=dp(keyboardHeight())
        imageWorker.execute {
            val image=KeyboardBackground.load(file,targetWidth,targetHeight)
            main.post {
                if(!disposed&&ticket==imageTicket){
                    imageLoadingStamp=-1L
                    if(image!=null&&prefs.hasBackground()){
                        imageCache=image;imageStamp=stamp
                        val average="#%06X".format(image.average and 0xffffff);val bottom="#%06X".format(image.bottomAverage and 0xffffff)
                        if(prefs.text("backgroundAverage")!=average||prefs.text("backgroundBottomAverage")!=bottom)prefs.raw.edit().putString("backgroundAverage",average).putString("backgroundBottomAverage",bottom).apply()
                        refreshTheme();applyBackground(image)
                    }
                }
            }
        }
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);applyWidth();post {syncNavigationInsets()}}
    private fun floatingBaseWidth(viewportWidth:Int=width)=minOf(viewportWidth.coerceAtLeast(1),dp(560))
    private fun applyWidth(viewportWidth:Int=width){
        if(viewportWidth<=0)return
        val oneHand=prefs.text("layout","full")=="one-handed"
        val percent=when {floatingMode->floatValue("floatWidth",70).coerceIn(45,90);oneHand->prefs.number("oneHandWidth",75).coerceIn(55,90);else->prefs.number("keyboardWidth",100).coerceIn(65,100)}
        val available=if(floatingMode)viewportWidth-floatingBaseWidth(viewportWidth)*percent/100 else (viewportWidth*(100-percent)/100f).toInt()
        val position=when {floatingMode->floatPosition("floatX",50).coerceIn(0,10000);oneHand->if(prefs.text("oneHandSide","right")=="left")0 else 100;else->prefs.number("keyboardOffset",50).coerceIn(0,100)}
        val left=available*position/(if(floatingMode)10000 else 100)
        for(view in listOfNotNull(slot,body,accessory,floatingHandle,ghosts,phraseEditor,assistantEditor)){
            val align=when(view){accessory,ghosts->floatingMode;else->true}
            val extra=if(view===body&&canvas!=null&&!hardwareMode)typingExtraWidthPx else 0
            val start=(if(align&&!hardwareMode)left else 0)-extra/2;val end=(if(align&&!hardwareMode)available-left else 0)-(extra-extra/2)
            val p=view.layoutParams as LayoutParams;if(p.leftMargin!=start||p.rightMargin!=end){p.leftMargin=start;p.rightMargin=end;view.layoutParams=p}
        }
    }
    override fun onMeasure(widthSpec:Int,heightSpec:Int){
        applySurfaceVisibility()
        // The laid-out width is zero on first measure and stale during rotation.
        // Establish child constraints before LinearLayout measures or caches them.
        applyWidth(MeasureSpec.getSize(widthSpec))
        val params=slot.layoutParams as LayoutParams
        val profile=HardwareCandidates.profile(prefs::text,prefs::number)
        val sideInsets=if(hardwareMode&&android.os.Build.VERSION.SDK_INT>=30){
            val bars=rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            (bars?.left?:0)+(bars?.right?:0)
        }else 0
        val availableWidth=(MeasureSpec.getSize(widthSpec)-sideInsets-dp(16)).coerceAtLeast(0)
        val desiredHeight=if(hardwareMode)hardwareMenu.contentHeight else dp(42)
        val desiredWidth=if(hardwareMode){
            // The setting is a cap. Measure the real labels and controls before fixing
            // the slot width, so short pages and an idle English menu keep no filler.
            hardwareMenu.contentWidth(minOf(dp(profile.maxWidth),availableWidth))
        }else -1
        if(params.width!=desiredWidth){params.width=desiredWidth;slot.layoutParams=params}
        if(params.height!=desiredHeight){params.height=desiredHeight;slot.layoutParams=params}
        super.onMeasure(widthSpec,heightSpec)
        if(floatingMode||hardwareMode){
            val limit=if(floatingViewport>0)floatingViewport else (resources.displayMetrics.heightPixels-dp(24)).coerceAtLeast(measuredHeight)
            val allowed=if(MeasureSpec.getMode(heightSpec)==MeasureSpec.UNSPECIFIED)limit else minOf(limit,MeasureSpec.getSize(heightSpec))
            setMeasuredDimension(measuredWidth,maxOf(measuredHeight,allowed))
        }
    }
    override fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int){
        super.onLayout(changed,left,top,right,bottom)
        if(hardwareMode){
            positionHardwareCandidates()
            if(changed)onFloatingGeometryChanged()
        }else if(floatingMode){
            val children=listOfNotNull(ghosts,floatingHandle,phraseEditor,assistantEditor,slot,body,accessory)
            val content=children.filter {it.visibility!=GONE}.sumOf {it.measuredHeight}
            floatTop=((height-content).coerceAtLeast(0)*(10000-floatPosition("floatY",0).coerceIn(0,10000))/10000)
            var y=floatTop
            children.filter {it.visibility!=GONE}.forEach {view->view.layout(view.left,y,view.right,y+view.measuredHeight);y+=view.measuredHeight}
            if(changed)onFloatingGeometryChanged()
        }
        // The floating syllables stay at the keyboard edge, even with a tall prompt.
        // Paint them over the prompt rather than moving them above its top border.
        ghosts.translationY=if(assistantEditor!=null&&!fullInk&&!hardwareMode)(slot.top-ghosts.bottom).toFloat()else 0f
    }
    override fun getChildDrawingOrder(count:Int,position:Int):Int = if(assistantEditor!=null&&!fullInk&&!hardwareMode){
        val index=indexOfChild(ghosts)
        if(position==count-1)index else if(position>=index)position+1 else position
    }else position
    private var nativeInputPending=false
    /** Typed source only, while real Rime candidates are pending. No candidate data is invented. */
    fun pendingNativeInput(value:EngineFrame){
        val first=!nativeInputPending;nativeInputPending=true
        ghosts.frame(if(prefs.text("screenPreeditLocation","menu")=="host")value.copy(preedit="")else value)
        // Keep the last real surface painted while decoding. Emptying it on every
        // key exposed a blank strip (and hid the idle toolbar even for no-op Delete).
        if(first&&panel.isEmpty())freezeCandidateBindings()
    }
    fun frame(value:EngineFrame,holdCandidates:Boolean=false,consumedText:String?=null,preserveCandidates:Boolean=false) {
        nativeInputPending=false
        lastFrame=value;ghosts.frame(if(prefs.text("screenPreeditLocation","menu")=="host")value.copy(preedit="")else value)
        if(hardwareMode){hardwareCandidates(if(holdCandidates)value.copy(candidates=emptyList())else value);return}
        if(panel.isNotEmpty())return
        if(preserveCandidates)return
        if(holdCandidates){if(consumedText.isNullOrEmpty())pendingCandidates()else transitionCandidates(consumedText);return}
        candidateSlot={when {value.candidates.isNotEmpty()->candidates(value);value.raw.isNotEmpty()->bindCandidates(emptyList(),"",value.raw);else->toolbar()}}
        renderCandidateSlot()
    }
    /** Keep real, unchosen pixels while a replacement is pending; revoke every old hit target now. */
    fun transitionCandidates(consumedText:String?=null){
        if(hardwareMode||panel !in setOf("","ink")||slot.childCount!=1||slot.getChildAt(0)!==candidateLayer){pendingCandidates();return}
        // Retire the chosen word without collapsing its width: the remaining
        // words must not jump left then right before the next association arrives.
        if(!consumedText.isNullOrEmpty())candidateLabels.filter {it.text.toString()==consumedText}.forEach {it.contentDescription="";it.visibility=INVISIBLE}
        freezeCandidateBindings()
        candidateSlot={mountSlot(candidateLayer);freezeCandidateBindings()}
    }
    /** Keep the fixed slot mounted, but release committed words while associations load. */
    fun pendingCandidates(){
        if(hardwareMode){hardwareCandidates(lastFrame.copy(candidates=emptyList(),hasNext=false));return}
        if(panel.isNotEmpty()&&panel!="ink")return
        candidateSlot={bindCandidates(emptyList(),"","pending")}
        renderCandidateSlot()
    }
    fun candidateOnly(items:List<String>,close:Boolean=false,choose:(String)->Unit) {
        // Handwriting/associations publish a separate, authoritative candidate lifecycle.
        nativeInputPending=false
        // A new handwriting/association result starts at its first choice. AI-only
        // redraws invoke the stored slot renderer and preserve the scroll position.
        resetCandidateScroll()
        candidateSlot={renderCandidateOnly(items,close,choose)}
        renderCandidateSlot()
    }
    private fun renderCandidateSlot(){
        if(hardwareMode)hardwareCandidates(hardwareDisplay,hardwareSelection,hardwarePrevious,hardwareNext)
        else {candidateSlot?.invoke()?:toolbar();if(nativeInputPending)freezeCandidateBindings()}
    }
    /** Old words remain visible, but neither a held finger nor an auxiliary redraw may select them. */
    private fun freezeCandidateBindings(){
        candidateBinding++
        candidateLabels.forEach {it.binding=candidateBinding;it.cell=null;it.isEnabled=false}
        candidateEnd?.isEnabled=false
    }
    private fun renderCandidateOnly(items:List<String>,close:Boolean,choose:(String)->Unit) {
        val cells=items.map {word->Cell(word,theme.label.toInt(),word,{choose(word)},{})}
        bindCandidates(cells,if(close)"close_associations"else"","association")
    }
    private fun toolbar(){
        if(aiCandidateText.isNotEmpty()){renderCandidateOnly(emptyList(),true){};return}
        val items=prefs.toolbarItems();val signature=items.joinToString()+theme.toString()+items.map {toggleState(it)}
        if(toolbarRow==null||signature!=toolbarSignature){
            toolbarSignature=signature;toolbarRow=LinearLayout(context).apply {items.forEach {id->addView(keyView(KeySpec("",id,icon=id)),LayoutParams(0,-1,1f))}}
        }
        updateAvailability(toolbarRow!!)
        mountSlot(toolbarRow!!)
    }
    private fun candidates(value:EngineFrame) {
        val cells=value.candidates.mapIndexed {position,word->Cell(word.text,if(position==0)theme.accent.toInt()else theme.label.toInt(),word.text+" "+word.comment,
            {action("candidate:${value.candidateVersion}:${word.index}")},{Toast.makeText(context,word.comment.ifEmpty {word.text},Toast.LENGTH_SHORT).show()},
            corrected=word.corrections.isNotEmpty())}
        bindCandidates(cells,if(hardwareMode)""else"candidates",value.raw)
    }
    private fun mountSlot(view:View){
        if(slot.childCount==1&&slot.getChildAt(0)===view)return
        fun resetPress(value:View){if(value is KeyView)value.resetTransientState()else {value.animate().cancel();value.scaleX=1f;value.scaleY=1f;value.isPressed=false};if(value is android.view.ViewGroup)repeat(value.childCount){resetPress(value.getChildAt(it))}}
        resetPress(view)
        slot.removeAllViews();slot.addView(view,FrameLayout.LayoutParams(-1,-1))
    }
    private fun bindCandidates(items:List<Cell>,end:String,raw:String){
        val cells=items.toMutableList()
        if(aiCandidateText.isNotEmpty())cells.add(if(aiCandidateFirst)0 else minOf(1,cells.size),Cell(aiCandidateText,theme.accent2.toInt(),"AI 入口：$aiCandidateText，点按打开，长按设置",{aiCandidateTap?.invoke()},{feedback.tap(this,"flick");action("ai_settings:wake")},true))
        candidateBinding++
        if(candidateScroll.parent==null)candidateLayer.addView(candidateScroll,FrameLayout.LayoutParams(-1,-1))
        while(candidateLabels.size<cells.size){val label=CandidateLabel();candidateLabels.add(label);candidateRow.addView(label,LayoutParams(-2,-1))}
        candidateLabels.forEachIndexed {i,label->if(i<cells.size)label.bind(cells[i],candidateBinding)else {label.cell=null;label.binding=candidateBinding;label.text="";label.contentDescription="";label.visibility=GONE}}
        val endKind=end+theme.toString()
        if(candidateEndKind!=endKind){
            candidateEnd?.let(candidateLayer::removeView);candidateEnd=null;candidateEndKind=endKind
            if(end.isNotEmpty())candidateEnd=actionKey(if(end=="candidates")"展开候选"else"关闭联想",end,if(end=="candidates")"right"else"close_associations").also {candidateLayer.addView(it,FrameLayout.LayoutParams(dp(38),-1,Gravity.RIGHT))}
        }
        val margin=if(end.isEmpty())0 else dp(38)
        candidateEnd?.isEnabled=true
        val params=candidateScroll.layoutParams as FrameLayout.LayoutParams
        if(params.rightMargin!=margin){params.rightMargin=margin;candidateScroll.layoutParams=params}
        if(raw!=candidateRaw){candidateRaw=raw;resetCandidateScroll()}
        mountSlot(candidateLayer)
    }
    private fun resetCandidateScroll(){candidateScroll.fling(0);candidateScroll.computeScroll();candidateScroll.scrollTo(0,0)}
    /** Separate AI item; real-engine indices, local order and the fixed 42dp slot are untouched. */
    fun setKeywordEntry(text:String,onTap:()->Unit)=bindAiCandidate(text,onTap,true)
    fun setAiCandidate(text:String,onTap:()->Unit)=bindAiCandidate(text,onTap,false)
    private fun bindAiCandidate(text:String,onTap:()->Unit,first:Boolean){
        if(text.isEmpty()){clearAiCandidate();return}
        aiCandidateTap=onTap
        if(text==aiCandidateText&&first==aiCandidateFirst)return
        aiCandidateText=text;aiCandidateFirst=first
        if(hardwareMode){applySurfaceVisibility();requestLayout();onFloatingGeometryChanged()}
        if(panel.isEmpty() || panel=="ink")renderCandidateSlot()
    }
    fun clearAiCandidate(){
        if(aiCandidateText.isEmpty())return
        aiCandidateText="";aiCandidateTap=null;aiCandidateFirst=false
        if(hardwareMode){applySurfaceVisibility();requestLayout();onFloatingGeometryChanged()}
        if(candidateSlot!=null && (panel.isEmpty() || panel=="ink"))renderCandidateSlot()
    }
    /** Update existing enter keys in place, including the handwriting panel. */
    fun setGhostAvailable(available:Boolean){
        aiGhostAvailable=available
        if(!available)completionPreview("")
        fun visit(view:View){if(view is KeyView)view.setGhostAvailable(available);if(view is android.view.ViewGroup)for(i in 0 until view.childCount)visit(view.getChildAt(i))}
        visit(body)
    }
    private fun keyView(spec:KeySpec,colors:ThemeTokens=theme)=KeyView(context,spec,colors,prefs,feedback,action).apply {
        val router=KeyGestureRouter(this,prefs,feedback,action)
        gestureDelegate=router::onTouch;gestureCleanup=router::dispose
        joystickIndicator={active,sx,sy,x,y->showCursorJoystick(this,active,sx,sy,x,y)}
        setGhostAvailable(this@KeyboardRoot.aiGhostAvailable)
        actionAvailability={featureAvailability(it)}
        if(spec.action in gatedActions)setActionAvailable(featureAvailability(spec.action))
        toggleState(spec.action)?.let { enabled->isSelected=enabled;contentDescription=Layouts.actions[spec.action]+if(enabled)"，已开启"else"，已关闭" }
    }
    fun toggleState(action:String):Boolean?=when(action){"ai_mode"->prefs.flag("aiInputMode");"private"->prefs.flag("private");"night"->theme.dark;else->null}
    fun customHeader(view:View){slot.removeAllViews();slot.addView(view,FrameLayout.LayoutParams(-1,-1))}
    fun aiText(text:String,done:Boolean,kind:String="spell"){ghosts.aiText(text,done,kind);requestLayout()}
    fun clearAi(){aiText("",false)}
    fun label(text:String,size:Float=17f)=TextView(context).apply {this.text=text;textSize=size;typeface=android.graphics.Typeface.create(if(prefs.texture()==KeyboardTexture.LAN)"serif"else"sans-serif",android.graphics.Typeface.NORMAL);setTextColor(theme.label.toInt());gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12),0,dp(12),0)}
    fun button(text:String,click:()->Unit)=label(text).apply {gravity=Gravity.CENTER;isClickable=true;isFocusable=true;minHeight=dp(40);setOnClickListener {feedback.tap(this);click()};background=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf((theme.label.toInt() and 0xffffff) or 0x26000000),null,android.graphics.drawable.ColorDrawable(Color.WHITE))}
    fun panel(title:String,id:String,heightDp:Int=keyboardHeight()):LinearLayout {
        val entering=panel!=id
        leaveCapture();panel=id;globalInk?.endInk();globalInk=null;canvas=null;slot.removeAllViews();body.removeAllViews()
        val target=heightDp+if(id in setOf("clipboard","clipboard_actions","clipboard_parts","emoji","symbols"))32 else 0
        animateHeights(listOf(body to dp(minOf(target.coerceIn(if(id=="ink")88 else 180,540),maxOf(140,(resources.displayMetrics.heightPixels/d).toInt()-130)))),entering)
        val bar=LinearLayout(context)
        bar.addView(label(title),LayoutParams(0,-1,1f));bar.addView(KeyView(context,KeySpec("返回","back_panel",icon="return"),theme,prefs,feedback,action),LayoutParams(dp(52),-1));slot.addView(bar,FrameLayout.LayoutParams(-1,-1))
        val box=LinearLayout(context).apply {orientation=VERTICAL;setPadding(dp(6),dp(4),dp(6),dp(4))};body.addView(box,FrameLayout.LayoutParams(-1,-1));applyWidth()
        if(entering && prefs.flag("animations",true) && android.animation.ValueAnimator.areAnimatorsEnabled()){box.alpha=.6f;box.translationY=dp(6).toFloat();box.animate().alpha(1f).translationY(0f).setDuration(160).start()}
        return box
    }
    /** Reuse the fixed top slot for navigation, rather than adding a second heading row. */
    fun tabHeader(items:List<String>,selected:String,choose:(String)->Unit){
        val bar=LinearLayout(context);slot.removeAllViews();slot.addView(bar,FrameLayout.LayoutParams(-1,-1))
        tabs(bar,items,selected,choose=choose)
        bar.addView(actionKey("返回","back_panel","return"),LayoutParams(dp(48),-1))
    }
    fun clipboardHeader(selected:String,add:(()->Unit)?=null,choose:(String)->Unit){
        val bar=LinearLayout(context);slot.removeAllViews();slot.addView(bar,FrameLayout.LayoutParams(-1,-1))
        tabs(bar,listOf("剪贴板","常用语"),selected,choose=choose)
        if(add!=null)bar.addView(KeyView(context,KeySpec("添加常用语","add_phrase",icon="plus"),theme,prefs,feedback){add()}.apply {contentDescription="添加常用语"},LayoutParams(dp(42),-1))
        bar.addView(actionKey("关闭","back_panel","return"),LayoutParams(dp(48),-1))
    }
    fun centerHeader(text:String,expanded:Boolean=false,choose:()->Unit){
        val bar=FrameLayout(context);slot.removeAllViews();slot.addView(bar,FrameLayout.LayoutParams(-1,-1))
        bar.addView(button(text){}.apply {textSize=15f;val arrow=context.getDrawable(if(expanded)me.djyx.modularime.R.drawable.lucide_chevron_up else me.djyx.modularime.R.drawable.lucide_chevron_down)!!.mutate();arrow.setTint(theme.label.toInt());arrow.setBounds(0,0,dp(16),dp(16));setCompoundDrawables(null,null,arrow,null);compoundDrawablePadding=dp(4);setOnClickListener {feedback.tap(this);choose()}},FrameLayout.LayoutParams(-2,-1,Gravity.CENTER).apply {leftMargin=dp(50);rightMargin=dp(50)})
        bar.addView(actionKey("返回","back_panel","return"),FrameLayout.LayoutParams(dp(48),-1,Gravity.RIGHT))
    }
    fun surface(view:View,radius:Int=6){
        view.background=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf((theme.label.toInt() and 0xffffff) or 0x26000000),GradientDrawable().apply {cornerRadius=dp(radius).toFloat();setColor((theme.label.toInt() and 0xffffff) or 0x16000000)},null)
    }
    fun selectionCard(view:View,selected:Boolean){
        view.isSelected=selected
        val drawable=GradientDrawable().apply {
            cornerRadius=dp(6).toFloat();setColor(if(selected)(theme.accent.toInt() and 0xffffff) or 0x24000000 else (theme.label.toInt() and 0xffffff) or 0x10000000)
            setStroke(dp(if(selected)2 else 1),if(selected)theme.accent.toInt()else (theme.border.toInt() and 0xffffff) or 0x70000000)
        }
        view.background=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf((theme.accent.toInt() and 0xffffff) or 0x28000000),drawable,null)
        if(android.os.Build.VERSION.SDK_INT>=30)view.stateDescription=if(selected)"已选中"else"未选中"
        view.accessibilityDelegate=object:View.AccessibilityDelegate(){override fun onInitializeAccessibilityNodeInfo(host:View,info:android.view.accessibility.AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(host,info);info.isCheckable=true;info.isChecked=selected;info.isSelected=selected}}
    }
    fun inputModes(selected:String="mode:${mode.name}"){
        val box=panel("输入方式","layout")
        val scroll=ScrollView(context);val grid=LinearLayout(context).apply {orientation=VERTICAL;gravity=Gravity.CENTER}
        scroll.addView(grid);box.addView(scroll,LayoutParams(-1,-1))
        val modes=listOf(listOf("拼","9","9键拼音","mode:ZH9"),listOf("拼","26","26键拼音","mode:ZH26"),listOf("EN","26","26键英文","mode:EN26"),listOf("ink","半","半屏手写","ink_half"),listOf("ink","全","全屏手写","ink_full"))
        listOf(modes.take(3),modes.drop(3)).forEach {chunk->
            val row=LinearLayout(context)
            chunk.forEach {item->
                val tile=object:LinearLayout(context){override fun onMeasure(w:Int,h:Int){super.onMeasure(w,View.MeasureSpec.makeMeasureSpec(View.MeasureSpec.getSize(w),View.MeasureSpec.EXACTLY))}}.apply {
                    orientation=VERTICAL;gravity=Gravity.CENTER;isClickable=true;isFocusable=true;contentDescription=item[2];tag=item[3]
                    isEnabled=featureAvailability(item[3]);alpha=if(isEnabled)1f else .35f
                    background=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf((theme.label.toInt() and 0xffffff) or 0x26000000),null,android.graphics.drawable.ColorDrawable(Color.WHITE))
                    setOnClickListener {if(isEnabled){feedback.tap(this);action(item[3])}}
                }
                val active=item[3]==selected
                tile.isSelected=active
                val color=if(active)theme.accent2.toInt()else theme.label.toInt()
                val resource=when(item[3]){
                    "mode:ZH9"->me.djyx.modularime.R.drawable.mode_pinyin_9
                    "mode:ZH26"->me.djyx.modularime.R.drawable.mode_pinyin_26
                    "mode:EN26"->me.djyx.modularime.R.drawable.mode_english_26
                    "ink_half"->me.djyx.modularime.R.drawable.mode_ink_half
                    else->me.djyx.modularime.R.drawable.mode_ink_full
                }
                val icon=FrameLayout(context)
                icon.addView(ImageView(context).apply {setImageResource(resource);setColorFilter(color);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},FrameLayout.LayoutParams(dp(48),dp(48),Gravity.TOP or Gravity.CENTER_HORIZONTAL))
                icon.addView(label(item[1],10f).apply {
                    gravity=Gravity.CENTER;setPadding(0,0,0,0);setTextColor(color)
                    background=GradientDrawable().apply {cornerRadius=dp(5).toFloat();setColor(theme.canvas.toInt());setStroke(dp(1),color)}
                },FrameLayout.LayoutParams(dp(22),dp(16),Gravity.RIGHT or Gravity.BOTTOM))
                tile.addView(icon,LayoutParams(dp(54),dp(50)))
                tile.addView(label(item[2],12f).apply {gravity=Gravity.CENTER;setPadding(0,0,0,0);maxLines=1;setTextColor(color)},LayoutParams(-1,dp(24)))
                row.addView(tile,LayoutParams(0,-2,1f))
            };repeat(4-chunk.size){row.addView(Space(context),LayoutParams(0,1,1f))};grid.addView(row,LayoutParams(-1,-2))
        }
    }
    fun grid(title:String,id:String,items:List<Pair<String,String>>,columns:Int=4,large:Boolean=false) {
        val box=panel(title,id,if(large)(resources.displayMetrics.heightPixels/d*.57f).toInt().coerceIn(260,540)else keyboardHeight())
        val scroll=ScrollView(context);val grid=LinearLayout(context).apply {orientation=VERTICAL};scroll.addView(grid);box.addView(scroll,LayoutParams(-1,-1))
        items.chunked(columns).forEach {chunk->val row=LinearLayout(context);chunk.forEach {(text,act)->
            val tile=LinearLayout(context).apply {orientation=VERTICAL;gravity=Gravity.CENTER;setPadding(dp(3),dp(4),dp(3),dp(4));isClickable=true;isFocusable=true;contentDescription=text;tag=act;if(act in gatedActions){isEnabled=featureAvailability(act)||act in setOf("undo","redo");alpha=if(featureAvailability(act))1f else .35f};setOnClickListener {if(isEnabled&&(act !in gatedActions||featureAvailability(act))){feedback.tap(this);action(act)}}}
            if(act in setOf("undo","redo")){
                val history=HistoryToolGesture(tile,feedback,{tile.performClick()},featureAvailability,action)
                tile.setOnTouchListener {_,event->history.touch(event)}
                tile.accessibilityDelegate=object:View.AccessibilityDelegate(){override fun onInitializeAccessibilityNodeInfo(host:View,info:android.view.accessibility.AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(host,info);info.className="android.widget.Button";info.isEnabled=featureAvailability(act);info.isClickable=info.isEnabled}}
            }
            if(act in Layouts.actions){tile.addView(keyView(KeySpec("",act,icon=act)).apply {isClickable=false;isFocusable=false;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LayoutParams(-1,dp(34)))}
            toggleState(act)?.let {enabled->tile.isSelected=enabled;tile.contentDescription="$text，"+if(enabled)"已开启"else"已关闭"}
            tile.addView(label(text,if(id=="emoji")27f else 15f).apply {gravity=Gravity.CENTER;setPadding(0,0,0,0);if(id!="emoji"){maxLines=1;setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP)}},LayoutParams(-1,dp(36)))
            row.addView(tile,LayoutParams(0,dp(if(id=="emoji")55 else 82),1f).apply {setMargins(dp(2),dp(2),dp(2),dp(2))})
        };repeat(columns-chunk.size){row.addView(Space(context),LayoutParams(0,dp(60),1f))};grid.addView(row)}
    }
    private var candidateList:ListView?=null
    /** Incremental real-engine results with recycled, variable-span rows. */
    fun candidateBoard(value:EngineFrame){
        val old=if(panel=="candidates")candidateList else null
        val position=old?.firstVisiblePosition?:0;val top=old?.getChildAt(0)?.top?:0
        val box=panel("候选词 · ${value.candidates.size}","candidates")
        val rows=mutableListOf<List<Pair<Candidate,Int>>>()
        var row=mutableListOf<Pair<Candidate,Int>>();var used=0
        value.candidates.forEach {candidate->
            val size=candidate.text.codePointCount(0,candidate.text.length)
            val span=when {size>8->4;size>5->3;size>3->2;else->1}
            if(used+span>4){rows.add(row);row=mutableListOf();used=0}
            row.add(candidate to span);used+=span
        };if(row.isNotEmpty())rows.add(row)
        val list=ListView(context).apply {divider=null;dividerHeight=0;setSelector(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))}
        candidateList=list
        list.adapter=object:BaseAdapter(){
            override fun getCount()=rows.size
            override fun getItem(position:Int)=rows[position]
            override fun getItemId(position:Int)=position.toLong()
            override fun getView(position:Int,convertView:View?,parent:android.view.ViewGroup):View {
                val line=(convertView as? LinearLayout)?:LinearLayout(context);line.removeAllViews()
                line.layoutParams=AbsListView.LayoutParams(-1,dp(46));var filled=0
                rows[position].forEach {(candidate,span)->
                    filled+=span
                    line.addView(button(candidate.text){action("candidate:${value.candidateVersion}:${candidate.index}")}.apply {
                        textSize=20f;maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END
                        contentDescription=candidate.text+" "+candidate.comment
                        setOnLongClickListener {Toast.makeText(context,candidate.text,Toast.LENGTH_SHORT).show();true}
                    },LayoutParams(0,-1,span.toFloat()))
                };if(filled<4)line.addView(Space(context),LayoutParams(0,1,(4-filled).toFloat()))
                return line
            }
        }
        var requested=false
        fun more(){if(value.hasNext&&!requested){requested=true;action("candidate_load")}}
        list.setOnScrollListener(object:AbsListView.OnScrollListener{
            override fun onScrollStateChanged(view:AbsListView?,state:Int){}
            override fun onScroll(view:AbsListView?,first:Int,visible:Int,total:Int){if(total>0&&first+visible>=total)more()}
        })
        box.addView(list,LayoutParams(-1,0,1f));list.setSelectionFromTop(position,top)
        box.addView(button(if(value.hasNext)"继续加载 · 向下滑动"else"已显示全部候选"){more()}.apply {isEnabled=value.hasNext;textSize=13f;alpha=if(value.hasNext)1f else .55f},LayoutParams(-1,dp(36)))
    }
    fun editPad(selecting:Boolean){
        if(panel=="edit" && selectionButton!=null){updateSelection(selecting);return}
        val box=panel("文字编辑","edit");val row=LinearLayout(context);box.addView(row,LayoutParams(-1,-1))
        val left=LinearLayout(context).apply {orientation=VERTICAL};row.addView(left,LayoutParams(dp(56),-1))
        listOf("全选" to "select_all","复制" to "copy","粘贴" to "paste","剪切" to "cut").forEach {(label,id)->left.addView(actionKey(label,id),LayoutParams(-1,0,1f))}
        if(prefs.flag("editTouchpad",false)){
            val pad=CursorTouchpad(this,action=action);row.addView(pad,LayoutParams(0,-1,1f));selectionButton=null
        }else{
            val pad=EditorDirectionPad(this,action);row.addView(pad,LayoutParams(0,-1,1f));selectionButton=pad.selection;updateSelection(selecting)
        }
        val right=LinearLayout(context).apply {orientation=VERTICAL};row.addView(right,LayoutParams(dp(48),-1))
        right.addView(actionKey("删除","backspace","backspace"),LayoutParams(-1,0,1f));right.addView(actionKey("回车","enter","enter"),LayoutParams(-1,0,1f))
    }
    fun updateSelection(selected:Boolean){selectionButton?.apply {text=if(selected)"选中"else"选择";isSelected=selected;setTextColor(if(selected)theme.accent2.toInt()else theme.label.toInt());contentDescription=if(selected)"选择模式已开启"else"选择模式已关闭"}}
    /** The preview is the real accessory row, kept below the scrollable slider controls. */
    fun adjustBottomToolbar(){
        val modeReady=prefs.setGesturePreference("bottomMode","accessory");renderAccessory()
        val box=panel("底部工具栏","bottom_adjust",keyboardHeight()+32)
        val scroll=ScrollView(context);val controls=LinearLayout(context).apply {orientation=VERTICAL};scroll.addView(controls);box.addView(scroll,LayoutParams(-1,0,1f))
        controls.addView(label("触摸板位置",14f),LayoutParams(-1,dp(32)))
        val locations=LinearLayout(context)
        listOf("space" to "空格键","bottom" to "底栏中央").forEach {(id,title)->
            locations.addView(button(title){chooseTouchpadLocation(id)}.apply {
                textSize=14f;isSelected=prefs.flag("spaceTouchpad",true)&&prefs.text("touchpadLocation","space")==id
                setTextColor(if(isSelected)theme.accent.toInt()else theme.muted.toInt())
                setCompoundDrawables(LucideIcons.drawable(context,if(id=="space")"space"else"edit",currentTextColor,dp(16)),null,null,null);compoundDrawablePadding=dp(6)
                if(isSelected)surface(this,6)
            },LayoutParams(0,dp(42),1f))
        };controls.addView(locations,LayoutParams(-1,dp(42)))
        controls.addView(label("在 App 选择跟手或摇杆；跟手可选外圈持续移动。底栏按住 0.4 秒后滑动选择文字。",12f).apply {setTextColor(theme.muted.toInt())},LayoutParams(-1,dp(50)))
        listOf(Triple("bottomMargin","左右边距",0..64),Triple("bottomIconSize","图标大小",18..38),Triple("bottomHeight","底栏高度",42..96)).forEach {(key,title,range)->
            val fallback=when(key){"bottomMargin"->16;"bottomIconSize"->28;else->54}
            val label=label("$title · ${prefs.number(key,fallback)} dp",14f);controls.addView(label,LayoutParams(-1,dp(30)))
            controls.addView(SeekBar(context).apply {max=range.last-range.first;progress=prefs.number(key,fallback).coerceIn(range)-range.first;contentDescription=title
                progressTintList=android.content.res.ColorStateList.valueOf(theme.accent.toInt());thumbTintList=progressTintList
                setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                    override fun onStartTrackingTouch(bar:SeekBar){}
                    override fun onStopTrackingTouch(bar:SeekBar){feedback.tap(bar)}
                    override fun onProgressChanged(bar:SeekBar,value:Int,user:Boolean){if(user){prefs.put(key,value+range.first);label.text="$title · ${value+range.first} dp";renderAccessory()}}
                })
            },LayoutParams(-1,dp(42)))
        }
        box.addView(button("恢复默认"){prefs.put("bottomMargin",16);prefs.put("bottomIconSize",28);prefs.put("bottomHeight",54);adjustBottomToolbar()},LayoutParams(-1,dp(40)))
        fitBottomAdjustment()
        if(!modeReady)confirmChange("关闭底栏触摸板？","当前底栏设置包含中间工具。继续调整将关闭底栏触摸板，保留这些工具。","关闭触摸板并继续"){
            prefs.setGesturePreference("bottomMode","accessory",true);adjustBottomToolbar()
        }
    }
    private fun fitBottomAdjustment(){
        val available=(resources.displayMetrics.heightPixels/d).toInt()-106-(accessory.layoutParams.height/d).toInt()
        val height=dp(minOf(keyboardHeight()+32,available.coerceAtLeast(140)))
        if(body.layoutParams.height!=height)animateHeights(listOf(body to height),false)
    }
    private fun chooseTouchpadLocation(location:String){
        if(prefs.setGesturePreference("touchpadLocation",location)){adjustBottomToolbar();return}
        confirmChange("启用底栏触摸板？","底栏中央需要留空。继续将移除中间工具，保留左右两端按钮。","移除中间工具并启用"){
            prefs.setGesturePreference("touchpadLocation",location,true);adjustBottomToolbar()
        }
    }
    /** A native modal inside the IME window retains its token and blocks the controls behind it. */
    internal fun confirmChange(title:String,message:String,confirm:String,accepted:()->Unit){
        val modal=FrameLayout(context).apply {setBackgroundColor(0x66000000);isClickable=true;isFocusable=true;tag="gesture_confirmation";accessibilityPaneTitle=title}
        val card=LinearLayout(context).apply {orientation=VERTICAL;setPadding(dp(14),dp(12),dp(14),dp(12));background=GradientDrawable().apply {cornerRadius=dp(12).toFloat();setColor(theme.canvas.toInt())}}
        card.addView(label(title,17f).apply {setCompoundDrawables(LucideIcons.drawable(context,"edit",theme.accent.toInt(),dp(19)),null,null,null);compoundDrawablePadding=dp(8);isAccessibilityHeading=true},LayoutParams(-1,dp(40)))
        card.addView(label(message,13f).apply {setTextColor(theme.muted.toInt());setPadding(dp(12),dp(6),dp(12),dp(8))},LayoutParams(-1,-2))
        val buttons=LinearLayout(context)
        buttons.addView(button("取消"){body.removeView(modal)},LayoutParams(0,dp(44),1f))
        buttons.addView(button(confirm){body.removeView(modal);accepted()}.apply {textSize=13f;setTextColor(theme.accent.toInt())},LayoutParams(0,dp(44),2f));card.addView(buttons)
        modal.addView(card,FrameLayout.LayoutParams(-1,-2,Gravity.CENTER).apply {leftMargin=dp(12);rightMargin=dp(12)})
        body.addView(modal,FrameLayout.LayoutParams(-1,-1));modal.requestFocus()
    }
    fun inkToolbar(){candidateSlot={toolbar()};renderCandidateSlot()}
    fun actionKey(label:String,id:String,icon:String="")=keyView(KeySpec(label,id,icon=icon))
    fun tabs(box:LinearLayout,items:List<String>,selected:String,reset:Boolean=false,choose:(String)->Unit){
        val key=panel+items.joinToString();val offset=if(reset)0 else tabOffsets[key]?:0
        val row=LinearLayout(context);val scroll=HorizontalScrollView(context).apply {isHorizontalScrollBarEnabled=false;addView(row);setOnScrollChangeListener {_,x,_,_,_->tabOffsets[key]=x}}
        scroll.post {scroll.scrollTo(if(reset && selected!=items.firstOrNull())row.getChildAt(items.indexOf(selected).coerceAtLeast(0)).left else offset,0)}
        items.forEach {name->row.addView(button(name){choose(name)}.apply {textSize=15f;setTextColor(if(name==selected)theme.accent2.toInt()else theme.label.toInt());isSelected=name==selected},LayoutParams(-2,dp(40)))}
        box.addView(scroll,LayoutParams(0,-1,1f))
    }
    fun symbolBoard(category:String,locked:Boolean,categories:List<String>,items:List<Pair<String,String>>){
        if(panel!="symbols"){symbolScroll=0;symbolOffsets.clear()}
        symbols=SymbolBoard(category,locked,categories,items)
        val box=panel(if(locked)"符号 · 连续输入"else"符号","symbols")
        box.addView(SymbolPanel(this,category,locked,categories,items,symbolScroll,symbolOffsets[category]?:0,
            {symbolScroll=it},{symbolOffsets[category]=it}),LayoutParams(-1,0,1f))
    }
    fun emojiBoard(category:String,categories:List<String>,items:List<String>,kaomoji:Set<String>,choose:(String)->Unit,change:(String)->Unit){
        val reset=panel!="emoji"
        val box=panel("表情","emoji")
        val header=LinearLayout(context);slot.removeAllViews();slot.addView(header,FrameLayout.LayoutParams(-1,-1))
        tabs(header,categories,category,reset,change)
        header.addView(actionKey("删除","panel_delete","backspace"),LayoutParams(dp(42),-1));header.addView(actionKey("返回","back_panel","return"),LayoutParams(dp(42),-1))
        // One ordered palette; long kaomoji occupy three Emoji cells, including in Common.
        val rows=mutableListOf<List<String>>()
        val columns=if(splitLayout)8 else 9
        fun populate(values:List<String>){
            rows.clear();var row=mutableListOf<String>();var used=0
            values.forEach {item->val span=if(item in kaomoji)3 else 1
                if(splitLayout&&used<4&&used+span>4){repeat(4-used){row.add("")};used=4}
                if(used+span>columns){rows.add(row);row=mutableListOf();used=0}
                row.add(item);used+=span
            };if(row.isNotEmpty())rows.add(row)
        };populate(items)
        val grid=ListView(context).apply {divider=null;dividerHeight=0;setSelector(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))}
        grid.adapter=object:BaseAdapter(){
            override fun getCount()=rows.size
            override fun getItem(position:Int)=rows[position]
            override fun getItemId(position:Int)=position.toLong()
            override fun getView(position:Int,convertView:View?,parent:android.view.ViewGroup):View {
                val line=if(splitLayout)SplitPanelRow(this@KeyboardRoot,8)else (convertView as? LinearLayout)?:LinearLayout(context)
                if(line !is SplitPanelRow)line.removeAllViews();line.layoutParams=AbsListView.LayoutParams(-1,dp(42));var filled=0
                rows[position].forEach {item->val wide=item in kaomoji;val span=if(wide)3 else 1;filled+=span
                    val cell=if(item.isEmpty())Space(context)else button(item){choose(item)}.apply {contentDescription=item;setPadding(dp(2),0,dp(2),0);textSize=if(wide)13f else 25f;maxLines=1
                        if(wide)setAutoSizeTextTypeUniformWithConfiguration(9,13,1,android.util.TypedValue.COMPLEX_UNIT_SP)
                    }
                    if(line is SplitPanelRow)line.cell(cell,span)else line.addView(cell,LayoutParams(0,-1,span.toFloat()))
                }
                if(line is SplitPanelRow)line.finish()else if(filled<9)line.addView(Space(context),LayoutParams(0,1,(9-filled).toFloat()))
                return line
            }
        };box.addView(grid,LayoutParams(-1,0,1f))

    }
    fun adjustKeyboard(){
        if(floatingMode){setFloatingAdjusting(true);return}
        keyboard(mode,shift,enter);panel="resize"
        body.addView(KeyboardAdjustView(context,theme,{kind,value->
            when(kind){"height"->prefs.put("rowHeight",value);"width"->prefs.put("keyboardWidth",value);"offset"->prefs.put("keyboardOffset",value)}
            body.layoutParams=LayoutParams(-1,typingHeightPx());applyWidth();body.requestLayout()
        },{prefs.put("rowHeight",Layouts.referenceRowHeight(resources.displayMetrics.widthPixels/d));prefs.put("keyboardWidth",100);prefs.put("keyboardOffset",50);keyboard(mode,shift,enter)}, {keyboard(mode,shift,enter)},prefs),FrameLayout.LayoutParams(-1,-1))
    }
    /** Host stays resized to the bottom controls; the transparent native ink layer is touchable. */
    fun fullscreenInk(ink:InkCanvas){
        fullInk=true;ghosts.fullscreenMode=true
        preedit.visibility=INVISIBLE;ai.visibility=INVISIBLE
        ghosts.removeAllViews();ghosts.layoutParams=LayoutParams(-1,maxOf(dp(160),resources.displayMetrics.heightPixels-body.layoutParams.height-dp(42)-accessory.layoutParams.height-dp(28)))
        ghosts.setBackgroundColor(0x26000000);ghosts.addView(ink,FrameLayout.LayoutParams(-1,-1))
        applySurfaceVisibility();applyWidth();renderAccessory();requestLayout()
    }
    fun resetGhosts(){completionPreview("");fullInk=false;ghosts.setBackgroundColor(Color.TRANSPARENT);ghosts.reset();ghosts.layoutParams=LayoutParams(-1,dp(40))}
    fun notice(message:String){Toast.makeText(context,message,Toast.LENGTH_SHORT).show()}
}
