package uz.sinf.parollar;

import android.app.Application;
import android.os.Build;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Kutilmagan xatolarni yozib qo'yadi, keyingi ochilishda foydalanuvchiga ko'rsatish uchun. */
public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        KeepAlive.schedule(this);
        KeepAlivePing.arm(this);
        final Thread.UncaughtExceptionHandler def = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((th, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                String info = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date())
                        + " | Android " + Build.VERSION.RELEASE + " | " + Build.MANUFACTURER + " " + Build.MODEL
                        + " | v" + BuildInfo.version(this) + "\n" + sw;
                if (info.length() > 6000) info = info.substring(0, 6000);
                getSharedPreferences("sinf_data", MODE_PRIVATE).edit().putString("last_crash", info).commit();
            } catch (Throwable ignored) {
            }
            if (def != null) def.uncaughtException(th, e);
        });
    }
}
