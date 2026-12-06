package uz.sinf.parollar;

import org.json.JSONObject;

/** Login/parol maydonlarini topib to'ldiradigan umumiy skript. */
final class Autofill {
    private Autofill() {}

    static String build(String login, String pass, boolean submit, boolean manual) {
        return SCRIPT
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

    /** Sahifadagi login/parol maydonlarini topib to'ldiradigan skript. */
    static final String SCRIPT = "(function(){\n" +
            "var LOGIN=__LOGIN__,PASS=__PASS__,SUBMIT=__SUBMIT__,MANUAL=__MANUAL__;\n" +
            "if(window.__sinfTimer)clearInterval(window.__sinfTimer);\n" +
            "if(MANUAL){window.__sinfPassDone=false;window.__sinfUserDone=false;}\n" +
            "function vis(e){if(!e||e.disabled||e.readOnly)return false;var r=e.getBoundingClientRect();var st=getComputedStyle(e);return r.width>0&&r.height>0&&st.visibility!=='hidden'&&st.display!=='none';}\n" +
            "function setV(e,v){e.focus();var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');d.set.call(e,v);\n" +
            " e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));e.dispatchEvent(new KeyboardEvent('keyup',{bubbles:true}));e.blur();}\n" +
            "function inputs(){return Array.prototype.slice.call(document.querySelectorAll('input')).filter(vis);}\n" +
            "function userField(all,pw,strict){var t=/^(text|email|tel|number|)$/i;var cand=all.filter(function(e){return t.test(e.type||'');});\n" +
            " if(pw){var before=cand.filter(function(e){return e.compareDocumentPosition(pw)&Node.DOCUMENT_POSITION_FOLLOWING;});if(before.length)return before[before.length-1];}\n" +
            " var re=/login|user|email|mail|phone|tel|identifier|username|account/i;\n" +
            " for(var i=0;i<cand.length;i++){var e=cand[i];if(re.test((e.name||'')+' '+(e.id||'')+' '+(e.autocomplete||'')+' '+(e.placeholder||'')))return e;}\n" +
            " return (!strict&&cand.length===1)?cand[0]:null;}\n" +
            "function press(field){var f=field.form;var btn=null;\n" +
            " var scope=f||document;var list=scope.querySelectorAll('button,input[type=submit],[role=button]');\n" +
            " for(var i=0;i<list.length;i++){var b=list[i];if(!vis(b))continue;var tx=(b.innerText||b.value||'').toLowerCase();\n" +
            "  if(b.type==='submit'||/kirish|войти|вход|log ?in|sign ?in|next|keyingi|далее|davom|submit|ok/.test(tx)){btn=b;break;}}\n" +
            " try{SinfBridge.submitted();}catch(e){}\n" +
            " if(btn){btn.click();return;}\n" +
            " if(f){if(f.requestSubmit)f.requestSubmit();else f.submit();return;}\n" +
            " field.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true}));}\n" +
            "function tick(){var all=inputs();var pw=all.filter(function(e){return e.type==='password';})[0];\n" +
            " if(pw&&!window.__sinfPassDone){var u=userField(all,pw,false);if(u&&!u.value)setV(u,LOGIN);else if(u&&u.value!==LOGIN&&MANUAL)setV(u,LOGIN);\n" +
            "  setV(pw,PASS);window.__sinfPassDone=true;try{SinfBridge.passFilled();}catch(e){}clearInterval(window.__sinfTimer);\n" +
            "  if(SUBMIT)setTimeout(function(){press(pw);},400);return;}\n" +
            " if(!pw&&!window.__sinfUserDone){var u2=userField(all,null,true);if(u2){setV(u2,LOGIN);window.__sinfUserDone=true;\n" +
            "  if(SUBMIT)setTimeout(function(){press(u2);},400);}}}\n" +
            "var n=0;window.__sinfTimer=setInterval(function(){n++;tick();if(n>30)clearInterval(window.__sinfTimer);},500);tick();\n" +
            "})();";
}
