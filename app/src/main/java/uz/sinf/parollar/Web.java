package uz.sinf.parollar;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.text.TextUtils;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Toast;

/** WebView'lar uchun umumiy sozlash va yordamchi funksiyalar. */
final class Web {
    static final int MAX_RETRIES = 3;

    private Web() {}

    /** Tezlik va moslik uchun umumiy sozlamalar. */
    static void tune(WebView w) {
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSaveFormData(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setMediaPlaybackRequiresUserGesture(true);
        // Ba'zi saytlar «WebView» belgisini ko'rib ishlamay qoladi — oddiy Chrome sifatida ko'rinamiz
        String ua = s.getUserAgentString();
        if (ua != null) s.setUserAgentString(ua.replace("; wv)", ")").replace(" Version/4.0", ""));
        w.setScrollBarStyle(WebView.SCROLLBARS_INSIDE_OVERLAY);
    }

    /**
     * Sayt manzili + login bo'yicha barqaror profil nomi (har akkauntga alohida, saqlanadigan sessiya).
     * Bitta oynali brauzer ham, jadval rejimi ham shu nomni ishlatadi — sessiya ikkalasida umumiy.
     * null — qurilmadagi WebView profillarni qo'llamaydi.
     */
    static String profileFor(String url, String login) {
        try {
            if (!androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.MULTI_PROFILE)) return null;
            String host = "";
            try { host = Uri.parse(url).getHost(); } catch (Exception ignored) {}
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
            byte[] h = md.digest(((host == null ? "" : host) + "|" + (login == null ? "" : login)).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder("one_");
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", h[i]));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /** Ilova o'zi ochadigan sahifami (xato sahifasi va h.k.). */
    static boolean isInternal(String url) {
        return url == null || url.startsWith("about:") || url.startsWith("data:");
    }

    /** http/https bo'lmagan havolalarni (tel:, mailto:, intent:, tg:) tegishli ilovaga uzatadi. */
    static boolean handleScheme(Activity a, Uri uri) {
        String scheme = uri.getScheme();
        if (scheme == null) return false;
        scheme = scheme.toLowerCase();
        if (scheme.equals("http") || scheme.equals("https") || scheme.equals("about")
                || scheme.equals("data") || scheme.equals("blob") || scheme.equals("javascript")) {
            return false;
        }
        try {
            Intent i;
            if (scheme.equals("intent")) {
                i = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
                i.addCategory(Intent.CATEGORY_BROWSABLE);
                i.setComponent(null);
                i.setSelector(null);
                try {
                    a.startActivity(i);
                } catch (ActivityNotFoundException e) {
                    String fb = i.getStringExtra("browser_fallback_url");
                    if (fb != null && fb.startsWith("http")) return false;
                    Toast.makeText(a, "Bu havolani ochadigan ilova topilmadi", Toast.LENGTH_SHORT).show();
                }
                return true;
            }
            i = new Intent(Intent.ACTION_VIEW, uri);
            a.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(a, "Bu havolani ochadigan ilova topilmadi", Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    /** Fayl yuklab olish (cookie bilan, ya'ni kirgan akkaunt nomidan). */
    static void download(Activity a, CookieManager cm, String url, String userAgent,
                         String contentDisposition, String mime) {
        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
            Toast.makeText(a, "Bu faylni yuklab bo'lmadi", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            String name = URLUtil.guessFileName(url, contentDisposition, mime);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            String cookie = cm.getCookie(url);
            if (!TextUtils.isEmpty(cookie)) r.addRequestHeader("Cookie", cookie);
            if (!TextUtils.isEmpty(userAgent)) r.addRequestHeader("User-Agent", userAgent);
            if (!TextUtils.isEmpty(mime)) r.setMimeType(mime);
            r.setTitle(name);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            DownloadManager dm = (DownloadManager) a.getSystemService(Context.DOWNLOAD_SERVICE);
            dm.enqueue(r);
            Toast.makeText(a, "Yuklab olinmoqda: " + name, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            try {
                a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception ignored) {
                Toast.makeText(a, "Bu faylni yuklab bo'lmadi", Toast.LENGTH_SHORT).show();
            }
        }
    }

    /** Tushunarli xato sahifasi. */
    static void showError(WebView w, String failingUrl, String desc, int attempt) {
        boolean retrying = attempt <= MAX_RETRIES;
        String safeUrl = failingUrl == null ? "" : TextUtils.htmlEncode(failingUrl);
        String html = "<!DOCTYPE html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>body{font:16px/1.5 system-ui,sans-serif;margin:0;padding:28px 20px;background:#f4f1e8;color:#1a2a22}"
                + "h2{margin:0 0 8px;font-size:21px}p{color:#5d6b63;margin:0 0 18px}"
                + "a{display:inline-block;background:#1f5a41;color:#fff;text-decoration:none;font-weight:700;padding:12px 18px;border-radius:12px}"
                + "small{display:block;margin-top:18px;color:#8a978f;word-break:break-all}</style></head><body>"
                + "<h2>Sahifa ochilmadi</h2>"
                + "<p>" + (retrying ? "Internet yoki sayt bilan muammo. Qayta urinilmoqda (" + attempt + "/" + MAX_RETRIES + ")…"
                : "Internetni tekshiring yoki birozdan keyin qayta urinib ko'ring.") + "</p>"
                + "<a href='" + safeUrl + "'>Qayta urinish</a>"
                + "<small>" + TextUtils.htmlEncode(desc == null ? "" : desc) + "</small></body></html>";
        w.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null);
    }

    // ------------------------------------------------ sessiya cookie'larini saqlash
    // WebView muddatsiz (session) cookie'larni ilova jarayoni yopilganda yo'qotadi.
    // Ko'p saytlar (jumladan emaktab) kirish belgisini aynan shunday cookie'da saqlaydi,
    // shuning uchun ularni o'zimiz eslab qolib, keyingi ochilishda muddatli cookie sifatida qaytaramiz.
    private static final String CK = "saved_cookies";
    private static final int CK_AGE = 180 * 24 * 60 * 60;   // ~6 oy

    private static org.json.JSONObject ckAll(Context c) {
        try { return new org.json.JSONObject(c.getSharedPreferences("sinf_data", Context.MODE_PRIVATE).getString(CK, "{}")); }
        catch (Exception e) { return new org.json.JSONObject(); }
    }

    private static void ckPut(Context c, org.json.JSONObject all) {
        c.getSharedPreferences("sinf_data", Context.MODE_PRIVATE).edit().putString(CK, all.toString()).apply();
    }

    /** Joriy sahifa xostidagi (va avval ko'rilgan xostlardagi) cookie'larni profil nomi bilan saqlaydi. */
    static void saveCookies(Context c, String profile, CookieManager cm, String url) {
        if (profile == null || cm == null) return;
        try {
            org.json.JSONObject all = ckAll(c);
            org.json.JSONObject hosts = all.optJSONObject(profile);
            if (hosts == null) hosts = new org.json.JSONObject();
            if (url != null && url.startsWith("http")) {
                String h = Uri.parse(url).getHost();
                if (h != null && !hosts.has(h)) hosts.put(h, "");
            }
            boolean any = false;
            for (java.util.Iterator<String> it = hosts.keys(); it.hasNext(); ) {
                String h = it.next();
                String v = cm.getCookie("https://" + h + "/");
                if (!TextUtils.isEmpty(v)) { hosts.put(h, v); any = true; }
            }
            if (!any) return;
            all.put(profile, hosts);
            ckPut(c, all);
        } catch (Exception ignored) {
        }
    }

    /** Sahifa ochilishidan oldin: yo'qolgan cookie'larni (ilova qayta ochilganda) muddatli qilib qaytaradi. */
    static void restoreCookies(Context c, String profile, CookieManager cm) {
        if (profile == null || cm == null) return;
        try {
            org.json.JSONObject hosts = ckAll(c).optJSONObject(profile);
            if (hosts == null) return;
            for (java.util.Iterator<String> it = hosts.keys(); it.hasNext(); ) {
                String h = it.next();
                String saved = hosts.optString(h);
                if (TextUtils.isEmpty(saved)) continue;
                String url = "https://" + h + "/";
                java.util.Set<String> have = new java.util.HashSet<>();
                String cur = cm.getCookie(url);
                if (cur != null) for (String part : cur.split(";")) {
                    int k = part.indexOf('=');
                    if (k > 0) have.add(part.substring(0, k).trim());
                }
                for (String part : saved.split(";")) {
                    int k = part.indexOf('=');
                    if (k <= 0) continue;
                    String name = part.substring(0, k).trim();
                    if (have.contains(name)) continue;
                    cm.setCookie(url, name + "=" + part.substring(k + 1).trim() + "; Max-Age=" + CK_AGE + "; Path=/; Secure");
                }
            }
            cm.flush();
        } catch (Exception ignored) {
        }
    }

    /** «Chiqib, qaytadan kirish» — saqlangan nusxani ham o'chiradi. */
    static void forgetCookies(Context c, String profile) {
        if (profile == null) return;
        org.json.JSONObject all = ckAll(c);
        if (all.has(profile)) { all.remove(profile); ckPut(c, all); }
        org.json.JSONObject hm = homes(c);
        if (hm.has(profile)) { hm.remove(profile); c.getSharedPreferences("sinf_data", Context.MODE_PRIVATE).edit().putString(HK, hm.toString()).apply(); }
    }

    // ------------------------------------------------ kirgandan keyingi sahifa
    // Saqlangan manzil ko'pincha kirish sahifasi (masalan login.emaktab.uz). Kirish sahifasi
    // sessiya tirik bo'lsa ham formani ko'rsatadi, avto-to'ldirish esa uni yana to'ldirib yuboradi —
    // natijada har safar qaytadan kirish va captcha. Shuning uchun kirgandan keyin turgan sahifani
    // eslab qolamiz va keyingi safar to'g'ridan-to'g'ri o'shani ochamiz. Sessiya o'lgan bo'lsa,
    // sayt o'zi kirish sahifasiga qaytaradi va avto-to'ldirish odatdagidek ishlaydi.
    private static final String HK = "home_urls";

    private static org.json.JSONObject homes(Context c) {
        try { return new org.json.JSONObject(c.getSharedPreferences("sinf_data", Context.MODE_PRIVATE).getString(HK, "{}")); }
        catch (Exception e) { return new org.json.JSONObject(); }
    }

    static boolean isLoginUrl(String url) {
        if (url == null) return true;
        try {
            Uri u = Uri.parse(url);
            String h = u.getHost() == null ? "" : u.getHost().toLowerCase();
            String p = (u.getPath() == null ? "" : u.getPath()) + "?" + (u.getQuery() == null ? "" : u.getQuery());
            if (h.matches("^(login|auth|sso|id|passport|account|accounts|signin)\\..*")) return true;
            return p.toLowerCase().matches(".*(login|logon|signin|sign-in|sign_in|/auth|kirish|captcha|logout|signout|chiqish|returnurl).*");
        } catch (Exception e) {
            return true;
        }
    }

    /** Kirilgan holatda ochilgan sahifani eslab qoladi (kirish/chiqish sahifalarini emas). */
    static void saveHome(Context c, String profile, String url) {
        if (profile == null || url == null || !url.startsWith("http") || isLoginUrl(url)) return;
        try {
            org.json.JSONObject hm = homes(c);
            if (url.equals(hm.optString(profile))) return;
            hm.put(profile, url);
            c.getSharedPreferences("sinf_data", Context.MODE_PRIVATE).edit().putString(HK, hm.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** Ochish uchun manzil: avval kirilgan sahifa (bo'lsa), aks holda saqlangan manzil. */
    static String home(Context c, String profile, String fallback) {
        if (profile == null) return fallback;
        String h = homes(c).optString(profile, "");
        return h.startsWith("http") ? h : fallback;
    }

    /** «Sessiya holati» oynasi uchun qisqa ma'lumot. */
    static String sessionInfo(Context c, String profile, CookieManager cm, String startUrl) {
        StringBuilder sb = new StringBuilder();
        if (profile == null) return "Bu telefondagi WebView alohida sessiyalarni qo'llamaydi — har safar qaytadan kiriladi.\n«Android System WebView»ni yangilang.";
        sb.append("Ochiladigan sahifa:\n").append(home(c, profile, startUrl)).append("\n\n");
        org.json.JSONObject hosts = ckAll(c).optJSONObject(profile);
        java.util.Set<String> hs = new java.util.LinkedHashSet<>();
        try { hs.add(Uri.parse(startUrl).getHost()); } catch (Exception ignored) {}
        if (hosts != null) for (java.util.Iterator<String> it = hosts.keys(); it.hasNext(); ) hs.add(it.next());
        for (String h : hs) {
            if (h == null) continue;
            String live = cm == null ? null : cm.getCookie("https://" + h + "/");
            String saved = hosts == null ? "" : hosts.optString(h);
            sb.append(h).append("\n  hozir: ").append(names(live)).append("\n  saqlangan: ").append(names(saved)).append("\n");
        }
        return sb.toString();
    }

    private static String names(String cookie) {
        if (TextUtils.isEmpty(cookie)) return "yo'q";
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String part : cookie.split(";")) {
            int k = part.indexOf('=');
            if (k <= 0) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(part.substring(0, k).trim());
            n++;
        }
        return n + " ta (" + sb + ")";
    }
}
