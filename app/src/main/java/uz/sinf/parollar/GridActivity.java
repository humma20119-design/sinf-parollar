package uz.sinf.parollar;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.RenderProcessGoneDetail;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.webkit.Profile;
import androidx.webkit.ProfileStore;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Bitta sinfdagi akkauntlarni bir vaqtda kichik oynachalarda ochadi.
 * Har bir akkaunt o'z WebView profilida ishlaydi (alohida cookie va xotira),
 * shuning uchun ular bir-biriga aralashmaydi.
 */
public class GridActivity extends Activity {

    private static final String GREEN = "#1F4D3A";

    private static class Acc {
        String id, name, url, login, pass;
    }

    private class Tile {
        Acc acc;
        LinearLayout box;
        TextView header;
        WebView web;
        SwipeRefreshLayout swipe;
        volatile boolean innerTop = true;
        int submits = 0;
        int errors = 0;
        boolean sawLogin = false;   // shu oynachada kirish bo'ldi (yoki avval kirilgan)
        boolean captcha = false;    // sahifada captcha chiqdi
        boolean ready = false;      // to'liq kirildi
        long nextAt = 0;            // keyingi avto-yangilash vaqti
        long lastTouch = 0;
        boolean alive = true;
    }

    private final List<Acc> accounts = new ArrayList<>();
    private final List<Tile> tiles = new ArrayList<>();
    private final Set<String> loggedIn = new HashSet<>();
    private LinearLayout body;
    private TextView pageLabel;
    private int perPage = 4, page = 0;
    private TextView titleView;
    private String baseTitle;

    // Natijalar: 1 = kirdi, 2 = kira olmadi
    private static final int OK = 1, FAIL = 2;
    private final Map<String, Integer> result = new HashMap<>();
    private final Map<String, String> reason = new HashMap<>();

    // Navbat bilan kiritish
    private static final long PAGE_TIMEOUT = 45000;
    private boolean running = false;
    private int runPages = 0;
    private long pageStart = 0, completeAt = 0;
    // Ketma-ket (bittadan) rejim
    private boolean seqMode = false;
    private long holdUntil = 0, leavingAt = 0;
    private int seqReloads = 0;
    private boolean captchaToasted = false;
    private boolean seqCardExpanded = false;
    private Tile captchaTile;
    private View captchaBtn;
    private int savedPerPage = 4;
    private FrameLayout stage;
    private FrameLayout bodyWrap;
    private View dragHandle, resizeHandle;
    private WebView overlay;
    private int seqX = -1, seqY = -1, seqW = 0, seqH = 0;
    private Tile expanded;
    private final Set<String> onceDone = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            tick();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.parseColor(GREEN));

        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            new AlertDialog.Builder(this)
                    .setTitle("Telefon bu rejimni qo'llamaydi")
                    .setMessage("Bir vaqtda bir nechta akkauntga kirish uchun «Android System WebView» yangi bo'lishi kerak. " +
                            "Play Market'dan «Android System WebView» va «Chrome»ni yangilang, keyin qayta urinib ko'ring.")
                    .setPositiveButton("Tushunarli", (d, w) -> finish())
                    .setOnCancelListener(d -> finish())
                    .show();
            return;
        }

        try {
            JSONArray arr = new JSONArray(getIntent().getStringExtra("accounts"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Acc a = new Acc();
                a.id = o.getString("id").replaceAll("[^A-Za-z0-9_]", "");
                a.name = o.optString("name");
                a.url = o.optString("url");
                a.login = o.optString("login");
                a.pass = o.optString("pass");
                accounts.add(a);
            }
        } catch (Exception e) {
            finish();
            return;
        }
        perPage = getSharedPreferences("sinf_data", MODE_PRIVATE).getInt("grid_per_page", 4);

        // Har bir akkaunt o'z sessiyasini saqlaydi: avval kirilgan bo'lsa, login/captcha so'ralmaydi.
        // Tozalash kerak bo'lsa — oynacha menyusidagi «Chiqib, qaytadan kirish».

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#DDE5DF"));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.parseColor(GREEN));
        bar.setPadding(dp(8), dp(6), dp(4), dp(6));

        TextView title = new TextView(this);
        titleView = title;
        baseTitle = getIntent().getStringExtra("title");
        title.setText(baseTitle);
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(8), 0, dp(4), 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView prev = barButton("‹");
        prev.setOnClickListener(v -> showPage(page - 1));
        bar.addView(prev, new LinearLayout.LayoutParams(dp(44), dp(44)));

        pageLabel = new TextView(this);
        pageLabel.setTextColor(Color.WHITE);
        pageLabel.setTextSize(15);
        pageLabel.setGravity(Gravity.CENTER);
        bar.addView(pageLabel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));

        TextView next = barButton("›");
        next.setOnClickListener(v -> showPage(page + 1));
        bar.addView(next, new LinearLayout.LayoutParams(dp(44), dp(44)));

        TextView menu = barButton("⋮");
        menu.setOnClickListener(this::showMainMenu);
        bar.addView(menu, new LinearLayout.LayoutParams(dp(40), dp(44)));

        TextView close = barButton("✕");
        close.setOnClickListener(v -> finish());
        bar.addView(close, new LinearLayout.LayoutParams(dp(40), dp(44)));

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        stage = new FrameLayout(this);
        bodyWrap = new FrameLayout(this);
        bodyWrap.addView(body, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        stage.addView(bodyWrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(bar);
        root.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        showPage(0);
        handler.postDelayed(ticker, 1000);
        if (getIntent().getBooleanExtra("seq", false)) startSeqRun();
        else if (getIntent().getBooleanExtra("auto", false)) startRun(false);
    }

    // ------------------------------------------------ profillar
    private String profileName(Acc a) {
        String p = Web.profileFor(a.url, a.login);
        return p != null ? p : "acc_" + a.id;
    }

    private void wipe(Acc a) {
        try {
            Web.forgetCookies(this, profileName(a));
            Profile p = ProfileStore.getInstance().getOrCreateProfile(profileName(a));
            p.getCookieManager().removeAllCookies(null);
            p.getCookieManager().flush();
            p.getWebStorage().deleteAllData();
        } catch (Exception ignored) {
        }
    }

    /** Kirilgan akkaunt sessiyasini diskka yozadi va fonda tirik ushlashga topshiradi. */
    private void keep(Tile t) {
        if (t == null || t.web == null || !loggedIn.contains(t.acc.id)) return;
        try {
            String prof = profileName(t.acc);
            CookieManager kcm = ProfileStore.getInstance().getOrCreateProfile(prof).getCookieManager();
            String cur = t.web.getUrl();
            if (cur == null || !cur.startsWith("http")) cur = t.acc.url;
            Web.saveCookies(this, prof, kcm, cur);
            Web.saveHome(this, prof, cur);
            kcm.flush();
            KeepAlive.remember(this, prof, cur, t.web.getSettings().getUserAgentString(), t.acc.name, t.acc.login, t.acc.pass);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------ sahifalar
    private int pageCount() {
        return Math.max(1, (accounts.size() + perPage - 1) / perPage);
    }

    private void showPage(int p) {
        if (p < 0 || p >= pageCount()) return;
        page = p;
        expanded = null;
        pageStart = SystemClock.elapsedRealtime();
        completeAt = 0;
        holdUntil = 0;
        leavingAt = 0;
        seqReloads = 0;
        captchaToasted = false;
        seqCardExpanded = false;
        if (seqMode) applySeqLayout();
        destroyTiles();
        pageLabel.setText((page + 1) + "/" + pageCount());

        int from = page * perPage, to = Math.min(accounts.size(), from + perPage);
        int cols = perPage <= 2 ? 1 : 2;
        LinearLayout row = null;
        int gap = dp(3);
        for (int i = from; i < to; i++) {
            if ((i - from) % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                body.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            }
            Tile t = makeTile(accounts.get(i));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            lp.setMargins(gap, gap, gap, gap);
            row.addView(t.box, lp);
            tiles.add(t);
        }
        // Oxirgi qatorda bo'sh joy qolsa, oynachalar kengayib ketmasin
        int rowsNeeded = (perPage + cols - 1) / cols;
        while (body.getChildCount() < rowsNeeded) {
            body.addView(new View(this), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        if (row != null && (to - from) % cols != 0) {
            row.addView(new View(this), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
    }

    private Tile makeTile(Acc a) {
        Tile t = new Tile();
        t.acc = a;
        t.box = new LinearLayout(this);
        t.box.setOrientation(LinearLayout.VERTICAL);
        t.box.setBackgroundColor(Color.WHITE);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundColor(Color.parseColor("#2E6B50"));

        t.header = new TextView(this);
        t.header.setTextColor(Color.WHITE);
        t.header.setTextSize(13);
        t.header.setTypeface(Typeface.DEFAULT_BOLD);
        t.header.setSingleLine(true);
        t.header.setEllipsize(TextUtils.TruncateAt.END);
        t.header.setPadding(dp(8), dp(6), dp(4), dp(6));
        setStatus(t);
        t.header.setOnClickListener(v -> toggleExpand(t));
        head.addView(t.header, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView more = new TextView(this);
        more.setText("⋮");
        more.setTextColor(Color.WHITE);
        more.setTextSize(18);
        more.setGravity(Gravity.CENTER);
        more.setOnClickListener(v -> showTileMenu(v, t));
        head.addView(more, new LinearLayout.LayoutParams(dp(36), dp(32)));

        // Pastga tortib yangilash
        t.swipe = new SwipeRefreshLayout(this);
        t.swipe.setColorSchemeColors(Color.parseColor(GREEN), Color.parseColor("#C63B26"));
        t.swipe.setOnChildScrollUpCallback((parent, child) ->
                t.web == null || !t.innerTop || t.web.getScrollY() > 0 || t.web.canScrollVertically(-1));
        t.swipe.setOnRefreshListener(() -> {
            t.nextAt = 0;
            if (t.web != null) t.web.reload();
        });

        t.box.addView(head);
        t.box.addView(t.swipe, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        t.sawLogin = loggedIn.contains(a.id);
        attachWeb(t, Web.home(this, profileName(a), a.url));
        return t;
    }

    /** Oynachaga yangi WebView yaratib ulaydi (qulagan bo'lsa qayta tiklash uchun ham). */
    private void attachWeb(Tile t, String url) {
        Acc a = t.acc;
        WebView w = new WebView(this);
        WebViewCompat.setProfile(w, profileName(a));
        Web.tune(w);
        w.getSettings().setBlockNetworkImage(lightMode());
        if (seqMode) {
            WebSettings ds = w.getSettings();
            ds.setUserAgentString("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
            ds.setUseWideViewPort(true);
            ds.setLoadWithOverviewMode(true);
            w.setInitialScale(0);     // overview rejimi: sahifa to'liq kichraytirilib ko'rinadi
        }
        w.addJavascriptInterface(new TileBridge(t), "SinfBridge");
        w.setOnTouchListener((v, e) -> {
            t.lastTouch = SystemClock.elapsedRealtime();
            return false;
        });
        w.setDownloadListener((dUrl, ua, cd, mime, len) -> {
            try {
                Web.download(this, ProfileStore.getInstance().getOrCreateProfile(profileName(a)).getCookieManager(),
                        dUrl, ua, cd, mime);
            } catch (Exception e) {
                Toast.makeText(this, "Bu faylni yuklab bo'lmadi", Toast.LENGTH_SHORT).show();
            }
        });
        w.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return Web.handleScheme(GridActivity.this, req.getUrl());
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (!req.isForMainFrame() || !t.alive) return;
                String failing = req.getUrl().toString();
                if (Web.isInternal(failing)) return;
                t.errors++;
                Web.showError(view, failing, String.valueOf(err.getDescription()), t.errors);
                if (t.errors <= Web.MAX_RETRIES) {
                    handler.postDelayed(() -> {
                        if (t.alive && t.web == view) view.loadUrl(failing);
                    }, 2500L * t.errors);
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                // Sahifa jarayoni qulasa (masalan, xotira yetmasa) — faqat shu oynachani qayta tiklaymiz
                if (t.web == view) {
                    t.swipe.removeView(view);
                    t.web = null;
                    view.destroy();
                    if (t.alive) {
                        handler.postDelayed(() -> {
                            if (t.alive && t.web == null) attachWeb(t, t.acc.url);
                        }, 800);
                    }
                } else {
                    view.destroy();
                }
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String u) {
                if (!t.alive || t.web != view) return;
                t.swipe.setRefreshing(false);
                if (Web.isInternal(u)) return;
                t.errors = 0;
                t.innerTop = true;
                if (loggedIn.contains(a.id)) {
                    if (t.sawLogin) Web.saveHome(GridActivity.this, profileName(a), u);
                    try { Web.saveCookies(GridActivity.this, profileName(a), ProfileStore.getInstance().getOrCreateProfile(profileName(a)).getCookieManager(), u); } catch (Exception ignored) {}
                }
                view.evaluateJavascript(Autofill.TOP_WATCH, null);
                view.evaluateJavascript(Autofill.CAPTCHA_CHECK, null);
                if (!loggedIn.contains(a.id)) {
                    fill(t, false);
                } else if (t.sawLogin) {
                    if (!t.ready) markReady(t);
                    else if (AutoRefresh.mode(GridActivity.this) == AutoRefresh.EVERY && t.nextAt == 0) schedule(t);
                }
            }
        });
        t.web = w;
        t.swipe.addView(w, 0, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        try { Web.restoreCookies(this, profileName(a), ProfileStore.getInstance().getOrCreateProfile(profileName(a)).getCookieManager()); } catch (Exception ignored) {}
        w.loadUrl(url);
    }

    private boolean lightMode() {
        return getSharedPreferences("sinf_data", MODE_PRIVATE).getBoolean("grid_light", false);
    }

    private void setStatus(Tile t) {
        if (t.header == null) return;
        boolean ok = loggedIn.contains(t.acc.id);
        String extra = "";
        if (t.nextAt > 0) {
            long left = Math.max(0, (t.nextAt - SystemClock.elapsedRealtime() + 999) / 1000);
            extra = "  ↻" + left;
        }
        Integer r = result.get(t.acc.id);
        String mark = r == null ? (ok ? "… " : "") : (r == OK ? "✓ " : "✗ ");
        t.header.setText(mark + t.acc.name + extra);
        t.header.setBackgroundColor(r != null && r == FAIL ? Color.parseColor("#C63B26") : Color.TRANSPARENT);
    }

    // ------------------------------------------------ avto-yangilash
    private void markReady(Tile t) {
        if (t.ready) return;
        t.ready = true;
        schedule(t);
        handler.postDelayed(() -> verify(t), 2000);
    }

    /** Kirgandan keyin sahifada hali ham parol maydoni bo'lsa — kirish muvaffaqiyatsiz. */
    private void verify(Tile t) {
        if (!t.alive || t.web == null) return;
        t.web.evaluateJavascript("(function(){var p=document.querySelectorAll('input[type=password]');" +
                "for(var i=0;i<p.length;i++){var r=p[i].getBoundingClientRect();if(r.width>0&&r.height>0)return true;}return false;})()",
                v -> {
                    if (!t.alive) return;
                    if ("true".equals(v)) {
                        result.put(t.acc.id, FAIL);
                        reason.put(t.acc.id, "login yoki parol noto'g'ri bo'lishi mumkin");
                    } else {
                        result.put(t.acc.id, OK);
                        reason.remove(t.acc.id);
                    }
                    setStatus(t);
                    updateRunTitle();
                });
    }

    private void schedule(Tile t) {
        int mode = AutoRefresh.mode(this);
        long now = SystemClock.elapsedRealtime();
        long delay = AutoRefresh.seconds(this) * 1000L;
        if (mode == AutoRefresh.EVERY || (mode == AutoRefresh.ONCE && !onceDone.contains(t.acc.id))) {
            t.nextAt = now + delay;
        } else {
            t.nextAt = 0;
        }
        setStatus(t);
    }

    private boolean anyCaptcha() {
        for (Tile t : tiles) if (t.captcha) return true;
        return false;
    }

    /** Captcha kutilayotganda taymerlarni muzlatamiz (hech narsa fail bo'lmasin, o'tmasin). */
    private void pauseTimers() {
        pageStart += 1000;
        if (holdUntil > 0) holdUntil += 1000;
        if (leavingAt > 0) leavingAt += 1000;
        if (completeAt > 0) completeAt += 1000;
    }

    private void onCaptcha(Tile t, boolean present) {
        // Yengil rejimda rasmlar yuklanmaydi — captcha rasmi ham. Captcha chiqqan oynachada rasmlarni yoqamiz.
        if (present && t.web != null && t.web.getSettings().getBlockNetworkImage()) {
            t.web.getSettings().setBlockNetworkImage(false);
            final WebView w = t.web;
            handler.postDelayed(() -> {
                try {
                    w.evaluateJavascript("(function(){var L=document.images;for(var i=0;i<L.length;i++){var g=L[i];" +
                            "if(g.complete&&!g.naturalWidth&&g.src){var s=g.src;g.src='';g.src=s;}}})()", null);
                } catch (Exception ignored) {}
            }, 400);
        }
        updateCaptchaTarget();
    }

    /** Captchasi bor oynachalarni tartib bilan (yuqori-chapdan) birma-bir hal qilamiz. */
    private void updateCaptchaTarget() {
        Tile target = null;
        int idx = 0, total = 0;
        for (Tile x : tiles) {
            if (x.captcha) {
                total++;
                if (target == null) { target = x; idx = total; }
            }
        }
        if (target == null) {                     // hammasi hal bo'ldi
            captchaToasted = false;
            captchaTile = null;
            showCaptchaButton(false);
            if (seqMode) expandSeqCard(false);
            else if (running && expanded != null) toggleExpand(expanded);
            return;
        }
        boolean switched = captchaTile != target;
        captchaTile = target;
        if (!captchaToasted) {
            captchaToasted = true;
            Toast.makeText(this, "Captcha chiqdi — kodni kiriting", Toast.LENGTH_LONG).show();
        }
        if (seqMode) {
            expandSeqCard(true);
        } else if (running && expanded != target) {
            toggleExpand(target);
        }
        if (switched && target.web != null) {
            final Tile ft = target;
            handler.postDelayed(() -> {
                if (ft.captcha && ft.web != null) ft.web.evaluateJavascript(Autofill.CAPTCHA_FOCUS, null);
            }, 500);
            startCaptchaPoll(true);
            handler.postDelayed(this::focusCaptchaInput, 1100);
        }
        showCaptchaButton(true);
        setCaptchaLabel(target.acc.name, idx, total);
    }

    private void setCaptchaLabel(String name, int idx, int total) {
        if (captchaLabel == null) return;
        String s = "Captcha — " + name;
        if (total > 1) s += "   (" + idx + "/" + total + ")";
        captchaLabel.setText(s);
    }

    private android.widget.EditText captchaInput;
    private android.widget.TextView captchaLabel;

    private void submitCaptcha() {
        if (captchaTile == null || captchaTile.web == null) return;
        String code = captchaInput != null ? captchaInput.getText().toString().trim() : "";
        if (code.isEmpty()) code = clipboardText();
        if (code.isEmpty()) {
            // Maydonga saytda o'zi yozgan bo'lsa — faqat kirishni bosamiz
            captchaTile.web.evaluateJavascript(Autofill.CAPTCHA_SUBMIT, null);
        } else {
            captchaTile.web.evaluateJavascript(Autofill.fill(code), null);
        }
        if (captchaInput != null) captchaInput.setText("");
        // Kod noto'g'ri bo'lsa sayt yangi rasm chiqaradi — uni ham kattalashtirib ko'rsatamiz
        final Tile ct = captchaTile;
        handler.postDelayed(() -> { if (captchaTile == ct && ct.captcha) { startCaptchaPoll(true); focusCaptchaInput(); } }, 2500);
    }

    // ------------------------------------------------ tez captcha kiritish
    private android.widget.ImageView captchaImg;
    private int captchaLen = 0;                    // saytdagi maydonning maxlength'i (ma'lum bo'lsa)
    private boolean captchaAutoSent = false;
    private final Runnable captchaIdle = () -> {
        // Uzunlik noma'lum bo'lsa: yozishni to'xtatganingizdan 1.3 soniya keyin o'zi yuboradi
        if (captchaInput == null || captchaLen > 0 || captchaAutoSent) return;
        if (captchaInput.getText().toString().trim().length() >= 4) { captchaAutoSent = true; submitCaptcha(); }
    };

    private void focusCaptchaInput() {
        if (captchaInput == null || captchaBtn == null || captchaBtn.getVisibility() != View.VISIBLE) return;
        captchaInput.requestFocus();
        android.view.inputmethod.InputMethodManager im =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.showSoftInput(captchaInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
    }

    /** Saytdagi captcha rasmini olib, panelda katta qilib ko'rsatadi (faqat ko'rsatish — kodni o'zingiz yozasiz). */
    private String captchaSrc = null;      // panelda ko'rsatilgan rasm manbasi
    private boolean captchaHave = false;   // panelda haqiqiy rasm bormi
    private int captchaTries = 0;

    /** Captcha panel ochiq ekan, har 1.5 soniyada rasmni tekshiramiz: yuklanmagan bo'lsa kutamiz, almashgan bo'lsa yangilaymiz. */
    private final Runnable captchaPoll = new Runnable() {
        @Override
        public void run() {
            if (captchaTile == null || captchaBtn == null || captchaBtn.getVisibility() != View.VISIBLE) return;
            refreshCaptchaImage();
            handler.postDelayed(this, captchaHave ? 1500 : 700);
        }
    };

    private void startCaptchaPoll(boolean reset) {
        if (reset) { captchaSrc = null; captchaHave = false; captchaTries = 0;
            if (captchaImg != null) { captchaImg.setImageDrawable(null); captchaImg.setVisibility(View.GONE); } }
        handler.removeCallbacks(captchaPoll);
        handler.postDelayed(captchaPoll, 400);
    }

    private void refreshCaptchaImage() {
        final Tile t = captchaTile;
        if (t == null || t.web == null || captchaImg == null) return;
        t.web.evaluateJavascript(Autofill.CAPTCHA_IMAGE, v -> {
            if (captchaTile != t || t.web == null) return;
            try {
                String s = new org.json.JSONArray("[" + v + "]").optString(0, "");
                if (s.isEmpty() || "null".equals(s)) return;
                org.json.JSONObject o = new org.json.JSONObject(s);
                int ml = o.optInt("m", 0);
                captchaLen = (ml > 0 && ml <= 10) ? ml : 0;
                if (o.has("none")) {
                    // Rasm topilmadi — panelda bo'sh quti ko'rsatmaymiz, sahifadagi rasmga qaraysiz
                    if (!captchaHave) captchaImg.setVisibility(View.GONE);
                    return;
                }
                if (o.has("wait")) return;                       // rasm hali yuklanmoqda
                String src = o.optString("s", "");
                if (captchaHave && !src.isEmpty() && src.equals(captchaSrc)) return;   // o'sha rasm
                String d = o.optString("d", "");
                if (d.startsWith("data:image")) {
                    byte[] b = android.util.Base64.decode(d.substring(d.indexOf(',') + 1), android.util.Base64.DEFAULT);
                    android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length);
                    if (bm != null) { showCaptchaBitmap(bm, src); return; }
                }
                // Rasmni o'qib bo'lmadi (boshqa domen yoki fon-rasm) — ekrandan kesib olamiz
                if (o.has("w") && captchaTries++ < 20) grabFromScreen(t, o, src);
            } catch (Exception ignored) {
            }
        });
    }

    private void showCaptchaBitmap(android.graphics.Bitmap bm, String src) {
        captchaImg.setImageBitmap(bm);
        captchaImg.setVisibility(View.VISIBLE);
        captchaHave = true;
        captchaSrc = src;
    }

    /** Captcha rasmini ekrandagi haqiqiy piksellardan oladi (panelni bir lahzaga yashirib). */
    private void grabFromScreen(Tile t, org.json.JSONObject o, String src) {
        final WebView w = t.web;
        if (w == null || w.getWidth() <= 0 || android.os.Build.VERSION.SDK_INT < 26) return;
        double k = w.getWidth() / Math.max(1.0, o.optDouble("iw", w.getWidth()));
        int[] loc = new int[2];
        w.getLocationInWindow(loc);
        int x = (int) Math.max(0, o.optDouble("x") * k), y = (int) Math.max(0, o.optDouble("y") * k);
        int cw = (int) Math.min(w.getWidth() - x, o.optDouble("w") * k);
        int ch = (int) Math.min(w.getHeight() - y, o.optDouble("h") * k);
        if (cw < 8 || ch < 8 || o.optDouble("y") * k + o.optDouble("h") * k > w.getHeight()) {
            // Rasm ko'rinmayapti — keyingi urinishda sahifa uni yana tepaga suradi
            w.evaluateJavascript("window.__sinfCapSc=0", null);
            return;
        }
        final android.graphics.Rect r = new android.graphics.Rect(loc[0] + x, loc[1] + y, loc[0] + x + cw, loc[1] + y + ch);
        final View panel = captchaBtn;
        if (panel != null) panel.setAlpha(0f);
        handler.postDelayed(() -> {
            try {
                final android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(r.width(), r.height(), android.graphics.Bitmap.Config.ARGB_8888);
                android.view.PixelCopy.request(getWindow(), r, bm, res -> {
                    if (panel != null) panel.setAlpha(1f);
                    if (res == android.view.PixelCopy.SUCCESS && captchaTile == t && !blank(bm)) showCaptchaBitmap(bm, src);
                }, handler);
            } catch (Exception e) {
                if (panel != null) panel.setAlpha(1f);
            }
        }, 60);
    }

    private static boolean blank(android.graphics.Bitmap bm) {
        int mn = Integer.MAX_VALUE, mx = -1;
        for (int yy = 0; yy < bm.getHeight(); yy += 3) for (int xx = 0; xx < bm.getWidth(); xx += 3) {
            int c = bm.getPixel(xx, yy);
            int l = Color.red(c) + Color.green(c) + Color.blue(c);
            if (l < mn) mn = l;
            if (l > mx) mx = l;
        }
        return mx - mn < 40;
    }

    private void pasteCaptcha() {
        String c = clipboardText();
        if (c.isEmpty()) { Toast.makeText(this, "Avval captcha kodini nusxalang", Toast.LENGTH_SHORT).show(); return; }
        if (captchaTile == null || captchaTile.web == null) return;
        captchaTile.web.evaluateJavascript(Autofill.fill(c), null);
        if (captchaInput != null) captchaInput.setText("");
    }

    private String clipboardText() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                return t == null ? "" : t.toString().trim();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private void showCaptchaButton(boolean show) {
        if (show) {
            if (captchaBtn == null) {
                LinearLayout outer = new LinearLayout(this);
                outer.setOrientation(LinearLayout.VERTICAL);
                GradientDrawable obg = new GradientDrawable();
                obg.setColor(Color.WHITE);
                obg.setCornerRadius(dp(16));
                outer.setBackground(obg);
                outer.setElevation(dp(10));
                outer.setPadding(dp(10), dp(8), dp(10), dp(10));

                captchaLabel = new android.widget.TextView(this);
                captchaLabel.setText("Captcha");
                captchaLabel.setTextColor(Color.parseColor("#1F5A41"));
                captchaLabel.setTextSize(14);
                captchaLabel.setPadding(dp(2), 0, 0, dp(6));
                captchaLabel.setTypeface(Typeface.DEFAULT_BOLD);
                outer.addView(captchaLabel, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                // Captcha rasmi — katta qilib (bosilsa qayta oladi)
                captchaImg = new android.widget.ImageView(this);
                captchaImg.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
                captchaImg.setBackgroundColor(Color.parseColor("#F3F6F4"));
                captchaImg.setVisibility(View.GONE);
                captchaImg.setOnClickListener(v -> startCaptchaPoll(true));
                LinearLayout.LayoutParams imp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(96));
                imp.setMargins(dp(2), 0, dp(2), dp(8));
                outer.addView(captchaImg, imp);

                LinearLayout bar = new LinearLayout(this);
                bar.setOrientation(LinearLayout.HORIZONTAL);
                bar.setGravity(Gravity.CENTER_VERTICAL);

                captchaInput = new android.widget.EditText(this);
                captchaInput.setHint("Captcha kodi");
                captchaInput.setSingleLine(true);
                captchaInput.setTextColor(Color.parseColor("#1a2a22"));
                captchaInput.setHintTextColor(Color.parseColor("#90a89b"));
                captchaInput.setTextSize(18);
                captchaInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
                captchaInput.setOnEditorActionListener((v, a, e) -> { submitCaptcha(); return true; });
                captchaInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                        | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
                captchaInput.addTextChangedListener(new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                    @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                    @Override public void afterTextChanged(android.text.Editable e) {
                        handler.removeCallbacks(captchaIdle);
                        int n = e.toString().trim().length();
                        if (n == 0) { captchaAutoSent = false; return; }
                        if (captchaAutoSent) return;
                        // Oxirgi belgi yozilishi bilan «Kirish»ni o'zi bosadi
                        if (captchaLen > 0 && n >= captchaLen) { captchaAutoSent = true; handler.post(() -> submitCaptcha()); }
                        else if (captchaLen == 0) handler.postDelayed(captchaIdle, 1300);
                    }
                });
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                ip.setMargins(dp(4), 0, dp(6), 0);
                bar.addView(captchaInput, ip);

                android.widget.Button go = new android.widget.Button(this);
                go.setAllCaps(false);
                go.setText("Kirish");
                go.setTextColor(Color.WHITE);
                go.setTextSize(17);
                styleBtn(go, "#1F5A41");
                go.setOnClickListener(v -> submitCaptcha());
                LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48));
                gp.setMargins(dp(6), 0, dp(2), 0);
                bar.addView(go, gp);

                outer.addView(bar, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                // Bitta tugma: nusxadagi kodni joriy captchaga qo'yib, kiradi
                android.widget.Button pasteGo = new android.widget.Button(this);
                pasteGo.setAllCaps(false);
                pasteGo.setText("📋 Nusxadagi kodni qo'yib kirish");
                pasteGo.setTextSize(17);
                styleBtn(pasteGo, "#1F5A41");
                pasteGo.setOnClickListener(v -> pasteCaptcha());
                LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
                pp.setMargins(dp(2), dp(8), dp(2), 0);
                outer.addView(pasteGo, pp);

                captchaBtn = outer;
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.gravity = Gravity.BOTTOM;
                lp.setMargins(dp(10), 0, dp(10), dp(18));
                stage.addView(captchaBtn, lp);
            }
            captchaBtn.setVisibility(View.VISIBLE);
        } else if (captchaBtn != null) {
            captchaBtn.setVisibility(View.GONE);
            handler.removeCallbacks(captchaIdle);
            captchaLen = 0;
            captchaAutoSent = false;
            handler.removeCallbacks(captchaPoll);
            captchaHave = false; captchaSrc = null;
            if (captchaImg != null) { captchaImg.setImageDrawable(null); captchaImg.setVisibility(View.GONE); }
            android.view.inputmethod.InputMethodManager im =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null && captchaInput != null) im.hideSoftInputFromWindow(captchaInput.getWindowToken(), 0);
        }
    }

    private void styleBtn(android.widget.Button b, String color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(color));
        g.setCornerRadius(dp(12));
        b.setBackground(g);
        b.setPadding(dp(14), dp(6), dp(14), dp(6));
        if ("#1F5A41".equals(color) || "#2E6B50".equals(color)) b.setTextColor(Color.WHITE);
    }

    /** Seq rejimida captcha chiqsa oynani to'liq ekranga ochamiz (kod kiritish uchun). */
    private void expandSeqCard(boolean full) {
        if (full == seqCardExpanded && full) return;
        seqCardExpanded = full;
        if (full) {
            if (dragHandle != null) dragHandle.setVisibility(View.GONE);
            if (resizeHandle != null) resizeHandle.setVisibility(View.GONE);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            bodyWrap.setLayoutParams(lp);
            bodyWrap.setBackground(null);
            bodyWrap.setElevation(0);
            bodyWrap.setPadding(0, 0, 0, 0);
        } else {
            applySeqLayout();
        }
    }

    private void tick() {
        long now = SystemClock.elapsedRealtime();
        if ((seqMode || running) && anyCaptcha()) { pauseTimers(); return; }
        if (seqMode) { seqStep(now); return; }
        if (running) runStep(now);
        for (Tile t : tiles) {
            if (t.nextAt <= 0) continue;
            // Foydalanuvchi shu oynachada ishlayotgan bo'lsa, kutib turamiz
            if (now - t.lastTouch < 8000) t.nextAt = Math.max(t.nextAt, now + 1000);
            if (t.nextAt <= now) {
                t.nextAt = 0;
                if (AutoRefresh.mode(this) == AutoRefresh.ONCE) onceDone.add(t.acc.id);
                if (t.web != null) t.web.reload();
            }
            setStatus(t);
        }
    }

    private void fill(Tile t, boolean manual) {
        if (manual) t.submits = 0;
        if (t.web == null) return;
        t.web.evaluateJavascript(Autofill.build(this, t.acc.login, t.acc.pass, t.submits < 2, manual), null);
    }

    private class TileBridge {
        private final Tile t;

        TileBridge(Tile t) {
            this.t = t;
        }

        @JavascriptInterface
        public void submitted() {
            runOnUiThread(() -> t.submits++);
        }

        @JavascriptInterface
        public void setTop(boolean top) {
            t.innerTop = top;
        }

        @JavascriptInterface
        public void captcha(boolean present) {
            runOnUiThread(() -> {
                if (t.captcha == present) return;
                t.captcha = present;
                onCaptcha(t, present);
            });
        }

        /** Sahifada login formasi yo'q — saqlangan sessiya bilan allaqachon tizimda. */
        @JavascriptInterface
        public void alreadyIn() {
            runOnUiThread(() -> {
                if (!t.alive || t.ready) return;
                loggedIn.add(t.acc.id);
                t.sawLogin = true;
                setStatus(t);
                markReady(t);
            });
        }

        @JavascriptInterface
        public void passFilled() {
            runOnUiThread(() -> {
                loggedIn.add(t.acc.id);
                t.sawLogin = true;
                setStatus(t);
                // Sahifa almashmasa ham (bir sahifali saytlar) 4 soniyadan keyin kirildi deb hisoblaymiz
                handler.postDelayed(() -> {
                    if (t.alive && !t.ready) markReady(t);
                }, 4000);
            });
        }
    }

    // ------------------------------------------------ kattalashtirish
    private void toggleExpand(Tile t) {
        expanded = (expanded == t) ? null : t;
        for (int r = 0; r < body.getChildCount(); r++) {
            View rowView = body.getChildAt(r);
            boolean rowHas = false;
            if (rowView instanceof LinearLayout) {
                LinearLayout row = (LinearLayout) rowView;
                for (int c = 0; c < row.getChildCount(); c++) {
                    View cell = row.getChildAt(c);
                    boolean show = expanded == null || cell == expanded.box;
                    cell.setVisibility(show ? View.VISIBLE : View.GONE);
                    if (show && cell == (expanded == null ? null : expanded.box)) rowHas = true;
                }
            }
            rowView.setVisibility(expanded == null || rowHas ? View.VISIBLE : View.GONE);
        }
    }

    // ------------------------------------------------ navbat bilan kiritish
    private void startRun(boolean onlyFailed) {
        if (onlyFailed) {
            List<Acc> failed = new ArrayList<>(), rest = new ArrayList<>();
            for (Acc a : accounts) {
                Integer r = result.get(a.id);
                if (r == null || r == FAIL) failed.add(a); else rest.add(a);
            }
            if (failed.isEmpty()) return;
            for (Acc a : failed) {
                wipe(a);
                loggedIn.remove(a.id);
                onceDone.remove(a.id);
                result.remove(a.id);
                reason.remove(a.id);
            }
            accounts.clear();
            accounts.addAll(failed);
            accounts.addAll(rest);
            runPages = (failed.size() + perPage - 1) / perPage;
        } else {
            runPages = pageCount();
        }
        running = true;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        showPage(0);
        updateRunTitle();
        Toast.makeText(this, "Navbat bilan kiritish boshlandi", Toast.LENGTH_SHORT).show();
    }

    private void runStep(long now) {
        boolean allDone = !tiles.isEmpty();
        for (Tile t : tiles) {
            if (!result.containsKey(t.acc.id)) allDone = false;
        }
        if (allDone) {
            if (completeAt == 0) completeAt = now + 1500;
            if (now < completeAt) return;
        } else if (now - pageStart < PAGE_TIMEOUT) {
            return;
        } else {
            for (Tile t : tiles) {
                if (!result.containsKey(t.acc.id)) {
                    result.put(t.acc.id, FAIL);
                    reason.put(t.acc.id, loggedIn.contains(t.acc.id)
                            ? "javob kelmadi" : "login maydoni topilmadi yoki sayt ochilmadi");
                }
            }
        }
        if (page + 1 < runPages) {
            showPage(page + 1);
            updateRunTitle();
        } else {
            finishRun();
        }
    }

    private int okCount() {
        int n = 0;
        for (Acc a : accounts) {
            Integer r = result.get(a.id);
            if (r != null && r == OK) n++;
        }
        return n;
    }

    private void updateRunTitle() {
        if (titleView == null) return;
        int ok = okCount();
        if (running) titleView.setText("Kiritilmoqda: " + ok + "/" + accounts.size());
        else if (!result.isEmpty()) titleView.setText(baseTitle + " · " + ok + "/" + accounts.size() + " ✓");
        else titleView.setText(baseTitle);
    }

    private void finishRun() {
        running = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        updateRunTitle();
        showResultDialog();
    }

    private void showResultDialog() {
        StringBuilder sb = new StringBuilder();
        int ok = okCount(), failed = 0;
        for (Acc a : accounts) {
            Integer r = result.get(a.id);
            if (r == null || r == FAIL) {
                failed++;
                String why = reason.get(a.id);
                sb.append("✗ ").append(a.name).append(" — ").append(why == null ? "kirilmadi" : why).append("\n");
            }
        }
        String msg = accounts.size() + " ta o'quvchidan " + ok + " tasi kirdi.";
        if (failed > 0) msg += "\n\nKira olmadi:\n" + sb;
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(failed == 0 ? "Hammasi kirdi ✓" : "Natija")
                .setMessage(msg)
                .setPositiveButton("Yopish", null);
        if (failed > 0) b.setNeutralButton("Kira olmaganlarni qayta", (d, w) -> startRun(true));
        b.show();
    }

    // ------------------------------------------------ ketma-ket (bittadan)
    private int seqHoldSec() {
        return getSharedPreferences("sinf_data", MODE_PRIVATE).getInt("seq_hold", 60);
    }

    private void startSeqRun() {
        for (Acc a : accounts) {
            loggedIn.remove(a.id);
            onceDone.remove(a.id);
            result.remove(a.id);
            reason.remove(a.id);
        }
        savedPerPage = perPage;
        perPage = 1;
        runPages = accounts.size();
        seqMode = true;
        running = false;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        showOverlay(true);
        showPage(0);
        int mins = Math.max(1, Math.round(accounts.size() * (seqHoldSec() + 12) / 60f));
        Toast.makeText(this, "Ketma-ket boshlandi — taxminan " + mins + " daqiqa", Toast.LENGTH_LONG).show();
    }

    private void stopSeqRun() {
        seqMode = false;
        perPage = savedPerPage;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        showOverlay(false);
        resetSeqLayout();
        showPage(0);
        updateRunTitle();
    }

    /** Seq rejimida: haqiqiy sayt suriladigan, kattalashtiriladigan kichik oynachada ko'rinadi. */
    private void applySeqLayout() {
        if (seqW == 0) { seqW = dp(180); seqH = dp(270); }
        GradientDrawable frame = new GradientDrawable();
        frame.setColor(Color.WHITE);
        frame.setCornerRadius(dp(14));
        bodyWrap.setBackground(frame);
        bodyWrap.setClipToOutline(true);
        bodyWrap.setElevation(dp(12));
        bodyWrap.setPadding(dp(3), dp(3), dp(3), dp(3));

        if (dragHandle == null) {
            // Yuqori chizig'idan ushlab surish
            dragHandle = new View(this);
            final float[] d = new float[4];
            dragHandle.setOnTouchListener((v, e) -> {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        d[0] = e.getRawX(); d[1] = e.getRawY(); d[2] = seqX; d[3] = seqY; return true;
                    case MotionEvent.ACTION_MOVE:
                        seqX = (int) (d[2] + (e.getRawX() - d[0]));
                        seqY = (int) (d[3] + (e.getRawY() - d[1]));
                        positionCard(); return true;
                }
                return false;
            });
            // Pastki-o'ng burchakdan ushlab kattalashtirish
            resizeHandle = new View(this);
            GradientDrawable rb = new GradientDrawable();
            rb.setColor(Color.parseColor("#1F4D3A"));
            rb.setCornerRadius(dp(8));
            resizeHandle.setBackground(rb);
            final float[] z = new float[4];
            resizeHandle.setOnTouchListener((v, e) -> {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        z[0] = e.getRawX(); z[1] = e.getRawY(); z[2] = seqW; z[3] = seqH; return true;
                    case MotionEvent.ACTION_MOVE:
                        seqW = (int) (z[2] + (e.getRawX() - z[0]));
                        seqH = (int) (z[3] + (e.getRawY() - z[1]));
                        positionCard(); return true;
                }
                return false;
            });
        }
        FrameLayout.LayoutParams dh = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34));
        dh.gravity = Gravity.TOP;
        if (dragHandle.getParent() == null) bodyWrap.addView(dragHandle, dh); else dragHandle.setLayoutParams(dh);
        FrameLayout.LayoutParams rh = new FrameLayout.LayoutParams(dp(30), dp(30));
        rh.gravity = Gravity.END | Gravity.BOTTOM;
        rh.setMargins(0, 0, dp(2), dp(2));
        if (resizeHandle.getParent() == null) bodyWrap.addView(resizeHandle, rh); else resizeHandle.setLayoutParams(rh);
        dragHandle.setVisibility(View.VISIBLE);
        resizeHandle.setVisibility(View.VISIBLE);
        positionCard();
    }

    private void positionCard() {
        int sw = stage.getWidth(), sh = stage.getHeight();
        if (sw == 0 || sh == 0) { stage.post(this::positionCard); return; }
        seqW = Math.max(dp(120), Math.min(seqW, sw));
        seqH = Math.max(dp(150), Math.min(seqH, sh));
        if (seqX < 0) seqX = sw - seqW - dp(10);
        if (seqY < 0) seqY = dp(8);
        seqX = Math.max(0, Math.min(seqX, sw - seqW));
        seqY = Math.max(0, Math.min(seqY, sh - seqH));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(seqW, seqH);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = seqX;
        lp.topMargin = seqY;
        bodyWrap.setLayoutParams(lp);
    }

    private void resetSeqLayout() {
        if (dragHandle != null) dragHandle.setVisibility(View.GONE);
        if (resizeHandle != null) resizeHandle.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        bodyWrap.setLayoutParams(lp);
        bodyWrap.setBackground(null);
        bodyWrap.setElevation(0);
        bodyWrap.setPadding(0, 0, 0, 0);
    }

    private void seqStep(long now) {
        if (tiles.isEmpty()) return;
        Tile t = tiles.get(0);

        // "Chiqildi" lavhasini bir oz ko'rsatib, keyin keyingisiga o'tamiz
        if (leavingAt > 0) {
            if (now < leavingAt) return;
            leavingAt = 0;
            keep(t);
            loggedIn.remove(t.acc.id);
            if (page + 1 < runPages) {
                showPage(page + 1);
            } else {
                finishSeqRun();
            }
            return;
        }

        boolean haveResult = result.containsKey(t.acc.id);
        if (!haveResult) {
            if (now - pageStart < PAGE_TIMEOUT) {        // hali kirishga urinilmoqda
                overlayUpdate(t, "login", 0);
                return;
            }
            result.put(t.acc.id, FAIL);
            reason.put(t.acc.id, loggedIn.contains(t.acc.id)
                    ? "javob kelmadi" : "login maydoni topilmadi yoki sayt ochilmadi");
        }
        boolean fail = result.get(t.acc.id) == FAIL;
        if (fail) {
            overlayUpdate(t, "fail", 0);
            leavingAt = now + 1600;
            return;
        }
        if (holdUntil == 0) holdUntil = now + seqHoldSec() * 1000L;   // kirgach, ushlab turish boshlanadi
        if (now < holdUntil) {
            int hold = seqHoldSec();
            int sec = (int) ((holdUntil - now + 999) / 1000);
            int elapsed = hold - sec;
            // 1 daqiqa ichida sahifani ikki marta yangilaymiz
            if (seqReloads < 1 && elapsed >= hold / 3) {
                seqReloads = 1;
                if (t.web != null) t.web.reload();
            } else if (seqReloads < 2 && elapsed >= hold * 2 / 3) {
                seqReloads = 2;
                if (t.web != null) t.web.reload();
            }
            overlayUpdate(t, "in", sec);
            return;
        }
        // Vaqt tugadi — chiqamiz
        overlayUpdate(t, "out", 0);
        leavingAt = now + 1100;
    }

    private void finishSeqRun() {
        seqMode = false;
        perPage = savedPerPage;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        overlayDone();
        handler.postDelayed(() -> {
            showOverlay(false);
            resetSeqLayout();
            showPage(0);
            showResultDialog();
        }, 1600);
    }

    // ------------------------------------------------ animatsion ekran (overlay)
    private void showOverlay(boolean show) {
        if (show) {
            if (overlay == null) {
                overlay = new WebView(this);
                overlay.setBackgroundColor(Color.parseColor("#122a21"));
                overlay.getSettings().setJavaScriptEnabled(true);
                overlay.setWebViewClient(new WebViewClient());
                stage.addView(overlay, 0, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            overlay.loadUrl("file:///android_asset/seq.html");
            overlay.setVisibility(View.VISIBLE);
        } else if (overlay != null) {
            overlay.setVisibility(View.GONE);
            overlay.loadUrl("about:blank");
        }
    }

    private void overlayUpdate(Tile t, String phase, int sec) {
        if (titleView != null) {
            titleView.setText((page + 1) + "/" + accounts.size()
                    + ("in".equals(phase) ? " · chiqishiga " + sec + "s" : ""));
        }
        if (overlay == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("name", t.acc.name);
            o.put("phase", phase);
            o.put("sec", sec);
            o.put("hold", seqHoldSec());
            o.put("index", page);
            o.put("total", accounts.size());
            o.put("ok", okCount());
            overlay.evaluateJavascript("window.seqUpdate && seqUpdate(" + o + ")", null);
        } catch (Exception ignored) {
        }
    }

    private void overlayDone() {
        if (overlay == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("phase", "done");
            o.put("ok", okCount());
            o.put("total", accounts.size());
            o.put("index", accounts.size() - 1);
            overlay.evaluateJavascript("window.seqUpdate && seqUpdate(" + o + ")", null);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------ menyular
    private void showTileMenu(View anchor, Tile t) {
        if (t.web == null) return;
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, expanded == t ? "Kichraytirish" : "Kattalashtirish");
        pm.getMenu().add(0, 2, 1, "Login va parolni to'ldirish");
        pm.getMenu().add(0, 3, 2, "Sahifani yangilash");
        pm.getMenu().add(0, 4, 3, "Loginni nusxalash");
        pm.getMenu().add(0, 5, 4, "Parolni nusxalash");
        pm.getMenu().add(0, 6, 5, "Chiqib, qaytadan kirish");
        pm.getMenu().add(0, 7, 6, "Sessiya holati");
        pm.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: toggleExpand(t); break;
                case 2: fill(t, true); break;
                case 3: t.web.reload(); break;
                case 4: copy(t.acc.login, "Login nusxalandi"); break;
                case 5: copy(t.acc.pass, "Parol nusxalandi"); break;
                case 7: {
                    String info;
                    try { info = Web.sessionInfo(this, profileName(t.acc), ProfileStore.getInstance().getOrCreateProfile(profileName(t.acc)).getCookieManager(), t.acc.url); }
                    catch (Exception e) { info = "Xato: " + e; }
                    new AlertDialog.Builder(this).setTitle(t.acc.name).setMessage(info).setPositiveButton("Yopish", null).show();
                    break;
                }
                case 6:
                    wipe(t.acc);
                    loggedIn.remove(t.acc.id);
                    onceDone.remove(t.acc.id);
                    result.remove(t.acc.id);
                    reason.remove(t.acc.id);
                    t.submits = 0;
                    t.sawLogin = false;
                    t.ready = false;
                    t.nextAt = 0;
                    setStatus(t);
                    t.web.loadUrl(t.acc.url);
                    break;
            }
            return true;
        });
        pm.show();
    }

    private void showMainMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 20, 0, running ? "■ Navbat bilan kiritishni to'xtatish" : "▶ Navbat bilan hammasini kiritish");
        int hs = seqHoldSec();
        String hl = hs % 60 == 0 ? (hs / 60) + " daqiqa" : hs + " soniya";
        pm.getMenu().add(0, 21, 1, seqMode ? "■ Ketma-ketni to'xtatish" : "▶ Ketma-ket (bittadan, " + hl + ")");
        android.view.SubMenu hold = pm.getMenu().addSubMenu(0, 940, 2, "Ketma-ket: har biri qancha tursin…");
        int[] secs = {30, 60, 120, 300};
        String[] labs = {"30 soniya", "1 daqiqa", "2 daqiqa", "5 daqiqa"};
        for (int i = 0; i < secs.length; i++) {
            android.view.MenuItem mi = hold.add(7, 941 + i, i, labs[i]);
            mi.setChecked(seqHoldSec() == secs[i]);
        }
        hold.setGroupCheckable(7, true, true);
        pm.getMenu().add(0, 2, 0, "Ekranda 2 ta");
        pm.getMenu().add(0, 4, 1, "Ekranda 4 ta");
        pm.getMenu().add(0, 6, 2, "Ekranda 6 ta");
        pm.getMenu().add(0, 10, 3, "Hammasini yangilash");
        pm.getMenu().add(0, 30, 3, "Yengil rejim (rasmsiz, tezroq)").setCheckable(true).setChecked(lightMode());
        AutoRefresh.addSubMenu(this, pm.getMenu(), 4);
        pm.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (AutoRefresh.handle(this, id)) {
                if (id >= 900) {
                    for (Tile t : tiles) {
                        if (t.ready) schedule(t);
                    }
                    Toast.makeText(this, AutoRefresh.label(this), Toast.LENGTH_SHORT).show();
                }
            } else if (id == 20) {
                if (seqMode) stopSeqRun();
                if (running) {
                    running = false;
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    updateRunTitle();
                } else {
                    startRun(false);
                }
            } else if (id == 21) {
                if (seqMode) stopSeqRun();
                else { running = false; startSeqRun(); }
            } else if (id >= 941 && id <= 944) {
                int[] ss = {30, 60, 120, 300};
                getSharedPreferences("sinf_data", MODE_PRIVATE).edit().putInt("seq_hold", ss[id - 941]).apply();
            } else if (id == 940) {
                // submenu sarlavhasi — hech narsa
            } else if (id == 30) {
                boolean light = !lightMode();
                getSharedPreferences("sinf_data", MODE_PRIVATE).edit().putBoolean("grid_light", light).apply();
                for (Tile t : tiles) {
                    if (t.web == null) continue;
                    t.web.getSettings().setBlockNetworkImage(light);
                    if (!light) t.web.reload();
                }
                Toast.makeText(this, light ? "Yengil rejim yoqildi: rasmlar yuklanmaydi (captcha rasmi bundan mustasno)" : "Rasmlar yana ko'rsatiladi",
                        Toast.LENGTH_SHORT).show();
            } else if (id == 10) {
                for (Tile t : tiles) if (t.web != null) t.web.reload();
            } else if (seqMode) {
                Toast.makeText(this, "Avval ketma-ketni to'xtating", Toast.LENGTH_SHORT).show();
            } else {
                int first = page * perPage;
                perPage = id;
                getSharedPreferences("sinf_data", MODE_PRIVATE).edit().putInt("grid_per_page", id).apply();
                if (running) runPages = pageCount();
                showPage(first / perPage);
            }
            return true;
        });
        pm.show();
    }

    // ------------------------------------------------ yordamchi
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

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void destroyTiles() {
        if (body != null) body.removeAllViews();
        for (Tile t : tiles) {
            t.alive = false;
            t.header = null;
            if (t.web != null) {
                keep(t);
                t.web.stopLoading();
                t.web.destroy();
                t.web = null;
            }
        }
        tiles.clear();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Navbat bilan kiritish ketayotgan bo'lsa, fonda ham davom etadi; aks holda batareyani tejaymiz
        // Ilova yopib yuborilsa ham kirilgan sessiyalar diskda qolsin
        for (Tile t : tiles) keep(t);
        if (!running && !seqMode) {
            handler.removeCallbacks(ticker);
            for (Tile t : tiles) if (t.web != null) t.web.onPause();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        for (Tile t : tiles) if (t.web != null) t.web.onResume();
        if (!accounts.isEmpty()) {
            handler.removeCallbacks(ticker);
            handler.postDelayed(ticker, 1000);
        }
    }

    @Override
    public void onBackPressed() {
        if (expanded != null) toggleExpand(expanded);
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        destroyTiles();
        if (overlay != null) {
            overlay.destroy();
            overlay = null;
        }
        super.onDestroy();
    }
}
