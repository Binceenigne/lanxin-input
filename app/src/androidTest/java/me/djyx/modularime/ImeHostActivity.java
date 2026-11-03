package me.djyx.modularime;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Test APK only. Pure Java so the host also runs without an instrumentation classloader. */
public class ImeHostActivity extends Activity {
    private static android.content.ClipData savedClipboard;
    private static boolean clipboardSaved;
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused && getIntent().getBooleanExtra("restoreClipboardFixture",false)){
            getIntent().removeExtra("restoreClipboardFixture");
            if(clipboardSaved){
                android.content.ClipboardManager manager=getSystemService(android.content.ClipboardManager.class);
                if(savedClipboard==null)manager.clearPrimaryClip();else manager.setPrimaryClip(savedClipboard);
                savedClipboard=null;clipboardSaved=false;
            }
        }
        String fixture=getIntent().getStringExtra("clipboardFixture");
        if(focused && fixture!=null){
            getIntent().removeExtra("clipboardFixture");
            if(getIntent().getBooleanExtra("preserveClipboardFixture",false) && !clipboardSaved){
                savedClipboard=getSystemService(android.content.ClipboardManager.class).getPrimaryClip();clipboardSaved=true;
            }
            String[] parts=fixture.split("\\|",-1);
            android.content.ClipData clip=android.content.ClipData.newPlainText("Synthetic test fixture",parts[0]);
            for(int n=1;n<parts.length;n++)clip.addItem(new android.content.ClipData.Item(parts[n]));
            String kind=getIntent().getStringExtra("clipboardKind");
            if("uri".equals(kind))clip=android.content.ClipData.newRawUri("Synthetic link fixture",android.net.Uri.parse(fixture));
            if("html".equals(kind))clip=android.content.ClipData.newHtmlText("Synthetic HTML fixture","",fixture);
            getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
        }
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        float d=getResources().getDisplayMetrics().density;
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding((int)(18*d),(int)(30*d),(int)(18*d),(int)(12*d));
        root.setBackgroundColor(0xfffafbfc);
        TextView title=new TextView(this);
        title.setText("蓝心 · 输入法验收");title.setTextSize(23);title.setTextColor(0xff333940);
        root.addView(title);
        TextView note=new TextView(this);
        note.setText("测试专用输入框 · 不保存文字");note.setTextSize(13);
        note.setPadding(0,(int)(8*d),0,(int)(16*d));root.addView(note);
        EditText editor=new EditText(this);
        editor.setId(android.R.id.edit);
        editor.setHint("在这里测试拼音、原文、Emoji、语音和手写");
        editor.setTextSize(20);editor.setGravity(Gravity.TOP);
        editor.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        if(getIntent().getBooleanExtra("password",false))editor.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if(getIntent().getBooleanExtra("syntheticCorrectionAudit",false)){
            String kind=getIntent().getStringExtra("auditInputKind");
            if("email".equals(kind))editor.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
            if("url".equals(kind))editor.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
            if("number".equals(kind))editor.setInputType(InputType.TYPE_CLASS_NUMBER);
        }
        String seed=getIntent().getStringExtra("seed");
        if(seed!=null){editor.setText(seed);editor.setSelection(editor.length());}
        editor.setImeOptions(EditorInfo.IME_FLAG_NO_ENTER_ACTION|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        if(getIntent().getBooleanExtra("syntheticCorrectionAudit",false)&&"no-learning".equals(getIntent().getStringExtra("auditInputKind")))
            editor.setImeOptions(editor.getImeOptions()|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        editor.setBackgroundColor(0xffeff1f5);
        editor.setPadding((int)(12*d),(int)(12*d),(int)(12*d),(int)(12*d));
        root.addView(editor,new LinearLayout.LayoutParams(-1,0,1));
        Button clear=new Button(this);clear.setText("清空测试文字");
        clear.setOnClickListener(v->{editor.getText().clear();editor.requestFocus();});
        root.addView(clear);
        if(getIntent().getBooleanExtra("sendFixture",false)){
            TextView sent=new TextView(this);sent.setId(android.R.id.text1);sent.setText("尚未发送");root.addView(sent);
            Button send=new Button(this);send.setText("发送测试文字");
            send.setOnClickListener(v->{sent.setText("已发送："+editor.getText().toString());editor.getText().clear();editor.requestFocus();});root.addView(send);
        }
        setContentView(root);
        boolean withoutEditor=getIntent().getBooleanExtra("clipboardWithoutEditor",false);
        if(withoutEditor){root.setFocusableInTouchMode(true);root.requestFocus();}else editor.requestFocus();
        if(android.os.Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((view,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars());
            android.graphics.Insets ime=insets.getInsets(WindowInsets.Type.ime());
            view.setPadding((int)(18*d),bars.top+(int)(18*d),(int)(18*d),Math.max(bars.bottom,ime.bottom)+(int)(12*d));
            return insets;
        });
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|(withoutEditor?WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN:WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE));
    }
}
