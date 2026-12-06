package uz.sinf.parollar;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.widget.PopupMenu;
import android.widget.Toast;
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
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.json.JSONObject;

/**
 * Ilovaning o'z brauzeri. Har safar toza xotira bilan ochiladi:
 * cookie, localStorage va kesh tozalanadi, shuning uchun akkauntlar
 * bir-birini eslab qolmaydi. Login va parol avtomatik kiritiladi.
 */
public class BrowserActivity extends Activity {

    private static final int MAX_AUTO_SUBMITS = 2;

    private WebView web;
    private SwipeRefreshLayout swipe;
    private volatile boolean innerTop = true;
    private ProgressBar progress;
    private String login, pass;
    private int submits = 0;
    private boolean passDone = false;
    private String startUrl;
    private ValueCallback<Uri[]> fileCallback;
    private static final int REQ_FILE = 21;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.parseColor("#1F4D3A"));
        String url = getIntent().getStringExtra("url");
        startUrl = url;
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

        TextView menu = barButton("⋮");
        menu.setOnClickListener(v -> {
            PopupMenu pm = new PopupMenu(this, v);
            pm.getMenu().add(0, 1, 0, "Login va parolni to'ldirish");
            pm.getMenu().add(0, 2, 1, "Loginni nusxalash");
            pm.getMenu().add(0, 3, 2, "Parolni nusxalash");
            pm.getMenu().add(0, 4, 3, "Sahifani yangilash");
            pm.getMenu().add(0, 5, 4, "Boshidan ochish");
            pm.setOnMenuItemClickListener(item -> {
                switch (item.getItemId()) {
                    case 1: submits = 0; injectAutofill(true); break;
                    case 2: copy(login, "Login nusxalandi"); break;
                    case 3: copy(pass, "Parol nusxalandi"); break;
                    case 4: web.reload(); break;
                    case 5: passDone = false; submits = 0; wipeSession(); web.loadUrl(startUrl); break;
                }
                return true;
            });
            pm.show();
        });
        bar.addView(menu, new LinearLayout.LayoutParams(dp(44), dp(44)));

        TextView close = barButton("✕");
        close.setOnClickListener(v -> finish());
        bar.addView(close, new LinearLayout.LayoutParams(dp(44), dp(44)));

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
                swipe.setRefreshing(false);
                innerTop = true;
                view.evaluateJavascript(TOP_WATCH, null);
                if (!passDone) injectAutofill(false);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int p) {
                progress.setVisibility(p < 100 ? View.VISIBLE : View.GONE);
                progress.setProgress(p);
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        root.addView(bar);
        root.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)));
        // Pastga tortib yangilash
        swipe = new SwipeRefreshLayout(this);
        swipe.setColorSchemeColors(Color.parseColor("#1F4D3A"), Color.parseColor("#C63B26"));
        swipe.setOnChildScrollUpCallback((parent, child) -> !innerTop || web.getScrollY() > 0 || web.canScrollVertically(-1));
        swipe.setOnRefreshListener(() -> web.reload());
        swipe.addView(web, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(swipe, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        web.loadUrl(url);
    }

    private TextView barButton(String text) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(22);
        b.setGravity(Gravity.CENTER);
        b.setClickable(true);
        b.setBackgroundResource(android.R.drawable.list_selector_background);
        return b;
    }

    private void copy(String text, String msg) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("sinf", text));
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            fileCallback = null;
        }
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
        public void setTop(boolean top) {
            innerTop = top;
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

    /** Ichki aylantiriladigan bloklar tepada ekanini kuzatadi (pastga tortib yangilash uchun). */
    private static final String TOP_WATCH = "(function(){if(window.__sinfTop)return;window.__sinfTop=1;" +
            "document.addEventListener('touchstart',function(e){var el=e.target,top=true;" +
            "while(el&&el.nodeType===1&&el!==document.documentElement){if(el.scrollTop>0&&el.scrollHeight>el.clientHeight){top=false;break;}el=el.parentElement;}" +
            "var se=document.scrollingElement;if(se&&se.scrollTop>0)top=false;" +
            "try{SinfBridge.setTop(top);}catch(x){}},{passive:true,capture:true});})();";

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
