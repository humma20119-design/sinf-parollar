package uz.sinf.parollar;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Base64;

import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Har bir telefonni alohida faollashtirish.
 * Ilova faqat ochiq kalitni biladi; faollashtirish kalitini faqat yopiq kalit egasi (administrator) yarata oladi.
 * Kalit ko'rinishi: "<muddat>-<imzo>", muddat = 0 (cheksiz) yoki yyyyMMdd.
 */
final class License {
    private License() {}

    private static final String PUB = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE5AKf5D7wMlT+i155Wg+DKymcUQXDZAwdlNspYBiEm7VPw7o9IaSu0aVF2KKM2r81KvbEICDq4PtzFeCtGC/u/w==";
    private static final String ALPH = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("sinf_data", Context.MODE_PRIVATE);
    }

    /** Shu telefonning qisqa kodi, masalan "7F3K9-Q2MXA". */
    static String deviceCode(Context c) {
        try {
            String id = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
            byte[] h = MessageDigest.getInstance("SHA-256").digest(("svu|" + id).getBytes("UTF-8"));
            long v = 0;
            for (int i = 0; i < 7; i++) v = (v << 8) | (h[i] & 0xff);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) { sb.append(ALPH.charAt((int) (v & 31))); v >>>= 5; }
            return sb.substring(0, 5) + "-" + sb.substring(5);
        } catch (Exception e) {
            return "XXXXX-XXXXX";
        }
    }

    static String normCode(String s) {
        String t = (s == null ? "" : s).toUpperCase(Locale.ROOT).replaceAll("[^0-9A-Z]", "")
                .replace('O', '0').replace('I', '1').replace('L', '1');
        return t.length() == 10 ? t.substring(0, 5) + "-" + t.substring(5) : t;
    }

    private static byte[] msg(String code, String expiry) throws Exception {
        return ("SVU1|" + normCode(code) + "|" + expiry).getBytes("UTF-8");
    }

    private static String today() {
        return new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date());
    }

    /** Kalit shu kod uchun to'g'rimi va muddati o'tmaganmi. */
    static boolean verify(String code, String key) {
        try {
            key = key.trim().replaceAll("\\s+", "");
            int d = key.indexOf('-');
            if (d <= 0) return false;
            String exp = key.substring(0, d);
            if (!exp.equals("0") && (exp.length() != 8 || exp.compareTo(today()) < 0)) return false;
            byte[] sig = Base64.decode(key.substring(d + 1), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            PublicKey pk = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.decode(PUB, Base64.DEFAULT)));
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(pk);
            s.update(msg(code, exp));
            return s.verify(sig);
        } catch (Exception e) {
            return false;
        }
    }

    static boolean isActive(Context c) {
        String k = prefs(c).getString("license_key", "");
        return !k.isEmpty() && verify(deviceCode(c), k);
    }

    static boolean activate(Context c, String key) {
        if (!verify(deviceCode(c), key)) return false;
        prefs(c).edit().putString("license_key", key.trim().replaceAll("\\s+", "")).apply();
        return true;
    }

    static String expiryOf(Context c) {
        String k = prefs(c).getString("license_key", "");
        int d = k.indexOf('-');
        return d > 0 ? k.substring(0, d) : "";
    }

    // ------------------------------------------------ administrator
    static boolean hasAdmin(Context c) {
        return !prefs(c).getString("admin_key", "").isEmpty();
    }

    /** Yopiq kalitni tekshirib (ochiq kalitga mosligini), shu telefonda saqlaydi. */
    static boolean setAdmin(Context c, String priv) {
        try {
            priv = priv.trim().replaceAll("\\s+", "");
            String test = sign(priv, "TEST0-TEST0", "0");
            if (!verify("TEST0-TEST0", test)) return false;
            prefs(c).edit().putString("admin_key", priv).apply();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static String signWithAdmin(Context c, String code, String expiry) throws Exception {
        return sign(prefs(c).getString("admin_key", ""), code, expiry);
    }

    private static String sign(String privB64, String code, String expiry) throws Exception {
        return expiry + "-" + rawSign(privB64, msg(code, expiry));
    }

    private static String rawSign(String privB64, byte[] m) throws Exception {
        PrivateKey k = KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(Base64.decode(privB64, Base64.DEFAULT)));
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(k);
        s.update(m);
        return Base64.encodeToString(s.sign(), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private static boolean rawVerify(byte[] m, String sigB64) {
        try {
            byte[] sig = Base64.decode(sigB64, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            PublicKey pk = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.decode(PUB, Base64.DEFAULT)));
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(pk);
            s.update(m);
            return s.verify(sig);
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------ sinflar chegarasi
    // Odatda bitta telefon ko'pi bilan BASE_CLASSES ta sinf yaratadi. Ko'prog'iga administrator
    // shu telefon kodi uchun "sinf ruxsati kaliti" beradi: "C<soni>-<imzo>".
    static final int BASE_CLASSES = 2;

    private static byte[] classMsg(String code, int n) throws Exception {
        return ("SVUC|" + normCode(code) + "|" + n).getBytes("UTF-8");
    }

    /** Kalit shu kod uchun to'g'ri bo'lsa ruxsat etilgan sinflar soni, aks holda 0. */
    static int verifyClassKey(String code, String key) {
        try {
            key = key.trim().replaceAll("\\s+", "");
            int d = key.indexOf('-');
            if (d < 2 || Character.toUpperCase(key.charAt(0)) != 'C') return 0;
            int n = Integer.parseInt(key.substring(1, d));
            if (n <= 0 || n > 999) return 0;
            return rawVerify(classMsg(code, n), key.substring(d + 1)) ? n : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Shu telefonda nechta sinf yaratish mumkin. Administrator telefonida — cheklovsiz. */
    static int classLimit(Context c) {
        if (hasAdmin(c)) return 999;
        int n = verifyClassKey(deviceCode(c), prefs(c).getString("class_key", ""));
        return Math.max(BASE_CLASSES, n);
    }

    /** Sinf ruxsati kalitini qo'llaydi; yangi chegarani yoki 0 (kalit noto'g'ri) qaytaradi. */
    static int applyClassKey(Context c, String key) {
        int n = verifyClassKey(deviceCode(c), key == null ? "" : key);
        if (n <= 0) return 0;
        prefs(c).edit().putString("class_key", key.trim().replaceAll("\\s+", "")).apply();
        return classLimit(c);
    }

    static String signClassKey(Context c, String code, int n) throws Exception {
        return "C" + n + "-" + rawSign(prefs(c).getString("admin_key", ""), classMsg(code, n));
    }
}
