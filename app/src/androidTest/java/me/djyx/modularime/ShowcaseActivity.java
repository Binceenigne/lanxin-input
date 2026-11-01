package me.djyx.modularime;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Recording stage in the test APK only. Fixed fictional chat; all typing uses the real IME.
 * No recognizer, model output, candidate rendering, or network transport is implemented here. */
public final class ShowcaseActivity extends Activity {
    private static final int INK=0xff24384e, MUTED=0xff7b8796, BLUE=0xff31558c;
    private float density;
    private LinearLayout conversation;
    private ScrollView history;
    private int dp(float value){return Math.round(value*density);}
    private GradientDrawable surface(int color,float radius,int border){
        GradientDrawable drawable=new GradientDrawable();drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));if(border!=0)drawable.setStroke(dp(1),border);return drawable;
    }
    private TextView text(String value,float size,int color){
        TextView view=new TextView(this);view.setText(value);view.setTextSize(size);view.setTextColor(color);
        view.setIncludeFontPadding(false);return view;
    }
    private void message(String content,boolean outgoing){
        LinearLayout row=new LinearLayout(this);row.setGravity(outgoing?Gravity.END:Gravity.START);
        TextView bubble=text(content,17,INK);bubble.setLineSpacing(dp(4),1);
        bubble.setMaxWidth(dp(320));bubble.setPadding(dp(17),dp(14),dp(17),dp(14));
        bubble.setBackground(surface(outgoing?0xffe0eaf8:Color.WHITE,18,outgoing?0:0xffe2e7ed));
        row.addView(bubble,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams placement=new LinearLayout.LayoutParams(-1,-2);placement.topMargin=dp(12);
        conversation.addView(row,placement);history.post(()->history.fullScroll(View.FOCUS_DOWN));
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);density=getResources().getDisplayMetrics().density;
        boolean writing="writing".equals(getIntent().getStringExtra("scene"));
        getWindow().setStatusBarColor(0xfff3f6fa);getWindow().setNavigationBarColor(0xfff3f6fa);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if(android.os.Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        FrameLayout stage=new FrameLayout(this);stage.setBackgroundColor(0xfff3f6fa);
        LinearLayout column=new LinearLayout(this);column.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams columnParams=new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER_HORIZONTAL);
        stage.addView(column,columnParams);
        stage.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or,ob)->{
            int width=Math.min(r-l,dp(760));
            if(column.getLayoutParams().width!=width){FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)column.getLayoutParams();p.width=width;column.setLayoutParams(p);}
        });
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(22),dp(18),dp(22),dp(18));
        ImageView logo=new ImageView(this);
        try{logo.setImageDrawable(getPackageManager().getApplicationIcon("me.djyx.modularime"));}catch(Exception ignored){}
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(logo,new LinearLayout.LayoutParams(dp(38),dp(38)));
        LinearLayout labels=new LinearLayout(this);labels.setOrientation(LinearLayout.VERTICAL);labels.setPadding(dp(12),0,0,0);
        TextView title=text(writing?"随手记":"周五小聚",21,INK);title.setTypeface(null,Typeface.BOLD);labels.addView(title);
        TextView subtitle=text(writing?"把想法，慢慢写下来":"小林 · 和朋友聊聊天",12,MUTED);
        LinearLayout.LayoutParams subParams=new LinearLayout.LayoutParams(-2,-2);subParams.topMargin=dp(6);labels.addView(subtitle,subParams);
        header.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        TextView badge=text(writing?"草稿":"日常",11,BLUE);badge.setPadding(dp(10),dp(6),dp(10),dp(6));badge.setBackground(surface(0xffe5edf8,10,0));header.addView(badge);
        column.addView(header);
        View divider=new View(this);divider.setBackgroundColor(0xffe1e7ef);column.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));
        history=new ScrollView(this);history.setFillViewport(false);history.setClipToPadding(false);history.setVerticalScrollBarEnabled(false);
        conversation=new LinearLayout(this);conversation.setOrientation(LinearLayout.VERTICAL);conversation.setPadding(dp(22),dp(24),dp(22),dp(20));history.addView(conversation);
        column.addView(history,new LinearLayout.LayoutParams(-1,0,1));
        TextView stamp=text(writing?"灵感，随时可以开始":"今天 · 14:30",11,MUTED);stamp.setGravity(Gravity.CENTER);conversation.addView(stamp);
        if(!writing)message("周五下午有空吗？想约你喝杯咖啡，聊聊最近的项目。",false);
        LinearLayout composer=new LinearLayout(this);composer.setGravity(Gravity.BOTTOM);composer.setPadding(dp(14),dp(10),dp(10),dp(10));
        composer.setBackground(surface(Color.WHITE,20,0xffdce4ee));
        EditText editor=new EditText(this);editor.setId(android.R.id.edit);editor.setSingleLine(false);editor.setMinLines(1);editor.setMaxLines(5);
        editor.setTextSize(17);editor.setTextColor(INK);editor.setHintTextColor(0xff929eac);
        editor.setHint(writing?"记录一个想法…":"发消息…");editor.setGravity(Gravity.TOP|Gravity.START);
        editor.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        editor.setImeOptions(EditorInfo.IME_FLAG_NO_ENTER_ACTION|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        editor.setBackgroundColor(Color.TRANSPARENT);editor.setPadding(dp(2),dp(8),dp(8),dp(8));
        composer.addView(editor,new LinearLayout.LayoutParams(0,-2,1));
        TextView send=text(writing?"存":"↑",20,Color.WHITE);send.setGravity(Gravity.CENTER);send.setTypeface(null,Typeface.BOLD);
        send.setContentDescription(writing?"保存笔记":"发送消息");send.setBackground(surface(BLUE,14,0));
        composer.addView(send,new LinearLayout.LayoutParams(dp(42),dp(42)));
        send.setOnClickListener(v->{String value=editor.getText().toString().trim();if(!value.isEmpty()){message(value,true);editor.getText().clear();editor.requestFocus();}});
        LinearLayout.LayoutParams composerParams=new LinearLayout.LayoutParams(-1,-2);composerParams.setMargins(dp(18),dp(4),dp(18),dp(16));column.addView(composer,composerParams);
        setContentView(stage);
        if(android.os.Build.VERSION.SDK_INT>=30){
            stage.setOnApplyWindowInsetsListener((view,insets)->{
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars());
                android.graphics.Insets ime=insets.getInsets(WindowInsets.Type.ime());
                view.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));return insets;
            });
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }else getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        String seed=getIntent().getStringExtra("seed");if(seed!=null){editor.setText(seed);editor.setSelection(editor.length());}
        editor.requestFocus();
    }
}
