package uz.sinf.parollar;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.webkit.CookieManager;

import androidx.webkit.ProfileStore;

import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Saqlangan sessiyalarni "tirik" ushlab turadi: ilova yopiq bo'lsa ham
 * har 5 daqiqada (KeepAlivePing budilnigi; bu ish — 20 daqiqalik zaxira) har bir akkaunt nomidan saytga bitta yengil so'rov yuboradi.
 * Ko'p saytlar sessiyani faqat harakatsizlik sababli o'chiradi — shu so'rov
 * bunga yo'l qo'ymaydi. Sayt yangi cookie bersa, u akkaunt profiliga yoziladi.
 */
public class KeepAlive extends JobService {

    private static final int JOB_ID = 7301;
    private static final long PERIOD = 20 * 60 * 1000L;
    /** Shuncha kun ochilmagan akkaunt endi tirik ushlanmaydi. */
    private static final long FORGET_AFTER = 30L * 24 * 60 * 60 * 1000;
    private static final String KEY = "keepalive";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("sinf_data", Context.MODE_PRIVATE);
    }

    /** Akkaunt brauzeri yopilganda chaqiriladi: qaysi profilni, qaysi sahifa orqali tirik ushlashni eslab qoladi. */
    static void remember(Context c, String profile, String url, String ua) {
        remember(c, profile, url, ua, null, null, null);
    }

    /** Ism/login/parol bilan: ko'rinmas brauzer sessiya tugaganini ko'rsa, o'zi qayta kira oladi. */
    static void remember(Context c, String profile, String url, String ua, String name, String login, String pass) {
        if (profile == null || url == null || !url.startsWith("http")) return;
        if (looksLikeLogout(url)) return;
        try {
            JSONObject all = new JSONObject(prefs(c).getString(KEY, "{}"));
            JSONObject old = all.optJSONObject(profile);
            JSONObject e = old != null ? old : new JSONObject();
            e.put("url", url);
            if (name != null) e.put("name", name);
            if (login != null) e.put("login", login);
            if (pass != null) e.put("pass", pass);
            e.put("st", "ok");
            e.put("st_t", System.currentTimeMillis());
            e.put("ua", ua == null ? "" : ua);
            e.put("t", System.currentTimeMillis());
            all.put(profile, e);
            prefs(c).edit().putString(KEY, all.toString()).apply();
        } catch (Exception ignored) {
        }
        schedule(c);
        KeepAlivePing.arm(c);
    }

    static void schedule(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null || js.getPendingJob(JOB_ID) != null) return;
            js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(c, KeepAlive.class))
                    .setPeriodic(PERIOD)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build());
        } catch (Exception ignored) {
        }
    }

    private static boolean looksLikeLogout(String url) {
        return url.toLowerCase().matches(".*(logout|log-out|signout|sign-out|chiqish|/exit).*");
    }

    // ------------------------------------------------------------ ish

    static final class Item {
        String profile, url, ua, cookie, name, login, pass, st;
        long loginTry;
        final List<String> setCookies = new ArrayList<>();
        String finalUrl;
    }

    private static final Handler main = new Handler(Looper.getMainLooper());

    @Override
    public boolean onStartJob(JobParameters params) {
        return runOnce(this, () -> jobFinished(params, false));
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }

    /** Tirik ushlanadigan sessiyalar ro'yxati (asosiy oqimda; yo'qolgan cookie'lar tiklanadi). */
    static List<Item> collect(Context c) {
        final List<Item> items = new ArrayList<>();
        try {
            JSONObject all = new JSONObject(prefs(c).getString(KEY, "{}"));
            long now = System.currentTimeMillis();
            boolean changed = false;
            for (Iterator<String> it = all.keys(); it.hasNext(); ) {
                String p = it.next();
                JSONObject e = all.optJSONObject(p);
                if (e == null || now - e.optLong("t") > FORGET_AFTER) { it.remove(); changed = true; continue; }
                Item i = new Item();
                i.profile = p;
                i.url = e.optString("url");
                i.ua = e.optString("ua");
                i.name = e.optString("name");
                i.login = e.optString("login");
                i.pass = e.optString("pass");
                i.st = e.optString("st");
                i.loginTry = e.optLong("login_t");
                try {
                    CookieManager pcm = ProfileStore.getInstance().getOrCreateProfile(p).getCookieManager();
                    Web.restoreCookies(c, p, pcm);
                    i.url = Web.home(c, p, i.url);
                    i.cookie = pcm.getCookie(i.url);
                } catch (Exception ex) {
                    continue;
                }
                // Sessiya yo'q va o'zi qayta kira olmaydi — tirik ushlaydigan narsa yo'q
                if (TextUtils.isEmpty(i.cookie) && TextUtils.isEmpty(i.login)) continue;
                items.add(i);
            }
            if (changed) prefs(c).edit().putString(KEY, all.toString()).apply();
        } catch (Exception ignored) {
        }
        return items;
    }

    /** Akkaunt holati: ok — sessiya tirik; relogin — o'zi qayta kirdi; captcha — kirish uchun captcha kerak; dead — sessiya tugagan. */
    static void setStatus(Context c, String profile, String st, boolean loginTried) {
        try {
            JSONObject all = new JSONObject(prefs(c).getString(KEY, "{}"));
            JSONObject e = all.optJSONObject(profile);
            if (e == null) return;
            e.put("st", st);
            e.put("st_t", System.currentTimeMillis());
            if (loginTried) e.put("login_t", System.currentTimeMillis());
            prefs(c).edit().putString(KEY, all.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** Menyu uchun: [{n:ism, s:holat, t:vaqt}] */
    static String statusJson(Context c) {
        org.json.JSONArray out = new org.json.JSONArray();
        try {
            JSONObject all = new JSONObject(prefs(c).getString(KEY, "{}"));
            for (Iterator<String> it = all.keys(); it.hasNext(); ) {
                JSONObject e = all.optJSONObject(it.next());
                if (e == null) continue;
                JSONObject o = new JSONObject();
                String n = e.optString("name");
                o.put("n", TextUtils.isEmpty(n) ? e.optString("login", "?") : n);
                o.put("s", e.optString("st", "ok"));
                o.put("t", e.optLong("st_t", e.optLong("t")));
                out.put(o);
            }
        } catch (Exception ignored) {
        }
        return out.toString();
    }

    static void markDone(Context c) {
        prefs(c).edit().putLong("keepalive_last", System.currentTimeMillis()).apply();
    }

    /**
     * Barcha saqlangan sessiyalarga bittadan yengil so'rov yuboradi (asosiy oqimdan chaqiriladi).
     * Ish fonda tugagach done asosiy oqimda chaqiriladi. Qiladigan ish bo'lmasa false qaytaradi (done chaqirilmaydi).
     */
    static boolean runOnce(Context ctx, Runnable done) {
        final Context c = ctx.getApplicationContext();
        final List<Item> items = collect(c);
        if (items.isEmpty()) return false;

        new Thread(() -> {
            // Bir vaqtda 6 tadan — ko'p akkaunt bo'lsa ham tez tugasin
            java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(Math.min(6, items.size()));
            for (Item i : items) pool.execute(() -> ping(i));
            pool.shutdown();
            try { pool.awaitTermination(45, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            main.post(() -> {
                for (Item i : items) store(c, i);
                prefs(c).edit().putLong("keepalive_last", System.currentTimeMillis()).apply();
                done.run();
            });
        }).start();
        return true;
    }

    /** Saqlangan sessiyalar bormi (5 daqiqalik budilnikni yoqish-o'chirish uchun). */
    static boolean hasSessions(Context c) {
        try { return new JSONObject(prefs(c).getString(KEY, "{}")).length() > 0; } catch (Exception e) { return false; }
    }

    /** Tarmoq oqimida: cookie bilan GET, yo'naltirishlarni qo'lda kuzatib, yangi cookie'larni yig'adi. */
    private static void ping(Item i) {
        String url = i.url, cookie = i.cookie;
        for (int hop = 0; hop < 5 && url != null; hop++) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(10000);
                c.setReadTimeout(10000);
                if (!TextUtils.isEmpty(i.ua)) c.setRequestProperty("User-Agent", i.ua);
                if (!TextUtils.isEmpty(cookie)) c.setRequestProperty("Cookie", cookie);
                c.setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*;q=0.8");
                int code = c.getResponseCode();
                List<String> sc = null;
                for (Map.Entry<String, List<String>> h : c.getHeaderFields().entrySet()) {
                    if (h.getKey() != null && h.getKey().equalsIgnoreCase("Set-Cookie")) sc = h.getValue();
                }
                if (sc != null) {
                    for (String s : sc) i.setCookies.add(url + "\n" + s);
                    cookie = merge(cookie, sc);
                }
                try { c.getInputStream().close(); } catch (Exception ignored) {}
                i.finalUrl = url;
                if (code >= 300 && code < 400) {
                    String loc = c.getHeaderField("Location");
                    if (loc == null) break;
                    url = new URL(new URL(url), loc).toString();
                    if (looksLikeLogout(url)) break;
                } else {
                    break;
                }
            } catch (Exception e) {
                break;
            } finally {
                if (c != null) c.disconnect();
            }
        }
    }

    /** Keyingi yo'naltirish uchun Cookie sarlavhasini yangilaydi. */
    private static String merge(String cookie, List<String> setCookies) {
        java.util.LinkedHashMap<String, String> m = new java.util.LinkedHashMap<>();
        if (cookie != null) for (String p : cookie.split(";")) {
            int k = p.indexOf('=');
            if (k > 0) m.put(p.substring(0, k).trim(), p.substring(k + 1).trim());
        }
        for (String s : setCookies) {
            String nv = s.split(";", 2)[0];
            int k = nv.indexOf('=');
            if (k > 0) m.put(nv.substring(0, k).trim(), nv.substring(k + 1).trim());
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    /** Asosiy oqimda: sayt bergan yangi cookie'larni akkaunt profiliga yozadi. */
    private static void store(Context ctx, Item i) {
        if (i.setCookies.isEmpty()) return;
        // Sayt kirish sahifasiga qaytargan bo'lsa — sessiya o'lgan; uning cookie'lari bilan saqlanganini buzmaymiz
        if (i.finalUrl == null || Web.isLoginUrl(i.finalUrl)) return;
        try {
            CookieManager cm = ProfileStore.getInstance().getOrCreateProfile(i.profile).getCookieManager();
            for (String s : i.setCookies) {
                int nl = s.indexOf('\n');
                cm.setCookie(s.substring(0, nl), s.substring(nl + 1));
            }
            cm.flush();
            Web.saveCookies(ctx, i.profile, cm, i.finalUrl);
        } catch (Exception ignored) {
        }
    }
}
