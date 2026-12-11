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

    /** Captcha maydoniga berilgan kodni yozib, kirish tugmasini bosadi. */
    static String fill(String value) {
        return CAPTCHA_FILL.replace("__VAL__", JSONObject.quote(value));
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

    /** Captcha chiqqanda kod maydonini topib, ekranga olib keladi, ajratadi va fokuslaydi. */
    static final String CAPTCHA_FOCUS = "(function(){" +
            "function vis(e){try{var r=e.getBoundingClientRect();var s=getComputedStyle(e);return r.width>4&&r.height>4&&s.visibility!=='hidden'&&s.display!=='none';}catch(x){return false;}}" +
            "var ins=document.querySelectorAll('input');var f=null;" +
            "for(var i=0;i<ins.length;i++){var e=ins[i];if(!vis(e)||e.type==='password'||e.type==='hidden')continue;var k=(e.name||'')+(e.id||'')+(e.placeholder||'')+(e.getAttribute('aria-label')||'');if(/captcha|kapcha|rasmdagi|rasmdan|tasdiqlash kod|kod/i.test(k)){f=e;break;}}" +
            "if(!f){for(var j=0;j<ins.length;j++){var e2=ins[j];if(vis(e2)&&/^(text|tel|number|)$/i.test(e2.type||'')&&!e2.value){f=e2;break;}}}" +
            "var img=document.querySelector('img[src*=captcha],img[alt*=captcha],img[id*=captcha],img[class*=captcha]');" +
            "if(img&&img.scrollIntoView){img.scrollIntoView({block:'start'});window.scrollBy(0,-12);}else if(f){try{f.scrollIntoView({block:'center'});}catch(x){}}" +
            "if(f){f.style.outline='3px solid #ff7a00';f.style.outlineOffset='2px';try{f.focus();}catch(x){}}" +
            "})();";

    /** «Tasdiqlash» bosilganda sahifaning kirish tugmasini bosadi (yoki formani yuboradi). */
    static final String CAPTCHA_SUBMIT = "(function(){" +
            "var GOOD=/kirish|tizimga|войти|вход|log ?in|sign ?in|next|keyingi|davom|далее|submit|ok|yuborish|tasdiq|продол/i;" +
            "var BAD=/google|facebook|telegram|apple|ro.?yxat|регист|sign ?up|register|forgot|unut|забыл|show|ko.?rsat/i;" +
            "function vis(e){try{var r=e.getBoundingClientRect();var s=getComputedStyle(e);return r.width>0&&r.height>0&&s.visibility!=='hidden'&&s.display!=='none';}catch(x){return false;}}" +
            "function lab(b){return((b.innerText||b.value||b.getAttribute('aria-label')||'')+'').trim();}" +
            "var list=document.querySelectorAll('button,input[type=submit],input[type=button],[role=button]');var btn=null;" +
            "for(var i=0;i<list.length;i++){var b=list[i];if(!vis(b)||BAD.test(lab(b)))continue;if(GOOD.test(lab(b))||b.type==='submit'){btn=b;break;}}" +
            "if(btn){btn.click();return;}" +
            "var a=document.activeElement;if(a&&a.form){if(a.form.requestSubmit)a.form.requestSubmit();else a.form.submit();return;}" +
            "if(a){['keydown','keypress','keyup'].forEach(function(t){a.dispatchEvent(new KeyboardEvent(t,{key:'Enter',keyCode:13,which:13,bubbles:true}));});}" +
            "})();";

    /** Kodni captcha maydoniga yozib, so'ng kirish tugmasini bosadi. */
    static final String CAPTCHA_FILL = "(function(){var V=__VAL__;" +
            "function vis(e){try{var r=e.getBoundingClientRect();var s=getComputedStyle(e);return r.width>4&&r.height>4&&s.visibility!=='hidden'&&s.display!=='none';}catch(x){return false;}}" +
            "function setV(e,v){try{e.focus();}catch(x){}var p=Object.getPrototypeOf(e),d=null;while(p&&!(d=Object.getOwnPropertyDescriptor(p,'value')))p=Object.getPrototypeOf(p);if(d&&d.set)d.set.call(e,v);else e.value=v;e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));}" +
            "var ins=document.querySelectorAll('input');var f=null;" +
            "for(var i=0;i<ins.length;i++){var e=ins[i];if(!vis(e)||e.type==='password'||e.type==='hidden')continue;var k=(e.name||'')+(e.id||'')+(e.placeholder||'')+(e.getAttribute('aria-label')||'');if(/captcha|kapcha|rasmdagi|rasmdan|tasdiqlash kod|kod/i.test(k)){f=e;break;}}" +
            "if(!f){for(var j=0;j<ins.length;j++){var e2=ins[j];if(vis(e2)&&/^(text|tel|number|)$/i.test(e2.type||'')&&!e2.value){f=e2;break;}}}" +
            "if(!f&&document.activeElement&&document.activeElement.tagName==='INPUT')f=document.activeElement;" +
            "if(f)setV(f,V);" +
            "var GOOD=/kirish|tizimga|\u0432\u043e\u0439\u0442\u0438|\u0432\u0445\u043e\u0434|log ?in|sign ?in|next|keyingi|davom|\u0434\u0430\u043b\u0435\u0435|submit|ok|yuborish|tasdiq/i;" +
            "var BAD=/google|facebook|telegram|apple|ro.?yxat|\u0440\u0435\u0433\u0438\u0441\u0442|sign ?up|register|forgot|unut|show|ko.?rsat/i;" +
            "function lab(b){return((b.innerText||b.value||b.getAttribute('aria-label')||'')+'').trim();}" +
            "setTimeout(function(){var list=document.querySelectorAll('button,input[type=submit],input[type=button],[role=button]');var btn=null;" +
            "for(var i=0;i<list.length;i++){var b=list[i];if(!vis(b)||BAD.test(lab(b)))continue;if(GOOD.test(lab(b))||b.type==='submit'){btn=b;break;}}" +
            "if(btn){btn.click();return;}var a=f||document.activeElement;if(a&&a.form){if(a.form.requestSubmit)a.form.requestSubmit();else a.form.submit();return;}" +
            "if(a){['keydown','keypress','keyup'].forEach(function(t){a.dispatchEvent(new KeyboardEvent(t,{key:'Enter',keyCode:13,which:13,bubbles:true}));});}},250);" +
            "})();";


    /**
     * Captcha rasmini (va kod maydonining maxlength'ini) qaytaradi — faqat panelda katta ko'rsatish uchun.
     * Rasm turli ko'rinishda bo'lishi mumkin: img (nomida captcha bo'lmasa ham — kod maydoni yonidagi rasm),
     * canvas yoki fon-rasm. Rasm hali yuklanmagan bo'lsa {wait:1} qaytaradi — Java qayta so'raydi.
     * Rasm o'qilmasa (boshqa domen) yoki bo'sh chiqsa d bo'lmaydi — Java ekrandan kesib oladi.
     */
    static final String CAPTCHA_IMAGE = "(function(){" +
            "function vis(e){try{var r=e.getBoundingClientRect();var s=getComputedStyle(e);return r.width>4&&r.height>4&&s.visibility!=='hidden'&&s.display!=='none';}catch(x){return false;}}" +
            "var KEY=/captcha|kapcha|капч/i;" +
            "function tag(e){var t='';for(var k=0;k<3&&e&&e.getAttribute;k++){t+=' '+(e.id||'')+' '+(e.getAttribute('class')||'')+' '+(e.getAttribute('alt')||'')+' '+(e.getAttribute('src')||'');e=e.parentElement;}return t;}" +
            "var f=null,ml=0,ins=document.querySelectorAll('input');" +
            "for(var j=0;j<ins.length;j++){var e=ins[j];if(!vis(e)||e.type==='password'||e.type==='hidden')continue;var k=(e.name||'')+(e.id||'')+(e.placeholder||'')+(e.getAttribute('aria-label')||'');if(/captcha|kapcha|капч|rasmdagi|rasmdan|tasdiqlash kod|kod|код/i.test(k)){f=e;ml=e.maxLength>0?e.maxLength:0;break;}}" +
            "function okSize(r){return r.width>=40&&r.height>=14&&r.height<=220&&r.width<=700;}" +
            "var im=null,L=document.querySelectorAll('img,canvas');" +
            "for(var i=0;i<L.length;i++){var g=L[i];if(vis(g)&&KEY.test(tag(g))){im=g;break;}}" +
            // nomida captcha yo'q — kod maydoniga eng yaqin rasm/canvas
            "if(!im&&f){var fr=f.getBoundingClientRect(),best=1e9;for(var i2=0;i2<L.length;i2++){var g2=L[i2];if(!vis(g2))continue;var r2=g2.getBoundingClientRect();if(!okSize(r2))continue;var dd=Math.abs((r2.top+r2.height/2)-(fr.top+fr.height/2))+Math.abs(r2.left-fr.left)/4;if(dd<best&&dd<400){best=dd;im=g2;}}}" +
            // fon-rasm sifatidagi captcha
            "var bg=null;if(!im){var A=document.querySelectorAll('div,span,a,i,label');for(var b=0;b<A.length;b++){var el=A[b];if(!KEY.test(tag(el))||!vis(el))continue;var bi=getComputedStyle(el).backgroundImage||'';if(/url\\(/.test(bi)){bg=el;break;}}}" +
            "var T=im||bg;var o={m:ml};" +
            "var first=!window.__sinfCapSc;window.__sinfCapSc=1;" +
            "if(!T){if(f&&first){try{f.scrollIntoView({block:'center'});}catch(x){}}o.none=1;return JSON.stringify(o);}" +
            "if(first){try{T.scrollIntoView({block:'start'});window.scrollBy(0,-12);}catch(x){}}" +
            "var r=T.getBoundingClientRect();o.x=r.left;o.y=r.top;o.w=r.width;o.h=r.height;o.iw=window.innerWidth;" +
            "if(im&&im.tagName==='IMG'){o.s=im.currentSrc||im.src||'';if(!im.complete||!im.naturalWidth){o.wait=1;return JSON.stringify(o);}}" +
            "if(im){try{var c;if(im.tagName==='CANVAS'){c=im;}else{c=document.createElement('canvas');c.width=im.naturalWidth;c.height=im.naturalHeight;c.getContext('2d').drawImage(im,0,0);}" +
            "var px=c.getContext('2d').getImageData(0,0,c.width,c.height).data,mn=999,mx=-1;for(var q=0;q<px.length;q+=16){if(px[q+3]<10)continue;var lum=px[q]+px[q+1]+px[q+2];if(lum<mn)mn=lum;if(lum>mx)mx=lum;}" +
            "if(mx-mn>40)o.d=c.toDataURL('image/png');}catch(x){}}" +
            "if(bg)o.s=getComputedStyle(bg).backgroundImage;" +
            "return JSON.stringify(o);" +
            "})()";

}
