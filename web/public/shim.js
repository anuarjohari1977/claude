/* ANUAR ISD (web): menggantikan antara muka Android (window.Android) dengan panggilan ke pelayan. */
(function () {
  const B = window.ISD_BASE || '';
  let TOK = ''; try { TOK = localStorage.getItem('isd_t') || ''; } catch (e) {}
  const q = () => TOK ? '?t=' + encodeURIComponent(TOK) : '';
  const PICKS = {};          // nama sementara → {data (base64), doc, label}
  let UPD = {};              // id tiket → senarai update (format app)
  let seq = 0;

  function toast(s) {
    let t = document.getElementById('wtoast');
    if (!t) {
      t = document.createElement('div'); t.id = 'wtoast';
      t.style.cssText = 'position:fixed;left:50%;bottom:26px;transform:translateX(-50%);z-index:9999;background:#1d2633;color:#fff;padding:11px 18px;border-radius:12px;font:14px sans-serif;box-shadow:0 8px 26px rgba(0,0,0,.45);max-width:86vw;text-align:center;transition:opacity .3s';
      document.body.appendChild(t);
    }
    t.textContent = s; t.style.opacity = '1'; clearTimeout(t._h); t._h = setTimeout(() => { t.style.opacity = '0'; }, 3200);
  }
  async function api(p, body) {
    const r = await fetch(B + p, { method: 'POST', headers: Object.assign({ 'Content-Type': 'application/json' }, TOK ? { 'X-ISD-Session': TOK } : {}), body: JSON.stringify(body || {}), credentials: 'same-origin' });
    let j = {}; try { j = await r.json(); } catch (e) { j = { err: 'Respons pelayan tak sah' }; }
    if (j.relogin) { try { localStorage.removeItem('isd_t'); } catch (e) {} location.href = B + '/login'; throw new Error('Sesi tamat'); }
    return j;
  }
  let PDFJS = null;
  const pdfLib = () => PDFJS || (PDFJS = new Promise((ok, no) => {
    const V = 'https://cdnjs.cloudflare.com/ajax/libs/pdf.js/3.11.174/';
    const sc = document.createElement('script'); sc.src = V + 'pdf.min.js';
    sc.onload = () => { window.pdfjsLib.GlobalWorkerOptions.workerSrc = V + 'pdf.worker.min.js'; ok(window.pdfjsLib); };
    sc.onerror = () => { PDFJS = null; no(new Error('pdf.js')); }; document.head.appendChild(sc);
  }));
  let QRLIB = null;
  const qrLib = () => QRLIB || (QRLIB = new Promise((ok, no) => {
    const sc = document.createElement('script'); sc.src = 'https://cdn.jsdelivr.net/npm/html5-qrcode@2.3.8/html5-qrcode.min.js';
    sc.onload = () => ok(window.Html5Qrcode); sc.onerror = () => { QRLIB = null; no(new Error('Pustaka imbasan gagal dimuat')); }; document.head.appendChild(sc);
  }));
  async function scanWeb(kind, target) {
    const ov = document.createElement('div');
    ov.style.cssText = 'position:fixed;inset:0;z-index:99999;background:rgba(0,0,0,.88);display:flex;flex-direction:column;align-items:center;justify-content:center;gap:12px;color:#fff;font:600 14px sans-serif';
    ov.innerHTML = '<div>' + (kind === 'qr' ? '▦ Imbas QR' : '║▌ Imbas Barcode') + ' — halakan kamera ke label No. Siri</div><div id="qrv" style="width:min(92vw,520px);background:#000;border-radius:12px;overflow:hidden"></div><div id="qrm" style="opacity:.8"></div><button id="qrx" style="padding:10px 26px;border-radius:12px;border:0;font-weight:700">✕ Batal</button>';
    document.body.appendChild(ov);
    let sc = null; const close = async () => { try { if (sc) await sc.stop(); } catch (e) {} ov.remove(); };
    ov.querySelector('#qrx').onclick = close;
    try {
      const L = await qrLib(), F = window.Html5QrcodeSupportedFormats;
      const fm = kind === 'qr' ? [F.QR_CODE, F.DATA_MATRIX] : [F.CODE_128, F.CODE_39, F.CODE_93, F.CODABAR, F.EAN_13, F.EAN_8, F.ITF, F.UPC_A, F.UPC_E, F.PDF_417];
      sc = new L('qrv', { formatsToSupport: fm, verbose: false });
      await sc.start({ facingMode: 'environment' }, { fps: 10, qrbox: kind === 'qr' ? { width: 240, height: 240 } : { width: 320, height: 120 } },
        txt => { close(); onSerial(target, txt); }, () => {});
    } catch (e) { ov.querySelector('#qrm').textContent = 'Kamera tidak dapat dibuka: ' + (e.message || e) + ' — sila taip manual.'; }
  }
  const fileUrl = n => B + '/file/' + encodeURIComponent(n) + q();
  const isImg = n => /\.(jpe?g|png|webp|gif)$/i.test(n || '');

  /* ---- pilih gambar / fail ---- */
  function readAsDataURL(f) { return new Promise((ok, no) => { const r = new FileReader(); r.onload = () => ok(r.result); r.onerror = no; r.readAsDataURL(f); }); }
  function shrink(dataUrl, max, q) {
    return new Promise(ok => {
      const im = new Image();
      im.onload = () => {
        const k = Math.min(1, max / Math.max(im.width, im.height));
        const c = document.createElement('canvas'); c.width = Math.round(im.width * k); c.height = Math.round(im.height * k);
        c.getContext('2d').drawImage(im, 0, 0, c.width, c.height); ok(c.toDataURL('image/jpeg', q));
      };
      im.onerror = () => ok(null); im.src = dataUrl;
    });
  }
  function pick(kind) {
    const inp = document.createElement('input'); inp.type = 'file';
    if (kind === 'file') inp.accept = '*/*'; else { inp.accept = 'image/*'; inp.multiple = kind !== 'camera'; }
    if (kind === 'camera' || kind === 'scan') inp.setAttribute('capture', 'environment');
    inp.onchange = async () => {
      for (const f of Array.from(inp.files || [])) {
        try {
          const name = (kind === 'file' ? 'DOC_' : 'IMG_') + Date.now() + '_' + (seq++);
          if (kind === 'file' && !/^image\//.test(f.type)) {
            if (f.size > 25 * 1024 * 1024) { toast('Fail melebihi 25 MB: ' + f.name); continue; }
            const d = await readAsDataURL(f);
            PICKS[name] = { data: d.split(',')[1], doc: true, label: f.name };
            onPicked({ name, file: true, label: f.name, thumb: '' });
          } else {
            const d = await shrink(await readAsDataURL(f), 1600, 0.82);
            if (!d) { toast('Gambar tak dapat dibaca: ' + f.name); continue; }
            PICKS[name] = { data: d.split(',')[1], doc: false, label: f.name };
            onPicked({ name, thumb: await shrink(d, 260, 0.6) });
          }
        } catch (e) { toast('Gagal baca fail: ' + e.message); }
      }
    };
    inp.click();
  }

  /* ---- PDF: cetak / simpan sebagai PDF melalui pelayar ---- */
  function printSpec(specJson) {
    let sp; try { sp = JSON.parse(specJson); } catch (e) { return; }
    const esc = s => String(s == null ? '' : s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
    let h = `<!doctype html><html><head><meta charset="utf-8"><title>${esc(sp.file || sp.title)}</title><style>
      body{font:12px/1.45 Arial,sans-serif;color:#222;margin:28px}h1{font-size:19px;margin:0 0 4px;color:#b3261e}.sub{color:#666;margin-bottom:16px}
      h2{font-size:14px;margin:18px 0 6px;border-bottom:2px solid #b3261e;padding-bottom:3px}table{width:100%;border-collapse:collapse;margin-bottom:8px}
      th{background:#f3e9e6;text-align:left}th,td{border:1px solid #ccc;padding:5px 7px;vertical-align:top}.kv td:first-child{width:28%;color:#555}
      @media print{.np{display:none}}</style></head><body>
      <div class="np" style="margin-bottom:14px"><button onclick="print()" style="padding:8px 16px;font-size:14px">🖨 Cetak / Simpan PDF</button></div>
      <h1>${esc(sp.title)}</h1><div class="sub">${esc(sp.sub)}</div>`;
    for (const s of sp.sections || []) {
      h += `<h2>${esc(s.title)}</h2><table><tr>${(s.head || []).map(x => `<th>${esc(x)}</th>`).join('')}</tr>`;
      for (const r of s.rows || []) h += `<tr>${r.map(x => `<td>${esc(x)}</td>`).join('')}</tr>`;
      h += '</table>';
    }
    h += '</body></html>';
    const w = window.open('', '_blank'); if (!w) { toast('Benarkan pop-up untuk PDF'); return; }
    w.document.write(h); w.document.close(); setTimeout(() => { try { w.focus(); w.print(); } catch (e) {} }, 400);
  }

  function setAll(j) { if (j.updates) UPD = j.updates; }

  window.Android = {
    msg: toast,
    back() { history.back(); },
    open() { toast('Skrin ISD hanya dalam app Android (Root / Admin-A)'); },
    isd() { toast('Skrin ISD hanya dalam app Android'); },
    resync() { toast('Salin Semua dibuat oleh app Android (Root / Admin-A) — data di sini dikemas kini automatik'); },
    shrinkBox() { toast('Kecilkan gambar Box: guna app Android'); },
    setTheme(t) { try { localStorage.setItem('theme', t); } catch (e) {} },
    reload() { boot(); },
    async logout() { try { await api('/api/logout'); } catch (e) {} try { localStorage.removeItem('isd_t'); } catch (e) {} location.href = B + '/login'; },
    async changePin(o, n) { const j = await api('/api/pin', { old: o, new: n }); toast(j.err || j.msg); },
    async rename(n) { const j = await api('/api/rename', { name: n }); toast(j.err || j.msg); if (!j.err) boot(); },
    pick,
    discard(n) { delete PICKS[n]; },
    getUpdates(id) { return JSON.stringify(UPD[id] || []); },
    loadThumbs(namesJson) {
      const m = {}; for (const n of JSON.parse(namesJson || '[]')) if (isImg(n)) m[n] = fileUrl(n);
      setTimeout(() => setThumbs(m), 0);
    },
    async pdfPreview(namesJson) {
      const names = JSON.parse(namesJson || '[]'), m = {};
      for (const n of names) if (isImg(n)) m[n] = { pages: [fileUrl(n)], total: 1 };
      setTimeout(() => setPdfPrev(m), 0);
      for (const n of names.filter(x => /\.pdf$/i.test(x))) {
        try {
          const lib = await pdfLib();
          const buf = await (await fetch(fileUrl(n), { credentials: 'same-origin' })).arrayBuffer();
          const doc = await lib.getDocument({ data: buf }).promise, pages = [];
          for (let i = 1; i <= Math.min(20, doc.numPages); i++) {
            const pg = await doc.getPage(i), v0 = pg.getViewport({ scale: 1 }), vp = pg.getViewport({ scale: 1000 / v0.width });
            const cv = document.createElement('canvas'); cv.width = vp.width; cv.height = vp.height;
            const cx = cv.getContext('2d'); cx.fillStyle = '#fff'; cx.fillRect(0, 0, cv.width, cv.height);
            await pg.render({ canvasContext: cx, viewport: vp }).promise; pages.push(cv.toDataURL('image/jpeg', .75));
          }
          setPdfPrev({ [n]: { pages, total: doc.numPages } });
        } catch (e) { setPdfPrev({ [n]: { frame: fileUrl(n) } }); }
      }
    },
    scanCode(kind, target) { scanWeb(kind, target); },
    viewImage(n) { window.open(fileUrl(n) + (isImg(n) ? '' : (TOK ? '&' : '?') + 'dl=1'), '_blank'); },
    isdImgs(id) {
      const d = (typeof DATA !== 'undefined' ? DATA : []).find(x => x.id == id) || {};
      setTimeout(() => setIsdImgs(id, (d.isdImg || []).map(n => ({ n, t: n.split('__').pop(), src: B + '/isdimg/' + encodeURIComponent(n) + q() }))), 0);
    },
    isdImgFull(n) { showIsdImg(B + '/isdimg/' + encodeURIComponent(n) + q(), n.split('__').pop()); },
    async saveUpdate(id, date, note, status, imagesJson, sn) {
      try {
        const files = JSON.parse(imagesJson || '[]').map(n => PICKS[n]).filter(Boolean).map(p => ({ data: p.data, doc: p.doc, label: p.label }));
        const j = await api('/api/update/save', { id, date, note, status, files, sn });
        if (j.err) return onSaveErr(j.err);
        JSON.parse(imagesJson || '[]').forEach(n => delete PICKS[n]);
        setAll(j); onSaved(id, j.ups, j.data);
      } catch (e) { onSaveErr(e.message); }
    },
    async deleteUpdate(id, key) {
      try { const j = await api('/api/update/delete', { id, key }); if (j.err) return onSaveErr(j.err); setAll(j); onSaved(id, j.ups, j.data, j.msg); }
      catch (e) { onSaveErr(e.message); }
    },
    async editUpdate(id, key, date, note, status, sn) {
      try { const j = await api('/api/update/edit', { id, key, date, note, status, sn }); if (j.err) return onSaveErr(j.err); setAll(j); onSaved(id, j.ups, j.data, j.msg); }
      catch (e) { onSaveErr(e.message); }
    },
    async requestClose(id, note) {
      try { const j = await api('/api/close/request', { id, note }); if (j.err) { onCloseReq(DATA, 'Gagal: ' + j.err); return; } setAll(j); onCloseReq(j.data, j.msg); }
      catch (e) { onCloseReq(DATA, 'Gagal: ' + e.message); }
    },
    async decideClose(id, accept, reason) {
      try { const j = await api('/api/close/decide', { id, accept, reason }); if (j.err) { onCloseReq(DATA, 'Gagal: ' + j.err); return; } setAll(j); onCloseReq(j.data, j.msg); }
      catch (e) { onCloseReq(DATA, 'Gagal: ' + e.message); }
    },
    async aiEval(system, prompt) {
      try { const j = await api('/api/ai/eval', { system, prompt }); onAiEval(j.text || '', j.err || ''); }
      catch (e) { onAiEval('', e.message); }
    },
    log() {},
    async getDone() { try { const j = await api('/api/done', {}); onDone(j.done || [], j.err || ''); } catch (e) { onDone([], e.message || 'ralat'); } },
    getLog() { setTimeout(() => onLog([], 'Log pengguna hanya dalam app Android'), 0); },
    saveLogCsv() {},
    reportPdf(spec) { printSpec(spec); },
    pdf(spec) { printSpec(spec); },
    exportCsv() { location.href = B + '/csv' + q(); },
    async userAction(json) { const j = await api('/api/user/action', JSON.parse(json)); if (j.err) return toast(j.err); onUsers(j.users, j.msg); },
    async sendNotice(t, m, g) { const j = await api('/api/notice/send', { title: t, msg: m, target: g }); if (j.err) return toast(j.err); onNotices(j.notices, j.msg); },
    async delNotice(id) { const j = await api('/api/notice/delete', { id }); if (j.err) return toast(j.err); onNotices(j.notices, j.msg); },
    ackNotices(idsJson) { api('/api/notice/ack', { ids: JSON.parse(idsJson || '[]') }).catch(() => {}); },
    async geo(json) {
      const items = JSON.parse(json || '[]');
      // hantar berkumpulan supaya kemajuan dipaparkan
      const out = {};
      for (let i = 0; i < items.length; i += 10) {
        const part = items.slice(i, i + 10);
        try {
          const j = await api('/api/geo', { items: part });
          for (const k of Object.keys(j.geo || {})) { out[k] = j.geo[k]; geoPart(k, j.geo[k]); }
        } catch (e) {}
        geoProgress(Math.min(i + 10, items.length), items.length);
      }
      geoDone(out);
    },
  };

  async function boot() {
    try {
      const j = await api('/api/init');
      if (j.err) { toast(j.err); return; }
      setAll(j);
      try { j.meta.theme = localStorage.getItem('theme') || j.meta.theme; } catch (e) {}
      init(j.data, j.meta, j.users, j.notices);
    } catch (e) { toast('Gagal muat data: ' + e.message); }
  }
  // Root / Admin-A: tinjau permohonan CLOSE setiap 30 saat (butang Accept Ticket berkelip)
  let crSig = '';
  setInterval(async () => { try { if (typeof META === 'undefined' || !META.admin) return;
    const j = await api('/api/crpoll', { sig: crSig }); if (!j.sig) return; const first = !crSig; crSig = j.sig;
    if (j.data && !first) { setAll(j); onCrPoll(j.data); } } catch (e) {} }, 30000);
  // tinjau notifikasi setiap minit
  setInterval(async () => { try { const j = await api('/api/notices'); if (j.notices) onNoticePoll(j.notices); } catch (e) {} }, 60000);
  window.addEventListener('load', boot);
})();
