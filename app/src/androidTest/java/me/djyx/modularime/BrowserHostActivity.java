package me.djyx.modularime;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Test APK only: real Chromium editor/IME protocol, fixed local HTML, no network. */
public class BrowserHostActivity extends Activity {
    private WebView browser;
    private boolean restarted;
    private TextView status;
    public final class FixtureBridge {
        @JavascriptInterface public void restartAfterPrefix() {
            runOnUiThread(()->{
                if(restarted||isFinishing())return;
                restarted=true;
                getSystemService(InputMethodManager.class).restartInput(browser);
                status.setText("已请求浏览器输入重连");
            });
        }
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        status=new TextView(this);status.setText("本地浏览器协议验收");root.addView(status);
        browser=new WebView(this);browser.setId(getIntent().getIntExtra("fixtureFieldId",android.R.id.input));browser.setLayerType(android.view.View.LAYER_TYPE_SOFTWARE,null);
        browser.getSettings().setJavaScriptEnabled(true);browser.getSettings().setBlockNetworkLoads(true);
        browser.getSettings().setAllowFileAccess(false);browser.getSettings().setAllowContentAccess(false);
        browser.addJavascriptInterface(new FixtureBridge(),"NativeFixture");
        browser.setWebViewClient(new WebViewClient(){
            @Override public void onPageFinished(WebView view,String url){
                view.requestFocus();view.evaluateJavascript("document.getElementById('field').focus()",null);
                view.post(()->getSystemService(InputMethodManager.class).showSoftInput(view,InputMethodManager.SHOW_IMPLICIT));
            }
        });
        root.addView(browser,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        String kind=getIntent().getStringExtra("editorKind");
        String editor="editable".equals(kind)?"<div id='field' contenteditable='true' role='textbox'>":
            "url".equals(kind)?"<input id='field' type='url' autofocus>":"<textarea id='field' autofocus></textarea>";
        if("editable".equals(kind))editor+="</div>";
        browser.loadDataWithBaseURL("https://fixture.invalid/", "<!doctype html><meta name='viewport' content='width=device-width,initial-scale=1'>"+
            "<style>body{margin:20px}#field{font-size:24px;width:90%;min-height:150px;border:1px solid #777}</style>"+editor+
            "<script>let f=document.getElementById('field');f.addEventListener('input',()=>{if((f.value||f.textContent||'').startsWith('我'))NativeFixture.restartAfterPrefix()})</script>",
            "text/html","UTF-8",null);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }
    @Override protected void onDestroy(){if(browser!=null)browser.destroy();super.onDestroy();}
}
