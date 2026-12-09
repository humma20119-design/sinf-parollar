/* Sinf parollari — login va parolni avtomatik to'ldirish.
   __LOGIN__, __PASS__, __SUBMIT__, __MANUAL__ Java tomonidan almashtiriladi. */
(function () {
  var LOGIN = __LOGIN__, PASS = __PASS__, SUBMIT = __SUBMIT__, MANUAL = __MANUAL__;
  if (window.__sinfTimer) clearInterval(window.__sinfTimer);
  if (MANUAL) { window.__sinfPassDone = false; window.__sinfUserDone = false; }

  var GOOD = /^(kirish|tizimga kirish|kirish qilish|войти|вход|log ?in|sign ?in|next|keyingi|davom etish|davom|далее|продолжить|submit|ok|yuborish)\b/i;
  var BAD = /google|facebook|telegram|apple|one ?id|my\.?gov|eri\b|esi\b|ro.?yxat|регистр|sign ?up|register|forgot|unut|забыл|parolni tiklash|show|ko.?rsat|показать/i;

  function win(e) { return (e.ownerDocument && e.ownerDocument.defaultView) || window; }

  function vis(e) {
    if (!e || e.disabled || e.readOnly) return false;
    var r = e.getBoundingClientRect();
    if (r.width <= 0 || r.height <= 0) return false;
    var st = win(e).getComputedStyle(e);
    return st.visibility !== 'hidden' && st.display !== 'none' && st.opacity !== '0';
  }

  /* Hujjat, ochiq shadow DOM va bir xil manbali iframe'lar */
  function roots() {
    var out = [document];
    for (var i = 0; i < out.length && i < 40; i++) {
      var all = out[i].querySelectorAll('*');
      for (var j = 0; j < all.length; j++) {
        var el = all[j];
        if (el.shadowRoot) out.push(el.shadowRoot);
        if (el.tagName === 'IFRAME' || el.tagName === 'FRAME') {
          try { var cd = el.contentDocument; if (cd && cd.documentElement) out.push(cd); } catch (x) {}
        }
      }
    }
    return out;
  }

  function query(sel) {
    var rs = roots(), res = [];
    for (var i = 0; i < rs.length; i++) {
      var l = rs[i].querySelectorAll(sel);
      for (var j = 0; j < l.length; j++) res.push(l[j]);
    }
    return res;
  }

  function setV(e, v) {
    var W = win(e);
    try { e.focus(); } catch (x) {}
    var proto = Object.getPrototypeOf(e), d = null;
    while (proto && !(d = Object.getOwnPropertyDescriptor(proto, 'value'))) proto = Object.getPrototypeOf(proto);
    if (d && d.set) d.set.call(e, v); else e.value = v;
    e.dispatchEvent(new W.Event('input', { bubbles: true }));
    e.dispatchEvent(new W.Event('change', { bubbles: true }));
    try { e.dispatchEvent(new W.KeyboardEvent('keyup', { bubbles: true })); } catch (x) {}
    try { e.blur(); } catch (x) {}
  }

  function inputs() { return query('input').filter(vis); }

  function userField(all, pw, strict) {
    var t = /^(text|email|tel|number|)$/i;
    var cand = all.filter(function (e) { return t.test(e.type || '') && !/search|qidir|поиск/i.test((e.name || '') + (e.placeholder || '')); });
    if (pw) {
      var same = cand.filter(function (e) {
        return e.getRootNode() === pw.getRootNode() && (e.compareDocumentPosition(pw) & Node.DOCUMENT_POSITION_FOLLOWING);
      });
      if (same.length) return same[same.length - 1];
    }
    var re = /login|user|email|mail|phone|tel|identifier|username|account|pinfl|jshshir/i;
    for (var i = 0; i < cand.length; i++) {
      var e = cand[i];
      if (re.test((e.name || '') + ' ' + (e.id || '') + ' ' + (e.autocomplete || '') + ' ' + (e.placeholder || ''))) return e;
    }
    return (!strict && cand.length === 1) ? cand[0] : null;
  }

  function label(b) { return ((b.innerText || b.value || b.getAttribute('aria-label') || '') + '').trim(); }

  function press(field) {
    var f = field.form;
    var scope = f || field.getRootNode();
    var list = Array.prototype.slice.call(scope.querySelectorAll('button,input[type=submit],input[type=button],[role=button]')).filter(vis);
    list = list.filter(function (b) { return !BAD.test(label(b)); });
    var btn = null;
    for (var i = 0; i < list.length; i++) if (GOOD.test(label(list[i]))) { btn = list[i]; break; }
    if (!btn) {
      var subs = list.filter(function (b) { return b.type === 'submit'; });
      if (subs.length) btn = subs[subs.length - 1];
    }
    try { SinfBridge.submitted(); } catch (x) {}
    if (btn) { btn.click(); return; }
    if (f) { if (f.requestSubmit) f.requestSubmit(); else f.submit(); return; }
    var W = win(field);
    ['keydown', 'keypress', 'keyup'].forEach(function (t) {
      field.dispatchEvent(new W.KeyboardEvent(t, { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
    });
  }

  /* "Meni eslab qol" katakchasini belgilaymiz — sayt sessiyani uzoqroq saqlaydi */
  var KEEP = /remember|eslab|esla|запомн|keep.?(me|signed|logged)|stay.?signed|persist|не выходить/i;
  function keepMe(field) {
    var scope = (field && (field.form || field.getRootNode())) || document;
    var boxes = scope.querySelectorAll('input[type=checkbox]');
    for (var i = 0; i < boxes.length; i++) {
      var b = boxes[i];
      if (b.checked || b.disabled) continue;
      var txt = (b.name || '') + ' ' + (b.id || '') + ' ' + (b.getAttribute('aria-label') || '');
      var lb = b.closest('label') || (b.id && scope.querySelector && scope.querySelector('label[for="' + b.id + '"]'));
      if (lb) txt += ' ' + (lb.innerText || '');
      else if (b.parentElement) txt += ' ' + (b.parentElement.innerText || '');
      if (KEEP.test(txt)) { try { b.click(); } catch (x) {} if (!b.checked) { b.checked = true; b.dispatchEvent(new (win(b).Event)('change', { bubbles: true })); } }
    }
  }

  function tick() {
    var all = inputs();
    var pw = all.filter(function (e) { return e.type === 'password'; })[0];
    if (pw && !window.__sinfPassDone) {
      var u = userField(all, pw, false);
      if (u && u.value !== LOGIN) setV(u, LOGIN);
      setV(pw, PASS);
      try { keepMe(pw); } catch (x) {}
      window.__sinfPassDone = true;
      try { SinfBridge.passFilled(); } catch (x) {}
      clearInterval(window.__sinfTimer);
      if (SUBMIT) setTimeout(function () { press(pw); }, 450);
      return;
    }
    if (!pw && !window.__sinfUserDone) {
      var u2 = userField(all, null, true);
      if (u2) {
        setV(u2, LOGIN);
        window.__sinfUserDone = true;
        if (SUBMIT) setTimeout(function () { press(u2); }, 450);
      }
    }
  }

  /* 8 soniyada na parol, na login maydoni chiqmasa — saqlangan sessiya bilan allaqachon tizimdamiz */
  function already() {
    if (MANUAL || window.__sinfPassDone || window.__sinfUserDone) return;
    var all = inputs();
    if (all.some(function (e) { return e.type === 'password'; })) return;
    if (userField(all, null, true)) return;
    if (/login|signin|sign-in|auth|kirish|account\/log/i.test(location.pathname)) return;
    window.__sinfAlready = true;
    try { SinfBridge.alreadyIn(); } catch (x) {}
  }

  var n = 0;
  window.__sinfTimer = setInterval(function () { n++; tick(); if (n === 16) already(); if (n > 40) clearInterval(window.__sinfTimer); }, 500);
  tick();
})();
