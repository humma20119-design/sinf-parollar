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

    /** Sahifada captcha (recaptcha, rasm-kod va h.k.) borligini kuzatib, Java'ga xabar beradi. */
    static final String CAPTCHA_CHECK = "(function(){" +
            "if(window.__sinfCap)return;window.__sinfCap=1;" +
            "function vis(e){try{var r=e.getBoundingClientRect();var s=getComputedStyle(e);return r.width>4&&r.height>4&&s.visibility!=='hidden'&&s.display!=='none';}catch(x){return false;}}" +
            "function detect(){try{" +
            "if(document.querySelector('.g-recaptcha,.h-captcha,iframe[src*=\"recaptcha\"],iframe[src*=\"hcaptcha\"],iframe[src*=\"turnstile\"],iframe[src*=\"challenges.cloudflare\"]'))return true;" +
            "var im=document.querySelectorAll('img');for(var i=0;i<im.length;i++){var g=im[i];if(/captcha|kapcha/i.test((g.src||'')+(g.alt||'')+(g.id||'')+(g.className||''))&&vis(g))return true;}" +
            "var ins=document.querySelectorAll('input');for(var j=0;j<ins.length;j++){var e=ins[j];var k=(e.name||'')+(e.id||'')+(e.placeholder||'')+(e.getAttribute('aria-label')||'');if(/captcha|kapcha|rasmdagi|rasmdan|tasdiqlash kod/i.test(k)&&vis(e))return true;}" +
            "}catch(x){}return false;}" +
            "var n=0;var iv=setInterval(function(){n++;try{SinfBridge.captcha(detect());}catch(x){}if(n>60)clearInterval(iv);},1500);" +
            "try{SinfBridge.captcha(detect());}catch(x){}" +
            "})();";

}
