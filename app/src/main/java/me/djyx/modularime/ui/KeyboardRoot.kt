package me.djyx.modularime.ui

import android.content.Context
import android.graphics.Color
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import me.djyx.modularime.core.*
import me.djyx.modularime.data.AppPrefs
import java.io.File

/** Three geometry-independent areas: transparent ghosts, fixed candidate/toolbar slot, keyboard. */
class KeyboardRoot(context:Context,val prefs:AppPrefs,val feedback:Feedback,val action:(String)->Unit):LinearLayout(context) {
    val d=resources.displayMetrics.density
    var theme=prefs.theme();private set
    private val ghosts=FrameLayout(context)
    val preedit=TextView(context)
    val ai=TextView(context)
    private val slot=FrameLayout(context)
    private val body=FrameLayout(context)
    private val accessory=LinearLayout(context)
    private var canvas:LinearLayout?=null
    private val imageWorker=java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main=android.os.Handler(android.os.Looper.getMainLooper())
    private var imageTicket=0L
    private var disposed=false
    private var imageStamp=-1L
    private var imageCache:android.graphics.Bitmap?=null
    fun dispose(){disposed=true;imageTicket++;imageWorker.shutdown();imageCache=null;main.removeCallbacksAndMessages(null)}
    var panel="";private set
    var lastFrame=EngineFrame();private set
    private var mode=InputMode.ZH26;private var shift=false;private var enter="完成"
    fun dp(n:Int)=(n*d+.5f).toInt()
    init {
        orientation=VERTICAL;setBackgroundColor(Color.TRANSPARENT)
        ghosts.setBackgroundColor(Color.TRANSPARENT)
        for(t in listOf(preedit,ai)){t.gravity=Gravity.CENTER_VERTICAL;t.textSize=16f;t.setTextColor(Color.WHITE);t.setPadding(dp(8),0,dp(6),0);t.maxLines=1;t.ellipsize=android.text.TextUtils.TruncateAt.END;t.setBackgroundColor(0x66808088)}
        preedit.contentDescription="拼音预编辑";ai.contentDescription="AI 补全";ai.setOnClickListener {action("accept_ai")};ai.setOnLongClickListener {action("dismiss_ai");true}
        ghosts.addView(preedit,FrameLayout.LayoutParams(1,dp(36),Gravity.LEFT or Gravity.BOTTOM))
        ghosts.addView(ai,FrameLayout.LayoutParams(1,dp(36),Gravity.RIGHT or Gravity.BOTTOM))
        addView(ghosts,LayoutParams(-1,dp(40)));addView(slot,LayoutParams(-1,dp(42)));addView(body,LayoutParams(-1,dp(248)));addView(accessory,LayoutParams(-1,dp(36)))
        preedit.visibility=INVISIBLE;ai.visibility=INVISIBLE
        ghosts.addOnLayoutChangeListener {_,l,_,r,_,_,_,_,_->
            val width=r-l
            if(width>0){val left=(width*.25f).toInt();val right=(width*.36f).toInt();if(preedit.layoutParams.width!=left){preedit.layoutParams=(preedit.layoutParams as FrameLayout.LayoutParams).apply {this.width=left;leftMargin=dp(8)}};if(ai.layoutParams.width!=right){ai.layoutParams=(ai.layoutParams as FrameLayout.LayoutParams).apply {this.width=right;rightMargin=dp(8)}}}
        }
        refreshTheme()
    }
    fun refreshTheme(){theme=prefs.theme();slot.setBackgroundColor(theme.candidate.toInt());body.setBackgroundColor(theme.canvas.toInt());accessory.setBackgroundColor(theme.canvas.toInt());renderAccessory()}
    fun renderAccessory(){
        accessory.removeAllViews();accessory.orientation=HORIZONTAL;accessory.gravity=Gravity.CENTER_VERTICAL
        if(prefs.text("bottomMode","system")=="system"){accessory.visibility=GONE;return};accessory.visibility=VISIBLE
        val actions=prefs.actionList("bottomActions",listOf("ime","hide"),6)
        actions.forEachIndexed {i,id ->
            if(actions.size==2 && i==1)accessory.addView(Space(context),LayoutParams(0,1,1f))
            accessory.addView(KeyView(context,KeySpec(Layouts.actions[id].orEmpty(),id,icon=id),theme.copy(label=theme.muted),prefs,feedback,action),LayoutParams(if(actions.size==2)dp(54)else 0,-1,if(actions.size==2)0f else 1f))
        }
    }
    fun keyboard(mode:InputMode,shift:Boolean=false,enter:String="完成") {
        panel="";this.mode=mode;this.shift=shift;this.enter=enter
        body.removeAllViews();val rows=LinearLayout(context).apply {orientation=VERTICAL;isMotionEventSplittingEnabled=true}
        val height=minOf(prefs.number("keyHeight",60).coerceIn(42,78)*4,maxOf(140,(resources.displayMetrics.heightPixels/d).toInt()-160))
        body.layoutParams=LayoutParams(-1,dp(height));body.addView(rows,FrameLayout.LayoutParams(-1,-1));canvas=rows
        val image=File(context.filesDir,"keyboard-background")
        val ticket=++imageTicket
        fun applyImage(bitmap:android.graphics.Bitmap){rows.background=BitmapDrawable(resources,bitmap).apply {alpha=prefs.number("imageOpacity",60).coerceIn(0,100)*255/100;gravity=Gravity.FILL}}
        if(image.isFile && !disposed){
            val stamp=image.lastModified();val cached=imageCache
            if(cached!=null && stamp==imageStamp)applyImage(cached)
            else imageWorker.execute {
                val bitmap=runCatching {BitmapFactory.decodeFile(image.path)}.getOrNull()
                main.post {if(!disposed && ticket==imageTicket && bitmap!=null){imageCache=bitmap;imageStamp=stamp;applyImage(bitmap)}}
            }
        }
        Layouts.rows(mode,shift,enter,Layouts.hints(prefs.text("flickMap"))).forEach {specs->
            val row=LinearLayout(context).apply {orientation=HORIZONTAL;isMotionEventSplittingEnabled=true}
            specs.forEach {row.addView(KeyView(context,it,theme,prefs,feedback,action),LayoutParams(0,-1,it.weight))}
            rows.addView(row,LayoutParams(-1,0,1f))
        };frame(lastFrame)
    }
    fun frame(value:EngineFrame) {
        lastFrame=value;preedit.text=value.preedit;preedit.visibility=if(value.preedit.isBlank())INVISIBLE else VISIBLE
        if(panel.isNotEmpty())return
        slot.removeAllViews()
        if(value.candidates.isEmpty())toolbar()
        else candidates(value.candidates,value.hasNext)
    }
    fun candidateOnly(items:List<String>,choose:(String)->Unit) {
        slot.removeAllViews();val row=LinearLayout(context).apply {orientation=HORIZONTAL}
        val scroll=HorizontalScrollView(context).apply {isHorizontalScrollBarEnabled=false;addView(row)}
        items.forEach {word->row.addView(label(word,21f).apply {setPadding(dp(14),0,dp(14),0);setOnClickListener {choose(word)}},LayoutParams(-2,-1))};slot.addView(scroll,FrameLayout.LayoutParams(-1,-1))
    }
    private fun toolbar(){
        val row=LinearLayout(context);val items=prefs.actionList("toolbar",Layouts.defaultToolbar,6).toMutableList()
        if("menu" !in items && "settings" !in items){if(items.size>=6)items.removeAt(items.lastIndex);items.add("menu")}
        items.forEach {id->row.addView(KeyView(context,KeySpec("",id,icon=id),theme,prefs,feedback,action),LayoutParams(0,-1,1f))};slot.addView(row,FrameLayout.LayoutParams(-1,-1))
    }
    private fun candidates(items:List<Candidate>,more:Boolean) {
        val row=LinearLayout(context).apply {orientation=HORIZONTAL}
        val scroll=HorizontalScrollView(context).apply {isHorizontalScrollBarEnabled=false;addView(row)}
        items.forEach {word->row.addView(label(word.text,21f).apply {if(word.index==0)setTextColor(theme.accent.toInt());setPadding(dp(12),0,dp(12),0);contentDescription=word.text+" "+word.comment;setOnClickListener {feedback.tap(this,"candidate");action("candidate:${word.index}")};setOnLongClickListener {Toast.makeText(context,word.comment.ifEmpty {word.text},Toast.LENGTH_SHORT).show();true}},LayoutParams(-2,-1))}
        slot.addView(scroll,FrameLayout.LayoutParams(-1,-1).apply {rightMargin=dp(38)})
        slot.addView(KeyView(context,KeySpec("","candidates",icon="right"),theme,prefs,feedback,action),FrameLayout.LayoutParams(dp(38),-1,Gravity.RIGHT))
    }
    fun aiText(text:String,done:Boolean){ai.text=if(text.isEmpty())"" else "✦ $text"+(if(done)" ↗"else"▏");ai.isEnabled=done;ai.visibility=if(text.isEmpty())INVISIBLE else VISIBLE;ai.contentDescription=if(done)"采用 AI 补全：$text"else"AI 正在生成"}
    fun clearAi(){aiText("",false)}
    fun label(text:String,size:Float=17f)=TextView(context).apply {this.text=text;textSize=size;setTextColor(theme.label.toInt());gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12),0,dp(12),0)}
    fun button(text:String,click:()->Unit)=label(text).apply {gravity=Gravity.CENTER;isClickable=true;isFocusable=true;minHeight=dp(44);setOnClickListener {feedback.tap(this);click()};background=GradientDrawable().apply {setColor((theme.label.toInt() and 0xffffff) or 0x18000000);cornerRadius=dp(8).toFloat()}}
    fun panel(title:String,id:String,heightDp:Int=248):LinearLayout {
        panel=id;slot.removeAllViews();body.removeAllViews();body.layoutParams=LayoutParams(-1,dp(minOf(heightDp.coerceIn(180,540),maxOf(140,(resources.displayMetrics.heightPixels/d).toInt()-130))))
        val bar=LinearLayout(context)
        bar.addView(label(title),LayoutParams(0,-1,1f));bar.addView(KeyView(context,KeySpec("返回","back_panel",icon="enter"),theme,prefs,feedback,action),LayoutParams(dp(52),-1));slot.addView(bar,FrameLayout.LayoutParams(-1,-1))
        val box=LinearLayout(context).apply {orientation=VERTICAL;setPadding(dp(8),dp(4),dp(8),dp(4))};body.addView(box,FrameLayout.LayoutParams(-1,-1))
        if(prefs.flag("animations",true) && android.animation.ValueAnimator.areAnimatorsEnabled()){box.alpha=.6f;box.translationY=dp(6).toFloat();box.animate().alpha(1f).translationY(0f).setDuration(160).start()}
        return box
    }
    fun grid(title:String,id:String,items:List<Pair<String,String>>,columns:Int=4,large:Boolean=false) {
        val box=panel(title,id,if(large)(resources.displayMetrics.heightPixels/d*.57f).toInt().coerceIn(260,540)else prefs.number("keyHeight",60)*4)
        val scroll=ScrollView(context);val grid=LinearLayout(context).apply {orientation=VERTICAL};scroll.addView(grid);box.addView(scroll,LayoutParams(-1,-1))
        items.chunked(columns).forEach {chunk->val row=LinearLayout(context);chunk.forEach {(text,act)->
            val tile=LinearLayout(context).apply {orientation=VERTICAL;gravity=Gravity.CENTER;setPadding(dp(3),dp(4),dp(3),dp(4));isClickable=true;isFocusable=true;contentDescription=text;setOnClickListener {feedback.tap(this);action(act)}}
            if(act in Layouts.actions){tile.addView(KeyView(context,KeySpec("",act,icon=act),theme,prefs,feedback,action),LayoutParams(-1,dp(34)))}
            tile.addView(label(text,if(id=="emoji")27f else 15f).apply {gravity=Gravity.CENTER},LayoutParams(-1,dp(36)))
            row.addView(tile,LayoutParams(0,dp(if(id=="emoji")55 else 82),1f).apply {setMargins(dp(2),dp(2),dp(2),dp(2))})
        };repeat(columns-chunk.size){row.addView(Space(context),LayoutParams(0,dp(60),1f))};grid.addView(row)}
    }
    fun notice(message:String){Toast.makeText(context,message,Toast.LENGTH_SHORT).show()}
}
