package uz.sinf.parollar;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.webkit.Profile;
import androidx.webkit.ProfileStore;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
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
        int submits = 0;
    }

    private final List<Acc> accounts = new ArrayList<>();
    private final List<Tile> tiles = new ArrayList<>();
    private final Set<String> loggedIn = new HashSet<>();
    private LinearLayout body;
    private TextView pageLabel;
    private int perPage = 4, page = 0;
    private Tile expanded;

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

        // Har safar toza holatdan boshlaymiz
        for (Acc a : accounts) wipe(a);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#DDE5DF"));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.parseColor(GREEN));
        bar.setPadding(dp(8), dp(6), dp(4), dp(6));

        TextView title = new TextView(this);
        title.setText(getIntent().getStringExtra("title"));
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

        root.addView(bar);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        showPage(0);
    }

    // ------------------------------------------------ profillar
    private String profileName(Acc a) {
        return "acc_" + a.id;
    }

    private void wipe(Acc a) {
        try {
            Profile p = ProfileStore.getInstance().getOrCreateProfile(profileName(a));
            p.getCookieManager().removeAllCookies(null);
            p.getCookieManager().flush();
            p.getWebStorage().deleteAllData();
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

        t.web = new WebView(this);
        WebViewCompat.setProfile(t.web, profileName(a));
        WebSettings s = t.web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSaveFormData(false);
        t.web.addJavascriptInterface(new TileBridge(t), "SinfBridge");
        t.web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                if (!loggedIn.contains(a.id)) fill(t, false);
            }
        });

        t.box.addView(head);
        t.box.addView(t.web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        t.web.loadUrl(a.url);
        return t;
    }

    private void setStatus(Tile t) {
        boolean ok = loggedIn.contains(t.acc.id);
        t.header.setText((ok ? "✓ " : "") + t.acc.name);
    }

    private void fill(Tile t, boolean manual) {
        if (manual) t.submits = 0;
        t.web.evaluateJavascript(Autofill.build(t.acc.login, t.acc.pass, t.submits < 2, manual), null);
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
        public void passFilled() {
            runOnUiThread(() -> {
                loggedIn.add(t.acc.id);
                if (t.header != null) setStatus(t);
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

    // ------------------------------------------------ menyular
    private void showTileMenu(View anchor, Tile t) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, expanded == t ? "Kichraytirish" : "Kattalashtirish");
        pm.getMenu().add(0, 2, 1, "Login va parolni to'ldirish");
        pm.getMenu().add(0, 3, 2, "Sahifani yangilash");
        pm.getMenu().add(0, 4, 3, "Loginni nusxalash");
        pm.getMenu().add(0, 5, 4, "Parolni nusxalash");
        pm.getMenu().add(0, 6, 5, "Chiqib, qaytadan kirish");
        pm.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: toggleExpand(t); break;
                case 2: fill(t, true); break;
                case 3: t.web.reload(); break;
                case 4: copy(t.acc.login, "Login nusxalandi"); break;
                case 5: copy(t.acc.pass, "Parol nusxalandi"); break;
                case 6:
                    wipe(t.acc);
                    loggedIn.remove(t.acc.id);
                    t.submits = 0;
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
        pm.getMenu().add(0, 2, 0, "Ekranda 2 ta");
        pm.getMenu().add(0, 4, 1, "Ekranda 4 ta");
        pm.getMenu().add(0, 6, 2, "Ekranda 6 ta");
        pm.getMenu().add(0, 10, 3, "Hammasini yangilash");
        pm.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == 10) {
                for (Tile t : tiles) t.web.reload();
            } else {
                int first = page * perPage;
                perPage = id;
                getSharedPreferences("sinf_data", MODE_PRIVATE).edit().putInt("grid_per_page", id).apply();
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
            t.header = null;
            t.web.stopLoading();
            t.web.destroy();
        }
        tiles.clear();
    }

    @Override
    public void onBackPressed() {
        if (expanded != null) toggleExpand(expanded);
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        destroyTiles();
        for (Acc a : accounts) wipe(a);
        super.onDestroy();
    }
}
