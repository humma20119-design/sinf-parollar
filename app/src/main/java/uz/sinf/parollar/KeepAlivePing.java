package uz.sinf.parollar;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;

/**
 * Har 5 daqiqada sessiyalarni yangilab turadigan budilnik.
 * Doimiy bildirishnoma ham, doim yoniq protsessor ham kerak emas: budilnik telefonni
 * bir necha soniyaga uyg'otadi, so'rovlar ketadi, keyingisi rejalashtiriladi.
 * Telefon chuqur uyquda (ekran o'chiq, uzoq turgan) bo'lsa, Android buni ~9–10 daqiqada
 * bir martadan tez-tez qilishga yo'l qo'ymaydi — bu tizim cheklovi.
 * Qayta yoqilganda (BOOT_COMPLETED) va ilova yangilanganda o'zi qayta yoqiladi.
 */
public class KeepAlivePing extends BroadcastReceiver {

    static final long PERIOD = 5 * 60 * 1000L;
    private static final String ACTION = "uz.sinf.parollar.KEEPALIVE_PING";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("sinf_data", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) {
        return prefs(c).getBoolean("keepalive_5min", true);
    }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean("keepalive_5min", on).apply();
        if (on) arm(c); else cancel(c);
    }

    private static PendingIntent pi(Context c) {
        Intent i = new Intent(c, KeepAlivePing.class).setAction(ACTION);
        return PendingIntent.getBroadcast(c, 7302, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Keyingi uyg'otishni 5 daqiqadan keyinga qo'yadi. */
    static void arm(Context c) {
        c = c.getApplicationContext();
        if (!enabled(c) || !KeepAlive.hasSessions(c)) { cancel(c); return; }
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long at = SystemClock.elapsedRealtime() + PERIOD;
        try {
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi(c));
            else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi(c));
        } catch (Exception e) {
            try { am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi(c)); } catch (Exception ignored) {}
        }
    }

    static void cancel(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(pi(c.getApplicationContext()));
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context c = context.getApplicationContext();
        String a = intent == null ? null : intent.getAction();
        if (!ACTION.equals(a)) {           // telefon qayta yoqildi yoki ilova yangilandi
            arm(c);
            return;
        }
        arm(c);                            // avval keyingisini qo'yamiz — xato bo'lsa ham zanjir uzilmasin
        if (!enabled(c)) return;
        // Asosiy usul: ko'rinmas brauzerda sahifalarni to'liq ochish (skriptlar ham ishlaydi)
        if (KeepAlive.hasSessions(c) && KeepAliveService.start(c)) return;
        // Ishga tushmasa — oddiy so'rov
        final PendingResult pr = goAsync();
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        final PowerManager.WakeLock wl = pm == null ? null : pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "svu:keepalive");
        if (wl != null) wl.acquire(55_000);
        Runnable fin = () -> {
            try { if (wl != null && wl.isHeld()) wl.release(); } catch (Exception ignored) {}
            try { pr.finish(); } catch (Exception ignored) {}
        };
        boolean started = false;
        try { started = KeepAlive.runOnce(c, fin); } catch (Exception ignored) {}
        if (!started) fin.run();
    }
}
