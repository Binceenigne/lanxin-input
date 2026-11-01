package me.djyx.modularime.ui

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar

/** Teaching-only caption for full-screen ink / panels that cover the App window. */
class NativeDemoStepCaption(private val root:KeyboardRoot):LinearLayout(root.context) {
    var stepNumber=0;private set
    var stepPhase="";private set
    private val heading=root.label("",11f)
    private val message=root.label("",13f)
    private val progress=ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal).apply {
        max=1000;progressTintList=android.content.res.ColorStateList.valueOf(root.theme.accent.toInt())
        progressBackgroundTintList=android.content.res.ColorStateList.valueOf(root.theme.border.toInt())
    }
    private var count="";private var phase="";private var started=0L;private var duration=0L
    private val tick=object:Runnable {override fun run(){
        if(!isShown)return
        val elapsed=(System.currentTimeMillis()-started).coerceAtLeast(0)
        progress.isIndeterminate=duration<=0
        if(duration>0)progress.progress=(elapsed*1000/duration).coerceIn(0,1000).toInt()
        val seconds=((duration-elapsed).coerceAtLeast(0)+999)/1000
        val state=if(phase=="observe")"观察 · ${seconds}秒"else"自动操作中"
        val title="$count · $state · 点按停止"
        if(heading.text.toString()!=title)heading.text=title
        if(duration>elapsed||duration<=0)postOnAnimation(this)
    }}
    init {
        tag="demo_step_caption";orientation=VERTICAL;setPadding(root.dp(12),root.dp(9),root.dp(12),root.dp(9))
        background=GradientDrawable().apply {setColor(root.theme.canvas.toInt());setStroke(root.dp(1),root.theme.accent.toInt());cornerRadius=root.dp(6).toFloat()}
        elevation=root.dp(5).toFloat();heading.setTextColor(root.theme.muted.toInt());message.setTextColor(root.theme.label.toInt())
        addView(heading,LayoutParams(-1,-2));addView(message,LayoutParams(-1,-2).apply {topMargin=root.dp(5)})
        addView(progress,LayoutParams(-1,root.dp(3)).apply {topMargin=root.dp(7)})
        visibility=GONE
    }
    fun bind(text:String,index:Int,total:Int,phase:String,started:Long,duration:Long){
        stepNumber=index;stepPhase=phase
        message.text=text;contentDescription=text;count="步骤 $index / $total";this.phase=phase;this.started=started;this.duration=duration
        removeCallbacks(tick);tick.run()
    }
    override fun onVisibilityChanged(changedView:View,visibility:Int){super.onVisibilityChanged(changedView,visibility);if(visibility==VISIBLE)post(tick)else removeCallbacks(tick)}
    override fun onAttachedToWindow(){super.onAttachedToWindow();post(tick)}
    override fun onDetachedFromWindow(){removeCallbacks(tick);super.onDetachedFromWindow()}
}
