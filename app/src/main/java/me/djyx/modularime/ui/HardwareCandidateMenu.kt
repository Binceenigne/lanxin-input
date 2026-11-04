package me.djyx.modularime.ui

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import me.djyx.modularime.core.*

/** Real engine candidates only. Each binding carries the service's immutable candidate revision. */
class HardwareCandidateMenu(private val ui:KeyboardRoot):LinearLayout(ui.context) {
    private var binding=0L
    private val profile get()=HardwareCandidates.profile(ui.prefs::text,ui.prefs::number).let {if(ui.hardwareMenuPreedit)it.copy(hostPreedit=false)else it}
    private data class ContentRow(val padding:Int,val parts:List<View>)
    private val contentRows=mutableListOf<ContentRow>()
    var contentHeight=ui.dp(profile.rowHeight);private set
    init {orientation=VERTICAL;tag="hardware_candidate_menu";clipToOutline=true;elevation=ui.dp(3).toFloat()}
    /** Weight and scroll viewports distribute the final width; neither defines its
     * intrinsic size. Measure the actual row contents independently before capping. */
    fun contentWidth(limit:Int):Int {
        val unlimited=MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED)
        return (contentRows.maxOfOrNull {row->row.padding+row.parts.sumOf {part->
            val params=part.layoutParams
            val margins=(params as? ViewGroup.MarginLayoutParams)?.let {it.leftMargin+it.rightMargin}?:0
            val width=if(params.width>0)params.width else {part.measure(unlimited,unlimited);part.measuredWidth}
            width+margins
        }}?:0).coerceAtMost(limit.coerceAtLeast(0))
    }
    fun bind(frame:EngineFrame,selected:Int,previous:Boolean,next:Boolean,mode:InputMode,aiText:String="",chooseAi:()->Unit={}){
        val revision=++binding;val p=profile;val theme=ui.theme
        removeAllViews();contentRows.clear();background=GradientDrawable().apply {setColor(theme.candidate.toInt());cornerRadius=ui.dp(p.radius).toFloat();setStroke(ui.dp(1), (theme.muted.toInt() and 0xffffff) or 0x22000000)}
        if(frame.raw.isEmpty()&&frame.candidates.isEmpty()&&aiText.isBlank()){
            val status=tools(mode,revision,compact=true)
            contentHeight=ui.dp(p.rowHeight)
            contentRows.add(ContentRow(ui.dp(8),listOf(status)))
            addView(status,LayoutParams(-1,contentHeight))
            return
        }
        val showPreedit=!p.hostPreedit&&frame.raw.isNotEmpty()
        val headerVisible=p.card||showPreedit
        val candidatesVisible=frame.candidates.isNotEmpty()||aiText.isNotBlank()
        val twoRows=headerVisible&&candidatesVisible
        contentHeight=ui.dp(p.rowHeight*(if(twoRows)2 else 1)+if(twoRows)1 else 0)
        if(headerVisible){
            val header=LinearLayout(context).apply {gravity=Gravity.CENTER_VERTICAL;setPadding(ui.dp(10),0,ui.dp(4),0)}
            val preedit=TextView(context).apply {text=if(showPreedit)HardwareCandidates.displayPreedit(frame.preedit.ifEmpty {frame.raw},p.maxLength)else "";contentDescription=if(showPreedit)frame.preedit.ifEmpty {frame.raw}else "";setTextColor(theme.label.toInt());textSize=p.preeditFont.toFloat();setSingleLine();ellipsize=android.text.TextUtils.TruncateAt.START;typeface=Typeface.DEFAULT}
            val controls=tools(mode,revision)
            header.addView(preedit,LayoutParams(0,-1,1f));header.addView(controls,LayoutParams(-2,-1))
            contentRows.add(ContentRow(header.paddingLeft+header.paddingRight,listOf(preedit,controls)))
            addView(header,LayoutParams(-1,ui.dp(p.rowHeight)))
            if(!candidatesVisible)return
            addView(View(context).apply {setBackgroundColor((theme.muted.toInt() and 0xffffff) or 0x22000000)},LayoutParams(-1,ui.dp(1)))
        }
        val row=LinearLayout(context).apply {gravity=Gravity.CENTER_VERTICAL;setPadding(ui.dp(4),ui.dp(3),ui.dp(4),ui.dp(3))}
        val rowParts=mutableListOf<View>()
        if(previous||next){control("left","上一页","hardware_page:-1",revision,previous).let {row.addView(it,LayoutParams(ui.dp(28),-1));rowParts.add(it)}}
        val scroll=HorizontalScrollView(context).apply {isHorizontalScrollBarEnabled=false;isFillViewport=false}
        val list=LinearLayout(context);var active:View?=null
        val highlights=mutableListOf<(Boolean)->Unit>();var pointerIndex=-1
        fun highlight(index:Int){pointerIndex=index;highlights.forEachIndexed {i,paint->paint(i==if(pointerIndex>=0)pointerIndex else selected)}}
        frame.candidates.take(p.count).forEachIndexed {i,candidate->
            val item=TextView(context).apply {
                tag="hardware_candidate_$i";text="${i+1} ${candidate.text}";textSize=p.font.toFloat();typeface=Typeface.DEFAULT;gravity=Gravity.CENTER;setSingleLine();setPadding(ui.dp(10),0,ui.dp(10),0)
                contentDescription="候选 ${i+1}，${candidate.text}";isClickable=true;isFocusable=true
                val selectionBackground=GradientDrawable().apply {cornerRadius=ui.dp((p.radius-2).coerceAtLeast(0)).toFloat()}
                background=selectionBackground
                var painted:Boolean?=null
                fun paint(chosen:Boolean){
                    if(painted==chosen)return
                    painted=chosen;isSelected=chosen
                    setTextColor(if(chosen)ThemeContrast.readable(0xffffffffL,listOf(theme.accent),4.5).toInt()else theme.label.toInt())
                    selectionBackground.setColor(if(chosen)theme.accent.toInt()else Color.TRANSPARENT)
                }
                highlights.add(::paint);paint(i==selected)
                setOnHoverListener {_,event->highlight(if(event.actionMasked==MotionEvent.ACTION_HOVER_EXIT)-1 else i);false}
                setOnTouchListener {_,event->when(event.actionMasked){MotionEvent.ACTION_DOWN->{ui.onCandidateInteraction();highlight(i)};MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->highlight(-1)};false}
                setOnClickListener {if(binding==revision){ui.feedback.tap(this,"candidate");ui.action("candidate:${frame.candidateVersion}:${candidate.index}")}}
            }
            list.addView(item,LayoutParams(-2,-1));if(i==selected)active=item
        }
        if(aiText.isNotBlank())list.addView(TextView(context).apply {
            text=aiText;textSize=p.font.toFloat();setTextColor(theme.accent.toInt());gravity=Gravity.CENTER;setSingleLine();setPadding(ui.dp(10),0,ui.dp(10),0)
            setCompoundDrawables(LucideIcons.drawable(context,"ai",theme.accent.toInt(),ui.dp(16)),null,null,null);compoundDrawablePadding=ui.dp(4);contentDescription="AI 建议：$aiText"
            setOnClickListener {if(binding==revision)chooseAi()}
        },LayoutParams(-2,-1))
        scroll.addView(list,FrameLayout.LayoutParams(-2,-1));row.addView(scroll,LayoutParams(0,-1,1f));rowParts.add(list)
        if(previous||next)control("right","下一页","hardware_page:1",revision,next).let {row.addView(it,LayoutParams(ui.dp(28),-1));rowParts.add(it)}
        if(!p.card&&!showPreedit)tools(mode,revision).let {row.addView(it,LayoutParams(-2,-1));rowParts.add(it)}
        contentRows.add(ContentRow(row.paddingLeft+row.paddingRight,rowParts))
        addView(row,LayoutParams(-1,ui.dp(p.rowHeight)))
        active?.let {item->scroll.post {if(binding==revision)scroll.smoothScrollTo((item.left-(scroll.width-item.width)/2).coerceAtLeast(0),0)}}
    }
    private fun tools(mode:InputMode,revision:Long,compact:Boolean=false)=LinearLayout(context).apply {
        gravity=Gravity.CENTER_VERTICAL
        addView(View(context).apply {setBackgroundColor((ui.theme.muted.toInt() and 0xffffff) or 0x33000000)},LayoutParams(ui.dp(1),ui.dp(20)).apply {setMargins(ui.dp(4),0,ui.dp(4),0)})
        addView(TextView(context).apply {text=if(mode==InputMode.EN26)"英"else"中";textSize=13.6f;gravity=Gravity.CENTER;setTextColor(ui.theme.muted.toInt());contentDescription="切换中英文；长按打开屏幕键盘";setOnClickListener {if(binding==revision)ui.action("hardware_language")};setOnLongClickListener {if(binding==revision)ui.action("hardware_screen");true}},LayoutParams(ui.dp(32),-1))
        if(mode==InputMode.EN26)addView(TextView(context).apply {
            tag="hardware_word";val enabled=ui.prefs.flag("hardwareEnglishWordMode")
            text=if(enabled)"单词"else"直输";textSize=13f;gravity=Gravity.CENTER;isSelected=enabled
            setTextColor(if(enabled)ui.theme.accent.toInt()else ui.theme.muted.toInt())
            background=GradientDrawable().apply {cornerRadius=ui.dp(4).toFloat();setColor(if(enabled)ThemeContrast.mix(ui.theme.candidate,ui.theme.accent,.16f).toInt()else Color.TRANSPARENT)}
            contentDescription=if(enabled)"外设英文单词模式，已开启"else"外设英文单词模式，已关闭"
            setOnClickListener {if(binding==revision)ui.action("hardware_word")}
        },LayoutParams(ui.dp(46),-1).apply {setMargins(0,ui.dp(4),0,ui.dp(4))})
        if(!compact){
        addView(control("voice","离线语音","hardware_tool:voice",revision,ui.featureAvailability("voice")),LayoutParams(ui.dp(32),-1))
        addView(TextView(context).apply {text="符";textSize=16f;gravity=Gravity.CENTER;setTextColor(ui.theme.muted.toInt());contentDescription="符号";setOnClickListener {if(binding==revision)ui.action("hardware_tool:symbols")}},LayoutParams(ui.dp(32),-1))
        addView(control("emoji","表情","hardware_tool:emoji",revision),LayoutParams(ui.dp(32),-1))
        }
        addView(control("layout","屏幕键盘","hardware_screen",revision),LayoutParams(ui.dp(32),-1))
    }
    private fun control(icon:String,label:String,action:String,revision:Long,enabled:Boolean=true)=ImageButton(context).apply {
        if(action=="hardware_tool:voice")tag="voice"
        setImageDrawable(LucideIcons.drawable(context,icon,ui.theme.muted.toInt(),ui.dp(19)));scaleType=ImageView.ScaleType.CENTER;setBackgroundColor(Color.TRANSPARENT);setPadding(0,0,0,0);contentDescription=label;isEnabled=enabled;alpha=if(enabled)1f else .3f
        setOnClickListener {if(binding==revision)ui.action(action)}
    }
}
