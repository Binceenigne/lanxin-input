package me.djyx.modularime.ui
import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.data.AppearancePreferences

class KeyView(context:Context,val spec:KeySpec,private var theme:ThemeTokens,private val prefs:AppPrefs,
              private val feedback:Feedback,private val action:(String)->Unit):View(context) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private var texture=prefs.texture()
    private var regularTypeface=Typeface.create(if(texture==KeyboardTexture.LAN)"serif"else"sans-serif",Typeface.NORMAL)
    fun updateAppearance(value:ThemeTokens){theme=value;texture=prefs.texture();regularTypeface=Typeface.create(if(texture==KeyboardTexture.LAN)"serif"else"sans-serif",Typeface.NORMAL);glassShader=null;updatePaintTokens();invalidate()}
    private val h=Handler(Looper.getMainLooper())
    private val density=resources.displayMetrics.density
    private var downX=0f;private var downY=0f;private var cursorX=0f
    // Gesture displacement belongs to the physical pointer, not a sliding/scaling IME view.
    private fun screenX(e:MotionEvent,index:Int)=if(android.os.Build.VERSION.SDK_INT>=29)e.getRawX(index)else e.rawX+e.getX(index)-e.x
    private fun screenY(e:MotionEvent,index:Int)=if(android.os.Build.VERSION.SDK_INT>=29)e.getRawY(index)else e.rawY+e.getY(index)-e.y
    private var pointer=-1;private var flick=false;private var repeated=false;private var movedCursor=false
    private var held=false;private var visual=0f
    var accessoryIcon=false
    /** Palette keys yield vertical drags to their ScrollView; typing keys own gestures. */
    var scrollable=false
    var actionAvailable=true;private set
    var actionAvailability:(String)->Boolean={true}
    fun setActionAvailable(value:Boolean){actionAvailable=value;isEnabled=value||spec.action in setOf("undo","redo");alpha=if(value)1f else .35f;invalidate()}
    var typingKey=false
        set(value){field=value;updatePaintTokens();invalidate()}
    var gestureDelegate:((MotionEvent)->Boolean)?=null
    var gestureCleanup:(()->Unit)?=null
    var joystickIndicator:((Boolean,Float,Float,Float,Float)->Unit)?=null
    fun gestureJoystick(active:Boolean,startX:Float=0f,startY:Float=0f,x:Float=0f,y:Float=0f){joystickIndicator?.invoke(active,startX,startY,x,y)}
    private var capInsetX=0f;private var capInsetY=0f
    private var capGapX=0f;private var capGapY=0f
    internal fun setCapInsets(x:Float,y:Float){capInsetX=x;capInsetY=y}
    fun capBounds()=RectF(capInsetX,capInsetY,width-capInsetX,height-capInsetY)
    /** The exact surface is shared by native drawing and the photograph's Glass mask. */
    fun surfaceBounds():RectF {
        val x=KeyCapGeometry.surfaceInset(width.toFloat(),capInsetX,capGapX)
        val y=KeyCapGeometry.surfaceInset(height.toFloat(),capInsetY,capGapY)
        return RectF(x,y,width-x,height-y)
    }
    var aiGhostAvailable=false;private set
    private var ghostChangedDuringPress=false
    private var baseDescription=""
    private var surfaceBase=theme.fill
    private var surfaceColor=theme.canvas
    private var glyphColor=theme.label.toInt()
    private var hintColor=theme.muted.toInt()
    private var blockColors:TextureKeyColors.Colors?=null
    private var pressMotion:android.animation.ValueAnimator?=null
    private fun updatePaintTokens(){
        val legacy=prefs.number("gapDp",2).coerceIn(0,8)*density
        capGapX=if(typingKey)AppearancePreferences.keyGapDp(prefs,"keyGapHorizontalDp")*density else legacy
        capGapY=if(typingKey)AppearancePreferences.keyGapDp(prefs,"keyGapVerticalDp")*density else legacy
        val fn=spec.action.length!=1&&spec.action!="literal:"+spec.label&&!spec.action.startsWith("symbol:")&&!spec.action.startsWith("pair:")
        val accept=spec.action=="enter"
        blockColors=if(typingKey&&texture in setOf(KeyboardTexture.TRIGGER,KeyboardTexture.FLAT))TextureKeyColors.resolve(texture,theme,fn,accept,isSelected)else null
        blockColors?.let {surfaceBase=it.face;surfaceColor=it.face;glyphColor=it.ink.toInt();hintColor=it.hint.toInt();return}
        surfaceBase=TextureKeyColors.baseFace(theme,fn,accept)
        surfaceColor=when {
            !typingKey||texture==KeyboardTexture.JELLY->theme.canvas
            texture==KeyboardTexture.GLASS&&!accept->ThemeContrast.mix(theme.canvas,surfaceBase,if(theme.dark).44f else .58f)
            else->surfaceBase
        }
        val glyph=when {
            typingKey&&texture!=KeyboardTexture.JELLY&&accept->ThemeContrast.textOn(surfaceColor)
            accept||isSelected->theme.accent
            spec.action in setOf("ai","ai_mode")->theme.accent2
            else->theme.label
        }
        glyphColor=(if(typingKey&&texture!=KeyboardTexture.JELLY)ThemeContrast.readable(glyph,listOf(surfaceColor),4.5)else glyph).toInt()
        hintColor=ThemeContrast.readable(theme.muted,listOf(surfaceColor),3.0).toInt()
    }
    private var aiCharge=0f;private var aiDownAt=0L;private var aiPulse=0
    private val aiHold=object:Runnable {override fun run(){
        if(pointer<0||held)return
        aiCharge=((android.os.SystemClock.uptimeMillis()-aiDownAt)/500f).coerceIn(0f,1f)
        val step=if(aiCharge>=1f)3 else if(aiCharge>=.6f)2 else if(aiCharge>=.3f)1 else 0
        if(step>aiPulse){aiPulse=step;feedback.tap(this@KeyView,if(step==3)"ai_trigger"else"ai_charge_$step")}
        invalidate()
        if(aiCharge>=1f){held=true;action("ai_key")}else h.postDelayed(this,16)
    }}
    private val repeat=object:Runnable {override fun run(){if(pointer<0)return;repeated=true;action(spec.action);feedback.tap(this@KeyView);h.postDelayed(this,75)}}
    private val hold=Runnable {if(pointer>=0 && !flick && !movedCursor && spec.hint.isNotEmpty()){held=true;flick=true;feedback.tap(this,"flick");invalidate()}}
    private val voiceHold=Runnable {if(pointer>=0 && !movedCursor && !flick){held=true;feedback.tap(this,"flick");action("voice")}}
    private val ghostHold=Runnable {if(pointer>=0 && aiGhostAvailable && !ghostChangedDuringPress && !movedCursor && !flick){held=true;feedback.tap(this,"ai_trigger");action("ai_refresh")}}
    init {
        isClickable=spec.action!="spacer";isFocusable=isClickable
        if(spec.action=="menu")setOnLongClickListener {feedback.tap(this,"ai_trigger");action("ai_key");true}
        contentDescription=when {spec.icon.isNotEmpty()->Layouts.actions[spec.icon]?:when(spec.icon){"space"->"空格，长按离线语音";"backspace"->"删除";"enter"->"回车，组合时上屏原文";"return"->"返回字母键盘";"up"->"向上";"down"->"向下";else->spec.icon};else->spec.label}
        if(spec.action=="menu")contentDescription="更多，长按半秒启动 AI"
        if(spec.hint.isNotEmpty())contentDescription="$contentDescription，上滑输入 ${spec.hint}"
        baseDescription=contentDescription.toString()
        if(spec.action=="enter")setOnLongClickListener {if(aiGhostAvailable){feedback.tap(this,"ai_trigger");action("ai_refresh");true}else false}
        importantForAccessibility=if(isClickable)IMPORTANT_FOR_ACCESSIBILITY_YES else IMPORTANT_FOR_ACCESSIBILITY_NO
        updatePaintTokens()
    }
    fun setGhostAvailable(available:Boolean){
        val next=available && spec.action=="enter"
        if(pointer>=0 && next!=aiGhostAvailable)ghostChangedDuringPress=true
        aiGhostAvailable=next
        if(!aiGhostAvailable)h.removeCallbacks(ghostHold)
        if(spec.action=="enter")contentDescription=if(aiGhostAvailable)"采用 AI 建议，长按刷新"else baseDescription
        invalidate()
    }
    override fun onInitializeAccessibilityNodeInfo(info:AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(info);info.className="android.widget.Button";info.isEnabled=actionAvailable&&isEnabled;if(spec.action in setOf("shift","english_word","ai_mode","private","night")){info.isCheckable=true;info.isChecked=isSelected}}
    override fun setSelected(selected:Boolean){super.setSelected(selected);updatePaintTokens();invalidate()}
    private fun transition(value:Float){
        animate().cancel();pressMotion?.cancel();pressMotion=null
        if(texture==KeyboardTexture.TRIGGER||texture==KeyboardTexture.FLAT){
            scaleX=1f;scaleY=1f
            if(texture==KeyboardTexture.TRIGGER&&value==0f&&visual>0&&prefs.flag("animations",true)&&android.animation.ValueAnimator.areAnimatorsEnabled()){
                pressMotion=android.animation.ValueAnimator.ofFloat(visual,0f).apply {duration=90;addUpdateListener {visual=it.animatedValue as Float;invalidate()};start()}
            }else visual=value
            invalidate();return
        }
        visual=value
        if(prefs.flag("animations",true) && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            animate().scaleX(if(value>0).96f else 1f).scaleY(if(value>0).96f else 1f).setDuration(if(value>0)70 else 100).start()
        }
        invalidate()
    }
    fun gesturePressed(pressed:Boolean){transition(if(pressed)1f else 0f)}
    private val cap=RectF()
    private val shadow=RectF()
    private var glassShader:Shader?=null
    private var glassShaderHeight=-1f
    private fun surface(c:Canvas,rect:RectF,radius:Float) {
        val accept=spec.action=="enter"
        val base=surfaceBase
        if(!typingKey || texture==KeyboardTexture.JELLY)return
        p.style=Paint.Style.FILL
        when(texture){
            KeyboardTexture.TRIGGER->TriggerSurface.draw(c,rect,this.width-capInsetX*2,this.height-capInsetY*2,radius,density,base,theme.canvas,theme.dark,if(isSelected)1f else visual,p)
            KeyboardTexture.FLAT->{p.color=(if(visual>0)blockColors?.pressedFace?:base else base).toInt();c.drawRoundRect(rect,radius,radius,p)}
            KeyboardTexture.MATERIAL->{
                shadow.set(rect);shadow.offset(0f,1.5f*density)
                p.color=ThemeContrast.mix(theme.border,theme.accent,.14f).toInt();c.drawRoundRect(shadow,radius,radius,p)
                p.color=base.toInt();c.drawRoundRect(rect,radius,radius,p)
            }
            KeyboardTexture.GLASS->{
                p.color=(base.toInt() and 0xffffff) or (if(accept)0xd9000000.toInt()else if(theme.dark)0x70000000 else 0x96000000.toInt())
                c.drawRoundRect(rect,radius,radius,p)
                if(glassShader==null||glassShaderHeight!=rect.bottom){glassShaderHeight=rect.bottom;glassShader=LinearGradient(0f,rect.top,0f,rect.bottom,intArrayOf(0xbfffffff.toInt(),(theme.border.toInt() and 0xffffff) or 0x50000000),null,Shader.TileMode.CLAMP)}
                p.shader=glassShader;p.style=Paint.Style.STROKE;p.strokeWidth=density*.8f;c.drawRoundRect(rect,radius,radius,p);p.shader=null;p.style=Paint.Style.FILL
            }
            KeyboardTexture.LAN->{
                shadow.set(rect);shadow.offset(0f,density)
                p.color=(theme.label.toInt() and 0xffffff) or 0x18000000;c.drawRect(shadow,p)
                p.color=base.toInt();c.drawRect(rect,p)
                p.style=Paint.Style.STROKE;p.strokeWidth=density*.65f;p.color=theme.border.toInt();c.drawRect(rect,p);p.style=Paint.Style.FILL
            }
            else->Unit
        }
    }
    override fun onDraw(c:Canvas){super.onDraw(c);if(spec.action=="spacer")return
        val saved=c.save();c.translate(capInsetX,capInsetY)
        val width=this.width-capInsetX*2;val height=this.height-capInsetY*2
        val d=density
        val gapX=KeyCapGeometry.surfaceInset(this.width.toFloat(),capInsetX,capGapX)-capInsetX
        val gapY=KeyCapGeometry.surfaceInset(this.height.toFloat(),capInsetY,capGapY)-capInsetY
        val rect=cap.apply {set(gapX,gapY,width-gapX,height-gapY)}
        val radius=texture.radiusDp*d
        p.style=Paint.Style.FILL
        surface(c,rect,radius)
        if(isSelected && spec.action in setOf("ai_mode","private","night")){
            val half=minOf(width/2f-gapX,19*d);p.color=(theme.accent.toInt() and 0xffffff) or 0x30000000
            c.drawRoundRect(RectF(width/2f-half,gapY,width/2f+half,height-gapY),8*d,8*d,p)
        }
        if(visual>0&&(!typingKey||texture !in setOf(KeyboardTexture.TRIGGER,KeyboardTexture.FLAT))){p.color=(theme.label.toInt() and 0xffffff) or 0x26000000;c.drawRoundRect(rect,radius,radius,p)}
        p.textAlign=Paint.Align.CENTER;p.typeface=regularTypeface;p.textSkewX=0f;p.isFakeBoldText=false
        p.color=if(texture==KeyboardTexture.FLAT&&visual>0)blockColors?.pressedInk?.toInt()?:glyphColor else glyphColor
        val center=if(spec.hint.isNotEmpty())height*.60f else height*.53f
        if(spec.action=="language"){
            val languageSave=c.save();c.scale(.85f,.85f,width/2f,center)
            val english=spec.label.startsWith("英");val sizes=floatArrayOf(if(english)13f else 20f,12f,if(english)20f else 13f)
            val labels=listOf("中","/","英");val widths=labels.mapIndexed {i,s->p.textSize=sizes[i]*d;p.measureText(s)}
            var x=(width-widths.sum())/2f;p.textAlign=Paint.Align.LEFT
            val languageColor=p.color
            labels.forEachIndexed {i,s->p.textSize=sizes[i]*d;p.color=languageColor;p.alpha=if(i==1 || (i==0&&english) || (i==2&&!english))145 else 255;c.drawText(s,x,center+7*d,p);x+=widths[i]}
            p.alpha=255;p.textAlign=Paint.Align.CENTER
            c.restoreToCount(languageSave)
        }
        else if(spec.icon.isNotEmpty() || aiGhostAvailable){
            if(spec.action in setOf("shift","english_word") && !isSelected)p.alpha=145
            LucideIcons.draw(context,c,p,if(aiGhostAvailable)"pencil"else spec.icon,width/2f,center,minOf(if(accessoryIcon)prefs.number("bottomIconSize",28).coerceIn(18,38)*d else if(spec.icon=="space")34*d else 24*d,width*.72f,height*.8f));p.alpha=255
            if(isSelected && spec.action in setOf("shift","english_word","ai_mode","private","night")){p.strokeWidth=2*d;c.drawLine(width/2f-6*d,height*.83f,width/2f+6*d,height*.83f,p)}
        }
        else {
            val label=if(flick)spec.hint else spec.label
            p.textSize=when {spec.action.length==1 && spec.action[0].isLetter()->prefs.number("keyFontSize",20).coerceIn(14,25)*d;spec.label.length==1->19*d;else->16*d}*prefs.number("fontScale",100).coerceIn(75,125)/100f
            val measured=p.measureText(label);if(measured>width*.88f)p.textSize*=width*.88f/measured
            c.drawText(label,width/2f,center-(p.ascent()+p.descent())/2,p)
        }
        val hint=if(texture==KeyboardTexture.FLAT&&visual>0)blockColors?.pressedHint?.toInt()?:hintColor else hintColor
        if(spec.hint.isNotEmpty() && !flick){p.textSize=9*d;p.color=hint;c.drawText(spec.hint,width/2f,height*.23f,p)}
        if(spec.action=="space"){p.color=hint;LucideIcons.draw(context,c,p,"voice",width/2f,height*.24f,12*d)}
        if(spec.action=="menu" && aiCharge>0){p.style=Paint.Style.STROKE;p.strokeWidth=2.5f*d;p.color=theme.accent2.toInt();val size=minOf(width,height)*.78f;c.drawArc(RectF((width-size)/2,(height-size)/2,(width+size)/2,(height+size)/2),-90f,360f*aiCharge,false,p);p.style=Paint.Style.FILL}
        if(flick){p.color=theme.accent2.toInt();p.textSize=12*d;c.drawText("↑",width/2f,height*.20f,p)}
        c.restoreToCount(saved)
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(!isEnabled||!isClickable)return false
        if(gestureDelegate?.invoke(e)==true)return true
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN->{pointer=e.getPointerId(0);downX=screenX(e,0);downY=screenY(e,0);cursorX=downX;flick=false;held=false;repeated=false;movedCursor=false;ghostChangedDuringPress=false;aiCharge=0f;aiPulse=0;aiDownAt=android.os.SystemClock.uptimeMillis();transition(1f);feedback.tap(this);parent.requestDisallowInterceptTouchEvent(!scrollable)
                if(aiGhostAvailable)h.postDelayed(ghostHold,500)else if(spec.action=="menu")h.post(aiHold)else if(spec.action in setOf("backspace","left","right","up","down"))h.postDelayed(repeat,350)else if(spec.action=="space")h.postDelayed(voiceHold,450)else if(spec.hint.isNotEmpty() && prefs.flag("longPressHints",true))h.postDelayed(hold,420);return true}
            MotionEvent.ACTION_POINTER_DOWN->{/* Second fingers do not change this key's ownership. */return true}
            MotionEvent.ACTION_MOVE->{val i=e.findPointerIndex(pointer);if(i<0)return true;val x=screenX(e,i);val y=screenY(e,i)
                if(spec.action=="menu" && (kotlin.math.abs(x-downX)>18*density||kotlin.math.abs(y-downY)>18*density)){h.removeCallbacks(aiHold);aiCharge=0f;movedCursor=true;invalidate()}
                if(aiGhostAvailable && (kotlin.math.abs(x-downX)>18*density||kotlin.math.abs(y-downY)>18*density)){h.removeCallbacks(ghostHold);movedCursor=true}
                if(spec.action=="backspace" && (kotlin.math.abs(x-downX)>50*density || kotlin.math.abs(y-downY)>50*density))h.removeCallbacks(repeat)
                if(spec.action in setOf("left","right","up","down") && (e.getX(i)<0||e.getX(i)>width||e.getY(i)<0||e.getY(i)>height)){h.removeCallbacks(repeat);movedCursor=true}
                if(spec.action=="space" && kotlin.math.abs(x-downX)>12*density) {
                    movedCursor=true;h.removeCallbacks(hold)
                    while(kotlin.math.abs(x-cursorX)>14*density){val right=x>cursorX;action(if(right)"right"else"left");cursorX+=if(right)14*density else -14*density}
                }else if(spec.hint.isNotEmpty() && prefs.flag("flick",true) && GestureRules.classify(x-downX,y-downY,prefs.number("flickDp",16)*density,true)==TouchResult.FLICK_UP){
                    if(!flick){feedback.tap(this,"flick");flick=true;h.removeCallbacks(hold);invalidate()}
                };return true}
            MotionEvent.ACTION_POINTER_UP->{if(e.getPointerId(e.actionIndex)==pointer){h.removeCallbacksAndMessages(null);pointer=-1;aiCharge=0f;flick=false;transition(0f)};return true}
            MotionEvent.ACTION_UP->{if(pointer<0)return true;val dx=screenX(e,0)-downX;val dy=screenY(e,0)-downY;h.removeCallbacksAndMessages(null);pointer=-1;aiCharge=0f;transition(0f)
                if(!repeated && !movedCursor) {
                    // A press belongs to the action visible at DOWN. A disappearing or
                    // arriving suggestion cannot turn it into Enter or adopt a new result.
                    if(spec.action=="enter" && ghostChangedDuringPress)return true
                    // Refresh removes the old ghost before this finger is released.
                    if(held && spec.action in setOf("enter","space","menu"))return true
                    if(flick || held)action("literal:"+spec.hint)
                    else if(GestureRules.classify(dx,dy,prefs.number("flickDp",16)*density,false)!=TouchResult.CANCEL)performClick()
                };flick=false;return true}
            MotionEvent.ACTION_CANCEL->{h.removeCallbacksAndMessages(null);pointer=-1;aiCharge=0f;flick=false;transition(0f);return true}
        }
        return true
    }
    override fun performClick():Boolean {if(!isEnabled||!actionAvailable)return false;super.performClick();action(if(aiGhostAvailable)"accept_ai"else spec.action);return true}
    fun resetTransientState(){
        h.removeCallbacksAndMessages(null);animate().cancel();pressMotion?.cancel();pressMotion=null;pointer=-1;held=false;flick=false;repeated=false;movedCursor=false
        visual=0f;aiCharge=0f;aiPulse=0;ghostChangedDuringPress=false;scaleX=1f;scaleY=1f;isPressed=false;invalidate()
    }
    override fun onDetachedFromWindow(){gestureCleanup?.invoke();resetTransientState();super.onDetachedFromWindow()}
}
