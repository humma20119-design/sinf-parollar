/* ERP avto-to'ldirish — erp.maktab.uz uchun.
 * Ish tartibi (har bir o'quvchi uchun):
 *  1) O'quvchi ro'yxatidan qidirish -> qalamcha
 *  2) Tug'ilgan viloyat/tuman + Sababi -> Saqlash
 *  3) Qarindoshlari -> Hujjatni yangilash -> Ota, keyin Ona: millat, viloyat, tuman, mahalla,
 *     diplom "Hujjatni yangilash" -> Saqlash ("Kim tomonidan berilgan" xatosida pasport bo'yicha qidirish)
 *  4) O'quvchi kartochkasi -> Qo'shimcha ma'lumotlar -> so'rovnoma -> Saqlash
 * "Saqlash"dan boshqa hech narsa o'chirilmaydi. Login (OneID) har doim foydalanuvchining o'zida.
 */
(() => {
  if (window.__erpAvto) return;
  window.__erpAvto = true;

  // ---------------- Saqlash (chrome.storage yoki localStorage) ----------------
  const hasChrome = typeof chrome !== 'undefined' && chrome.storage && chrome.storage.local;
  const store = {
    get: (k) =>
      hasChrome
        ? new Promise((r) => chrome.storage.local.get(k, (v) => r(v[k])))
        : Promise.resolve(JSON.parse(localStorage.getItem('erpAvto_' + k) || 'null')),
    set: (k, v) =>
      hasChrome
        ? new Promise((r) => chrome.storage.local.set({ [k]: v }, r))
        : Promise.resolve(localStorage.setItem('erpAvto_' + k, JSON.stringify(v))),
  };

  const DEFAULTS = {
    viloyat: "Farg'ona viloyati",
    tuman: 'Quvasoy shahri',
    sababi: "Tug'ilgan joy ma'lumotlari to'ldirildi",
    millat: 'Tojik',
    mahalla: 'Арсиф',
    doBirth: true,
    doParents: true,
    doCard: true,
    onlyChecked: true,
  };

  // ---------------- Yordamchilar ----------------
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  const norm = (s) =>
    (s || '')
      .toLowerCase()
      .replace(/[ʻʼ'’`‘]/g, "'")
      .replace(/[–—]/g, '-')
      .replace(/\*/g, '')
      .replace(/\s+/g, ' ')
      .trim();
  // Ism solishtirish uchun: apostroflar va h/x farqi olib tashlanadi
  const nameKey = (s) => norm(s).replace(/'/g, '').replace(/h/g, 'x');
  const visible = (el) => !!(el && el.offsetParent);

  function boxes(root = document) {
    const out = {};
    root.querySelectorAll('label').forEach((l) => {
      const t = norm(l.textContent);
      if (out[t]) return;
      let p = l.parentElement;
      for (let i = 0; i < 3 && p; i++) {
        if (p.querySelector('.v-select,input,textarea,select')) {
          out[t] = p;
          break;
        }
        p = p.parentElement;
      }
    });
    return out;
  }
  const vsVal = (b) => (b && b.querySelector('.vs__selected') ? b.querySelector('.vs__selected').innerText.trim() : '');

  function setV(el, v) {
    const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    el.focus();
    Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, v);
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }

  function chooseOption(opts, val) {
    const want = norm(val);
    if (!want) return null;
    let o =
      opts.find((e) => norm(e.innerText) === want) ||
      opts.find((e) => norm(e.innerText).startsWith(want)) ||
      opts.find((e) => norm(e.innerText).includes(want));
    if (o) return o;
    if (/nuqson/.test(want)) return opts.find((e) => /nuqson/.test(norm(e.innerText)));
    if (/daqiqa/.test(want)) {
      const n = parseInt((want.match(/\d+/) || [])[0], 10);
      if (!isNaN(n)) {
        const t = n <= 10 ? '10 daqiqagacha' : n <= 20 ? '11-20' : n <= 30 ? '21-30' : n <= 60 ? '31-60' : '60 daqiqadan';
        return opts.find((e) => norm(e.innerText).includes(t));
      }
    }
    return null;
  }

  async function pick(root, lbl, val, search) {
    const b = boxes(root)[norm(lbl)];
    if (!b) return { ok: false, msg: lbl + ': maydon topilmadi' };
    const vs = b.querySelector('.v-select');
    if (!vs) return { ok: false, msg: lbl + ': ro\'yxat emas' };
    vs.querySelector('.vs__dropdown-toggle').dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    await sleep(400);
    if (search) {
      setV(vs.querySelector('.vs__search'), search);
      await sleep(1500);
    }
    const o = chooseOption([...document.querySelectorAll('.vs__dropdown-option')], val);
    if (!o) {
      const s = vs.querySelector('.vs__search');
      if (s) s.blur();
      document.body.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
      await sleep(200);
      return { ok: false, msg: lbl + ': "' + val + '" varianti yo\'q' };
    }
    o.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    o.click();
    await sleep(600);
    return { ok: true, msg: lbl + ' = ' + vsVal(b) };
  }

  const btnByText = (root, t) => [...root.querySelectorAll('button')].filter((b) => visible(b) && norm(b.innerText) === norm(t));

  function clearToasts() {
    document.querySelectorAll('.b-toaster .close, .b-toast .close').forEach((c) => c.click());
  }
  async function waitToast(ms = 8000) {
    const t0 = Date.now();
    while (Date.now() - t0 < ms) {
      const t = (document.querySelector('.b-toaster-top-right') || {}).innerText || '';
      if (/saqlandi|Xatolik/i.test(t)) return t.replace(/\s+/g, ' ').replace(/×/g, '').trim();
      await sleep(300);
    }
    return '';
  }

  const onList = () => /^\/PersonalInfo\/Student\/?$/.test(location.pathname);
  const onEdit = () => /\/PersonalInfo\/Student\/edit\//.test(location.pathname);
  const onCard = () => /\/StudentReports\/StudentCard/.test(location.pathname);

  // Sahifa (ro'yxatlar) to'liq yuklanganini kutish
  async function ready() {
    for (let i = 0; i < 30; i++) {
      const b = boxes();
      const m = vsVal(b["tug'ilgan mamlakat"]);
      const n = vsVal(b['millatlar']);
      if (m && !/^\d+$/.test(m) && n && !/^\d+$/.test(n)) return true;
      await sleep(700);
    }
    return false;
  }

  // ---------------- To'xtatish ----------------
  let STOP = false;
  async function guard() {
    const st = await store.get('state');
    if (STOP || !st || !st.running) throw new Error('STOPPED');
  }

  // ---------------- Log ----------------
  async function log(msg) {
    const st = (await store.get('state')) || {};
    st.log = (st.log || []).concat(new Date().toLocaleTimeString() + '  ' + msg).slice(-400);
    await store.set('state', st);
    renderLog(st);
  }

  // ---------------- 2-qadam: tug'ilgan joy ----------------
  async function stepBirth(cfg) {
    await ready();
    const b0 = boxes();
    if (new RegExp(norm(cfg.viloyat).split(' ')[0]).test(norm(vsVal(b0["tug'ilgan viloyat"]))) &&
        new RegExp(norm(cfg.tuman).split(' ')[0]).test(norm(vsVal(b0["tug'ilgan tuman"]))))
      return "tug'ilgan joy oldindan to'ldirilgan";
    let r = await pick(document, "Tug'ilgan viloyat", cfg.viloyat, cfg.viloyat.slice(0, 4));
    if (!r.ok) return 'XATO: ' + r.msg;
    await sleep(2500);
    r = await pick(document, "Tug'ilgan tuman", cfg.tuman, cfg.tuman.split(' ')[0]);
    if (!r.ok) {
      await sleep(2000);
      r = await pick(document, "Tug'ilgan tuman", cfg.tuman, cfg.tuman.split(' ')[0]);
    }
    if (!r.ok) return 'XATO: ' + r.msg;
    const ta = boxes()['sababi'] && boxes()['sababi'].querySelector('textarea');
    if (ta) setV(ta, cfg.sababi);
    await sleep(300);
    clearToasts();
    const sv = btnByText(document, 'Saqlash').filter((b) => !b.closest('.modal'));
    sv[sv.length - 1].click();
    const t = await waitToast();
    await sleep(2500);
    await ready();
    return /saqlandi/i.test(t) ? "tug'ilgan joy saqlandi" : "XATO: tug'ilgan joy — " + (t || 'javob yo\'q');
  }

  // ---------------- 3-qadam: qarindoshlar ----------------
  function relRows() {
    const tp = [...document.querySelectorAll('[role=tabpanel]')].find((p) => visible(p) && /Qarindoshlik darajasi/.test(p.innerText));
    if (!tp) return null;
    return [...tp.querySelectorAll('tbody tr')]
      .map((tr) => ({ tr, cells: [...tr.querySelectorAll('td')].map((td) => td.innerText.trim()) }))
      .filter((x) => x.cells.length > 3);
  }
  const isUpper = (s) => s && s === s.toUpperCase();

  async function openRelTab() {
    const tab = [...document.querySelectorAll('[role=tab]')].find((t) => norm(t.innerText) === 'qarindoshlari');
    if (tab) tab.click();
    await sleep(1200);
  }

  async function refreshRel(deg) {
    await openRelTab();
    const b = [...document.querySelectorAll('button')].find((x) => visible(x) && norm(x.innerText) === 'hujjatni yangilash' && !x.closest('.modal'));
    if (!b) return 'NOBUTTON';
    b.click();
    await sleep(1500);
    for (let i = 0; i < 40; i++) {
      await sleep(1000);
      const rows = relRows() || [];
      const up = rows.filter((r) => isUpper(r.cells[2]));
      if (up.length && (!deg || up.some((r) => norm(r.cells[1]) === norm(deg)))) return rows;
    }
    return 'TIMEOUT';
  }

  async function openRel(deg) {
    const row = (relRows() || []).find((r) => norm(r.cells[1]) === norm(deg) && isUpper(r.cells[2]));
    if (!row) return false;
    (row.tr.querySelector('td a, td button, td svg, td i') || row.tr.querySelector('td')).dispatchEvent(new MouseEvent('click', { bubbles: true }));
    for (let i = 0; i < 12; i++) {
      await sleep(700);
      if (document.querySelector('.modal.show')) {
        await sleep(1500);
        return true;
      }
    }
    return false;
  }

  function modalState() {
    const m = document.querySelector('.modal.show');
    if (!m) return null;
    const b = boxes(m);
    const txt = m.innerText;
    const ser = (txt.match(/Seriyasi\s*\n\s*([A-Z]{2}\s?\d{7})/) || [])[1];
    const dob = (txt.match(/Tug.ilgan sanasi\s*\n\s*(\d\d\.\d\d\.\d{4})/) || [])[1];
    const inp = (k) => (b[k] ? (b[k].querySelector('input,textarea') || {}).value || '' : '');
    return {
      title: ((m.querySelector('.modal-title') || m.querySelector('header') || {}).innerText || '').replace(/\s+/g, ' ').replace(/×/g, '').trim(),
      millat: vsVal(b['millatlar']),
      vil: vsVal(b['viloyat']),
      tum: vsVal(b['tuman']),
      mah: vsVal(b["mahalla fuqarolar yig'ini"]),
      manzil: inp('manzil'),
      ser,
      dob,
    };
  }

  function mahallaFrom(manzil, cfg) {
    const mm = (manzil || '').match(/^\s*([А-ЯЁЎҚҒҲа-яёўқғҳ' ]+?)\s+(МФЙ|мфй)/);
    if (mm) return mm[1].trim();
    if (cfg.mahalla && new RegExp(cfg.mahalla, 'i').test(manzil || '')) return cfg.mahalla;
    return null; // noma'lum — bo'sh qoldiriladi (majburiy emas)
  }

  async function fillAddress(m, cfg, manzilHint) {
    let s = modalState();
    if (!s.millat || s.millat === '0') await pick(m, 'Millatlar', cfg.millat, cfg.millat);
    if (!s.vil) {
      await pick(m, 'Viloyat', cfg.viloyat, cfg.viloyat.slice(0, 4));
      await sleep(1200);
    }
    s = modalState();
    if (!s.tum) {
      await pick(m, 'Tuman', cfg.tuman, cfg.tuman.split(' ')[0]);
      await sleep(1200);
    }
    s = modalState();
    if (!s.mah) {
      const mh = mahallaFrom(manzilHint || s.manzil, cfg);
      if (mh) await pick(m, "Mahalla fuqarolar yig'ini", mh.split(' ')[0], mh);
    }
  }

  async function saveModal() {
    const m = document.querySelector('.modal.show');
    clearToasts();
    btnByText(m, 'Saqlash').pop().click();
    const t = await waitToast(8000);
    await sleep(1500);
    return { closed: !document.querySelector('.modal.show'), toast: t };
  }

  function closeModal() {
    const m = document.querySelector('.modal.show');
    if (!m) return;
    const c = btnByText(m, 'Orqaga')[0];
    if (c) c.click();
  }

  async function passSearch(docType, ser, dob) {
    const m = document.querySelector('.modal.show');
    const [s1, s2] = ser.split(/\s+/);
    await pick(m, 'Shaxsni tasdiqlovchi hujjat', docType);
    await sleep(800);
    const b = boxes(m);
    setV(b['seriyasi'].querySelector('input'), s1);
    setV(b['hujjat raqami'].querySelector('input'), s2);
    const di = b["tug'ilgan sanasi"].querySelector('input');
    setV(di, dob);
    di.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    await sleep(500);
    document.body.click();
    await sleep(300);
    btnByText(m, 'Qidirish')[0].click();
    await sleep(6000);
  }

  async function doParent(deg, cfg) {
    let rows = 'TIMEOUT';
    for (let a = 0; a < 2 && rows === 'TIMEOUT'; a++) rows = await refreshRel(deg);
    if (rows === 'TIMEOUT') return deg + ': E-GOV javob bermadi yoki bunday qarindosh yo\'q';
    if (rows === 'NOBUTTON') return deg + ': "Hujjatni yangilash" tugmasi topilmadi';
    if (!(await openRel(deg))) return deg + ': oyna ochilmadi';
    await guard();
    const s0 = modalState();
    const name = s0.title.replace(/^Qarindoshlari\s*—\s*(Qo.shish|O.zgartirish)\s*/i, '');
    await fillAddress(document.querySelector('.modal.show'), cfg);
    let s = modalState();
    if (!s.manzil.trim()) {
      closeModal();
      return deg + ' (' + name + '): MANZIL YO\'Q — saqlanmadi';
    }
    const dip = btnByText(document.querySelector('.modal.show'), 'Hujjatni yangilash')[0];
    if (dip) {
      dip.click();
      await sleep(3000);
    }
    let r = await saveModal();
    if (r.closed) return deg + ' (' + name + '): saqlandi';
    if (!/Kim tomonidan/i.test(r.toast)) {
      r = await saveModal(); // ba'zan xabar kech keladi
      if (r.closed) return deg + ' (' + name + '): saqlandi';
    }
    if (/Kim tomonidan/i.test(r.toast) && s0.ser && s0.dob) {
      const manzil = s.manzil;
      await passSearch('Pasport (Xorijga chiqish)', s0.ser, s0.dob);
      if (!modalState().ser) {
        // pasport topilmadi — ID-karta bilan qayta
        closeModal();
        await sleep(1500);
        await refreshRel(deg);
        if (!(await openRel(deg))) return deg + ': qayta ochilmadi';
        await fillAddress(document.querySelector('.modal.show'), cfg);
        await saveModal();
        await passSearch('ID-karta', s0.ser, s0.dob);
      }
      await fillAddress(document.querySelector('.modal.show'), cfg, manzil);
      const mi = boxes(document.querySelector('.modal.show'))['manzil'];
      if (mi && manzil) setV(mi.querySelector('input,textarea'), manzil);
      r = await saveModal();
      if (r.closed) return deg + ' (' + name + '): pasport bo\'yicha qidirib saqlandi';
    }
    const err = r.toast || 'noma\'lum xato';
    closeModal();
    return deg + ' (' + name + '): SAQLANMADI — ' + err;
  }

  async function stepParents(cfg) {
    const res = [];
    for (const deg of ['Ota', 'Ona']) {
      await guard();
      await ready();
      res.push(await doParent(deg, cfg));
      await sleep(2000);
    }
    return res;
  }

  // ---------------- 4-qadam: so'rovnoma ----------------
  const CARD = [
    ['Kim bilan yashaydi', ['kim bilan yashaydi'], 'Ota va ona bilan'],
    ['Ota-onadan kim 3 oydan ortiq xorijda ishlaydi', ['xorij'], 'Hech kim'],
    ['Uyda gaplashiladigan til', ['til'], "O'zbek tili"],
    ["Maktabgacha yo'l vaqti", ["yo'l vaqti", 'yol vaqti'], '10 daqiqagacha'],
    ['Maktabga qatnov turi', ['qatnov'], 'Piyoda'],
    ["Maktabgacha ta'limga jalb qilinganmi?", ["maktabgacha ta'lim", 'maktabgacha talim'], '1 yil'],
    ['Uyda internet bormi?', ['internet'], 'Ha'],
    ["Uyda elektron ta'lim uchun qurilma", ['qurilma'], 'Oilaning umumiy smartfoni'],
    ['Maktabda ovqatlanish holati', ['ovqat'], 'Pullik'],
    ["To'garak va sport seksiyalariga qatnashish", ["to'garak", 'togarak'], 'Ikkalasida ham'],
    ["Xususiy repetitor yoki o'quv markaziga qatnashish", ['repetitor'], "Yo'q"],
    ["Ko'rishda", ["ko'rish", 'korish'], 'Qiynalmaydi'],
    ['Eshitishda', ['eshitish'], 'Qiynalmaydi'],
    ['Yurishda', ['yurish'], 'Qiynalmaydi'],
    ["O'rganishda", ["o'rganish", 'organish'], 'Qiynalmaydi'],
    ['Muloqotda', ['muloqot'], 'Qiynalmaydi'],
    ["Ko'zoynak holati", ["ko'zoynak", 'kozoynak'], "Yo'q"],
    ['Psixolog kuzatuvidami', ['psixolog'], "Yo'q"],
  ];
  function rowVal(row, keys) {
    const hk = Object.keys(row).find((h) => keys.some((k) => norm(h).includes(k)));
    return hk ? String(row[hk] || '').trim() : '';
  }

  async function stepCard(row) {
    const go = [...document.querySelectorAll('button')].find((b) => /kartochkasiga/i.test(b.innerText));
    if (!go) return "XATO: \"O'quvchi kartochkasiga o'tish\" tugmasi yo'q";
    go.click();
    let qb;
    for (let i = 0; i < 25 && !qb; i++) {
      await sleep(700);
      qb = [...document.querySelectorAll('button')].find((b) => /Qo.shimcha ma.lumotlar/i.test(b.innerText));
    }
    if (!qb) return "XATO: kartochka ochilmadi";
    await sleep(1000);
    qb.click();
    for (let i = 0; i < 15; i++) {
      await sleep(700);
      const main = document.querySelector('main');
      if (main && /19 \/ 19/.test(main.innerText)) return "so'rovnoma oldindan 19/19 to'ldirilgan";
      if (boxes()['kim bilan yashaydi'] && boxes()['kim bilan yashaydi'].querySelector('.v-select:not(.vs--disabled)')) break;
      const add = [...document.querySelectorAll('button,span,div,a')].reverse().find((e) => visible(e) && /^Qo.shish$/.test(e.innerText.trim()));
      if (add) {
        add.click();
        await sleep(1500);
      }
    }
    await guard();
    const errs = [];
    for (const [lbl, keys, def] of CARD) {
      const v = rowVal(row, keys) || def;
      const r = await pick(document, lbl, v);
      if (!r.ok) errs.push(r.msg);
    }
    const bs = boxes()['oiladagi bolalar soni'];
    const n = rowVal(row, ['bolalar soni']);
    if (bs && n) {
      const inp = bs.querySelector('input');
      setV(inp, String(parseInt(n, 10) || n));
      inp.blur();
    } else errs.push('bolalar soni yo\'q');
    await sleep(300);
    clearToasts();
    btnByText(document, 'Saqlash').pop().click();
    const t = await waitToast();
    await sleep(2500);
    const prog = ((document.querySelector('main').innerText.match(/\d+ \/ 19/)) || ['?'])[0];
    return (/saqlandi/i.test(t) ? "so'rovnoma saqlandi " : 'XATO so\'rovnoma: ' + (t || 'javob yo\'q') + ' ') + prog + (errs.length ? ' | ' + errs.join('; ') : '');
  }

  // ---------------- Qidirish ----------------
  const nameCol = (row) => rowVal(row, ['f.i.sh', 'fish', 'ism', "o'quvchi"]) || Object.values(row)[1] || '';
  function searchTerms(full) {
    const w = full.split(/\s+/).filter(Boolean);
    const chunk = (x) => (x || '').split(/[ʻʼ'’`‘]/).sort((a, b) => b.length - a.length)[0] || '';
    const sur = chunk(w[0]);
    const t = [sur];
    if (/h/i.test(sur)) t.push(sur.replace(/h/g, 'x').replace(/H/g, 'X'));
    if (w[1]) t.push(chunk(w[1]));
    return [...new Set(t.filter((x) => x.length >= 3))];
  }
  function stripXon(w) {
    return w.replace(/(xon|bonu|oy|bek)$/, '');
  }
  function matchRows(full) {
    const words = full.split(/\s+/).filter(Boolean);
    const sur = nameKey(words[0] || '');
    const first = stripXon(nameKey(words[1] || ''));
    return [...document.querySelectorAll('tbody tr')]
      .map((tr) => ({ tr, c: [...tr.querySelectorAll('td')].map((t) => t.innerText.trim()) }))
      .filter((x) => x.c.length > 4)
      .filter((x) => {
        const w = nameKey(x.c[2]).split(' ');
        return w[0] === sur && (!first || (w[1] || '').startsWith(first.slice(0, Math.max(4, first.length - 1))));
      });
  }

  // ---------------- Asosiy jarayon ----------------
  async function saveSt(st) {
    const cur = (await store.get('state')) || {};
    st.log = cur.log || st.log;
    if (cur.running === false) st.running = false; // To'xtatish bosilgan bo'lsa
    await store.set('state', st);
  }
  async function finishStudent(st, status) {
    st.results.push(status);
    st.idx += 1;
    st.phase = 'search';
    await saveSt(st);
  }

  async function run() {
    let st = await store.get('state');
    if (!st || !st.running) return;
    const cfg = st.cfg;
    try {
      while (true) {
        st = await store.get('state');
        await guard();
        const row = st.queue[st.idx];
        if (!row) {
          st.running = false;
          await saveSt(st);
          await log('TUGADI. Hisobotni "Hisobot (CSV)" tugmasi bilan yuklab oling.');
          render();
          return;
        }
        const full = nameCol(row);
        updateProgress(st, full);

        if (st.phase === 'search') {
          const terms = searchTerms(full);
          st.tryIdx = st.tryIdx || 0;
          const term = terms[st.tryIdx] || terms[0];
          if (!onList() || new URLSearchParams(location.search).get('search') !== term) {
            await log('Qidirilmoqda: ' + full + ' ("' + term + '")');
            await saveSt(st);
            location.href = '/PersonalInfo/Student?search=' + encodeURIComponent(term) + '&pagelimit=100';
            return; // sahifa qayta yuklanadi va davom etadi
          }
          for (let i = 0; i < 20; i++) {
            await sleep(700);
            if (document.querySelectorAll('tbody tr td').length > 4) break;
          }
          await sleep(1200);
          const hits = matchRows(full);
          if (!hits.length && st.tryIdx + 1 < terms.length) {
            st.tryIdx += 1;
            await saveSt(st);
            continue;
          }
          st.tryIdx = 0;
          if (hits.length !== 1) {
            const why = hits.length ? 'bir nechta mos keldi: ' + hits.map((h) => h.c[2]).join(', ') : "erp'da topilmadi (ismi boshqacha yozilgan bo'lishi mumkin)";
            await log('⚠ ' + full + ' — ' + why);
            await finishStudent(st, { name: full, erp: '', status: 'TOPILMADI', note: why });
            continue;
          }
          st.cur = { erp: hits[0].c[2], notes: [] };
          st.phase = 'edit';
          await saveSt(st);
          await log('Ochildi: ' + hits[0].c[2]);
          (hits[0].tr.querySelector('td a, td svg, td i, td button') || hits[0].tr.querySelector('td')).dispatchEvent(new MouseEvent('click', { bubbles: true }));
          for (let i = 0; i < 20 && !onEdit(); i++) await sleep(500);
          st.cur.editUrl = location.pathname;
          await saveSt(st);
          continue;
        }

        if (st.phase === 'edit') {
          if (!onEdit()) {
            if (st.cur && st.cur.editUrl) {
              location.href = st.cur.editUrl;
              return;
            }
            st.phase = 'search';
            await saveSt(st);
            continue;
          }
          await ready();
          if (cfg.doBirth) {
            const r = await stepBirth(cfg);
            st.cur.notes.push(r);
            await log('  ' + r);
          }
          if (cfg.doParents) {
            const rs = await stepParents(cfg);
            for (const r of rs) {
              st.cur.notes.push(r);
              await log('  ' + r);
            }
          }
          st = Object.assign(await store.get('state'), { cur: st.cur });
          st.phase = 'card';
          await saveSt(st);
          continue;
        }

        if (st.phase === 'card') {
          let r = 'so\'rovnoma o\'tkazib yuborildi';
          if (cfg.doCard) {
            if (onEdit()) r = await stepCard(row);
            else if (st.cur.editUrl) {
              location.href = st.cur.editUrl;
              return;
            }
          }
          st.cur.notes.push(r);
          await log('  ' + r);
          const bad = st.cur.notes.some((n) => /XATO|SAQLANMADI|MANZIL YO|javob bermadi|ochilmadi/.test(n));
          await finishStudent(st, { name: full, erp: st.cur.erp, status: bad ? 'CHALA' : 'TAYYOR', note: st.cur.notes.join(' | ') });
          await log((bad ? '◐ CHALA: ' : '✔ TAYYOR: ') + full);
          continue;
        }
      }
    } catch (e) {
      if (String(e.message) === 'STOPPED') {
        await log("To'xtatildi.");
      } else {
        await log('KUTILMAGAN XATO: ' + e.message + ' — to\'xtatildi. "Davom" bilan qayta urinib ko\'ring.');
        const s = await store.get('state');
        s.running = false;
        await store.set('state', s);
      }
      render();
    }
  }

  // ---------------- CSV ----------------
  function parseCSV(text) {
    text = text.replace(/^﻿/, '');
    const first = text.split('\n')[0];
    const d = (first.match(/;/g) || []).length > (first.match(/,/g) || []).length ? ';' : ',';
    const rows = [];
    let row = [], cur = '', q = false;
    for (let i = 0; i < text.length; i++) {
      const ch = text[i];
      if (q) {
        if (ch === '"' && text[i + 1] === '"') { cur += '"'; i++; }
        else if (ch === '"') q = false;
        else cur += ch;
      } else if (ch === '"') q = true;
      else if (ch === d) { row.push(cur); cur = ''; }
      else if (ch === '\n' || ch === '\r') {
        if (ch === '\r' && text[i + 1] === '\n') i++;
        row.push(cur); rows.push(row); row = []; cur = '';
      } else cur += ch;
    }
    if (cur || row.length) { row.push(cur); rows.push(row); }
    const head = rows.shift().map((h) => h.trim());
    return rows
      .filter((r) => r.some((c) => c.trim()))
      .map((r) => Object.fromEntries(head.map((h, i) => [h, (r[i] || '').trim()])));
  }
  const isChecked = (v) => /^(true|1|ha|yes|✓|x|да|истина)$/i.test(String(v || '').trim());

  // ---------------- Panel ----------------
  let host, root;
  function el(tag, attrs = {}, kids = []) {
    const e = document.createElement(tag);
    Object.entries(attrs).forEach(([k, v]) => (k === 'text' ? (e.textContent = v) : e.setAttribute(k, v)));
    kids.forEach((k) => e.appendChild(k));
    return e;
  }

  async function render() {
    const st = (await store.get('state')) || {};
    const cfg = Object.assign({}, DEFAULTS, (await store.get('cfg')) || {});
    if (!host) {
      host = el('div');
      host.style.cssText = 'position:fixed;right:12px;bottom:12px;z-index:2147483647';
      document.body.appendChild(host);
      root = host.attachShadow({ mode: 'open' });
    }
    root.innerHTML = '';
    const css = el('style', {
      text: `
      .wrap{width:340px;font:13px system-ui,sans-serif;background:#fff;color:#222;border-radius:12px;box-shadow:0 6px 24px rgba(0,0,0,.25);overflow:hidden}
      .hd{background:#2f2bd6;color:#fff;padding:8px 12px;display:flex;justify-content:space-between;align-items:center;cursor:pointer}
      .bd{padding:10px 12px;max-height:70vh;overflow:auto}
      label{display:block;margin:6px 0 2px;color:#555;font-size:12px}
      input[type=text]{width:100%;box-sizing:border-box;padding:5px 7px;border:1px solid #ccc;border-radius:6px}
      .row{display:flex;gap:6px;flex-wrap:wrap;margin-top:8px}
      button{border:0;border-radius:7px;padding:7px 10px;cursor:pointer;font-size:13px}
      .go{background:#28a745;color:#fff}.stop{background:#dc3545;color:#fff}.sec{background:#eef;color:#2f2bd6}
      .log{background:#f6f7f9;border-radius:6px;padding:6px;height:170px;overflow:auto;font:11px ui-monospace,monospace;white-space:pre-wrap;margin-top:8px}
      .prog{margin-top:6px;font-weight:600}
      .chk{display:flex;align-items:center;gap:6px;margin:3px 0;color:#333}
      .min .bd{display:none}`,
    });
    const minimized = (await store.get('min')) === true;
    const wrap = el('div', { class: 'wrap' + (minimized ? ' min' : '') });
    const hd = el('div', { class: 'hd' }, [el('b', { text: 'ERP avto-to\'ldirish' }), el('span', { text: minimized ? '▲' : '▼' })]);
    hd.onclick = async () => { await store.set('min', !minimized); render(); };
    const bd = el('div', { class: 'bd' });

    // Sozlamalar
    const f = (key, title) => {
      const i = el('input', { type: 'text', value: cfg[key] });
      i.onchange = async () => { const c = Object.assign({}, cfg, (await store.get('cfg')) || {}); c[key] = i.value; await store.set('cfg', c); };
      bd.append(el('label', { text: title }), i);
    };
    const c = (key, title) => {
      const i = el('input', { type: 'checkbox' });
      i.checked = !!cfg[key];
      i.onchange = async () => { const cc = Object.assign({}, cfg, (await store.get('cfg')) || {}); cc[key] = i.checked; await store.set('cfg', cc); };
      bd.append(el('div', { class: 'chk' }, [i, el('span', { text: title })]));
    };

    const file = el('input', { type: 'file', accept: '.csv,text/csv' });
    file.onchange = async () => {
      const txt = await file.files[0].text();
      const rows = parseCSV(txt);
      await store.set('rows', rows);
      await log('Jadval yuklandi: ' + rows.length + ' qator');
      render();
    };
    const rows = (await store.get('rows')) || [];
    bd.append(el('label', { text: "1. Jadval (CSV). Sheets → Yuklab olish → CSV" }), file,
      el('div', { text: rows.length ? 'Yuklangan: ' + rows.length + ' qator' : 'Jadval hali yuklanmagan', style: 'color:#666;font-size:12px;margin-top:2px' }));
    bd.append(el('label', { text: '2. Qadamlar' }));
    c('doBirth', "Tug'ilgan joy");
    c('doParents', 'Ota-ona (qarindoshlar)');
    c('doCard', "So'rovnoma (qo'shimcha ma'lumotlar)");
    c('onlyChecked', 'Faqat "Tekshirildi" belgilangan qatorlar');
    f('viloyat', "Viloyat");
    f('tuman', 'Tuman');
    f('mahalla', "Mahalla (manzilda bo'lsa)");
    f('millat', 'Millat "0" bo\'lsa');
    f('sababi', 'Sababi matni');

    const go = el('button', { class: 'go', text: st.running ? 'Ishlayapti…' : 'Boshlash' });
    go.onclick = async () => {
      if (st.running) return;
      const cfgNow = Object.assign({}, DEFAULTS, (await store.get('cfg')) || {});
      let q = rows.filter((r) => nameCol(r));
      if (cfgNow.onlyChecked) {
        const hk = Object.keys(rows[0] || {}).find((h) => /tekshir/i.test(h));
        if (hk) q = q.filter((r) => isChecked(r[hk]));
      }
      if (!q.length) return alert('Jadvalda ishlanadigan qator yo\'q.');
      if (!confirm(q.length + " ta o'quvchi uchun ma'lumotlar erp'ga kiritiladi va SAQLANADI. Boshlaymizmi?")) return;
      STOP = false;
      await store.set('state', { running: true, queue: q, idx: 0, phase: 'search', cfg: cfgNow, results: [], log: [] });
      await log('Boshlandi: ' + q.length + " ta o'quvchi");
      render();
      run();
    };
    const stop = el('button', { class: 'stop', text: "To'xtatish" });
    stop.onclick = async () => { STOP = true; const s = (await store.get('state')) || {}; s.running = false; await store.set('state', s); render(); };
    const cont = el('button', { class: 'sec', text: 'Davom' });
    cont.onclick = async () => {
      const s = await store.get('state');
      if (!s || !s.queue || s.idx >= s.queue.length) return alert('Davom ettiradigan ish yo\'q.');
      STOP = false; s.running = true; await store.set('state', s); render(); run();
    };
    const rep = el('button', { class: 'sec', text: 'Hisobot (CSV)' });
    rep.onclick = async () => {
      const s = (await store.get('state')) || {};
      const lines = [['Jadvaldagi ism', "erp'dagi ism", 'Holat', 'Izoh']].concat((s.results || []).map((r) => [r.name, r.erp, r.status, r.note]));
      const csv = '﻿' + lines.map((l) => l.map((x) => '"' + String(x || '').replace(/"/g, '""') + '"').join(',')).join('\n');
      const a = el('a', { href: URL.createObjectURL(new Blob([csv], { type: 'text/csv' })), download: 'erp-hisobot.csv' });
      document.body.appendChild(a); a.click(); a.remove();
    };
    bd.append(el('div', { class: 'row' }, [go, stop, cont, rep]));
    bd.append(el('div', { class: 'prog', id: 'prog', text: st.queue ? (Math.min(st.idx, st.queue.length) + ' / ' + st.queue.length) : '' }));
    const lg = el('div', { class: 'log', id: 'log' });
    lg.textContent = (st.log || []).join('\n');
    bd.append(lg);
    wrap.append(hd, bd);
    root.append(css, wrap);
    lg.scrollTop = lg.scrollHeight;
  }
  function renderLog(st) {
    if (!root) return;
    const lg = root.getElementById('log');
    if (lg) { lg.textContent = (st.log || []).join('\n'); lg.scrollTop = lg.scrollHeight; }
  }
  function updateProgress(st, name) {
    if (!root) return;
    const p = root.getElementById('prog');
    if (p) p.textContent = (st.idx + 1) + ' / ' + st.queue.length + ' — ' + name;
  }

  // ---------------- Ishga tushish ----------------
  (async () => {
    await render();
    const st = await store.get('state');
    if (st && st.running) {
      await sleep(2500);
      run();
    }
  })();
})();
