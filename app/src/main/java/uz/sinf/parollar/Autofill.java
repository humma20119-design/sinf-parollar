package uz.sinf.parollar;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Login/parol maydonlarini topib to'ldiradigan umumiy skript. */
final class Autofill {
    private Autofill() {}

    private static String script;

    /** assets/autofill.js ni bir marta o'qib, xotirada saqlaydi. */
    private static synchronized String script(Context c) {
        if (script == null) {
            try (InputStream is = c.getAssets().open("autofill.js")) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                script = bo.toString("UTF-8");
            } catch (Exception e) {
                script = "";
            }
        }
        return script;
    }

    static String build(Context c, String login, String pass, boolean submit, boolean manual) {
        return script(c)
                .replace("__LOGIN__", JSONObject.quote(login))
                .replace("__PASS__", JSONObject.quote(pass))
                .replace("__SUBMIT__", submit ? "true" : "false")
                .replace("__MANUAL__", manual ? "true" : "false");
    }

    /** Ichki aylantiriladigan bloklar tepada ekanini kuzatadi (pastga tortib yangilash uchun). */
    static final String TOP_WATCH = "(function(){if(window.__sinfTop)return;window.__sinfTop=1;" +
            "document.addEventListener('touchstart',function(e){var el=e.target,top=true;" +
            "while(el&&el.nodeType===1&&el!==document.documentElement){if(el.scrollTop>0&&el.scrollHeight>el.clientHeight){top=false;break;}el=el.parentElement;}" +
            "var se=document.scrollingElement;if(se&&se.scrollTop>0)top=false;" +
            "try{SinfBridge.setTop(top);}catch(x){}},{passive:true,capture:true});})();";

}
