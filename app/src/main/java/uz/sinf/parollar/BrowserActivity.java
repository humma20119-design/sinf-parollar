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
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.RenderProcessGoneDetail;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.json.JSONObject;

/**
 * Ilovaning o'z brauzeri. Har bir akkaunt o'z profilida ishlaydi va
 * sessiyasi saqlanib qoladi (KeepAlive uni fonda tirik ushlab turadi).
 * Eski WebView'da avvalgidek har safar toza ochiladi.
 * Login va parol avtomatik kiritiladi.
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
    private String startUrl, name;
    private int errors = 0;
    private boolean restarting = false;
    /** Shu akkaunt uchun alohida, saqlanib qoladigan WebView profili (null — qurilma qo'llamaydi). */
    private String profile;
    private TextView title;
    private boolean ready = false, onceDone = false;
    private long nextAt = 0, lastTouch = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            tick();
            handler.postDelayed(this, 1000);
        }
    };
    private ValueCallback<Uri[]> fileCallback;
    private static final int REQ_FILE = 21;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.parseColor("#1F4D3A"));
        String url = getIntent().getStringExtra("url");
        startUrl = url;
        name = getIntent().getStringExtra("name");
        login = getIntent().getStringExtra("login");
        pass = getIntent().getStringExtra("pass");

        profile = Web.profileFor(url, login);
        if (profile == null) wipeSession();   // eski WebView: avvalgidek har safar toza

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.parseColor("#1F4D3A"));
        int pad = dp(8);
        bar.setPadding(pad, pad, pad, pad);

        title = new TextView(this);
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
            pm.getMenu().add(0, 5, 4, "Chiqib, qaytadan kirish");
            pm.getMenu().add(0, 6, 6, "Sessiya holati");
            AutoRefresh.addSubMenu(this, pm.getMenu(), 5);
            pm.setOnMenuItemClickListener(item -> {
                if (AutoRefresh.handle(this, item.getItemId())) {
                    if (item.getItemId() >= 900) {
                        if (ready) schedule();
                        Toast.makeText(this, AutoRefresh.label(this), Toast.LENGTH_SHORT).show();
                    }
                    return true;
                }
                switch (item.getItemId()) {
                    case 1: submits = 0; injectAutofill(true); break;
                    case 2: copy(login, "Login nusxalandi"); break;
                    case 3: copy(pass, "Parol nusxalandi"); break;
                    case 4: web.reload(); break;
                    case 6: new android.app.AlertDialog.Builder(this).setTitle(name)
                            .setMessage(Web.sessionInfo(this, profile, profile == null ? null : cookieManager(), startUrl))
                            .setPositiveButton("Yopish", null).show(); break;
                    case 5: passDone = false; submits = 0; ready = false; onceDone = false; nextAt = 0; updateTitle(); wipeSession(); web.loadUrl(startUrl); break;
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
        if (profile != null) {
            try { androidx.webkit.WebViewCompat.setProfile(web, profile); } catch (Exception e) { profile = null; wipeSession(); }
        }
        Web.tune(web);
        final CookieManager cookies = cookieManager();
        web.setDownloadListener((dUrl, ua, cd, mime, len) ->
                Web.download(this, cookies, dUrl, ua, cd, mime));
        cookies.setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.addJavascriptInterface(new Bridge(), "SinfBridge");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return Web.handleScheme(BrowserActivity.this, req.getUrl());
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (!req.isForMainFrame()) return;
                String failing = req.getUrl().toString();
                if (Web.isInternal(failing)) return;
                errors++;
                Web.showError(view, failing, String.valueOf(err.getDescription()), errors);
                if (errors <= Web.MAX_RETRIES) {
                    handler.postDelayed(() -> {
                        if (!isFinishing()) view.loadUrl(failing);
                    }, 2500L * errors);
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                // Sahifa jarayoni qulasa, ilova yopilmasin — oynani qayta ochamiz
                Toast.makeText(BrowserActivity.this, "Sahifa qayta ochilmoqda…", Toast.LENGTH_SHORT).show();
                if (swipe != null) swipe.removeView(view);
                view.destroy();
                web = null;
                restarting = true;
                startActivity(getIntent());
                finish();
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String u) {
                progress.setVisibility(View.GONE);
                swipe.setRefreshing(false);
                if (Web.isInternal(u)) return;
                errors = 0;
                innerTop = true;
                if (passDone) {
                    Web.saveCookies(BrowserActivity.this, profile, cookieManager(), u);
                    Web.saveHome(BrowserActivity.this, profile, u);
                }
                view.evaluateJavascript(Autofill.TOP_WATCH, null);
                if (!passDone) injectAutofill(false);
                else if (!ready) markReady();
                else if (AutoRefresh.mode(BrowserActivity.this) == AutoRefresh.EVERY && nextAt == 0) schedule();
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
        swipe.setOnRefreshListener(() -> {
            nextAt = 0;
            web.reload();
        });
        web.setOnTouchListener((v, e) -> {
            lastTouch = SystemClock.elapsedRealtime();
            return false;
        });
        swipe.addView(web, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(swipe, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        Web.restoreCookies(this, profile, cookieManager());
        web.loadUrl(Web.home(this, profile, url));
        handler.postDelayed(ticker, 1000);
    }

    // ------------------------------------------------ avto-yangilash
    private void markReady() {
        if (ready) return;
        ready = true;
        schedule();
    }

    private void schedule() {
        int mode = AutoRefresh.mode(this);
        if (mode == AutoRefresh.EVERY || (mode == AutoRefresh.ONCE && !onceDone)) {
            nextAt = SystemClock.elapsedRealtime() + AutoRefresh.seconds(this) * 1000L;
        } else {
            nextAt = 0;
        }
        updateTitle();
    }

    private void tick() {
        if (nextAt <= 0 || web == null) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastTouch < 8000) nextAt = Math.max(nextAt, now + 1000);
        if (nextAt <= now) {
            nextAt = 0;
            if (AutoRefresh.mode(this) == AutoRefresh.ONCE) onceDone = true;
            web.reload();
        }
        updateTitle();
    }

    private void updateTitle() {
        String extra = "";
        if (nextAt > 0) {
            long left = Math.max(0, (nextAt - SystemClock.elapsedRealtime() + 999) / 1000);
            extra = "  ↻" + left;
        }
        title.setText((passDone ? "✓ " : "") + name + extra);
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

    private CookieManager cookieManager() {
        if (profile != null) {
            try { return androidx.webkit.ProfileStore.getInstance().getOrCreateProfile(profile).getCookieManager(); } catch (Exception ignored) {}
        }
        return CookieManager.getInstance();
    }

    /** Shu akkaunt sessiyasini (yoki eski rejimda hamma narsani) o'chiradi. */
    private void wipeSession() {
        Web.forgetCookies(this, profile);
        CookieManager cm = cookieManager();
        cm.removeAllCookies(null);
        cm.removeSessionCookies(null);
        cm.flush();
        WebStorage ws = WebStorage.getInstance();
        if (profile != null) {
            try { ws = androidx.webkit.ProfileStore.getInstance().getOrCreateProfile(profile).getWebStorage(); } catch (Exception ignored) {}
        }
        ws.deleteAllData();
        if (web != null) {
            web.clearCache(true);
            web.clearHistory();
            web.clearFormData();
        }
    }

    private void injectAutofill(boolean manual) {
        if (login == null || pass == null) return;
        boolean allowSubmit = submits < MAX_AUTO_SUBMITS;
        String js = Autofill.build(this, login, pass, allowSubmit, manual);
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
        public void alreadyIn() {
            runOnUiThread(() -> {
                if (passDone) return;
                passDone = true;
                updateTitle();
                if (!ready) markReady();
            });
        }

        @JavascriptInterface
        public void passFilled() {
            runOnUiThread(() -> {
                passDone = true;
                updateTitle();
                handler.postDelayed(() -> {
                    if (!ready && passDone) markReady();
                }, 4000);
            });
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { if (passDone && web != null) Web.saveCookies(this, profile, cookieManager(), web.getUrl()); cookieManager().flush(); } catch (Exception ignored) {}
        if (web != null) web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (!restarting && profile == null) wipeSession();
        else {
            if (passDone && web != null) Web.saveCookies(this, profile, cookieManager(), web.getUrl());
            cookieManager().flush();
            if (profile != null && web != null && passDone) {
                String cur = web.getUrl();
                if (cur == null || !cur.startsWith("http")) cur = startUrl;
                KeepAlive.remember(this, profile, cur, web.getSettings().getUserAgentString(), name, login, pass);
            }
        }
        if (web != null) web.destroy();
        super.onDestroy();
    }


}
