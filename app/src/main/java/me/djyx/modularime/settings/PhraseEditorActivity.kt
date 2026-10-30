package me.djyx.modularime.settings

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.InputType
import android.view.WindowManager
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import me.djyx.modularime.data.PhraseStore
import java.util.concurrent.Executors

/** A separate input target avoids an editor embedded in its own IME window. */
class PhraseEditorActivity:ComponentActivity(){
    private val io=Executors.newSingleThreadExecutor()
    private var saving=false
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val store=PhraseStore(this);val original=intent.getStringExtra("original").orEmpty()
        val d=resources.displayMetrics.density
        val box=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding((20*d).toInt(),(40*d).toInt(),(20*d).toInt(),(20*d).toInt())}
        box.addView(TextView(this).apply {text=if(original.isEmpty())"添加常用语"else"编辑常用语";textSize=24f})
        box.addView(TextView(this).apply {text="保存在本机，每条最多10000字；换行仍属于同一条";textSize=14f})
        val input=me.djyx.modularime.ui.OwnEditorEditText(this).apply {id=android.R.id.edit;setText(original);hint="输入常用文字，可换行";minLines=4;gravity=android.view.Gravity.TOP;inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE;imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION}
        box.addView(input,LinearLayout.LayoutParams(-1,0,1f))
        val count=TextView(this).apply {textSize=13f};box.addView(count)
        val row=LinearLayout(this);box.addView(row)
        fun save(delete:Boolean=false){
            if(saving)return
            val value=input.text.toString()
            if(!delete)try{PhraseStore.validate(listOf(value))}catch(error:IllegalArgumentException){input.error=error.message;return}
            saving=true;input.isEnabled=false;for(i in 0 until row.childCount)row.getChildAt(i).isEnabled=false
            io.execute {
                val result=runCatching {if(delete)store.remove(original)else if(original.isEmpty())store.add(value)else store.update(original,value)}
                runOnUiThread {if(!isDestroyed&&!isFinishing){
                    saving=false
                    if(result.isSuccess)finish()else {input.isEnabled=true;for(i in 0 until row.childCount)row.getChildAt(i).isEnabled=true;Toast.makeText(this,"保存失败，请返回刷新或稍后重试；原文仍保留在编辑框",Toast.LENGTH_LONG).show()}
                }}
            }
        }
        fun cancel(){if(saving)return;if(input.text.toString()==original)finish()else android.app.AlertDialog.Builder(this).setMessage("放弃尚未保存的常用语？").setPositiveButton("放弃"){_,_->finish()}.setNegativeButton("继续编辑",null).show()}
        row.addView(Button(this).apply {text="取消";setOnClickListener {cancel()}},LinearLayout.LayoutParams(0,-2,1f))
        if(original.isNotEmpty())row.addView(Button(this).apply {text="删除";setOnClickListener {save(true)}},LinearLayout.LayoutParams(0,-2,1f))
        val saveButton=Button(this).apply {text="保存";setOnClickListener {save()}};row.addView(saveButton,LinearLayout.LayoutParams(0,-2,1f))
        fun changed(){val value=input.text.toString();val length=value.codePointCount(0,value.length);count.text="$length / 10000";saveButton.isEnabled=!saving&&value.isNotBlank()&&length<=PhraseStore.MAX_CODE_POINTS;input.error=if(length>PhraseStore.MAX_CODE_POINTS)"超过10000字，请缩短后保存；不会自动截断"else null}
        input.addTextChangedListener(object:TextWatcher{override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){};override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){changed()};override fun afterTextChanged(s:Editable?){}});changed()
        setContentView(box);input.requestFocus()
        if(android.os.Build.VERSION.SDK_INT>=30)box.setOnApplyWindowInsetsListener {view,insets->
            val bars=insets.getInsets(android.view.WindowInsets.Type.systemBars())
            val ime=insets.getInsets(android.view.WindowInsets.Type.ime())
            view.setPadding((20*d).toInt(),bars.top+(12*d).toInt(),(20*d).toInt(),maxOf(bars.bottom,ime.bottom)+(12*d).toInt());insets
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true){override fun handleOnBackPressed(){cancel()}})
    }
    override fun onDestroy(){io.shutdown();super.onDestroy()}
}
