package me.djyx.modularime.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.StaticLayout
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.UnderlineSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ScrollView
import android.widget.TextView
import me.djyx.modularime.R
import me.djyx.modularime.core.*

/** Edge-attached, content-sized native composition. Only visible controls consume host touches. */
class CompositionOverlay(context:Context,private val action:(String)->Unit):FrameLayout(context) {
    val preedit=object:androidx.appcompat.widget.AppCompatTextView(context){
        private val wave=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {color=0xffffb4ab.toInt();style=android.graphics.Paint.Style.STROKE}
        override fun onDraw(canvas:android.graphics.Canvas){
            super.onDraw(canvas)
            val lines=layout?:return
            val density=resources.displayMetrics.density;wave.strokeWidth=density
            canvas.save();canvas.translate(totalPaddingLeft.toFloat(),extendedPaddingTop.toFloat())
            for(mark in corrections){
                val first=lines.getLineForOffset(mark.start);val last=lines.getLineForOffset(maxOf(mark.start,mark.end-1))
                for(line in first..last){
                    val from=maxOf(mark.start,lines.getLineStart(line));val until=minOf(mark.end,lines.getLineEnd(line))
                    val x1=lines.getPrimaryHorizontal(from);val x2=if(until==lines.getLineEnd(line)&&line<last)lines.getLineRight(line)else lines.getPrimaryHorizontal(until)
                    val base=lines.getLineBaseline(line).toFloat();val top=lines.getLineTop(line)+density
                    val path=android.graphics.Path()
                    when(mark.kind){
                        CorrectionKind.REPLACE->{
                            val bottom=minOf(base+3*density,lines.getLineBottom(line)-2*density);path.moveTo(x1,bottom)
                            var x=x1;var up=true
                            while(x<x2){val next=minOf(x+2*density,x2);path.lineTo(next,bottom+if(up)density else -density);up=!up;x=next}
                        }
                        CorrectionKind.TRANSPOSE->{
                            path.moveTo(x1,top+3*density);path.quadTo((x1+x2)/2,top-2*density,x2,top+3*density)
                            path.moveTo(x2-3*density,top+2*density);path.lineTo(x2,top+3*density);path.lineTo(x2-density,top)
                        }
                        CorrectionKind.MISSING->{path.moveTo(x1-2*density,top);path.lineTo(x1,top+3*density);path.lineTo(x1+2*density,top)}
                        CorrectionKind.EXTRA->{path.moveTo(x1,base+density);path.lineTo(x2,top+3*density)}
                    }
                    canvas.drawPath(path,wave)
                }
            }
            canvas.restore()
        }
    }
    val ai=TextView(context)
    private val left=ScrollView(context)
    private val right=ScrollView(context)
    private val collapse=ImageButton(context)
    private var frame=EngineFrame()
    private var corrections=emptyList<PreeditMapping.Decoration>()
    private var lastRender:List<Any>?=null
    private val sparkleIcon by lazy {context.getDrawable(R.drawable.lucide_sparkles)!!.mutate().apply {setTint(Color.WHITE);setBounds(0,0,dp(12),dp(12))}}
    private var expanded=0
    private var suggestion=""
    private var ready=false
    private var prompt=false
    private var kind="spell"
    private var completion=""
    fun completionText(text:String){if(completion==text)return;completion=text;render()}
    var fullscreenMode=false
    private var captureCollapsed=false
    fun collapseForCapture(value:Boolean){captureCollapsed=value;lastRender=null;if(value){left.visibility=INVISIBLE;right.visibility=INVISIBLE;collapse.visibility=INVISIBLE}else render()}
    private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
    init {
        for(t in listOf(preedit,ai)){t.setTextColor(Color.WHITE);t.gravity=Gravity.CENTER_VERTICAL;t.setPadding(dp(10),0,dp(10),0);t.includeFontPadding=false}
        left.isVerticalScrollBarEnabled=false;right.isVerticalScrollBarEnabled=false
        left.addView(preedit,FrameLayout.LayoutParams(-1,-2));right.addView(ai,FrameLayout.LayoutParams(-1,-2))
        left.setBackgroundColor(0x88808080.toInt());right.setBackgroundColor(0x88808080.toInt())
        preedit.contentDescription="拼音预编辑，点按展开编辑"
        preedit.setOnClickListener {if(frame.preedit.isNotEmpty()&&expanded!=1){expanded=1;render()}}
        ai.setOnClickListener {if(prompt){expanded=if(expanded==2)0 else 2;render()}else if(ready)action(if(kind=="inline")"accept_phrase"else"accept_spelling")}
        ai.setOnLongClickListener {if(prompt){expanded=2;render()}else if(suggestion.isNotEmpty())action("ai_settings:$kind");true}
        collapse.setImageResource(R.drawable.lucide_circle_minus);collapse.setColorFilter(Color.WHITE);collapse.setBackgroundColor(Color.TRANSPARENT)
        collapse.contentDescription="收起拼写或联想详情";collapse.setOnClickListener {expanded=0;render()}
        reset()
    }
    fun reset(){fullscreenMode=false;expanded=0;lastRender=null;removeAllViews();addView(left);addView(right);addView(collapse);render()}
    fun frame(value:EngineFrame){
        val same=frame.raw==value.raw&&frame.preedit==value.preedit&&frame.caret==value.caret&&frame.rawCaret==value.rawCaret&&
            frame.selectionStart==value.selectionStart&&frame.selectionEnd==value.selectionEnd&&frame.candidates.firstOrNull()==value.candidates.firstOrNull()&&
            frame.nativeCorrectionMetadata==value.nativeCorrectionMetadata&&frame.pendingCorrections==value.pendingCorrections
        frame=value
        if(same)return
        corrections=PreeditMapping.decorations(value)
        if(value.preedit.isEmpty() && expanded==1)expanded=0;render()
    }
    fun aiText(text:String,done:Boolean,kind:String="spell"){this.kind=kind;prompt=false;suggestion=text;ready=done&&text.isNotEmpty();if(text.isEmpty()&&expanded==2)expanded=0;render()}
    fun promptText(text:String){suggestion=text;ready=false;prompt=true;render()}
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);if(!fullscreenMode)render()}
    fun touchRects():List<Rect> = if(captureCollapsed)emptyList()else listOf(left,right,collapse).filter {
        it.visibility==VISIBLE && (it!==right || ready || prompt) && (it!==left || frame.preedit.isNotEmpty())
    }.map {Rect(it.left,it.top,it.right,it.bottom)}
    private fun render(){
        if(fullscreenMode||captureCollapsed)return
        val w=if(width>0)width else resources.displayMetrics.widthPixels
        val renderKey=listOf(w,expanded,frame.raw,frame.preedit,frame.selectionStart,frame.selectionEnd,frame.caret,frame.rawCaret,corrections,completion,suggestion,ready,prompt,kind)
        if(lastRender==renderKey)return
        lastRender=renderKey
        val preview=frame.preedit.isEmpty()&&completion.isNotEmpty()
        left.visibility=if((frame.preedit.isNotEmpty()||preview)&&expanded!=2)VISIBLE else INVISIBLE
        right.visibility=if(suggestion.isNotEmpty()&&expanded!=1)VISIBLE else INVISIBLE
        preedit.visibility=left.visibility;ai.visibility=right.visibility;ai.isEnabled=ready||prompt
        preedit.textSize=if(expanded==1)27f else 18f;ai.textSize=if(expanded==2)25f else 16f
        preedit.maxLines=if(expanded==1)Int.MAX_VALUE else 1;preedit.ellipsize=if(expanded==1)null else TextUtils.TruncateAt.START
        ai.maxLines=if(expanded==2)Int.MAX_VALUE else 2;ai.ellipsize=if(expanded==2)null else TextUtils.TruncateAt.END
        preedit.minHeight=dp(if(expanded==1)52 else 32);ai.minHeight=dp(36)
        val styled=SpannableString(frame.preedit)
        val start=frame.selectionStart.coerceIn(0,styled.length)
        val selectionEnd=frame.selectionEnd.coerceIn(start,styled.length)
        // Rime can retain a segment past the edit caret; only its active prefix is highlighted.
        val end=if(frame.caret>start)minOf(selectionEnd,frame.caret)else selectionEnd
        if(start>0)styled.setSpan(UnderlineSpan(),0,start,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if(end>start)styled.setSpan(ForegroundColorSpan(0xffffd78a.toInt()),start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if(expanded==1)for((range,caret) in PreeditMapping.syllables(frame))styled.setSpan(object:ClickableSpan(){
            override fun onClick(widget:View){action("preedit_caret:$caret")}
            override fun updateDrawState(ds:android.text.TextPaint){ds.isUnderlineText=false}
        },range.first,range.last+1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        preedit.movementMethod=if(expanded==1)LinkMovementMethod.getInstance()else null;preedit.text=styled
        if(preview){preedit.text="预览 · $completion";preedit.ellipsize=TextUtils.TruncateAt.END}
        preedit.setTextColor(if(preview)0xffdce0e8.toInt()else Color.WHITE)
        preedit.contentDescription=if(preview)"AI补全预览，尚未输入；点键盘铅笔采用"else"拼音预编辑，点按展开编辑"
        val sparkle=if(prompt || suggestion.isEmpty())null else sparkleIcon
        ai.setCompoundDrawables(sparkle,null,null,null);ai.compoundDrawablePadding=dp(4)
        ai.text=suggestion;ai.contentDescription=if(prompt)"写作指令，点按展开查看"else if(ready)"采用 AI 建议，长按设置"else"AI 正在生成"
        val detail=if(expanded==1)preedit else ai
        val height=if(expanded==0)dp(40)else (StaticLayout.Builder.obtain(detail.text,0,detail.text.length,detail.paint,(w-dp(46)).coerceAtLeast(1)).setIncludePad(false).build().height+dp(16)).coerceIn(dp(52),dp(150))
        layoutParams?.let {if(it.height!=height){it.height=height;layoutParams=it}}
        val rightWidth=if(right.visibility!=VISIBLE)0 else if(expanded==2)w else (ai.paint.measureText(suggestion)+dp(if(sparkle==null)20 else 36)).toInt().coerceIn(dp(52),w/2)
        val leftMax=if(rightWidth>0)w-rightWidth-dp(8) else w
        val leftWidth=if(expanded==1)w else (preedit.paint.measureText(preedit.text.toString())+dp(20)).toInt().coerceIn(dp(36),leftMax.coerceAtLeast(dp(36)))
        size(left,leftWidth,if(expanded==1)height else dp(32),Gravity.LEFT or Gravity.BOTTOM)
        size(right,rightWidth.coerceAtLeast(1),if(expanded==2)height else dp(40),Gravity.RIGHT or Gravity.BOTTOM)
        collapse.visibility=if(expanded==0)GONE else VISIBLE
        size(collapse,dp(32),dp(32),Gravity.RIGHT or Gravity.TOP)
        preedit.setPadding(dp(10),0,dp(if(expanded==1)36 else 10),0);ai.setPadding(dp(10),0,dp(if(expanded==2)36 else 10),0)
    }
    private fun size(view:View,width:Int,height:Int,gravity:Int){
        val old=view.layoutParams as? LayoutParams
        if(old==null||old.width!=width||old.height!=height||old.gravity!=gravity)view.layoutParams=LayoutParams(width,height,gravity)
    }
}
