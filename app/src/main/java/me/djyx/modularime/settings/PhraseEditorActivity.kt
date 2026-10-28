package me.djyx.modularime.settings

import android.os.Bundle
import android.text.InputFilter
import android.view.WindowManager
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import me.djyx.modularime.data.AppPrefs

/** A separate input target avoids an editor embedded in its own IME window. */
class PhraseEditorActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val prefs=AppPrefs(this);val original=intent.getStringExtra("original").orEmpty()
        val d=resources.displayMetrics.density
        val box=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding((20*d).toInt(),(40*d).toInt(),(20*d).toInt(),(20*d).toInt())}
        box.addView(TextView(this).apply {text=if(original.isEmpty())"添加常用语"else"编辑常用语";textSize=24f})
        box.addView(TextView(this).apply {text="固定保存在本机，最多 500 字";textSize=14f})
        val input=EditText(this).apply {setText(original);hint="输入常用文字";minLines=4;gravity=android.view.Gravity.TOP;filters=arrayOf(InputFilter.LengthFilter(500))}
        box.addView(input,LinearLayout.LayoutParams(-1,0,1f))
        fun save(value:String){val items=prefs.text("phrases").lines().filter {it.isNotBlank()&&it!=original}.toMutableList();if(value.isNotBlank())items.add(value.trim());prefs.put("phrases",items.distinct().take(100).joinToString("\n"));finish()}
        fun cancel(){if(input.text.toString()==original)finish()else android.app.AlertDialog.Builder(this).setMessage("放弃尚未保存的常用语？").setPositiveButton("放弃"){_,_->finish()}.setNegativeButton("继续编辑",null).show()}
        val row=LinearLayout(this);box.addView(row)
        row.addView(Button(this).apply {text="取消";setOnClickListener {cancel()}},LinearLayout.LayoutParams(0,-2,1f))
        if(original.isNotEmpty())row.addView(Button(this).apply {text="删除";setOnClickListener {save("")}},LinearLayout.LayoutParams(0,-2,1f))
        row.addView(Button(this).apply {text="保存";setOnClickListener {save(input.text.toString())}},LinearLayout.LayoutParams(0,-2,1f))
        setContentView(box);input.requestFocus()
        if(android.os.Build.VERSION.SDK_INT>=30)box.setOnApplyWindowInsetsListener {view,insets->
            val bars=insets.getInsets(android.view.WindowInsets.Type.systemBars())
            val ime=insets.getInsets(android.view.WindowInsets.Type.ime())
            view.setPadding((20*d).toInt(),bars.top+(12*d).toInt(),(20*d).toInt(),maxOf(bars.bottom,ime.bottom)+(12*d).toInt());insets
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true){override fun handleOnBackPressed(){cancel()}})
    }
}
