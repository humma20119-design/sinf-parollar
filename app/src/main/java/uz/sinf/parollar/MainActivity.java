package uz.sinf.parollar;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Environment;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.provider.Settings;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import java.io.File;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.RenderProcessGoneDetail;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Bosh oyna: sinflar va akkauntlar (assets/index.html). */
public class MainActivity extends Activity {

    private static final String REPO = "humma20119-design/sinf-parollar";
    /** Faqat tayyor APK'lar turadigan ochiq repo (kod yopiq repoda). */
    private static final String RELEASES = "humma20119-design/svu-ilova";
    private static final String KEY_ALIAS = "sinf_parollar_key";
    private static final int REQ_EXPORT = 11, REQ_IMPORT = 12, REQ_SHEET = 13;

    private WebView web;
    private SharedPreferences prefs;
    private String pendingExport;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.parseColor("#1F4D3A"));
        prefs = getSharedPreferences("sinf_data", MODE_PRIVATE);
        // Android 13+: fonda sessiyalar yangilanayotganini ko'rsatish uchun bildirishnoma ruxsati (bir marta so'raladi)
        if (android.os.Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("asked_notif", false)
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("asked_notif", true).apply();
            try { requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 77); } catch (Exception ignored) {}
        }
        if (!License.isActive(this)) {
            startActivity(new Intent(this, LicenseActivity.class));
            finish();
            return;
        }

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                checkUpdate();
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                // Ekran jarayoni qulasa, ilova yopilmasin — oynani qayta yaratamiz
                view.destroy();
                recreate();
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "Android");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.goBack && window.goBack()", value -> {
            if (!"true".equals(value)) MainActivity.super.onBackPressed();
        });
    }

    // ------------------------------------------------ shifrlangan saqlash
    private SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(KEY_ALIAS, null)).getSecretKey();
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    private String encrypt(String plain) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = c.getIV();
        byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
    }

    private String decrypt(String blob) throws Exception {
        String[] p = blob.split(":");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
        return new String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
    }

    private synchronized String loadData() {
        String enc = prefs.getString("data_enc", null);
        if (enc != null) {
            try {
                return decrypt(enc);
            } catch (Exception e) {
                // Shifr ochilmasa, eski blobni yo'qotmaslik uchun alohida saqlab qo'yamiz
                prefs.edit().putString("data_enc_broken_" + System.currentTimeMillis(), enc).commit();
            }
        }
        String plain = prefs.getString("data", null);
        if (plain != null) {
            saveData(plain); // eski versiyadan ko'chirish
            return plain;
        }
        return "{\"classes\":[]}";
    }

    private synchronized void saveData(String json) {
        snapshotBeforeChange();
        try {
            prefs.edit().putString("data_enc", encrypt(json)).remove("data").commit();
        } catch (Exception e) {
            // Keystore ishlamasa, ma'lumot yo'qolmasin
            prefs.edit().putString("data", json).commit();
        }
    }

    // ------------------------------------------------ avtomatik nusxalar (7 kun)
    private static final String SNAP = "snap_";

    /** Har kuni birinchi o'zgarishdan oldingi holatni saqlab qo'yadi. */
    private void snapshotBeforeChange() {
        String cur = prefs.getString("data_enc", null);
        if (cur == null) return;
        String today = SNAP + new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
        if (prefs.contains(today)) return;
        SharedPreferences.Editor ed = prefs.edit().putString(today, cur);
        List<String> keys = snapshotKeys();
        keys.add(today);
        Collections.sort(keys);
        while (keys.size() > 7) ed.remove(keys.remove(0));
        ed.commit();
    }

    private List<String> snapshotKeys() {
        List<String> keys = new ArrayList<>();
        for (String k : prefs.getAll().keySet()) if (k.startsWith(SNAP)) keys.add(k);
        Collections.sort(keys);
        return keys;
    }

    // ------------------------------------------------ zaxira fayllar
    @Override
    protected void onActivityResult(int req, int res, Intent intent) {
        super.onActivityResult(req, res, intent);
        if (res != RESULT_OK || intent == null || intent.getData() == null) {
            if (req == REQ_EXPORT) js("window.onExported && window.onExported(false)");
            return;
        }
        Uri uri = intent.getData();
        if (req == REQ_EXPORT && pendingExport != null) {
            try (OutputStream os = getContentResolver().openOutputStream(uri, "wt")) {
                os.write(pendingExport.getBytes(StandardCharsets.UTF_8));
                js("window.onExported && window.onExported(true)");
            } catch (Exception e) {
                js("window.onExported && window.onExported(false)");
            }
            pendingExport = null;
        } else if (req == REQ_SHEET) {
            readSheet(uri);
        } else if (req == REQ_IMPORT) {
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                String text = bo.toString("UTF-8");
                js("window.onImport && window.onImport(" + JSONObject.quote(text) + ")");
            } catch (Exception e) {
                toast("Faylni o'qib bo'lmadi");
            }
        }
    }

    // ------------------------------------------------ Excel/CSV import
    private void readSheet(Uri uri) {
        String name = displayName(uri);
        new Thread(() -> {
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                java.util.List<String[]> rows = Sheet.parse(bo.toByteArray(), name, getCacheDir());
                JSONArray arr = new JSONArray();
                for (String[] r : rows) {
                    JSONArray one = new JSONArray();
                    one.put(r.length > 0 ? r[0] : "");
                    one.put(r.length > 1 ? r[1] : "");
                    one.put(r.length > 2 ? r[2] : "");
                    arr.put(one);
                }
                js("window.onSheetRows && window.onSheetRows(" + JSONObject.quote(arr.toString()) + ")");
            } catch (Exception e) {
                toast("Faylni o'qib bo'lmadi");
            }
        }).start();
    }

    private String displayName(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) {
        }
        return uri.getLastPathSegment();
    }

    // ------------------------------------------------ yangilanish
    private void checkUpdate() {
        new Thread(() -> {
            HttpURLConnection con = null;
            try {
                con = (HttpURLConnection) new URL("https://api.github.com/repos/" + RELEASES + "/releases/latest").openConnection();
                con.setConnectTimeout(8000);
                con.setReadTimeout(8000);
                if (con.getResponseCode() != 200) {
                    con.disconnect();
                    con = (HttpURLConnection) new URL("https://api.github.com/repos/" + REPO + "/releases/latest").openConnection();
                }
                con.setConnectTimeout(8000);
                con.setReadTimeout(8000);
                con.setRequestProperty("Accept", "application/vnd.github+json");
                if (con.getResponseCode() != 200) return;
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                try (InputStream is = con.getInputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                }
                JSONObject rel = new JSONObject(bo.toString("UTF-8"));
                String tag = rel.optString("tag_name", "");
                long latest = Long.parseLong(tag.replaceAll("[^0-9]", ""));
                if (latest <= BuildInfo.code(MainActivity.this)) return;
                JSONArray assets = rel.optJSONArray("assets");
                String url = rel.optString("html_url");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.getJSONObject(i);
                        if (a.optString("name").endsWith(".apk")) url = a.optString("browser_download_url");
                    }
                }
                String fu = url;
                runOnUiThread(() -> js("window.showUpdate && window.showUpdate(" + JSONObject.quote("1." + latest)
                        + "," + JSONObject.quote(fu) + ")"));
            } catch (Exception ignored) {
            } finally {
                if (con != null) con.disconnect();
            }
        }).start();
    }

    private void js(String code) {
        runOnUiThread(() -> web.evaluateJavascript(code, null));
    }

    // ------------------------------------------------ bir tugmali yangilash
    private long updateDownloadId = -1;

    private void installUpdate(String url) {
        if (url == null || !url.startsWith("https://")) {
            openUpdatePage(url);
            return;
        }
        try {
            File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            File apk = new File(dir, "svu-update.apk");
            if (apk.exists()) apk.delete();

            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            r.setTitle("SVU yangilanmoqda");
            r.setMimeType("application/vnd.android.package-archive");
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
            r.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, "svu-update.apk");

            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            updateDownloadId = dm.enqueue(r);
            Toast.makeText(this, "Yangilanish yuklab olinmoqda…", Toast.LENGTH_SHORT).show();

            BroadcastReceiver rec = new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                    if (id != updateDownloadId) return;
                    try { unregisterReceiver(this); } catch (Exception ignored) {}
                    installApk(apk);
                }
            };
            ContextCompat.registerReceiver(this, rec,
                    new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                    ContextCompat.RECEIVER_EXPORTED);
        } catch (Exception e) {
            openUpdatePage(url);
        }
    }

    private void installApk(File apk) {
        if (apk == null || !apk.exists()) {
            toast("Yangilanish yuklanmadi");
            return;
        }
        // Android 8+: noma'lum manbadan o'rnatishga ruxsat kerak
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            toast("Ilovaga o'rnatishga ruxsat bering, so'ng «Yangilash»ni qayta bosing");
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {
            }
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apk);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("O'rnatib bo'lmadi");
        }
    }

    private void openUpdatePage(String url) {
        if (url != null && url.startsWith("https://")) {
            runOnUiThread(() -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))));
        }
    }

    private void toast(String t) {
        runOnUiThread(() -> Toast.makeText(this, t, Toast.LENGTH_SHORT).show());
    }

    // ------------------------------------------------ JS ko'prigi
    private class Bridge {
        @JavascriptInterface
        public String load() {
            return loadData();
        }

        @JavascriptInterface
        public void save(String json) {
            saveData(json);
        }

        @JavascriptInterface
        public void open(String url, String login, String pass, String name) {
            runOnUiThread(() -> {
                Intent i = new Intent(MainActivity.this, BrowserActivity.class);
                i.putExtra("url", url);
                i.putExtra("login", login);
                i.putExtra("pass", pass);
                i.putExtra("name", name);
                startActivity(i);
            });
        }

        @JavascriptInterface
        public void openGrid(String accountsJson, String title) {
            startGrid(accountsJson, title, false);
        }

        @JavascriptInterface
        public void openGridAuto(String accountsJson, String title) {
            startGrid(accountsJson, title, true);
        }

        @JavascriptInterface
        public void openGridSeq(String accountsJson, String title) {
            runOnUiThread(() -> {
                Intent i = new Intent(MainActivity.this, GridActivity.class);
                i.putExtra("accounts", accountsJson);
                i.putExtra("title", title);
                i.putExtra("seq", true);
                startActivity(i);
            });
        }

        private void startGrid(String accountsJson, String title, boolean auto) {
            runOnUiThread(() -> {
                Intent i = new Intent(MainActivity.this, GridActivity.class);
                i.putExtra("accounts", accountsJson);
                i.putExtra("title", title);
                i.putExtra("auto", auto);
                startActivity(i);
            });
        }

        @JavascriptInterface
        public void copy(String text) {
            runOnUiThread(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData clip = ClipData.newPlainText("sinf", text);
                if (Build.VERSION.SDK_INT >= 24) {
                    PersistableBundle extras = new PersistableBundle();
                    extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                    clip.getDescription().setExtras(extras);
                }
                cm.setPrimaryClip(clip);
            });
        }

        @JavascriptInterface
        public void exportBackup(String json) {
            runOnUiThread(() -> {
                pendingExport = json;
                String date = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("application/json");
                i.putExtra(Intent.EXTRA_TITLE, "sinf-parollar-zaxira-" + date + ".json");
                startActivityForResult(i, REQ_EXPORT);
            });
        }

        @JavascriptInterface
        public void pickSheet() {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "application/vnd.ms-excel", "text/csv", "text/comma-separated-values", "text/plain"});
                startActivityForResult(i, REQ_SHEET);
            });
        }

        @JavascriptInterface
        public void importBackup() {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(i, REQ_IMPORT);
            });
        }

        @JavascriptInterface
        public String snapshots() {
            JSONArray out = new JSONArray();
            List<String> keys = snapshotKeys();
            for (int i = keys.size() - 1; i >= 0; i--) {
                String k = keys.get(i);
                try {
                    JSONObject d = new JSONObject(decrypt(prefs.getString(k, "")));
                    JSONArray cls = d.optJSONArray("classes");
                    int accs = 0;
                    if (cls != null) for (int j = 0; j < cls.length(); j++) {
                        JSONArray a = cls.getJSONObject(j).optJSONArray("accounts");
                        if (a != null) accs += a.length();
                    }
                    String day = k.substring(SNAP.length());
                    out.put(new JSONObject()
                            .put("key", k)
                            .put("date", day.substring(6, 8) + "." + day.substring(4, 6) + "." + day.substring(0, 4))
                            .put("classes", cls == null ? 0 : cls.length())
                            .put("accounts", accs));
                } catch (Exception ignored) {
                }
            }
            return out.toString();
        }

        @JavascriptInterface
        public void restoreSnapshot(String key) {
            if (key == null || !key.startsWith(SNAP)) return;
            try {
                String text = decrypt(prefs.getString(key, ""));
                js("window.onImport && window.onImport(" + JSONObject.quote(text) + ")");
            } catch (Exception e) {
                toast("Nusxani ochib bo'lmadi");
            }
        }

        @JavascriptInterface
        public String lastCrash() {
            return prefs.getString("last_crash", "");
        }

        @JavascriptInterface
        public void clearCrash() {
            prefs.edit().remove("last_crash").apply();
        }

        @JavascriptInterface
        public String version() {
            return BuildInfo.version(MainActivity.this);
        }

        @JavascriptInterface
        public void openKeys() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, LicenseActivity.class).putExtra("admin", true)));
        }

        @JavascriptInterface
        public boolean keepAliveOn() {
            return KeepAlivePing.enabled(MainActivity.this);
        }

        @JavascriptInterface
        public void setKeepAlive(boolean on) {
            KeepAlivePing.setEnabled(MainActivity.this, on);
        }

        @JavascriptInterface
        public String keepAliveStatus() {
            return KeepAlive.statusJson(MainActivity.this);
        }

        @JavascriptInterface
        public void keepAliveNow() {
            runOnUiThread(() -> {
                if (!KeepAliveService.start(MainActivity.this)) KeepAlive.runOnce(MainActivity.this, () -> {});
            });
        }

        @JavascriptInterface
        public String keepAliveLast() {
            long t = getSharedPreferences("sinf_data", MODE_PRIVATE).getLong("keepalive_last", 0);
            if (t == 0) return "";
            long m = (System.currentTimeMillis() - t) / 60000;
            return m < 1 ? "hozirgina" : m + " daqiqa oldin";
        }

        @JavascriptInterface
        public int classLimit() {
            return License.classLimit(MainActivity.this);
        }

        @JavascriptInterface
        public String deviceCode() {
            return License.deviceCode(MainActivity.this);
        }

        @JavascriptInterface
        public int applyClassKey(String key) {
            return License.applyClassKey(MainActivity.this, key);
        }

        @JavascriptInterface
        public String licenseInfo() {
            String e = License.expiryOf(MainActivity.this);
            return "0".equals(e) ? "cheksiz" : (e.length() == 8 ? e.substring(6) + "." + e.substring(4, 6) + "." + e.substring(0, 4) + " gacha" : "");
        }

        @JavascriptInterface
        public void installUpdate(String url) {
            runOnUiThread(() -> MainActivity.this.installUpdate(url));
        }

        @JavascriptInterface
        public void openUrl(String url) {
            if (url == null || !url.startsWith("https://")) return;
            runOnUiThread(() -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))));
        }
    }
}
