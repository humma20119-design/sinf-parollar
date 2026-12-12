package uz.sinf.parollar;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.ProfileStore;
import androidx.webkit.WebViewCompat;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Ko'rinmas brauzer: har bir kirilgan akkaunt sahifasini o'z profilida to'liq ochadi
 * (JavaScript ham ishlaydi), xuddi o'quvchi saytga kirib turgandek. Saytdagi "oxirgi faollik"
 * shu orqali yangilanadi. Bir vaqtda 3 ta sahifa, har biri ~12 soniya ochiq turadi.
 * Qisqa muddatli fon xizmati sifatida ishlaydi (Android 14+: shortService, 3 daqiqagacha).
 */
public class KeepAliveService extends Service {

    private static final int NOTIF_ID = 7303;
    private static final int PARALLEL = 3;
    private static final long STAY_MS = 12_000;     // sahifa yuklangach shuncha turadi (skriptlar ishlasin)
    private static final long PAGE_MAX_MS = 40_000; // bitta sahifaga ko'pi bilan
    private static final long TOTAL_MAX_MS = 170_000;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ArrayDeque<KeepAlive.Item> queue = new ArrayDeque<>();
    private int active = 0;
    private boolean running = false;
    private final java.util.Set<WebView> open = new java.util.HashSet<>();
    private android.os.PowerManager.WakeLock wl;

    /** Budilnikdan chaqiriladi. Xizmatni ishga tushirib bo'lmasa false — unda oddiy so'rov yuboriladi. */
    static boolean start(Context c) {
        try {
            Intent i = new Intent(c, KeepAliveService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            Notification n = notification();
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE);
            else startForeground(NOTIF_ID, n);
        } catch (Throwable e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        running = true;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            wl = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "svu:hidden");
            wl.acquire(TOTAL_MAX_MS + 10_000);
        } catch (Throwable ignored) {
        }
        List<KeepAlive.Item> items;
        try { items = KeepAlive.collect(this); } catch (Throwable e) { items = null; }
        if (items == null || items.isEmpty()) { finish(); return START_NOT_STICKY; }
        queue.addAll(items);
        h.postDelayed(this::finish, TOTAL_MAX_MS);
        for (int k = 0; k < PARALLEL; k++) next();
        return START_NOT_STICKY;
    }

    private void next() {
        if (!running) return;
        KeepAlive.Item it = queue.poll();
        if (it == null) {
            if (active == 0) finish();
            return;
        }
        active++;
        visit(it);
    }

    private void visit(final KeepAlive.Item it) {
        final WebView w;
        try {
            w = new WebView(this);
            open.add(w);
            WebViewCompat.setProfile(w, it.profile);
            Web.tune(w);
            if (it.ua != null && !it.ua.isEmpty()) w.getSettings().setUserAgentString(it.ua);
            w.getSettings().setBlockNetworkImage(true);   // rasmlar kerak emas — internet tejaladi
            // Sahifa "ko'rinadigan" o'lchamda bo'lsin — ba'zi skriptlar o'lchamsiz sahifada ishlamaydi
            int wd = 1080, ht = 1920;
            w.measure(View.MeasureSpec.makeMeasureSpec(wd, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ht, View.MeasureSpec.EXACTLY));
            w.layout(0, 0, wd, ht);
            w.onResume();
            w.resumeTimers();
        } catch (Throwable e) {
            active--;
            next();
            return;
        }
        final boolean[] done = {false};
        final boolean[] tried = {false};      // shu safar login/parol bilan qayta kirishga urindikmi
        final boolean[] captcha = {false};    // sahifada captcha chiqdimi
        final boolean[] inForm = {false};     // sahifada login formasi bor edi
        // Avto-to'ldirish skripti chaqiradigan ko'prik (ko'rinmas brauzer uchun soddalashtirilgan)
        w.addJavascriptInterface(new Object() {
            @android.webkit.JavascriptInterface public void alreadyIn() {}
            @android.webkit.JavascriptInterface public void passFilled() { inForm[0] = true; }
            @android.webkit.JavascriptInterface public void submitted() {}
            @android.webkit.JavascriptInterface public void setTop(boolean b) {}
            @android.webkit.JavascriptInterface public void captcha(boolean p) { if (p) captcha[0] = true; }
        }, "SinfBridge");
        final Runnable close = () -> {
            if (done[0]) return;
            done[0] = true;
            String st;
            try {
                String cur = w.getUrl();
                CookieManager cm = ProfileStore.getInstance().getOrCreateProfile(it.profile).getCookieManager();
                cm.flush();
                boolean onLogin = cur == null || Web.isLoginUrl(cur) || (inForm[0] && !tried[0]);
                if (!onLogin && !captcha[0]) {
                    Web.saveCookies(this, it.profile, cm, cur);
                    Web.saveHome(this, it.profile, cur);
                    st = tried[0] ? "relogin" : "ok";
                } else {
                    // Kirish sahifasiga qaytarilgan — sessiya tugagan; saqlangan nusxani buzmaymiz
                    st = captcha[0] ? "captcha" : "dead";
                }
            } catch (Throwable e) {
                st = "error";
            }
            KeepAlive.setStatus(this, it.profile, st, tried[0]);
            open.remove(w);
            try { w.stopLoading(); w.destroy(); } catch (Throwable ignored) {}
            active--;
            next();
        };
        w.setWebViewClient(new WebViewClient() {
            int finished = 0;

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                h.removeCallbacksAndMessages(w);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                finished++;
                view.evaluateJavascript(Autofill.CAPTCHA_CHECK, null);
                // Sessiya tugagan (kirish sahifasi) — saqlangan login/parol bilan o'zimiz qayta kiramiz.
                // Captcha chiqqan bo'lsa yoki yaqinda urinib ko'rilgan bo'lsa — urinmaymiz (akkaunt bloklanmasin).
                boolean mayLogin = !tried[0] && it.login != null && !it.login.isEmpty()
                        && !"captcha".equals(it.st)
                        && System.currentTimeMillis() - it.loginTry > 30 * 60 * 1000L;
                if (mayLogin && Web.isLoginUrl(url)) {
                    tried[0] = true;
                    h.postDelayed(() -> {
                        if (done[0] || captcha[0]) return;
                        try { view.evaluateJavascript(Autofill.build(KeepAliveService.this, it.login, it.pass, true, false), null); }
                        catch (Throwable ignored) {}
                    }, 1500);
                }
                // Yo'naltirishlar tugashini kutib, so'ng skriptlar ishlashi uchun biroz turamiz
                h.removeCallbacksAndMessages(w);
                h.postAtTime(close, w, android.os.SystemClock.uptimeMillis() + STAY_MS);
            }
        });
        h.postDelayed(close, PAGE_MAX_MS);
        try { w.loadUrl(it.url); } catch (Throwable e) { close.run(); }
    }

    private void finish() {
        if (!running) { stopSelf(); return; }
        running = false;
        queue.clear();
        h.removeCallbacksAndMessages(null);
        for (WebView w : open) { try { w.stopLoading(); w.destroy(); } catch (Throwable ignored) {} }
        open.clear();
        try { if (wl != null && wl.isHeld()) wl.release(); } catch (Throwable ignored) {}
        KeepAlive.markDone(this);
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        } catch (Throwable ignored) {
        }
        stopSelf();
    }

    @Override
    public void onTimeout(int startId) {   // Android 14+: shortService vaqti tugadi
        finish();
    }

    private Notification notification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel("keepalive", "Sessiyalarni yangilash", NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            if (nm != null) nm.createNotificationChannel(ch);
            b = new Notification.Builder(this, "keepalive");
        } else {
            b = new Notification.Builder(this).setPriority(Notification.PRIORITY_MIN);
        }
        return b.setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("SVU")
                .setContentText("Sessiyalar yangilanmoqda…")
                .setOngoing(true)
                .build();
    }
}
