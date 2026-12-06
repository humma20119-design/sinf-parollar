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
        String js = Autofill.SCRIPT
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

}
