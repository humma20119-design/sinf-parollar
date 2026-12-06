package uz.sinf.parollar;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * Ilovaning o'z brauzeri. Har safar toza xotira bilan ochiladi:
 * cookie, localStorage va kesh tozalanadi, shuning uchun akkauntlar
 * bir-birini eslab qolmaydi. Login va parol avtomatik kiritiladi.
 */
public class BrowserActivity extends Activity {

    private static final int MAX_AUTO_SUBMITS = 2;

    private WebView web;
    private ProgressBar progress;
    private String login, pass;
    private int submits = 0;
    private boolean passDone = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String url = getIntent().getStringExtra("url");
        String name = getIntent().getStringExtra("name");
        login = getIntent().getStringExtra("login");
        pass = getIntent().getStringExtra("pass");

        wipeSession();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.parseColor("#1F4D3A"));
        int pad = dp(8);
        bar.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(name);
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setPadding(dp(8), 0, dp(8), 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button fill = new Button(this);
        fill.setText("To'ldirish");
        fill.setOnClickListener(v -> { submits = 0; injectAutofill(true); });
        bar.addView(fill);

        Button close = new Button(this);
        close.setText("Yopish");
        close.setOnClickListener(v -> finish());
        bar.addView(close);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSaveFormData(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.addJavascriptInterface(new Bridge(), "SinfBridge");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String u) {
                progress.setVisibility(View.GONE);
                if (!passDone) injectAutofill(false);
            }
        });
        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int p) {
                progress.setVisibility(p < 100 ? View.VISIBLE : View.GONE);
                progress.setProgress(p);
            }
        });

        root.addView(bar);
        root.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)));
        root.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        web.loadUrl(url);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** Oldingi akkauntdan qolgan hamma narsani o'chiradi. */
    private void wipeSession() {
        CookieManager cm = CookieManager.getInstance();
        cm.removeAllCookies(null);
        cm.removeSessionCookies(null);
        cm.flush();
        WebStorage.getInstance().deleteAllData();
        if (web != null) {
            web.clearCache(true);
            web.clearHistory();
            web.clearFormData();
        }
    }

    private void injectAutofill(boolean manual) {
        if (login == null || pass == null) return;
        boolean allowSubmit = submits < MAX_AUTO_SUBMITS;
        String js = AUTOFILL
                .replace("__LOGIN__", JSONObject.quote(login))
                .replace("__PASS__", JSONObject.quote(pass))
                .replace("__SUBMIT__", allowSubmit ? "true" : "false")
                .replace("__MANUAL__", manual ? "true" : "false");
        web.evaluateJavascript(js, null);
    }

    private class Bridge {
        @JavascriptInterface
        public void submitted() {
            runOnUiThread(() -> submits++);
        }

        @JavascriptInterface
        public void passFilled() {
            runOnUiThread(() -> passDone = true);
        }
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        wipeSession();
        web.destroy();
        super.onDestroy();
    }

    /** Sahifadagi login/parol maydonlarini topib to'ldiradigan skript. */
    private static final String AUTOFILL = "(function(){\n" +
            "var LOGIN=__LOGIN__,PASS=__PASS__,SUBMIT=__SUBMIT__,MANUAL=__MANUAL__;\n" +
            "if(window.__sinfTimer)clearInterval(window.__sinfTimer);\n" +
            "if(MANUAL){window.__sinfPassDone=false;window.__sinfUserDone=false;}\n" +
            "function vis(e){if(!e||e.disabled||e.readOnly)return false;var r=e.getBoundingClientRect();var st=getComputedStyle(e);return r.width>0&&r.height>0&&st.visibility!=='hidden'&&st.display!=='none';}\n" +
            "function setV(e,v){e.focus();var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');d.set.call(e,v);\n" +
            " e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));e.dispatchEvent(new KeyboardEvent('keyup',{bubbles:true}));e.blur();}\n" +
            "function inputs(){return Array.prototype.slice.call(document.querySelectorAll('input')).filter(vis);}\n" +
            "function userField(all,pw,strict){var t=/^(text|email|tel|number|)$/i;var cand=all.filter(function(e){return t.test(e.type||'');});\n" +
            " if(pw){var before=cand.filter(function(e){return e.compareDocumentPosition(pw)&Node.DOCUMENT_POSITION_FOLLOWING;});if(before.length)return before[before.length-1];}\n" +
            " var re=/login|user|email|mail|phone|tel|identifier|username|account/i;\n" +
            " for(var i=0;i<cand.length;i++){var e=cand[i];if(re.test((e.name||'')+' '+(e.id||'')+' '+(e.autocomplete||'')+' '+(e.placeholder||'')))return e;}\n" +
            " return (!strict&&cand.length===1)?cand[0]:null;}\n" +
            "function press(field){var f=field.form;var btn=null;\n" +
            " var scope=f||document;var list=scope.querySelectorAll('button,input[type=submit],[role=button]');\n" +
            " for(var i=0;i<list.length;i++){var b=list[i];if(!vis(b))continue;var tx=(b.innerText||b.value||'').toLowerCase();\n" +
            "  if(b.type==='submit'||/kirish|войти|вход|log ?in|sign ?in|next|keyingi|далее|davom|submit|ok/.test(tx)){btn=b;break;}}\n" +
            " try{SinfBridge.submitted();}catch(e){}\n" +
            " if(btn){btn.click();return;}\n" +
            " if(f){if(f.requestSubmit)f.requestSubmit();else f.submit();return;}\n" +
            " field.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true}));}\n" +
            "function tick(){var all=inputs();var pw=all.filter(function(e){return e.type==='password';})[0];\n" +
            " if(pw&&!window.__sinfPassDone){var u=userField(all,pw,false);if(u&&!u.value)setV(u,LOGIN);else if(u&&u.value!==LOGIN&&MANUAL)setV(u,LOGIN);\n" +
            "  setV(pw,PASS);window.__sinfPassDone=true;try{SinfBridge.passFilled();}catch(e){}clearInterval(window.__sinfTimer);\n" +
            "  if(SUBMIT)setTimeout(function(){press(pw);},400);return;}\n" +
            " if(!pw&&!window.__sinfUserDone){var u2=userField(all,null,true);if(u2){setV(u2,LOGIN);window.__sinfUserDone=true;\n" +
            "  if(SUBMIT)setTimeout(function(){press(u2);},400);}}}\n" +
            "var n=0;window.__sinfTimer=setInterval(function(){n++;tick();if(n>30)clearInterval(window.__sinfTimer);},500);tick();\n" +
            "})();";
}
