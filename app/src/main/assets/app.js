/* ANUAR PLAN — app planning kerja dengan analisis automatik & Automated API */
'use strict';

/* ================= UTIL ================= */
const $ = s => document.querySelector(s);
const uid = () => Math.random().toString(36).slice(2, 10) + Date.now().toString(36).slice(-4);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const DAY = 86400000;
const pd = s => { if (!s) return null; const [y, m, d] = s.split('-').map(Number); return new Date(y, m - 1, d); };
const fd = d => d ? `${d.getFullYear()}-${String(d.getMonth()+1).padStart(2,'0')}-${String(d.getDate()).padStart(2,'0')}` : '';
const today = () => { const d = new Date(); d.setHours(0,0,0,0); return d; };
const addDays = (d, n) => { const x = new Date(d); x.setDate(x.getDate() + n); return x; };
const diffDays = (a, b) => Math.round((pd(b) - pd(a)) / DAY);
const BULAN = ['Jan','Feb','Mac','Apr','Mei','Jun','Jul','Ogo','Sep','Okt','Nov','Dis'];
const HARI = ['Ahd','Isn','Sel','Rab','Kha','Jum','Sab'];
const fmtD = s => { const d = pd(s); return d ? `${d.getDate()} ${BULAN[d.getMonth()]} ${d.getFullYear()}` : '-'; };
const isAndroid = typeof window.Android !== 'undefined';

/* Popup pengesahan (Batal / Sahkan) — pulangkan Promise<boolean> */
function confirmBox({ title = 'Sahkan', msg = '', ok = 'Ya', cancel = 'Batal', danger = false, icon = '' } = {}) {
  return new Promise(res => {
    const el = document.createElement('div'); el.className = 'cfm';
    el.innerHTML = `<div class="cbox ${danger ? 'danger' : ''}">${danger ? `<div class="ic">${icon || '🗑'}</div>` : ''}<h2>${esc(title)}</h2><div class="msg">${msg}</div>
      <div class="grid2" style="margin-top:16px"><button class="btn" data-a="0">${esc(cancel)}</button><button class="btn ${danger ? 'danger' : 'pri'}" data-a="1">${esc(ok)}</button></div></div>`;
    const done = v => { el.remove(); res(v); };
    el.onclick = e => { const a = e.target.closest('[data-a]'); if (a) done(a.dataset.a === '1'); else if (e.target === el) done(false); };
    window._cfmClose = () => done(false);
    document.body.appendChild(el);
  });
}
function toast(m) { const t = $('#toast'); t.textContent = m; t.classList.remove('hidden'); clearTimeout(t._h); t._h = setTimeout(() => t.classList.add('hidden'), 2600); }

/* ================= STATE ================= */
const DEF_SETTINGS = { apiKey: '', model: 'claude-sonnet-5-5', weekend: [0, 6], hoursPerDay: 8, holidays: '',
  boxLink: 'https://box.fhsbatwork.com.my/s/Xr7NAnKaCocGwom', boxPass: '', boxFolder: 'ANUAR_PLAN', boxAuto: true };
let S = load();
function load() {
  try { const s = JSON.parse(localStorage.getItem('anuarplan') || 'null'); if (s) { s.settings = Object.assign({}, DEF_SETTINGS, s.settings); return s; } } catch (e) {}
  return { projects: [], currentId: null, settings: { ...DEF_SETTINGS } };
}
function persist() { localStorage.setItem('anuarplan', JSON.stringify(S)); }
function save(touch = true) { const p = P(); if (touch && p) p.updatedAt = Date.now(); persist(); if (touch) schedulePush(); }
const P = () => S.projects.find(p => p.id === S.currentId) || null;
const JENIS = ['IT', 'Tapak / Kejuruteraan', 'Umum'];
const projType = p => (p && JENIS.includes(p.type)) ? p.type : 'IT';

/* ================= INDEXEDDB (dokumen rujukan) ================= */
let dbP = null;
function db() {
  if (dbP) return dbP;
  dbP = new Promise((res, rej) => {
    const r = indexedDB.open('anuarplan-docs', 1);
    r.onupgradeneeded = () => r.result.createObjectStore('docs', { keyPath: 'id' }).createIndex('pid', 'projectId');
    r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error);
  });
  return dbP;
}
async function docsOf(pid) {
  const d = await db();
  return new Promise(res => { const q = d.transaction('docs').objectStore('docs').index('pid').getAll(pid); q.onsuccess = () => res(q.result || []); });
}
async function putDoc(o) { const d = await db(); return new Promise(res => { const tx = d.transaction('docs', 'readwrite'); tx.objectStore('docs').put(o); tx.oncomplete = res; }); }
async function delDoc(id) { const d = await db(); return new Promise(res => { const tx = d.transaction('docs', 'readwrite'); tx.objectStore('docs').delete(id); tx.oncomplete = res; }); }

/* ================= KIRAAN DURASI ================= */
function holidaySet() { return new Set((S.settings.holidays || '').split(/[\s,;]+/).filter(Boolean)); }
function workDays(start, end) {
  const a = pd(start), b = pd(end); if (!a || !b || b < a) return 0;
  const we = S.settings.weekend, hs = holidaySet(); let n = 0;
  for (let d = new Date(a); d <= b; d = addDays(d, 1)) if (!we.includes(d.getDay()) && !hs.has(fd(d))) n++;
  return n;
}
function calDays(start, end) { const a = pd(start), b = pd(end); return a && b && b >= a ? diffDays(start, end) + 1 : 0; }
function endFromWorkDays(start, n) {
  let d = pd(start); if (!d || n < 1) return start;
  const we = S.settings.weekend, hs = holidaySet(); let c = 0;
  while (true) { if (!we.includes(d.getDay()) && !hs.has(fd(d))) c++; if (c >= n) break; d = addDays(d, 1); }
  return fd(d);
}
function taskHours(t) { return Number(t.hours) || workDays(t.start, t.end) * (S.settings.hoursPerDay || 8); }
function projectSpan(p) {
  const ts = p.tasks.filter(t => t.start && t.end);
  let s = p.start, e = p.end;
  ts.forEach(t => { if (!s || t.start < s) s = t.start; if (!e || t.end > e) e = t.end; });
  return { start: s, end: e };
}

/* Anjak jadual ikut hari kerja: kekalkan kedudukan & durasi hari kerja, elak hari cuti */
function wdShifter(oldStart, newStart) {
  const isWork = d => d && !S.settings.weekend.includes(pd(d).getDay()) && !holidaySet().has(d);
  const nextWork = d => { let x = pd(d); for (let i = 0; i < 30 && !isWork(fd(x)); i++) x = addDays(x, 1); return fd(x); };
  const doShift = !!(oldStart && newStart && oldStart !== newStart), base = doShift ? nextWork(newStart) : null;
  const mvStart = d => { if (!doShift || !d) return d; const k = Math.max(0, workDays(oldStart, d) - (isWork(d) ? 1 : 0)); return k ? endFromWorkDays(base, k + 1) : base; };
  const mvEnd = (s0, e0, newS) => (!doShift || !e0 || !s0) ? e0 : endFromWorkDays(newS, Math.max(1, workDays(s0, e0)));
  const shiftTask = t => { const ns = mvStart(t.start); t.end = mvEnd(t.start, t.end, ns); t.start = ns; };
  return { doShift, base, mvStart, mvEnd, shiftTask };
}

/* ================= ANALISIS AUTOMATIK (tempatan) ================= */
function analyse(p) {
  const T = today(), ts = fd(T), tasks = p.tasks, issues = [];
  const n = tasks.length;
  const done = tasks.filter(t => t.status === 'Selesai').length;
  const totH = tasks.reduce((a, t) => a + taskHours(t), 0);
  const progW = totH ? tasks.reduce((a, t) => a + taskHours(t) * (t.status === 'Selesai' ? 100 : (Number(t.progress) || 0)), 0) / totH : 0;
  const span = projectSpan(p);
  // kemajuan sepatutnya ikut masa (planned value)
  let planned = 0;
  tasks.forEach(t => {
    const cd = calDays(t.start, t.end); if (!cd) return;
    let f = ts < t.start ? 0 : ts > t.end ? 1 : (diffDays(t.start, ts) + 1) / cd;
    planned += taskHours(t) * f * 100;
  });
  planned = totH ? planned / totH : 0;
  const spi = planned > 0 ? progW / planned : 1;

  const overdue = tasks.filter(t => t.end && t.end < ts && t.status !== 'Selesai');
  overdue.forEach(t => issues.push({ lv: 'hi', m: `Lewat: <b>${esc(t.title)}</b> sepatutnya siap ${fmtD(t.end)} (${diffDays(t.end, ts)} hari lewat, ${t.progress || 0}% siap).` }));
  const lateStart = tasks.filter(t => t.start && t.start < ts && t.status === 'Belum' && !(t.end < ts));
  lateStart.forEach(t => issues.push({ lv: 'md', m: `Belum bermula: <b>${esc(t.title)}</b> dijadual mula ${fmtD(t.start)}.` }));
  tasks.forEach(t => {
    if (!t.start || !t.end) issues.push({ lv: 'md', m: `Tarikh tidak lengkap: <b>${esc(t.title)}</b>.` });
    else if (t.end < t.start) issues.push({ lv: 'hi', m: `Tarikh tamat sebelum tarikh mula: <b>${esc(t.title)}</b>.` });
    (t.deps || []).forEach(did => {
      const d = tasks.find(x => x.id === did);
      if (d && d.end && t.start && t.start <= d.end) issues.push({ lv: 'hi', m: `Konflik kebergantungan: <b>${esc(t.title)}</b> mula ${fmtD(t.start)} sebelum <b>${esc(d.title)}</b> tamat ${fmtD(d.end)}.` });
    });
  });
  if (p.end && span.end && span.end > p.end) issues.push({ lv: 'hi', m: `Jadual tugasan melepasi tarikh sasaran projek (${fmtD(p.end)}) — tamat sebenar ${fmtD(span.end)}.` });

  // beban kerja PIC (jam/hari bertindih)
  const load = {};
  tasks.filter(t => t.start && t.end && t.status !== 'Selesai').forEach(t => {
    const wd = workDays(t.start, t.end) || 1, perDay = taskHours(t) / wd, who = (t.pic || 'Tiada PIC').trim();
    for (let d = pd(t.start); d <= pd(t.end); d = addDays(d, 1)) {
      if (S.settings.weekend.includes(d.getDay())) continue;
      const k = who + '|' + fd(d); load[k] = (load[k] || 0) + perDay;
    }
  });
  const over = {};
  Object.entries(load).forEach(([k, h]) => { const [who, d] = k.split('|'); if (h > (S.settings.hoursPerDay || 8) + 0.01) { (over[who] = over[who] || []).push(d); } });
  Object.entries(over).forEach(([who, ds]) => { ds.sort(); issues.push({ lv: 'md', m: `Beban berlebihan: <b>${esc(who)}</b> melebihi ${S.settings.hoursPerDay} jam/hari pada ${ds.length} hari (mula ${fmtD(ds[0])}).` }); });
  const noPic = tasks.filter(t => !t.pic).length;
  if (noPic) issues.push({ lv: 'info', m: `${noPic} tugasan belum ada PIC.` });

  // laluan kritikal ringkas (rantai kebergantungan terpanjang ikut hari kalendar)
  const memo = {};
  const chain = t => {
    if (memo[t.id]) return memo[t.id];
    memo[t.id] = { len: 0, path: [] };
    let best = { len: 0, path: [] };
    (t.deps || []).forEach(id => { const d = tasks.find(x => x.id === id); if (d) { const c = chain(d); if (c.len > best.len) best = c; } });
    return memo[t.id] = { len: best.len + calDays(t.start, t.end), path: [...best.path, t] };
  };
  let crit = { len: 0, path: [] };
  tasks.forEach(t => { const c = chain(t); if (c.len > crit.len) crit = c; });

  const next7 = tasks.filter(t => t.start >= ts && t.start <= fd(addDays(T, 7)) && t.status !== 'Selesai');
  let score = 100 - overdue.length * 12 - issues.filter(i => i.lv === 'hi').length * 6 - issues.filter(i => i.lv === 'md').length * 3;
  if (spi < 0.9) score -= Math.round((0.9 - spi) * 60);
  score = Math.max(0, Math.min(100, score));
  if (!issues.length && n) issues.push({ lv: 'ok', m: 'Tiada isu dikesan. Plan kelihatan sihat.' });
  return { n, done, totH, prog: progW, planned, spi, overdue, next7, issues, span, crit, score, over };
}

/* ================= NAVIGASI ================= */
let view = 'projek';
document.querySelectorAll('nav.bottom button').forEach(b => b.onclick = () => go(b.dataset.v));
$('#btnSettings').onclick = () => openSettings();
function go(v) {
  view = v;
  document.querySelectorAll('nav.bottom button').forEach(b => b.classList.toggle('on', b.dataset.v === v));
  render(); window.scrollTo(0, 0);
}
document.addEventListener('toggle', e => { if (e.target.matches?.('details.updh') && e.target.open) hydrateThumbs(); }, true);
window.goBack = () => {
  if (document.querySelector('.lightbox')) { document.querySelector('.lightbox').remove(); return true; }
  const c = document.querySelector('.cfm'); if (c) { window._cfmClose?.(); return true; }
  if (!$('#modal').classList.contains('hidden')) { closeModal(); return true; }
  if (view !== 'projek') { go('projek'); return true; }
  return false;
};
function render() {
  const p = P();
  $('#projName').textContent = p ? p.name : 'Tiada projek';
  showSync();
  if (view !== 'projek' && !p) { $('#view').innerHTML = `<div class="empty">Cipta atau pilih projek dahulu.<br><br><button class="btn pri" onclick="go('projek')">Ke Projek</button></div>`; return; }
  ({ projek: vProjek, tugasan: vTugasan, timeplan: vTimeplan, analisis: vAnalisis, ai: vAI })[view]();
  setTimeout(hydrateThumbs, 0);
}
function openModal(html) { $('#sheet').innerHTML = html; $('#modal').classList.remove('hidden'); }
function closeModal() {
  $('#modal').classList.add('hidden');
  // buang dokumen draf tugasan baru yang tidak disimpan
  if (TD && TD.isNew && !TD.saved && !TD.busy) { const id = TD.id, pid = TD.pid; TD = null; docsOf(pid).then(ds => ds.filter(d => d.taskId === id).forEach(d => delDoc(d.id))); }
  else if (TD && !TD.busy) TD = null;
}
let TD = null; // draf tugasan yang sedang diedit
$('#modal').onclick = e => { if (e.target.id === 'modal') closeModal(); };

/* ================= VIEW: PROJEK ================= */
function vProjek() {
  const p = P();
  // ---------- A: senarai projek ----------
  let A = `<section class="box boxA"><div class="boxhead"><span class="tag">A</span><h2>Senarai projek (${S.projects.length})</h2><button class="btn pri sm" onclick="editProject()">+ Projek Baru</button></div>`;
  if (!S.projects.length) A += `<div class="empty">Belum ada projek.<br>Tekan <b>+ Projek Baru</b> untuk mula.</div>`;
  S.projects.forEach(x => {
    const a = analyse(x), sp = projectSpan(x);
    A += `<div class="pcard ${x.id === S.currentId ? 'on' : ''}" onclick="pickProject('${x.id}')">
      <div class="nm">${esc(x.name)}</div><span class="chip cnt">${x.tasks.length} tugasan</span>
      <div class="mut" style="font-size:12px;margin-top:2px">${fmtD(sp.start)} → ${fmtD(sp.end)} · ${calDays(sp.start, sp.end)} hari</div>
      <div class="bar" style="margin-right:44px"><div style="width:${a.prog.toFixed(0)}%"></div></div>
      <div class="mut" style="font-size:12px;margin-top:4px">${a.prog.toFixed(0)}% siap · Skor ${a.score}</div>
      <button class="del" title="Padam projek" onclick="event.stopPropagation();delProject('${x.id}')">🗑</button></div>`;
  });
  A += `</section>`;
  // ---------- B: projek semasa ----------
  let B = `<section class="box boxB"><div class="boxhead"><span class="tag">B</span><h2>Projek semasa</h2></div>`;
  if (!p) B += `<div class="empty">Pilih projek dari senarai.</div>`;
  else {
    const a = analyse(p), sp = projectSpan(p), sc = a.score >= 75 ? 'var(--grn)' : a.score >= 50 ? 'var(--gold)' : 'var(--red)';
    B += `<div class="row" style="align-items:flex-start"><div class="sp"><div style="font-size:17px;font-weight:800">${esc(p.name)}</div>
        <div class="mut" style="font-size:12px">${projType(p)} · ${esc(p.owner) || '-'}</div></div>
        <div class="score" style="width:56px;height:56px;font-size:17px;border:3px solid ${sc};color:${sc}">${a.score}</div></div>
      <div class="kpis" style="margin-top:10px">
        <div class="kpi"><b>${a.prog.toFixed(0)}%</b><span>Kemajuan</span></div>
        <div class="kpi"><b>${p.tasks.length}</b><span>Tugasan · ${phases(p).length} fasa</span></div>
        <div class="kpi"><b>${workDays(sp.start, sp.end)}</b><span>Hari kerja</span></div>
        <div class="kpi"><b style="color:${a.overdue.length ? 'var(--red)' : 'var(--grn)'}">${a.overdue.length}</b><span>Lewat</span></div>
      </div>${durSummary(p) || `<button class="btn gold full" style="margin-top:8px" onclick="durationAI()">⏱ Anggar durasi plan (Automated)</button>`}${claudeProjCard(p)}
      <div class="mut" style="margin-top:10px">Objektif</div><div>${esc(p.objective) || '-'}</div>
      <div class="mut" style="margin-top:8px">Keterangan</div><div style="white-space:pre-wrap">${esc(p.desc) || '-'}</div>
      <div class="grid2" style="margin-top:8px"><div><div class="mut">Sasaran</div>${fmtD(p.start)} → ${fmtD(p.end)}</div><div><div class="mut">Jadual tugasan</div>${fmtD(sp.start)} → ${fmtD(sp.end)}</div></div>
      ${p.end && sp.end > p.end ? `<div class="issue hi" style="margin-top:8px">Tugasan tamat ${fmtD(sp.end)} — melepasi sasaran ${fmtD(p.end)}.</div>` : ''}
      ${p.start && sp.start && sp.start < p.start ? `<div class="issue md" style="margin-top:8px">Tugasan bermula ${fmtD(sp.start)} — sebelum tarikh mula projek. <a href="#" style="color:var(--acc)" onclick="alignTasks('${p.id}');return false">Anjak ke ${fmtD(p.start)}</a></div>` : ''}
      ${p.dupFrom ? `<div class="mut" style="margin-top:8px">⧉ Diduplicate daripada <b style="color:var(--tx)">${esc(S.projects.find(x => x.id === p.dupFrom.id)?.name || p.dupFrom.name)}</b></div>` : ''}
      <div class="row wrap" style="margin-top:10px"><button class="btn sm" onclick="editProject('${p.id}')">✎ Edit</button>
      <button class="btn sm gold" onclick="dupProject('${p.id}')">⧉ Duplicate</button>
      <button class="btn sm" onclick="go('analisis')">◔ Analisis</button><button class="btn sm" onclick="go('ai')">✦ AI Cloud</button><button class="btn sm gold" onclick="durationAI()">⏱ Anggar durasi (Automated)</button></div>`;
  }
  B += `</section>`;
  // ---------- C: senarai tugasan semasa + Gantt ----------
  let C = `<section class="box boxC"><div class="boxhead"><span class="tag">C</span><h2>Tugasan semasa${p ? ` · ${esc(p.name)}` : ''}</h2>${p ? `<button class="btn pri sm" onclick="editTask()">+ Tugasan</button>` : ''}</div>`;
  if (p) {
    C += homeTaskList(p);
    const tasks = p.tasks.filter(t => t.start && t.end);
    if (tasks.length) {
      const sp = projectSpan(p), G = gantt(p, tasks, sp);
      C += `<div class="row" style="margin:14px 0 8px"><h3 class="sp" style="margin:0">▥ Carta Gantt</h3><div class="seg">${['hari', 'minggu', 'bulan'].map(z => `<button class="${z === zoom ? 'on' : ''}" onclick="zoom='${z}';render()">${z[0].toUpperCase() + z.slice(1)}</button>`).join('')}</div></div>
        <div class="mut" style="margin-bottom:6px">${fmtD(sp.start)} → ${fmtD(sp.end)} · ${calDays(sp.start, sp.end)} hari kalendar · ${workDays(sp.start, sp.end)} hari kerja</div>
        ${ganttBox(G)}
        <div class="row wrap mut" style="font-size:11px;margin-top:6px;gap:10px"><span style="color:#63B3ED">■ Biasa</span><span style="color:#F5B93A">■ Keutamaan tinggi</span><span style="color:#48BB78">■ Selesai</span><span style="color:#F56565">■ Lewat</span><span style="color:#B794F4">─ Kebergantungan</span></div>
        <div class="grid3" style="margin-top:10px"><button class="btn" onclick="go('timeplan')">▥ Timeplan penuh</button><button class="btn" onclick="timeplanPdfOut('open')">PDF</button><button class="btn" onclick="timeplanPdfOut('share')">Kongsi PDF</button></div>`;
    }
  } else C += `<div class="empty">Tiada projek dipilih.</div>`;
  C += `</section>`;
  $('#view').innerHTML = `<div class="home">${A}${B}${C}</div>`;
  const tl = document.getElementById('todayLine'); if (tl && $('#ganttR')) $('#ganttR').scrollLeft = Math.max(0, Number(tl.getAttribute('x1')) - 100);
}
function homeTaskList(p) {
  if (!p.tasks.length) return `<div class="docgo"><div class="sp"><b>📄 Upload dokumen → Automated cipta senarai tugasan & carta Gantt</b><div class="mut" style="font-size:12px">SOW, HLD/LLD, BoQ, kontrak atau jadual vendor (PDF, Word, Excel, gambar). Automated membaca dokumen, mencipta & mengisi tugasan (fasa, PIC, tarikh, durasi, jalan kerja), kemudian carta Gantt terhasil sendiri.</div></div><button class="btn gold" onclick="docToTasks()">📄 Upload & cipta</button></div>` + `<div class="empty" style="padding:10px">atau tekan <b>+ Tugasan</b> untuk masukkan sendiri.</div>`;
  const ts = fd(today()); let n = 0, h = '';
  phases(p).forEach(f => {
    h += `<div class="tl-ph">${esc(f)}</div>`;
    p.tasks.filter(t => (t.phase || 'Umum') === f).forEach(t => {
      n++; const prog = t.status === 'Selesai' ? 100 : (t.progress || 0), late = t.end && t.end < ts && t.status !== 'Selesai';
      h += `<div class="tl-row" onclick="editTask('${t.id}')"><div class="n">${n}</div>
        <div><div class="t">${esc(t.title)} ${t.ai?.text ? '<span class="chip ai">✦ jalan kerja</span>' : ''}</div>
        <div class="m">📅 ${fmtD(t.start)} → ${fmtD(t.end)} · ${workDays(t.start, t.end)} h.k${pertOf(t) ? ` · ⏱ PERT ${pertOf(t)} h.k` : ''}${t.pic ? ' · 👤 ' + esc(t.pic) : ''}${(t.deps || []).length ? ' · 🔗 ' + t.deps.map(d => esc(p.tasks.find(x => x.id === d)?.title || '?')).join(', ') : ''}</div>
        <div class="bar" style="margin-top:5px"><div style="width:${prog}%"></div></div></div>
        <span class="chip ${t.status}">${late ? '⚠ ' : ''}${prog}%</span></div>`;
    });
  });
  return h;
}
function layoutTable(p, clickable = true) {
  if (!p.tasks.length) return '<div class="mut">Tiada tugasan.</div>';
  let n = 0, h = '<div style="overflow-x:auto"><table class="dt"><tr><th>#</th><th>Tugasan</th><th>Tarikh</th><th>H.K</th><th>PIC</th><th>Status</th></tr>';
  phases(p).forEach(f => {
    const list = p.tasks.filter(t => (t.phase || 'Umum') === f);
    h += `<tr><td colspan="6" style="color:var(--acc);font-weight:700">${esc(f)}</td></tr>`;
    list.forEach(t => { n++; h += `<tr ${clickable ? `onclick="editTask('${t.id}')"` : ''}><td>${n}</td><td>${esc(t.title)}${(t.deps || []).length ? `<div class="mut" style="font-size:11px">🔗 ${t.deps.map(d => esc(p.tasks.find(x => x.id === d)?.title || '?')).join(', ')}</div>` : ''}</td><td style="white-space:nowrap">${fmtD(t.start)}<br>${fmtD(t.end)}</td><td>${workDays(t.start, t.end)}</td><td>${esc(t.pic) || '-'}</td><td><span class="chip ${t.status}">${t.status === 'Selesai' ? 100 : (t.progress || 0)}%</span></td></tr>`; });
  });
  return h + '</table></div>';
}
window.alignTasks = id => {
  const p = S.projects.find(x => x.id === id), sh = wdShifter(projectSpan(p).start, p.start);
  if (!confirm(`Anjak semua tugasan supaya bermula ${fmtD(sh.base)}? (ikut hari kerja)`)) return;
  p.tasks.forEach(sh.shiftTask); p.updatedAt = Date.now(); save(false); schedulePush(); render(); toast('Tugasan dianjak');
};
window.pickProject = id => { S.currentId = id; persist(); render(); };
window.editProject = id => {
  const p = id ? S.projects.find(x => x.id === id) : { name: '', objective: '', desc: '', owner: 'KHAIRUL ANUAR JOHARI', start: fd(today()), end: '' };
  openModal(`<h2>${id ? 'Edit' : 'Projek Baru'}</h2>
    <label>Nama projek *</label><input id="f_name" value="${esc(p.name)}">
    <label>Objektif</label><textarea id="f_obj" style="min-height:60px">${esc(p.objective)}</textarea>
    <label>Keterangan / skop</label><textarea id="f_desc">${esc(p.desc)}</textarea>
    <label>Jenis projek</label><select id="f_type">${JENIS.map(j => `<option ${j === projType(p) ? 'selected' : ''}>${j}</option>`).join('')}</select>
    <label>Pemilik / disediakan oleh</label><input id="f_owner" value="${esc(p.owner)}">
    <div class="grid2"><div><label>Tarikh mula</label><input type="date" id="f_s" value="${p.start || ''}"></div>
    <div><label>Tarikh sasaran siap</label><input type="date" id="f_e" value="${p.end || ''}"></div></div>
    ${id ? '' : `<div class="aibox"><h3>📄 Dokumen projek (pilihan)</h3><div class="mut" style="font-size:12px">Pilih dokumen (SOW, HLD, BoQ…). Selepas Simpan, Automated terus mencipta senarai tugasan & carta Gantt.</div>
      <div id="f_docs" class="mut" style="font-size:12px;margin:6px 0">Tiada dokumen dipilih.</div><button class="btn full" onclick="pickNewProjDocs()">📎 Pilih dokumen</button></div>`}
    <button class="btn pri full" onclick="saveProject('${id || ''}')">${id ? 'Simpan' : 'Simpan & cipta projek'}</button>`);
  NEWDOCS = [];
};
let NEWDOCS = [];
window.pickNewProjDocs = () => {
  const inp = document.createElement('input'); inp.type = 'file'; inp.multiple = true; inp.accept = '.pdf,application/pdf,.docx,.xlsx,.pptx,.txt,.csv,image/*';
  inp.onchange = () => { NEWDOCS = NEWDOCS.concat([...inp.files]); const el = $('#f_docs'); if (el) el.innerHTML = NEWDOCS.map(f => `📄 ${esc(f.name)} <span class="mut">(${(f.size / 1024).toFixed(0)} KB)</span>`).join('<br>'); };
  inp.click();
};
window.saveProject = id => {
  const name = $('#f_name').value.trim(); if (!name) return toast('Nama projek diperlukan');
  const data = { name, objective: $('#f_obj').value.trim(), desc: $('#f_desc').value.trim(), owner: $('#f_owner').value.trim(), type: $('#f_type').value, start: $('#f_s').value, end: $('#f_e').value };
  if (id) {
    const p = S.projects.find(x => x.id === id), oldS = projectSpan(p).start;
    const moved = data.start && oldS && data.start !== oldS && p.tasks.length && (data.start !== p.start);
    Object.assign(p, data, { updatedAt: Date.now() });
    if (moved && confirm(`Tarikh mula projek ditukar ke ${fmtD(data.start)}.\n\nAnjak semua ${p.tasks.length} tugasan supaya bermula pada tarikh ini (ikut hari kerja, durasi & susunan dikekalkan)?`)) {
      const sh = wdShifter(oldS, data.start); p.tasks.forEach(sh.shiftTask); toast('Tugasan dianjak bermula ' + fmtD(sh.base));
    }
  }
  else { const p = { id: uid(), createdAt: Date.now(), tasks: [], ai: {}, ...data }; S.projects.unshift(p); S.currentId = p.id; }
  save(); closeModal(); render();
  if (!id && NEWDOCS.length) { const files = NEWDOCS; NEWDOCS = []; docToTasks(files); }
};
/* Dokumen -> Automated cipta senarai tugasan -> carta Gantt (satu langkah) */
window.docToTasks = async files => {
  const p = P(); if (!p) return;
  if (!S.settings.apiKey) { openSettings(); return toast('Masukkan Automated API key dahulu'); }
  const run = async list => {
    LAY.sel = new Set(); LAY.auto = true;
    for (const f of list) {
      try {
        toast('Memproses ' + f.name + '…');
        const d = await readDoc(f, p.id); d.layout = true;
        if (boxOn()) { try { d.boxPath = await boxPutDoc(d, f); } catch (er) { toast('Box: ' + er.message); } }
        await putDoc(d); LAY.sel.add(d.id);
      } catch (e) { alert('Gagal baca ' + f.name + ': ' + e.message); }
    }
    if (!LAY.sel.size) return;
    await openLayoutAI(true); await layoutAI(true);
  };
  if (files?.length) return run(files);
  const inp = document.createElement('input'); inp.type = 'file'; inp.multiple = true; inp.accept = '.pdf,application/pdf,.docx,.xlsx,.pptx,.txt,.csv,image/*';
  inp.onchange = () => inp.files.length && run([...inp.files]);
  inp.click();
};
const baseName = n => String(n || '').replace(/(\s*\((salinan|copy)\))+\s*$/i, '').replace(/\s*-\s*Salinan( \d+)?$/i, '').trim();
window.dupProject = async id => {
  const p = S.projects.find(x => x.id === id), sp = projectSpan(p), b = baseName(p.name), docs = await docsOf(id);
  let n = 2; while (S.projects.some(x => x.name === `${b} - Salinan ${n}`)) n++;
  const ck = (id, lbl, on) => `<label style="display:flex;gap:8px;color:var(--tx);margin:8px 0"><input type="checkbox" id="${id}" style="width:auto" ${on ? 'checked' : ''} onchange="dupPreview('${p.id}')">${lbl}</label>`;
  const aiN = Object.keys(p.ai || {}).filter(k => p.ai[k]).length;
  openModal(`<h2>⧉ Duplicate projek</h2>
    <div class="card"><div class="mut">Sumber</div><b>${esc(p.name)}</b>
      <div class="mut" style="margin-top:4px">${projType(p)} · ${fmtD(sp.start)} → ${fmtD(sp.end)} · ${workDays(sp.start, sp.end)} hari kerja · ${p.tasks.length} tugasan · ${docs.length} dokumen · ${aiN} laporan AI</div>
      ${p.objective ? `<div style="margin-top:4px">${esc(p.objective)}</div>` : ''}</div>
    <h3>Butiran projek baru</h3>
    <label>Nama projek baru *</label><input id="d_name" value="${esc(`${b} - Salinan ${n}`)}">
    <label>Objektif</label><textarea id="d_obj" style="min-height:56px">${esc(p.objective)}</textarea>
    <label>Keterangan / skop</label><textarea id="d_desc">${esc(p.desc)}</textarea>
    <div class="grid2"><div><label>Jenis projek</label><select id="d_type">${JENIS.map(j => `<option ${j === projType(p) ? 'selected' : ''}>${j}</option>`).join('')}</select></div>
    <div><label>Pemilik</label><input id="d_owner" value="${esc(p.owner || 'KHAIRUL ANUAR JOHARI')}"></div></div>
    <div class="grid2"><div><label>Tarikh mula baru</label><input type="date" id="d_start" value="${sp.start || ''}" onchange="dupPreview('${p.id}',true)"></div>
    <div><label>Tarikh sasaran siap</label><input type="date" id="d_end" value="${p.end || sp.end || ''}" oninput="this.dataset.manual=1;dupPreview('${p.id}')"></div></div>
    <div class="mut">Tugasan dianjak ikut hari kerja — durasi & susunan dikekalkan, tiada tugasan jatuh pada hari cuti.</div>
    <h3>Kandungan disalin</h3>
    ${ck('d_tasks', `Salin tugasan (${p.tasks.length})`, true)}
    ${ck('d_reset', 'Set semula kemajuan & status (0%, Belum)', true)}
    ${ck('d_docs', `Salin dokumen rujukan (${docs.length})`, true)}
    ${ck('d_ai', `Salin laporan AI (${aiN})`, false)}
    <h3>Pratonton susun atur projek baru</h3><div id="d_prev"></div>
    <button class="btn pri full" onclick="doDupProject('${id}')">⧉ Duplicate</button>`);
  dupPreview(id);
};
window.dupPreview = (id, startChanged) => {
  const p = S.projects.find(x => x.id === id), sp = projectSpan(p), el = $('#d_prev'); if (!el) return;
  const shP = wdShifter(sp.start, $('#d_start').value), endIn = $('#d_end');
  if (startChanged && endIn && !endIn.dataset.manual) { const e0 = p.end || sp.end; endIn.value = e0 && shP.doShift ? endFromWorkDays(shP.base, Math.max(1, workDays(sp.start, e0))) : (e0 || ''); }
  if (!$('#d_tasks').checked) { el.innerHTML = '<div class="mut">Tugasan tidak disalin — projek baru kosong.</div>'; return; }
  const sh = wdShifter(sp.start, $('#d_start').value), ts = JSON.parse(JSON.stringify(p.tasks));
  ts.forEach(t => { sh.shiftTask(t); if ($('#d_reset').checked) { t.progress = 0; t.status = 'Belum'; } });
  const ns = ts.map(t => t.start).filter(Boolean).sort()[0], ne = ts.map(t => t.end).filter(Boolean).sort().pop();
  const tgt = endIn?.value, over = tgt && ne > tgt;
  el.innerHTML = `<div class="mut" style="margin-bottom:6px">${fmtD(ns)} → ${fmtD(ne)} · ${calDays(ns, ne)} hari · ${workDays(ns, ne)} hari kerja</div>`
    + (over ? `<div class="issue hi">Tugasan tamat ${fmtD(ne)} — melepasi tarikh sasaran ${fmtD(tgt)}.</div>` : '') + layoutTable({ ...p, tasks: ts }, false);
};
window.doDupProject = async id => {
  const src = S.projects.find(x => x.id === id), name = $('#d_name').value.trim(); if (!name) return toast('Nama projek diperlukan');
  const o = JSON.parse(JSON.stringify(src)), sp = projectSpan(src), ns = $('#d_start').value;
  const sh = wdShifter(sp.start, ns), doShift = sh.doShift, base = sh.base;
  Object.assign(o, { id: uid(), name, createdAt: Date.now(), updatedAt: Date.now(), dupFrom: { id: src.id, name: src.name, at: Date.now() },
    objective: $('#d_obj').value.trim(), desc: $('#d_desc').value.trim(), type: $('#d_type').value, owner: $('#d_owner').value.trim(),
    start: doShift ? base : (o.start || sp.start), end: $('#d_end').value, aiNote: o.aiNote });
  if (!$('#d_tasks').checked) o.tasks = [];
  const map = {}; o.tasks.forEach(t => map[t.id] = uid());
  o.tasks.forEach(t => { t.id = map[t.id]; t.deps = (t.deps || []).map(d => map[d]).filter(Boolean); sh.shiftTask(t); if ($('#d_reset').checked) { t.progress = 0; t.status = 'Belum'; } });
  if (!$('#d_ai').checked) o.ai = {};
  if ($('#d_docs').checked) for (const d of await docsOf(src.id)) await putDoc({ ...d, id: uid(), projectId: o.id });
  const i = S.projects.findIndex(x => x.id === id); S.projects.splice(i + 1, 0, o); S.currentId = o.id;
  save(); closeModal(); render(); toast(`Projek diduplicate${doShift ? ` · bermula ${fmtD(base)} (ikut hari kerja)` : ''}`);
};
window.delProject = async id => {
  const p = S.projects.find(x => x.id === id); if (!p) return;
  const docs = await docsOf(id), aiN = Object.keys(p.ai || {}).filter(k => p.ai[k]).length;
  const ok = await confirmBox({ danger: true, title: 'Padam projek?', ok: 'Ya, padam', cancel: 'Batal',
    msg: `<b style="color:var(--tx)">${esc(p.name)}</b>\n\n${p.tasks.length} tugasan · ${docs.length} dokumen · ${aiN} laporan AI akan dipadam (termasuk dalam CSV Box).\n\nTindakan ini tidak boleh dibatalkan.` });
  if (!ok) return;
  docs.forEach(d => delDoc(d.id));
  S.projects = S.projects.filter(x => x.id !== id); (S.deleted = S.deleted || {})[id] = Date.now(); if (S.currentId === id) S.currentId = S.projects[0]?.id || null;
  save(); render(); toast('Projek dipadam: ' + p.name);
};

/* ================= VIEW: TUGASAN ================= */
function phases(p) { const s = []; p.tasks.forEach(t => { const f = t.phase || 'Umum'; if (!s.includes(f)) s.push(f); }); return s; }
function vTugasan() {
  const p = P(), ts = fd(today());
  let h = `<div class="row"><h2 class="sp">Susun atur & keterangan</h2><button class="btn pri sm" onclick="editTask()">+ Tugasan</button></div>
    <div class="ybox" style="margin:10px 0;justify-content:space-between;align-items:center"><div class="sp" style="font-size:13px"><b>📄 Upload PDF → Automated lengkapkan susun atur</b><div class="mut" style="font-size:11px">Keterangan, jalan kerja, tarikh, durasi, PIC & tugasan yang tiada</div></div><button class="btn gold" onclick="openLayoutAI()">📄 Upload & analisa</button></div>
    <div class="row" style="gap:8px;margin-bottom:8px"><button class="btn gold sp" onclick="durationAI()">⏱ Anggar durasi plan (Automated)</button></div>${durSummary(p)}`;
  const la = p.ai?.susunatur;
  if (la?.text) h += `<details class="card" ${p.tasks.length ? '' : 'open'}><summary style="cursor:pointer"><b>📄 Dokumen susun atur & keterangan</b> <span class="mut">· Automated · ${new Date(la.at).toLocaleString('ms-MY')}</span></summary>
      <div class="out" style="margin-top:8px;max-height:60vh;overflow:auto">${md(la.text.replace(/```json[\s\S]*?(```|$)/g, ''))}</div>
      <div class="row wrap" style="margin-top:6px">${la.plan ? `<button class="btn sm pri" onclick="layoutPreview()">⤵ Terapkan ke tugasan</button>` : ''}<button class="btn sm" onclick="aiPdfOut('susunatur','open')">PDF</button><button class="btn sm" onclick="aiPdfOut('susunatur','share')">Kongsi PDF</button><button class="btn sm" onclick="openLayoutAI()">⟳ Analisa semula</button>${p.layUndo ? `<button class="btn sm" onclick="layoutUndo()">↶ Undo penerapan</button>` : ''}<button class="btn sm red" onclick="delAIReport('susunatur')">🗑 Padam</button></div></details>`;
  if (!p.tasks.length) h += `<div class="docgo"><div class="sp"><b>📄 Upload dokumen → Automated cipta senarai tugasan & carta Gantt</b><div class="mut" style="font-size:12px">SOW, HLD/LLD, BoQ, kontrak atau jadual vendor (PDF, Word, Excel, gambar). Automated membaca dokumen, mencipta & mengisi tugasan (fasa, PIC, tarikh, durasi, jalan kerja), kemudian carta Gantt terhasil sendiri.</div></div><button class="btn gold" onclick="docToTasks()">📄 Upload & cipta</button></div>`;
  phases(p).forEach(f => {
    const list = p.tasks.filter(t => (t.phase || 'Umum') === f);
    const fs = list.map(t => t.start).filter(Boolean).sort()[0], fe = list.map(t => t.end).filter(Boolean).sort().pop();
    h += `<div class="phase">${esc(f)} · ${fmtD(fs)} → ${fmtD(fe)}</div>`;
    list.forEach(t => {
      const late = t.end && t.end < ts && t.status !== 'Selesai';
      const prog = t.status === 'Selesai' ? 100 : (t.progress || 0);
      h += `<div class="card task" onclick="editTask('${t.id}')">
        <div class="row"><span class="t sp">${esc(t.title)}</span><span class="chip ${t.status}">${late ? '⚠ ' : ''}${t.status}</span></div>
        ${t.desc ? `<div class="mut" style="margin-top:3px;white-space:pre-wrap">${esc(t.desc.length > 160 ? t.desc.slice(0, 160) + '…' : t.desc)}</div>` : ''}
        <div class="meta"><span>📅 ${fmtD(t.start)} → ${fmtD(t.end)}</span><span>⏱ ${calDays(t.start, t.end)} hari · ${workDays(t.start, t.end)} hari kerja · ${taskHours(t)} jam</span>${t.pert ? `<span style="color:var(--gold)">✦ PERT ${pertOf(t)} h.k (O ${t.pert.o} · M ${t.pert.m} · P ${t.pert.p})</span>` : ''}
        ${t.pic ? `<span>👤 ${esc(t.pic)}</span>` : ''}<span class="chip ${t.priority}">${t.priority}</span>
        ${(t.deps || []).length ? `<span>🔗 ${t.deps.map(d => esc(p.tasks.find(x => x.id === d)?.title || '?')).join(', ')}</span>` : ''}</div>
        ${t.ai?.text ? `<details class="jk" onclick="event.stopPropagation()"><summary>✦ Jalan kerja${t.ai.src === 'susunatur' ? ' · daripada analisa dokumen' : ''}</summary><div class="out">${md(t.ai.text.replace(/```json[\s\S]*?(```|$)/g, ''))}</div>
          <div class="row wrap" style="margin-top:6px"><button class="btn sm" onclick="jkPdf('${t.id}')">PDF jalan kerja</button><button class="btn sm red" onclick="delJK('${t.id}')">🗑 Padam jalan kerja</button></div></details>` : ''}
        <div class="bar"><div style="width:${prog}%"></div></div>
        ${updBlock(t)}
        ${PROG_RUN[t.id] ? `<div class="aiprog"><span class="spin"></span> ✦ Automated sedang menilai kemajuan…</div>` : t.aiProg ? `<div class="aiprog" onclick="event.stopPropagation()">✦ <b>Kemajuan automatik ${t.aiProg.progress}%</b> · ${esc(t.aiProg.reason)}</div>` : ''}
        <div class="row" style="margin-top:6px" onclick="event.stopPropagation()"><span class="mut">${prog}%</span>${S.settings.apiKey ? `<button class="btn sm" style="padding:2px 8px;margin-left:6px" title="Automated analisa kemajuan" onclick="aiProgress('${t.id}',{silent:false})">✦ Auto %</button>` : ''}<span class="sp"></span>
          <button class="btn sm gold" onclick="openUpdate('${t.id}')">📝 Kemas kini</button>
          <button class="btn sm red" onclick="delTask('${t.id}')" title="Padam">🗑</button><button class="btn sm" onclick="dupTask('${t.id}')" title="Duplicate">⧉</button><button class="btn sm" onclick="moveTask('${t.id}',-1)">▲</button><button class="btn sm" onclick="moveTask('${t.id}',1)">▼</button></div></div>`;
    });
  });
  if (p.tasks.length) h += `<button class="btn full" onclick="sortTasks()">Susun ikut tarikh mula</button>`;
  $('#view').innerHTML = h;
}
window.moveTask = (id, dir) => { const a = P().tasks, i = a.findIndex(t => t.id === id), j = i + dir; if (j < 0 || j >= a.length) return; [a[i], a[j]] = [a[j], a[i]]; save(); render(); };
window.sortTasks = () => { P().tasks.sort((a, b) => (a.start || '9').localeCompare(b.start || '9')); save(); render(); toast('Disusun ikut tarikh'); };
window.editTask = id => {
  const p = P(), last = p.tasks[p.tasks.length - 1];
  const t = id ? p.tasks.find(x => x.id === id) : { title: '', desc: '', phase: last?.phase || '', pic: '', start: last?.end ? fd(addDays(pd(last.end), 1)) : (p.start || fd(today())), end: '', hours: '', progress: 0, status: 'Belum', priority: 'Sederhana', deps: [] };
  const others = p.tasks.filter(x => x.id !== id);
  TD = { id: id || uid(), isNew: !id, pid: p.id, ai: t.ai ? { ...t.ai } : null, saved: false, busy: false };
  openModal(`<div class="thead"><h2>${id ? 'Edit tugasan' : 'Tugasan baru'}</h2>
      <div class="ybox"><button class="btn sm" onclick="taskAddDocs()">📎 Dokumen <span id="t_docN">0</span></button><button class="btn sm gold" id="t_aibtn2" onclick="taskPanel(true);taskAI()">✦ Automated</button></div></div>
    <div class="aibox" id="t_panel" style="display:none"><div class="row"><h3 class="sp">✦ Dokumen tugasan & analisa Automated</h3><button class="btn sm" onclick="taskPanel(false)">▲</button></div>
      <div class="mut" style="font-size:12px">Masukkan dokumen tugasan (SOW, HLD/LLD, BoQ, spesifikasi, emel vendor, gambar rak/rajah). Automated menganalisa dan membentuk jalan kerja & tugasan deployment — Bang semak dan kemas kini sebelum Simpan.</div>
      <div id="t_docs" style="margin-top:8px"></div>
      <button class="btn full" onclick="taskAddDocs()">+ Tambah dokumen tugasan</button>
      <label>Butiran tambahan untuk Automated (pilihan)</label>
      <textarea id="t_ainote" style="min-height:60px" placeholder="cth: 2 unit Huawei CE6881 stack, VLAN 10/20/30, akses DC hanya 9pg–5ptg, cutover Sabtu">${esc(t.aiNote || '')}</textarea>
      <label style="display:flex;gap:8px;color:var(--tx);margin:8px 0"><input type="checkbox" id="t_pdocs" style="width:auto">Sertakan dokumen rujukan projek <span class="mut" id="t_pdocsN"></span></label>
      <button class="btn gold full" id="t_aibtn" onclick="taskAI()">✦ Analisa dokumen → cipta tugasan & Gantt</button>
      <div id="t_aiout"></div></div>
    <label>Tajuk tugasan *</label><input id="t_title" value="${esc(t.title)}">
    <label>Keterangan / jalan kerja</label><textarea id="t_desc" style="min-height:110px">${esc(t.desc)}</textarea>
    <div class="grid2"><div><label>Fasa</label><input id="t_phase" list="phl" value="${esc(t.phase)}"><datalist id="phl">${phases(p).map(f => `<option value="${esc(f)}">`).join('')}</datalist></div>
    <div><label>PIC</label><input id="t_pic" value="${esc(t.pic)}"></div></div>
    <div class="grid2"><div><label>Tarikh mula</label><input type="date" id="t_s" value="${t.start || ''}"></div>
    <div><label>Tarikh tamat</label><input type="date" id="t_e" value="${t.end || ''}"></div></div>
    <div class="grid3"><div><label>Hari kerja</label><input type="number" min="1" id="t_wd" placeholder="auto"></div>
    <div><label>Jam (anggaran)</label><input type="number" min="0" id="t_h" value="${t.hours || ''}" placeholder="auto"></div>
    <div><label>Kemajuan %</label><div class="row" style="gap:6px"><input type="number" min="0" max="100" id="t_p" value="${t.status === 'Selesai' ? 100 : (+t.progress || 0)}" style="flex:1;min-width:0"><button type="button" class="btn sm gold" id="t_pauto" title="Automated analisa kemajuan" onclick="aiProgForm('${id || ''}')">✦ Auto</button></div></div></div>
    <div class="mut" id="t_preason" style="margin-top:6px;color:var(--gold);font-size:12px">${t.aiProg ? `✦ ${t.aiProg.progress}% · ${esc(t.aiProg.status)} — ${esc(t.aiProg.reason)} <span class="mut">(${fmtD(fd(new Date(t.aiProg.at)))})</span>` : ''}</div>
    <div class="mut" id="t_dur" style="margin-top:6px"></div>
    <div class="grid2"><div><label>Status</label><select id="t_st">${['Belum', 'Berjalan', 'Selesai', 'Tertangguh'].map(s => `<option ${s === t.status ? 'selected' : ''}>${s}</option>`).join('')}</select></div>
    <div><label>Keutamaan</label><select id="t_pr">${['Tinggi', 'Sederhana', 'Rendah'].map(s => `<option ${s === t.priority ? 'selected' : ''}>${s}</option>`).join('')}</select></div></div>
    <label>Bergantung pada (mesti siap dahulu)</label>
    <div class="card" style="max-height:150px;overflow:auto;margin:0">${others.length ? others.map(o => `<label style="display:flex;gap:8px;color:var(--tx);margin:4px 0"><input type="checkbox" style="width:auto" value="${o.id}" class="t_dep" ${(t.deps || []).includes(o.id) ? 'checked' : ''}>${esc(o.title)}</label>`).join('') : '<span class="mut">Tiada tugasan lain</span>'}</div>
    <button class="btn pri full" onclick="saveTask('${id || ''}')">Simpan</button>
    ${id ? `<div class="grid2"><button class="btn gold full" onclick="dupTask('${id}', true)">⧉ Duplicate tugasan</button><button class="btn red full" onclick="delTask('${id}')">Padam tugasan</button></div>` : ''}`);
  const upd = () => { const s = $('#t_s').value, e = $('#t_e').value; $('#t_dur').textContent = s && e ? `Durasi: ${calDays(s, e)} hari kalendar · ${workDays(s, e)} hari kerja · ${workDays(s, e) * S.settings.hoursPerDay} jam (pada ${S.settings.hoursPerDay} jam/hari)` : ''; };
  $('#t_s').onchange = () => { const n = Number($('#t_wd').value); if (n) $('#t_e').value = endFromWorkDays($('#t_s').value, n); upd(); };
  $('#t_e').onchange = upd;
  $('#t_wd').oninput = () => { const n = Number($('#t_wd').value); if (n && $('#t_s').value) $('#t_e').value = endFromWorkDays($('#t_s').value, n); upd(); };
  upd();
  taskDocsRender(); taskAIRender();
};
window.saveTask = id => {
  const p = P(), title = $('#t_title').value.trim(); if (!title) return toast('Tajuk diperlukan');
  const d = { title, desc: $('#t_desc').value.trim(), phase: $('#t_phase').value.trim(), pic: $('#t_pic').value.trim(), start: $('#t_s').value, end: $('#t_e').value,
    hours: $('#t_h').value ? Number($('#t_h').value) : '', progress: Math.max(0, Math.min(100, Number($('#t_p').value) || 0)), status: $('#t_st').value, priority: $('#t_pr').value,
    deps: [...document.querySelectorAll('.t_dep:checked')].map(c => c.value), aiNote: $('#t_ainote')?.value.trim() || '' };
  if (TD?.ai) d.ai = TD.ai;
  if (d.status === 'Selesai') d.progress = 100;
  if (d.progress > 0 && d.progress < 100 && d.status === 'Belum') d.status = 'Berjalan';
  let tid = id;
  if (id) Object.assign(p.tasks.find(x => x.id === id), d); else { tid = TD?.id || uid(); p.tasks.push({ id: tid, ...d }); }
  if (TD) TD.saved = true;
  save(); closeModal(); render();
  return tid;
};
window.dupTask = (id, openEdit) => {
  const p = P(), i = p.tasks.findIndex(t => t.id === id); if (i < 0) return;
  const c = { ...JSON.parse(JSON.stringify(p.tasks[i])), id: uid(), title: baseName(p.tasks[i].title) + ' (salinan)', progress: 0, status: 'Belum' };
  p.tasks.splice(i + 1, 0, c); save(); closeModal(); render(); toast('Tugasan diduplicate');
  if (openEdit) setTimeout(() => editTask(c.id), 150);
};
window.delTask = async id => {
  const p = P(), t = p.tasks.find(x => x.id === id); if (!t) return;
  const docs = (await docsOf(p.id)).filter(d => d.taskId === id);
  if (!(await confirmBox({ danger: true, title: 'Padam tugasan?', ok: 'Ya, padam', msg: `<b style="color:var(--tx)">${esc(t.title)}</b>${docs.length ? `\n\n${docs.length} dokumen tugasan turut dipadam.` : ''}\n\nTindakan ini tidak boleh dibatalkan.` }))) return;
  docs.forEach(d => delDoc(d.id));
  p.tasks = p.tasks.filter(x => x.id !== id); p.tasks.forEach(x => x.deps = (x.deps || []).filter(d => d !== id));
  if (TD) TD.saved = true; save(); closeModal(); render(); toast('Tugasan dipadam');
};

/* ---------- Dokumen tugasan & analisa Automated ---------- */
window.taskPanel = open => { const el = $('#t_panel'); if (el) el.style.display = open ? 'block' : 'none'; };
async function taskDocsRender() {
  const el = $('#t_docs'); if (!el || !TD) return;
  const all = await docsOf(TD.pid), mine = all.filter(d => d.taskId === TD.id), proj = all.filter(d => !d.taskId);
  const cn = $('#t_docN'); if (cn) cn.textContent = mine.length;
  if (mine.length || TD.ai) taskPanel(true);
  el.innerHTML = mine.map(d => `<div class="doc"><div class="ic">${esc(d.ext)}</div><div class="sp"><div style="font-size:13px">${esc(d.name)}</div><div class="mut" style="font-size:11px">${(d.size / 1024).toFixed(0)} KB · ${d.kind}</div></div><button class="btn sm red" onclick="taskRemoveDoc('${d.id}')">✕</button></div>`).join('')
    || '<div class="mut" style="font-size:12px;margin-bottom:6px">Belum ada dokumen tugasan.</div>';
  const n = $('#t_pdocsN'); if (n) { n.textContent = `(${proj.length})`; $('#t_pdocs').disabled = !proj.length; if (!proj.length) $('#t_pdocs').checked = false; }
}
window.taskAddDocs = () => {
  taskPanel(true);
  const inp = document.createElement('input'); inp.type = 'file'; inp.multiple = true;
  inp.onchange = async () => {
    for (const f of inp.files) {
      try {
        toast('Memproses ' + f.name + '…');
        const d = await readDoc(f, TD.pid); d.taskId = TD.id;
        if (boxOn()) { try { d.boxPath = await boxPutDoc(d, f); } catch (er) { toast('Box: ' + er.message); } }
        await putDoc(d);
      } catch (e) { alert('Gagal baca ' + f.name + ': ' + e.message); }
    }
    taskDocsRender(); schedulePush();
  };
  inp.click();
};
window.taskRemoveDoc = async id => { await delDoc(id); taskDocsRender(); schedulePush(); };
function taskAIRender(live) {
  const el = $('#t_aiout'); if (!el || !TD) return;
  const a = TD.ai; if (!a) { el.innerHTML = ''; return; }
  const plan = a.plan, subs = (plan?.tasks?.length > 1 ? plan.tasks : plan?.subtasks || []).length;
  el.innerHTML = `<div class="mut" style="margin:10px 0 4px">Hasil Automated${a.at ? ' · ' + new Date(a.at).toLocaleString('ms-MY') : ''}</div>
    <div class="out" id="t_aitext" style="max-height:52vh;overflow:auto">${md(a.text.replace(/```json[\s\S]*?(```|$)/g, ''))}${live ? ' <span class="spin"></span>' : ''}</div>
    ${!live && plan ? `<div class="grid2" style="margin-top:8px"><button class="btn pri" onclick="taskApplyAI()">⤵ Isi borang dari cadangan</button>
      <button class="btn" onclick="taskAddSubs()" ${subs ? '' : 'disabled'}>＋ Tambah ${subs} sub-tugasan</button></div>
      <div class="mut" style="font-size:11px;margin-top:4px">Cadangan: ${plan.workdays || '?'} hari kerja · ${plan.hours || '?'} jam · ${esc(plan.pic || '-')} · ${esc(plan.priority || '-')}</div>` : ''}
    ${!live ? `<div class="row wrap" style="margin-top:6px"><button class="btn sm" onclick="taskAIPdf()">PDF jalan kerja</button><button class="btn sm" onclick="navigator.clipboard?.writeText(TD.ai.text);toast('Disalin')">Salin</button><button class="btn sm red" onclick="TD.ai=null;taskAIRender()">✕ Buang hasil</button></div>` : ''}`;
}
const TASK_PROMPT = (p, f) => `Anda membantu merancang TUGASAN dalam projek ${projType(p)} "${p.name}".
Analisa SEMUA dokumen rujukan tugasan dengan teliti dan bentuk JALAN KERJA (Method of Procedure / MOP) deployment yang lengkap dan realistik untuk tugasan ini.

MAKLUMAT TUGASAN DALAM BORANG:
- Tajuk: ${f.title || '(belum diisi — cadangkan)'}
- Keterangan semasa: ${f.desc || '-'}
- Fasa: ${f.phase || '-'} · PIC: ${f.pic || '-'} · Tarikh: ${f.start || '-'} → ${f.end || '-'}
${f.note ? '- BUTIRAN TAMBAHAN PENGGUNA: ' + f.note : ''}

MULAKAN jawapan dengan SATU blok \`\`\`json (tiada komen, tiada teks sebelumnya) ikut skema TEPAT:
{"main":{"title":"","desc":"ringkasan 1-3 ayat","phase":"","pic":"","workdays":1,"hours":8,"priority":"Tinggi|Sederhana|Rendah"},
 "tasks":[{"title":"","phase":"","pic":"","start":"YYYY-MM-DD","end":"YYYY-MM-DD","o":1,"m":1,"p":1,"hours":8,"priority":"Tinggi|Sederhana|Rendah","deps":[1],"objective":"","steps":["langkah kerja terperinci"],"verify":["semakan/ujian"],"deliverable":"","done":"kriteria siap"}]}
"tasks" = pecahan kerja kepada tugasan-tugasan berturutan (biasanya 3–15) yang AKAN DIMASUKKAN TERUS ke senarai tugasan & carta Gantt. "deps" = nombor tugasan (bermula 1) dalam senarai ini yang mesti siap dahulu. Tarikh ikut hari kerja${f.start ? `, mula ${f.start}` : p.start ? `, mula ${p.start}` : ''}${p.end ? `, sasaran siap ${p.end}` : ''}. "steps" WAJIB diisi — ia menjadi jalan kerja setiap tugasan.

KEMUDIAN laporan Markdown (padat):
## 1. Ringkasan skop tugasan
## 2. Prasyarat & kebergantungan${projType(p) === 'IT' ? ' (akses, IP/VLAN/DNS, firewall, lesen, versi, change request/maintenance window, backup sebelum kerja)' : ''}
## 3. Jalan kerja langkah demi langkah — jadual: No | Langkah | Butiran teknikal | Pelaksana | Anggaran masa
## 4. Pengesahan & ujian
## 5. Pelan rollback
## 6. Risiko & mitigasi — jadual
Rujuk nama dokumen bila guna maklumatnya; nyatakan andaian dengan jelas jika maklumat tiada.`;
window.taskAI = async () => {
  const p = P(); if (!p || !TD || TD.busy) return;
  if (!S.settings.apiKey) { closeModal(); openSettings(); return toast('Masukkan Automated API key dahulu'); }
  const all = await docsOf(p.id), docs = all.filter(d => d.taskId === TD.id).concat($('#t_pdocs')?.checked ? all.filter(d => !d.taskId) : []);
  const f = { title: $('#t_title').value.trim(), desc: $('#t_desc').value.trim(), phase: $('#t_phase').value.trim(), pic: $('#t_pic').value.trim(), start: $('#t_s').value, end: $('#t_e').value, note: $('#t_ainote').value.trim() };
  if (!docs.length && !f.note && !f.title) return toast('Tambah dokumen, butiran atau tajuk dahulu');
  if (TD.ai && !(await confirmBox({ title: 'Analisa semula?', msg: 'Hasil Automated yang lama akan diganti dengan analisa baru.', ok: 'Analisa semula' }))) return;
  const content = docBlocks(docs);
  content.push({ type: 'text', text: `DATA PROJEK (JSON):\n${projectContext(p)}\n\n${TASK_PROMPT(p, f)}` });
  TD.busy = true; TD.ai = { text: '', at: Date.now() }; const btn = $('#t_aibtn'), b2 = $('#t_aibtn2'); if (b2) b2.disabled = true; if (btn) { btn.disabled = true; btn.innerHTML = '<span class="spin"></span> Automated sedang menganalisa…'; }
  taskAIRender(true); $('#t_aiout')?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  try {
    const t0 = Date.now(), x = { status: 'membaca dokumen…' };
    const prog = tx => { const el = $('#t_aitext'); if (!el) return; if (tx !== undefined) streamState(x, tx); const sec = Math.round((Date.now() - t0) / 1000);
      el.innerHTML = `<div class="mut" style="font-size:12px;margin-bottom:6px"><span class="spin"></span> ${Math.floor(sec / 60)}:${String(sec % 60).padStart(2, '0')} · ${esc(x.status)}${x.titles?.length ? ` · ${x.titles.length} tugasan diterima` : ''}</div>`
        + (x.titles?.length ? `<ol style="margin:0 0 6px 18px;font-size:12px">${x.titles.map(t => `<li>${esc(t)}</li>`).join('')}</ol>` : '') + md((x.last || '').replace(/```json[\s\S]*?(```|$)/g, '')); };
    const tick = setInterval(() => prog(), 1000);
    let text; try { text = await claudeStream({ system: SYS(p), content, maxTokens: 24000, onText: tx => { x.last = tx; prog(tx); }, onStatus: m => { x.status = m; prog(); } }); } finally { clearInterval(tick); }
    let plan = taskPlanFrom(text);
    if (!plan) plan = planFromStepTable(text);
    if (!plan) { if (btn) btn.innerHTML = '<span class="spin"></span> Menyusun tugasan daripada analisa…'; plan = await extractTaskPlan(p, text); }
    TD.ai = { text, at: Date.now(), plan };
    if (!plan) toast('Struktur tugasan tidak dapat dibaca — rujuk teks');
    else if (TD.isNew) { await autoCreateTasks(p, plan, text); return; }
    else { const t = p.tasks.find(x => x.id === TD.id); if (t) { t.ai = { text, at: Date.now() }; save(); } taskApplyAI(); toast('Analisa siap — borang diisi, tekan Simpan'); }
  } catch (e) { TD.ai = { text: `**Ralat:** ${e.message}\n\nSemak API key, model dan sambungan internet.`, at: Date.now() }; }
  finally { if (TD) { TD.busy = false; if (b2) b2.disabled = false; if (btn) { btn.disabled = false; btn.innerHTML = '✦ Analisa semula'; } taskAIRender(); } }
};
// sandaran tempatan: baca jadual "Jalan kerja langkah demi langkah" (No | Langkah | Butiran | Pelaksana | Masa)
function planFromStepTable(text) {
  const lines = String(text).replace(/```json[\s\S]*?(```|$)/g, '').split('\n'), tasks = []; let phase = '', inTable = false, cols = null;
  for (const l of lines) {
    if (!/^\s*\|/.test(l)) { if (inTable && tasks.length) break; inTable = false; cols = null; continue; }
    const c = l.trim().replace(/^\||\|$/g, '').split('|').map(x => x.replace(/\*\*/g, '').trim());
    if (!cols) { cols = c.map(x => x.toLowerCase()); inTable = cols.some(x => /langkah/.test(x)) && cols.some(x => /^no/.test(x)); continue; }
    if (!inTable || /^:?-{2,}/.test(c[0])) continue;
    const get = re => { const i = cols.findIndex(x => re.test(x)); return i >= 0 ? (c[i] || '') : ''; };
    const no = get(/^no/), step = get(/langkah/), det = get(/butiran/), who = get(/pelaksana|pic/), masa = get(/masa|anggaran/);
    if (/^[A-Z]$/.test(no) || (!det && !who && step)) { phase = step || phase; continue; }
    if (!step) continue;
    const hrs = (() => { const m = masa.match(/([\d.]+)\s*(j|jam|h(?!ari))/i), d = masa.match(/([\d.]+)\s*hari/i); return d ? +d[1] * (S.settings.hoursPerDay || 8) : m ? +m[1] : 8; })();
    tasks.push({ title: step, phase, pic: who, hours: hrs, m: Math.max(1, Math.ceil(hrs / (S.settings.hoursPerDay || 8))), steps: det ? [det] : [], deps: tasks.length ? [tasks.length] : [] });
  }
  return tasks.length ? { main: {}, tasks } : null;
}
function taskPlanFrom(text) {
  const all = allJsonBlocks(text);
  let b = all.find(o => Array.isArray(o.tasks) || o.main) || all.find(o => o.title);
  if (!b) { const a = String(text).indexOf('{"main"'); if (a >= 0) { try { b = JSON.parse(text.slice(a, text.indexOf('```', a) > 0 ? text.indexOf('```', a) : undefined)); } catch (e) { b = null; } } }
  if (!b) return null;
  if (!b.tasks && b.subtasks) b.tasks = b.subtasks.map(x => ({ ...x, m: x.workdays, steps: x.desc ? String(x.desc).split(/\n+/) : [] }));
  if (!b.main && b.title) b.main = { title: b.title, desc: b.desc, phase: b.phase, pic: b.pic, workdays: b.workdays, hours: b.hours, priority: b.priority };
  return b;
}
// sandaran: minta Automated tukar laporan kepada struktur tugasan (jika JSON terpotong/tiada)
async function extractTaskPlan(p, text) {
  try {
    const out = await claudeStream({ system: 'Anda menukar laporan perancangan kepada JSON. Keluarkan HANYA satu blok ```json tanpa teks lain.', maxTokens: 8000,
      content: [{ type: 'text', text: `LAPORAN:\n${String(text).slice(0, 60000)}\n\nTukar jalan kerja dalam laporan ini kepada JSON skema: {"main":{"title":"","desc":"","phase":"","pic":"","workdays":1,"hours":8,"priority":"Sederhana"},"tasks":[{"title":"","phase":"","pic":"","start":"","end":"","o":1,"m":1,"p":1,"hours":8,"priority":"Sederhana","deps":[],"objective":"","steps":[""],"verify":[""],"deliverable":"","done":""}]}\nKumpulkan langkah-langkah kepada 3–15 tugasan berturutan; "deps" = nombor tugasan (bermula 1). Tarikh mula projek: ${p.start || fd(today())}.` }] });
    return taskPlanFrom(out);
  } catch (e) { return null; }
}
// tugasan baru: cipta terus semua tugasan daripada analisa -> senarai tugasan & carta Gantt
async function autoCreateTasks(p, plan, text) {
  const m = plan.main || {}, formStart = $('#t_s')?.value, formPhase = $('#t_phase')?.value.trim(), formPic = $('#t_pic')?.value.trim(), formTitle = $('#t_title')?.value.trim();
  let list = Array.isArray(plan.tasks) && plan.tasks.length ? plan.tasks : [{ ...m, title: formTitle || m.title, m: m.workdays }];
  const lp = list.map((x, i) => ({ ...x, ref: 'N' + (i + 1), deps: (x.deps || []).map(d => typeof d === 'number' || /^\d+$/.test(d) ? 'N' + d : d).filter(r => r !== 'N' + (i + 1)),
    title: String(x.title || (i ? `Langkah ${i + 1}` : formTitle || m.title || 'Tugasan')), phase: x.phase || formPhase || m.phase || formTitle || m.title || '', pic: x.pic || formPic || m.pic || '',
    desc: x.desc || (Array.isArray(x.steps) ? x.steps.slice(0, 8).map((s, k) => `${k + 1}. ${s}`).join('\n') : ''), m: x.m || x.workdays }));
  if (!okDate(lp[0].start)) lp[0].start = formStart || p.start || fd(today());
  p.ai = p.ai || {};
  const r = applyLayout(p, lp, { reorder: false, repDesc: true, md: '' });
  autoSchedule(p);
  // pindah dokumen tugasan ke tugasan pertama yang dicipta
  const first = r.created[0];
  for (const d of (await docsOf(p.id)).filter(d => d.taskId === TD.id)) { d.taskId = first?.id || null; await putDoc(d); }
  p.ai.tugasan = { text, at: Date.now() };
  save(); const created = r.created;
  TD = null;
  openModal(`<h2>✔ ${r.add} tugasan dicipta oleh Automated</h2>
    <div class="mut" style="font-size:12px">Dimasukkan terus ke senarai tugasan dengan fasa, PIC, tarikh, durasi (PERT) & jalan kerja. Carta Gantt dijana daripada senarai ini.</div>
    <div class="card" style="margin-top:8px;overflow-x:auto"><table class="dt"><tr><th>No</th><th>Tugasan</th><th>Mula</th><th>Tamat</th><th>H.K</th></tr>${created.map((t, i) => `<tr><td>${i + 1}</td><td>${esc(t.title)}<div class="mut" style="font-size:10px">${esc(t.phase || '')} · ${esc(t.pic || '-')}${t.ai ? ' · ✦ jalan kerja' : ''}</div></td><td style="white-space:nowrap">${fmtD(t.start)}</td><td style="white-space:nowrap">${fmtD(t.end)}</td><td>${workDays(t.start, t.end)}</td></tr>`).join('')}</table></div>
    <div class="grid3" style="margin-top:10px"><button class="btn pri" onclick="closeModal();go('timeplan')">📊 Carta Gantt</button><button class="btn" onclick="closeModal();go('tugasan')">☰ Tugasan</button><button class="btn" onclick="layoutUndo().then(()=>closeModal())">↶ Undo</button></div>`);
  render(); toast(`${r.add} tugasan dicipta · carta Gantt dikemas kini`);
}
window.taskApplyAI = () => {
  let pl = TD?.ai?.plan; if (!pl) return; pl = { ...(pl.main || {}), ...pl };
  if (pl.title && !$('#t_title').value.trim()) $('#t_title').value = pl.title;
  if (pl.desc) $('#t_desc').value = pl.desc;
  if (pl.phase && !$('#t_phase').value.trim()) $('#t_phase').value = pl.phase;
  if (pl.pic && !$('#t_pic').value.trim()) $('#t_pic').value = pl.pic;
  if (pl.hours) $('#t_h').value = Math.round(pl.hours);
  if (['Tinggi', 'Sederhana', 'Rendah'].includes(pl.priority)) $('#t_pr').value = pl.priority;
  if (pl.workdays && $('#t_s').value) { $('#t_wd').value = Math.round(pl.workdays); $('#t_e').value = endFromWorkDays($('#t_s').value, Math.round(pl.workdays)); $('#t_e').onchange?.(); }
  $('#t_title').scrollIntoView({ behavior: 'smooth' }); toast('Borang diisi — semak & kemas kini, kemudian Simpan');
};
window.taskAddSubs = async () => {
  const pl0 = TD?.ai?.plan, pl = { ...(pl0?.main || {}), ...pl0 }, subs = (pl0?.tasks?.length > 1 ? pl0.tasks : pl0?.subtasks || []).map(x => ({ ...x, workdays: x.workdays || x.m || 1, desc: x.desc || (Array.isArray(x.steps) ? x.steps.map((s, i) => `${i + 1}. ${s}`).join('\n') : '') })); if (!subs.length) return;
  if (!$('#t_title').value.trim()) { if (pl.title) $('#t_title').value = pl.title; else return toast('Isi tajuk tugasan dahulu'); }
  const st = $('#t_s').value || fd(today());
  if (!(await confirmBox({ title: `Tambah ${subs.length} sub-tugasan?`, ok: 'Tambah', msg: `Tugasan ini disimpan dahulu, kemudian ${subs.length} sub-tugasan ditambah selepasnya secara berturutan (bermula ${fmtD(st)}, ikut hari kerja).\n\n${subs.map((x, i) => `${i + 1}. ${esc(x.title)} (${x.workdays || 1} h.k)`).join('\n')}` }))) return;
  const phase = $('#t_phase').value.trim(), mainId = saveTask(TD.isNew ? '' : TD.id), p = P();
  const isWork = d => !S.settings.weekend.includes(pd(d).getDay()) && !holidaySet().has(d);
  let cur = st; while (!isWork(cur)) cur = fd(addDays(pd(cur), 1));
  let prev = null, idx = p.tasks.findIndex(x => x.id === mainId);
  const main = p.tasks[idx];
  subs.forEach(x => {
    const wd = Math.max(1, Math.round(Number(x.workdays) || 1)), end = endFromWorkDays(cur, wd);
    const jk = jkFromPlan(x, ''); const t = { id: uid(), title: String(x.title || 'Sub-tugasan'), desc: String(x.desc || ''), ...(jk ? { ai: { text: jk, at: Date.now() } } : {}), phase: phase || String(x.phase || ''), pic: String(x.pic || main?.pic || ''), start: cur, end, hours: Number(x.hours) || '', progress: 0, status: 'Belum', priority: main?.priority || 'Sederhana', deps: prev ? [prev] : [...(main?.deps || [])] };
    p.tasks.splice(++idx, 0, t); prev = t.id;
    cur = fd(addDays(pd(end), 1)); while (!isWork(cur)) cur = fd(addDays(pd(cur), 1));
  });
  save(); render(); toast(`${subs.length} sub-tugasan ditambah`);
};
window.taskAIPdf = () => {
  const p = P(), a = TD?.ai; if (!p || !a) return;
  const title = $('#t_title')?.value.trim() || a.plan?.title || 'Tugasan';
  deliverPdf(async () => { const doc = await newPdf('portrait'), o = Writer(doc); o.heading(`Jalan Kerja — ${title}`, 1); o.text(`Projek: **${p.name}** · ${projType(p)} · Disediakan oleh: ${p.owner || 'KHAIRUL ANUAR JOHARI'} · ${new Date(a.at).toLocaleDateString('ms-MY')}`, { size: 9, color: C.mut, gap: 4 }); mdToPdf(o, a.text.replace(/```json[\s\S]*?(```|$)/g, '')); o.footer(`${p.name} — Jalan kerja: ${title}`, p.owner); return doc; }, `${safeName(p.name)}_${safeName(title)}_jalan_kerja.pdf`, 'open');
};

window.delJK = async id => {
  const p = P(), t = p.tasks.find(x => x.id === id); if (!t?.ai) return;
  if (!(await confirmBox({ danger: true, title: 'Padam jalan kerja?', ok: 'Ya, padam', msg: `<b style="color:var(--tx)">${esc(t.title)}</b>\n\nJalan kerja Automated bagi tugasan ini dipadam. Tugasan kekal.` }))) return;
  delete t.ai; save(); render(); toast('Jalan kerja dipadam');
};
window.jkPdf = id => {
  const p = P(), t = p.tasks.find(x => x.id === id); if (!t?.ai) return;
  deliverPdf(async () => { const doc = await newPdf('portrait'), o = Writer(doc); o.heading(`Jalan Kerja — ${t.title}`, 1);
    o.text(`Projek: **${p.name}** · Fasa: ${t.phase || '-'} · PIC: ${t.pic || '-'} · ${fmtD(t.start)} → ${fmtD(t.end)} (${workDays(t.start, t.end)} hari kerja) · Disediakan oleh: ${p.owner || 'KHAIRUL ANUAR JOHARI'}`, { size: 9, color: C.mut, gap: 4 });
    if (t.desc) o.text(t.desc, { size: 9.5, gap: 3 }); mdToPdf(o, t.ai.text.replace(/```json[\s\S]*?(```|$)/g, '')); o.footer(`${p.name} — Jalan kerja: ${t.title}`, p.owner); return doc; }, `${safeName(p.name)}_${safeName(t.title)}_jalan_kerja.pdf`, 'open');
};
/* Padam laporan / dokumen Automated dengan pengesahan */
window.delAIReport = async k => {
  const p = P(); if (!p?.ai?.[k]) return;
  if (!(await confirmBox({ danger: true, title: 'Padam laporan?', ok: 'Ya, padam', msg: `<b style="color:var(--tx)">${esc(AI_ACTIONS[k]?.t || k)}</b>\n${esc(p.name)} · ${new Date(p.ai[k].at).toLocaleString('ms-MY')}\n\nLaporan Automated ini dipadam daripada app dan CSV Box. Tugasan tidak terjejas.` }))) return;
  delete p.ai[k]; save(); render(); toast('Laporan dipadam');
};

/* ================= MAKLUMAT CLAUDE MENGIKUT BAHAGIAN ================= */
const li = a => (a || []).filter(Boolean).map(x => `<li>${esc(x)}</li>`).join('');
const lvC = v => v === 'Tinggi' ? 'var(--red)' : v === 'Sederhana' ? 'var(--gold)' : 'var(--grn)';
function claudeCTA(p) {
  return `<button class="btn gold full" style="margin-top:8px" onclick="openLayoutAI()">✦ Automated: analisa dokumen & lengkapkan semua bahagian</button>`;
}
function claudeProjCard(p) {
  const c = p.claude?.project; if (!c) return claudeCTA(p);
  const r = (c.risks || []).slice().sort((a, b) => ['Tinggi', 'Sederhana', 'Rendah'].indexOf(a.impact) - ['Tinggi', 'Sederhana', 'Rendah'].indexOf(b.impact));
  return `<div class="card cl" style="margin-top:8px"><div class="row"><b class="sp">✦ Maklumat projek daripada Automated</b><span class="mut" style="font-size:11px">${new Date(p.claude.at).toLocaleDateString('ms-MY')}</span></div>
    ${c.summary ? `<div style="margin-top:6px;font-size:13px">${esc(c.summary)}</div>` : ''}
    ${c.scope_in?.length ? `<div class="mut" style="margin-top:8px">Dalam skop</div><ul class="cl-ul">${li(c.scope_in)}</ul>` : ''}
    ${c.scope_out?.length ? `<div class="mut">Luar skop</div><ul class="cl-ul">${li(c.scope_out)}</ul>` : ''}
    ${c.milestones?.length ? `<div class="mut" style="margin-top:6px">Milestone</div>${c.milestones.map(m => `<div class="cl-ms"><span>◆ ${esc(m.name)}</span><b>${fmtD(okDate(m.date))}</b></div>`).join('')}` : ''}
    ${r.length ? `<div class="mut" style="margin-top:8px">Risiko utama</div>${r.slice(0, 3).map(x => `<div class="issue" style="border-color:${lvC(x.impact)};margin:4px 0"><b>${esc(x.risk)}</b><div class="mut" style="font-size:11px">Impak ${esc(x.impact || '-')} · ${esc(x.mitigation || '')}</div></div>`).join('')}${r.length > 3 ? `<a href="#" style="color:var(--acc);font-size:12px" onclick="go('analisis');return false">+${r.length - 3} lagi di Analisis</a>` : ''}` : ''}
    ${c.decisions?.length ? `<div class="mut" style="margin-top:8px">Keputusan diperlukan</div><ul class="cl-ul">${li(c.decisions)}</ul>` : ''}
    <div class="row wrap" style="margin-top:8px"><button class="btn sm" onclick="openLayoutAI()">⟳ Analisa semula</button><button class="btn sm red" onclick="delClaudeProj()">🗑 Padam</button></div></div>`;
}
window.delClaudeProj = async () => {
  const p = P(); if (!p?.claude) return;
  if (!(await confirmBox({ danger: true, title: 'Padam maklumat Automated?', ok: 'Ya, padam', msg: 'Ringkasan, skop, milestone, risiko, keputusan & anggaran durasi Automated bagi projek ini dipadam. Tugasan & jalan kerja tidak terjejas.' }))) return;
  delete p.claude; save(); render(); toast('Maklumat Automated dipadam');
};
function claudeTimeplan(p) {
  const c = p.claude?.project, ms = c?.milestones || [];
  let h = durSummary(p);
  if (ms.length) h += `<h3>◆ Milestone (Automated)</h3><div class="card" style="overflow-x:auto"><table class="dt"><tr><th>Milestone</th><th>Tarikh</th><th>Deliverable</th></tr>${ms.map(m => `<tr><td>${esc(m.name)}</td><td style="white-space:nowrap">${fmtD(okDate(m.date))}</td><td>${esc(m.deliverable || '')}</td></tr>`).join('')}</table></div>`;
  if (!h) h = claudeCTA(p);
  return h;
}
function claudeAnalisis(p) {
  const c = p.claude?.project; if (!c) return `<h3>✦ Analisis Automated</h3>${claudeCTA(p)}`;
  let h = `<h3>✦ Daftar risiko (Automated)</h3>`;
  h += c.risks?.length ? `<div class="card" style="overflow-x:auto"><table class="dt"><tr><th>Risiko</th><th>Kebarangkalian</th><th>Impak</th><th>Mitigasi</th><th>Pemilik</th></tr>${c.risks.map(x => `<tr><td>${esc(x.risk)}</td><td style="color:${lvC(x.prob)}">${esc(x.prob || '-')}</td><td style="color:${lvC(x.impact)}">${esc(x.impact || '-')}</td><td>${esc(x.mitigation || '')}</td><td>${esc(x.owner || '')}</td></tr>`).join('')}</table></div>` : '<div class="mut">Tiada.</div>';
  if (c.resources?.length) h += `<h3>👥 Sumber & tanggungjawab (Automated)</h3><div class="card" style="overflow-x:auto"><table class="dt"><tr><th>Peranan</th><th>Siapa</th><th>Tugasan</th></tr>${c.resources.map(x => `<tr><td>${esc(x.role)}</td><td>${esc(x.who || '')}</td><td>${esc(x.tasks || '')}</td></tr>`).join('')}</table></div>`;
  if (c.assumptions?.length) h += `<h3>Andaian (Automated)</h3><div class="card"><ul class="cl-ul">${li(c.assumptions)}</ul></div>`;
  if (c.decisions?.length) h += `<h3>Keputusan diperlukan (Automated)</h3><div class="card"><ul class="cl-ul">${li(c.decisions)}</ul></div>`;
  return h;
}

/* ================= ANGGARAN DURASI PLAN (Automated) ================= */
window.durationAI = async () => {
  const p = P(); if (!p) return;
  if (!p.tasks.length && !(await docsOf(p.id)).length) return toast('Tambah tugasan atau dokumen dahulu');
  if (p.ai?.durasi && !(await confirmBox({ title: 'Anggar semula durasi?', msg: 'Anggaran durasi Automated yang lama akan diganti dengan anggaran baru berdasarkan data plan terkini.', ok: 'Anggar semula' }))) return;
  if (p.ai?.durasi) { delete p.ai.durasi; save(false); }
  go('ai'); setTimeout(() => runAI('durasi'), 60);
};
const pertOf = t => { const q = t.pert; if (!q || !(q.o || q.m || q.p)) return null; const m = +q.m || Math.round(((+q.o || 0) + (+q.p || 0)) / 2) || +q.o || +q.p, o = +q.o || m, p = +q.p || m; return Math.max(1, Math.round((o + 4 * m + p) / 6)); };
function durSummary(p) {
  let d = p?.ai?.durasi, s = d?.plan?.summary;
  if (p?.claude?.duration && (!d || (p.claude.at || 0) > (d.at || 0))) { s = p.claude.duration; d = { at: p.claude.at, plan: { summary: s, tasks: [] } }; }
  if (!s) return '';
  const late = p.end && s.end_likely && s.end_likely > p.end;
  return `<div class="card" style="margin-top:8px;border-color:var(--gold)"><div class="row"><b class="sp">⏱ Anggaran durasi Automated</b><span class="mut" style="font-size:11px">${new Date(d.at).toLocaleDateString('ms-MY')}</span></div>${s.critical_path?.length ? `<div class="mut" style="font-size:11px;margin-top:4px">Laluan kritikal: ${s.critical_path.map(esc).join(' → ')}</div>` : ''}
    <div class="kpis" style="margin-top:6px"><div class="kpi"><b>${s.workdays ?? '-'}</b><span>Hari kerja</span></div><div class="kpi"><b>${s.calendar_days ?? '-'}</b><span>Hari kalendar${s.weeks ? ' · ' + s.weeks + ' minggu' : ''}</span></div></div>
    <div style="margin-top:6px;font-size:13px">Siap paling mungkin: <b style="color:${late ? 'var(--red)' : 'var(--grn)'}">${fmtD(okDate(s.end_likely))}</b>${p.end ? ` <span class="mut">(sasaran ${fmtD(p.end)})</span>` : ''}</div>
    <div class="mut" style="font-size:12px">Optimistik ${fmtD(okDate(s.end_optimistic))} · Pesimistik ${fmtD(okDate(s.end_pessimistic))}${s.buffer_days ? ` · buffer ${s.buffer_days} hari` : ''}${s.confidence ? ` · keyakinan ${esc(s.confidence)}` : ''}</div>
    <div class="row wrap" style="margin-top:8px">${d.plan.tasks?.length ? `<button class="btn sm pri" onclick="durPreview()">⤵ Terapkan durasi</button>` : ''}<button class="btn sm" onclick="go('ai');setTimeout(()=>document.getElementById('out_durasi')?.scrollIntoView(),120)">Lihat laporan</button><button class="btn sm" onclick="aiPdfOut('durasi','open')">PDF</button>${p.ai?.durasi ? `<button class="btn sm red" onclick="delAIReport('durasi')">🗑 Padam</button>` : ''}</div></div>`;
}
// anjak tugasan supaya mula selepas kebergantungan tamat (kekalkan hari kerja)
function rescheduleDeps(p) {
  const isWork = d => !S.settings.weekend.includes(pd(d).getDay()) && !holidaySet().has(d);
  const nextWork = d => { let x = d; for (let i = 0; i < 30 && !isWork(x); i++) x = fd(addDays(pd(x), 1)); return x; };
  for (let pass = 0; pass < p.tasks.length + 1; pass++) {
    let moved = false;
    p.tasks.forEach(t => {
      if (!t.start || !t.end || t.status !== 'Belum') return;
      const lastDep = (t.deps || []).map(id => p.tasks.find(x => x.id === id)?.end).filter(Boolean).sort().pop();
      if (lastDep && t.start <= lastDep) { const wd = Math.max(1, workDays(t.start, t.end)); t.start = nextWork(fd(addDays(pd(lastDep), 1))); t.end = endFromWorkDays(t.start, wd); moved = true; }
    });
    if (!moved) break;
  }
}
window.durPreview = () => {
  const p = P(), pl = p.ai?.durasi?.plan; if (!pl?.tasks?.length) return;
  const rows = pl.tasks.map((x, i) => {
    const t = p.tasks.find(y => y.id === x.ref); if (!t) return '';
    const cur = workDays(t.start, t.end), est = Math.max(1, Math.round(+x.workdays || +x.m || 0)), diff = cur && est !== cur;
    return `<tr><td><input type="checkbox" class="dur_ck" data-i="${i}" style="width:auto" ${(diff || !t.end) && t.status === 'Belum' ? 'checked' : ''} ${t.status !== 'Belum' ? 'disabled' : ''}></td>
      <td>${esc(t.title)}<div class="mut" style="font-size:10px">O ${x.o ?? '-'} · M ${x.m ?? '-'} · P ${x.p ?? '-'}${t.status !== 'Belum' ? ' · ' + t.status : ''}</div></td>
      <td style="text-align:center">${cur || '-'}</td><td style="text-align:center;color:${est > cur ? 'var(--red)' : est < cur ? 'var(--grn)' : 'var(--tx)'}"><b>${est || '-'}</b></td></tr>`;
  }).join('');
  openModal(`<h2>⤵ Terapkan anggaran durasi</h2><div class="mut" style="font-size:12px">Tarikh tamat dikira semula daripada tarikh mula ikut hari kerja anggaran Automated. Hanya tugasan berstatus "Belum" boleh diubah.</div>
    <div class="card" style="overflow-x:auto;margin-top:8px"><table class="dt"><tr><th></th><th>Tugasan</th><th>Semasa (h.k)</th><th>Anggaran (h.k)</th></tr>${rows}</table></div>
    <label style="display:flex;gap:8px;color:var(--tx)"><input type="checkbox" id="dur_dates" style="width:auto">Guna tarikh mula cadangan Automated (jika ada)</label>
    <label style="display:flex;gap:8px;color:var(--tx)"><input type="checkbox" id="dur_dep" style="width:auto" checked>Anjak tugasan berikutnya ikut kebergantungan</label>
    <div class="grid2" style="margin-top:12px"><button class="btn" onclick="closeModal()">Batal</button><button class="btn pri" onclick="durApply()">Terapkan</button></div>`);
};
window.durApply = () => {
  const p = P(), pl = p.ai?.durasi?.plan; if (!pl) return;
  const useStart = $('#dur_dates').checked, dep = $('#dur_dep').checked; let n = 0;
  document.querySelectorAll('.dur_ck:checked').forEach(c => {
    const x = pl.tasks[+c.dataset.i], t = p.tasks.find(y => y.id === x.ref); if (!t || t.status !== 'Belum') return;
    const est = Math.max(1, Math.round(+x.workdays || +x.m || 1));
    if (useStart && okDate(x.start)) t.start = x.start;
    if (!t.start) t.start = p.start || fd(today());
    t.end = endFromWorkDays(t.start, est); n++;
  });
  if (dep) rescheduleDeps(p);
  save(); closeModal(); render(); toast(`Durasi diterapkan pada ${n} tugasan`);
};

/* ================= SUSUN ATUR LENGKAP DARIPADA PDF (Automated) ================= */
let LAY = { busy: false };
window.openLayoutAI = async keepSel => {
  const p = P(); if (!p) return;
  const docs = (await docsOf(p.id)).filter(d => !d.taskId), sel = keepSel && LAY.sel ? LAY.sel : new Set(docs.filter(d => d.layout).map(d => d.id));
  openModal(`<h2>✦ Automated: lengkapkan semua bahagian</h2>
    <div class="mut" style="font-size:12px">Upload PDF (SOW, HLD/LLD, BoQ, kontrak, jadual vendor). Automated menganalisa dan melengkapkan butiran <b>Susun atur & keterangan</b>: keterangan & jalan kerja setiap tugasan, fasa, PIC, tarikh, durasi, jam, keutamaan, kebergantungan — serta menambah tugasan yang diperlukan. Hasil dimasukkan terus ke bahagian berkaitan: <b>Projek</b> (ringkasan, skop, milestone, risiko, keputusan), <b>Tugasan</b> (jalan kerja & PERT), <b>Timeplan</b> (durasi & milestone) dan <b>Analisis</b> (daftar risiko, sumber, andaian). Boleh Undo.</div>
    <div class="aibox"><h3>Dokumen untuk dianalisa</h3><div id="lay_docs"></div>
      <button class="btn full" onclick="layoutAddDocs()">📎 Upload PDF / dokumen</button></div>
    <label>Arahan tambahan (pilihan)</label><textarea id="lay_note" style="min-height:60px" placeholder="cth: Ikut skop dalam SOW sahaja, PIC vendor ikut BoQ, mula 2 Feb 2027, siap sebelum 20 Feb">${esc(p.layNote || '')}</textarea>
    <button class="btn gold full" id="lay_btn" onclick="layoutAI()" ${LAY.busy ? 'disabled' : ''}>✦ Analisa & lengkapkan semua bahagian</button>
    <div id="lay_out"></div>`);
  LAY.sel = sel; layoutDocsRender();
  if (LAY.busy) { const o = $('#lay_out'); if (o) o.innerHTML = '<div id="lay_prog"></div>'; layProgress(); }
};
async function layoutDocsRender() {
  const el = $('#lay_docs'); if (!el) return; const p = P();
  const docs = (await docsOf(p.id)).filter(d => !d.taskId);
  el.innerHTML = docs.map(d => `<label class="doc" style="margin:0;color:var(--tx)"><input type="checkbox" style="width:auto" ${LAY.sel.has(d.id) ? 'checked' : ''} onchange="this.checked?LAY.sel.add('${d.id}'):LAY.sel.delete('${d.id}')"><div class="ic">${esc(d.ext)}</div><div class="sp"><div style="font-size:13px">${esc(d.name)}</div><div class="mut" style="font-size:11px">${(d.size / 1024).toFixed(0)} KB · ${d.kind}${d.boxPath ? ' · ☁ Box' : ''}</div></div></label>`).join('')
    || '<div class="mut" style="font-size:12px;margin-bottom:6px">Belum ada dokumen. Tekan Upload PDF.</div>';
}
window.layoutAddDocs = () => {
  const inp = document.createElement('input'); inp.type = 'file'; inp.multiple = true; inp.accept = '.pdf,application/pdf,.docx,.xlsx,.pptx,.txt,.csv,image/*';
  inp.onchange = async () => {
    const p = P();
    for (const f of inp.files) {
      try {
        toast('Memproses ' + f.name + '…');
        const d = await readDoc(f, p.id); d.layout = true;
        if (boxOn()) { try { d.boxPath = await boxPutDoc(d, f); } catch (er) { toast('Box: ' + er.message); } }
        await putDoc(d); LAY.sel.add(d.id);
      } catch (e) { alert('Gagal baca ' + f.name + ': ' + e.message); }
    }
    layoutDocsRender(); schedulePush();
  };
  inp.click();
};
function layoutOut(text, live) {
  const el = $('#lay_out'); if (!el) return;
  const a = P().ai.susunatur;
  el.innerHTML = `<div class="out" id="lay_text" style="margin-top:10px;max-height:55vh;overflow:auto">${md(String(text).replace(/```json[\s\S]*?(```|$)/g, ''))}${live ? ' <span class="spin"></span>' : ''}</div>`
    + (!live && a?.plan ? (a.applied ? `<div class="issue ok" style="margin-top:8px">✔ Automated telah mencipta & mengisi ${a.plan.length} tugasan (fasa, PIC, tarikh, durasi, jalan kerja). Carta Gantt dijana daripada senarai tugasan ini.</div>
        <div class="grid3"><button class="btn pri" onclick="closeModal();go('timeplan')">📊 Lihat carta Gantt</button><button class="btn" onclick="closeModal();go('tugasan')">☰ Lihat tugasan</button><button class="btn" onclick="layoutUndo().then(()=>closeModal())">↶ Undo</button></div>`
      : `<button class="btn pri full" onclick="layoutPreview()">⤵ Semak & terapkan ke Susun atur (${a.plan.length} tugasan)</button>`) : '');
}
const LAYOUT_PROMPT = (p, note) => `TUGASAN: Analisa SEMUA dokumen yang dilampirkan (terutamanya PDF) dan LENGKAPKAN "SUSUN ATUR & KETERANGAN" projek ${projType(p)} "${p.name}" supaya menjadi dokumen perancangan yang lengkap.

TUGASAN SEDIA ADA (ref = id; kekalkan ref ini untuk tugasan yang sama):
${JSON.stringify(p.tasks.map(t => ({ ref: t.id, fasa: t.phase, tajuk: t.title, keterangan: t.desc, pic: t.pic, mula: t.start, tamat: t.end, jam: t.hours, keutamaan: t.priority, status: t.status, kemajuan: t.progress, bergantung: t.deps })), null, 1)}

ARAHAN:
- Lengkapkan setiap tugasan sedia ada: keterangan & jalan kerja ringkas bernombor (diambil daripada dokumen), fasa, PIC/peranan, tarikh mula & tamat (ikut hari kerja dan cuti dalam tetapan), anggaran jam, keutamaan, kebergantungan.
- Tambah tugasan yang DIPERLUKAN oleh dokumen tetapi belum ada (ref baru "N1","N2",...). Jangan gugurkan tugasan sedia ada.
- Susun ikut urutan pelaksanaan logik. Tarikh mesti realistik dan berturutan dengan kebergantungan.${p.start ? ` Mula seawal ${p.start}.` : ''}${p.end ? ` Sasaran siap ${p.end}.` : ''}
- Jangan ubah status/kemajuan tugasan yang sudah bermula.
${note ? '- ARAHAN PENGGUNA: ' + note : ''}

Keluarkan dalam Markdown:
# Susun Atur & Keterangan — ${p.name}
## 1. Ringkasan skop (daripada dokumen)
## 2. Struktur fasa & milestone
## 3. Jadual susun atur — jadual: No | Fasa | Tugasan | PIC | Mula | Tamat | H.Kerja | Jam
## 4. Keterangan terperinci tugasan — untuk SETIAP tugasan: ### No. Tajuk, kemudian Objektif, Langkah kerja (bernombor), Deliverable, Kriteria siap, Rujukan dokumen
## 5. Milestone, risiko & keputusan diperlukan
## 6. Andaian & perkara yang perlu disahkan
Rujuk nama dokumen apabila menggunakan maklumatnya.

PENTING: MULAKAN jawapan dengan blok \`\`\`json di bawah (SEBELUM laporan Markdown) supaya tidak terpotong — senarai PENUH tugasan (sedia ada + baru) ikut urutan:
{"tasks":[{"ref":"","phase":"","title":"","desc":"ringkasan 1-2 ayat","pic":"","start":"YYYY-MM-DD","end":"YYYY-MM-DD","hours":0,"priority":"Tinggi|Sederhana|Rendah","deps":["ref"],"objective":"","steps":["langkah kerja terperinci 1","langkah 2"],"verify":["semakan/ujian"],"deliverable":"","done":"kriteria siap","refs":"nama dokumen rujukan"}]}
"steps" WAJIB lengkap untuk setiap tugasan — ia akan dimasukkan terus sebagai JALAN KERJA dalam app. Setiap tugasan juga WAJIB ada "o","m","p" (anggaran hari kerja optimistik / paling mungkin / pesimistik).

SERTA-MERTA selepas blok json tugasan (masih sebelum laporan Markdown), keluarkan SATU LAGI blok \`\`\`json untuk bahagian lain dalam app (tiada komen):
{"project":{"summary":"ringkasan eksekutif 3-5 ayat","objective":"","scope_in":[""],"scope_out":[""],"milestones":[{"name":"","date":"YYYY-MM-DD","deliverable":""}],"risks":[{"risk":"","prob":"Tinggi|Sederhana|Rendah","impact":"Tinggi|Sederhana|Rendah","mitigation":"","owner":""}],"assumptions":[""],"decisions":[""],"resources":[{"role":"","who":"","tasks":""}]},"duration":{"workdays":0,"calendar_days":0,"weeks":0,"start":"YYYY-MM-DD","end_optimistic":"YYYY-MM-DD","end_likely":"YYYY-MM-DD","end_pessimistic":"YYYY-MM-DD","buffer_days":0,"confidence":"Tinggi|Sederhana|Rendah","critical_path":["tajuk tugasan"]}}
Isi SEMUA medan berdasarkan dokumen — maklumat ini dipaparkan dalam bahagian Projek, Timeplan dan Analisis.`;
/* ---- prompt padat (JSON sahaja) — dua permintaan selari supaya pantas & tidak terpotong ---- */
const LAY_TASKS_PROMPT = (p, note) => `Analisa SEMUA dokumen yang dilampirkan dan bina SENARAI TUGASAN LENGKAP projek ${projType(p)} "${p.name}" (untuk senarai tugasan & carta Gantt).

TUGASAN SEDIA ADA (ref = id; kekalkan ref untuk tugasan yang sama, jangan gugurkan):
${JSON.stringify(p.tasks.map(t => ({ ref: t.id, fasa: t.phase, tajuk: t.title, pic: t.pic, mula: t.start, tamat: t.end, status: t.status })))}

PERATURAN:
- Susun ikut urutan pelaksanaan; fasa logik; 5–30 tugasan (gabungkan langkah kecil).
- Tarikh ikut hari kerja & cuti dalam tetapan${p.start ? `; mula seawal ${p.start}` : ''}${p.end ? `; sasaran siap ${p.end}` : ''}. "deps" = ref tugasan yang mesti siap dahulu.
- o/m/p = anggaran hari kerja optimistik / paling mungkin / pesimistik.
- PADAT: "desc" maks 2 ayat; "steps" 3–6 langkah, setiap satu maks 20 patah perkataan; "verify" maks 3.
- Jangan ubah status tugasan yang sudah bermula.
${note ? '- ARAHAN PENGGUNA: ' + note : ''}
Keluarkan HANYA satu blok \`\`\`json (tiada teks lain, tiada komen):
{"tasks":[{"ref":"id sedia ada atau N1,N2..","phase":"","title":"","desc":"","pic":"","start":"YYYY-MM-DD","end":"YYYY-MM-DD","o":1,"m":2,"p":3,"hours":0,"priority":"Tinggi|Sederhana|Rendah","deps":["ref"],"objective":"","steps":[""],"verify":[""],"deliverable":"","done":"","refs":"nama dokumen"}]}`;
const LAY_PROJ_PROMPT = (p, note) => `Analisa SEMUA dokumen yang dilampirkan untuk projek ${projType(p)} "${p.name}". Ekstrak maklumat projek untuk paparan app.
PADAT: setiap senarai maks 8 item, setiap item maks 25 patah perkataan.${note ? ' ARAHAN PENGGUNA: ' + note : ''}
Keluarkan HANYA satu blok \`\`\`json (tiada teks lain, tiada komen):
{"project":{"summary":"ringkasan eksekutif 3-5 ayat","objective":"","scope_in":[""],"scope_out":[""],"milestones":[{"name":"","date":"YYYY-MM-DD","deliverable":""}],"risks":[{"risk":"","prob":"Tinggi|Sederhana|Rendah","impact":"Tinggi|Sederhana|Rendah","mitigation":"","owner":""}],"assumptions":[""],"decisions":[""],"resources":[{"role":"","who":"","tasks":""}]}}`;
// anggaran durasi dikira daripada tugasan yang dijadualkan (konsisten dengan carta Gantt)
function localDuration(p) {
  const sp = projectSpan(p); if (!sp.start || !sp.end) return null;
  const sum = k => p.tasks.reduce((a, t) => a + (+t.pert?.[k] || workDays(t.start, t.end) || 0), 0), m = sum('m') || 1;
  const wd = workDays(sp.start, sp.end), crit = analyse(p).crit.path.map(t => t.title);
  return { workdays: wd, calendar_days: calDays(sp.start, sp.end), weeks: +(calDays(sp.start, sp.end) / 7).toFixed(1), start: sp.start, end_likely: sp.end,
    end_optimistic: endFromWorkDays(sp.start, Math.max(1, Math.round(wd * sum('o') / m))), end_pessimistic: endFromWorkDays(sp.start, Math.max(1, Math.round(wd * sum('p') / m))),
    buffer_days: Math.max(0, Math.round(wd * (sum('p') / m - 1) / 2)), confidence: sum('p') / m > 1.6 ? 'Rendah' : sum('p') / m > 1.3 ? 'Sederhana' : 'Tinggi', critical_path: crit };
}
// dokumen susun atur dijana dalam app daripada data (pantas, sentiasa lengkap)
function buildLayoutMd(p) {
  const c = p.claude?.project || {}, L = [], li = a => (a || []).filter(Boolean).map(x => `- ${x}`).join('\n'), cell = v => String(v ?? '').replace(/\|/g, '/').replace(/\n+/g, ' ');
  L.push(`# Susun Atur & Keterangan — ${p.name}`, `Jenis projek: ${projType(p)} · Disediakan oleh: ${p.owner || 'KHAIRUL ANUAR JOHARI'} · ${new Date().toLocaleDateString('ms-MY')}`);
  L.push('## 1. Ringkasan skop', c.summary || p.objective || '-');
  if (c.scope_in?.length) L.push('**Dalam skop:**', li(c.scope_in)); if (c.scope_out?.length) L.push('**Luar skop:**', li(c.scope_out));
  L.push('## 2. Fasa & milestone');
  phases(p).forEach(f => { const ts = p.tasks.filter(t => (t.phase || 'Umum') === f); const s0 = ts.map(t => t.start).filter(Boolean).sort()[0], e0 = ts.map(t => t.end).filter(Boolean).sort().pop(); L.push(`- **${f}** — ${fmtD(s0)} → ${fmtD(e0)} (${ts.length} tugasan)`); });
  if (c.milestones?.length) L.push(['| Milestone | Tarikh | Deliverable |', '|---|---|---|', ...c.milestones.map(m => `| ${cell(m.name)} | ${fmtD(okDate(m.date))} | ${cell(m.deliverable)} |`)].join('\n'));
  L.push('## 3. Jadual susun atur', ['| No | Fasa | Tugasan | PIC | Mula | Tamat | H.Kerja | PERT |', '|---|---|---|---|---|---|---|---|',
    ...p.tasks.map((t, i) => `| ${i + 1} | ${cell(t.phase)} | ${cell(t.title)} | ${cell(t.pic)} | ${fmtD(t.start)} | ${fmtD(t.end)} | ${workDays(t.start, t.end)} | ${pertOf(t) ?? '-'} |`)].join('\n'));
  L.push('## 4. Keterangan terperinci tugasan');
  p.tasks.forEach((t, i) => { L.push(`### ${i + 1}. ${t.title}`, `*${t.phase || '-'} · PIC: ${t.pic || '-'} · ${fmtD(t.start)} → ${fmtD(t.end)} (${workDays(t.start, t.end)} hari kerja)*`); if (t.desc) L.push(t.desc); if (t.ai?.text) L.push(t.ai.text); });
  if (c.risks?.length) L.push('## 5. Risiko', ['| Risiko | Kebarangkalian | Impak | Mitigasi | Pemilik |', '|---|---|---|---|---|', ...c.risks.map(x => `| ${cell(x.risk)} | ${cell(x.prob)} | ${cell(x.impact)} | ${cell(x.mitigation)} | ${cell(x.owner)} |`)].join('\n'));
  if (c.assumptions?.length || c.decisions?.length) { L.push('## 6. Andaian & keputusan diperlukan'); if (c.assumptions?.length) L.push('**Andaian:**', li(c.assumptions)); if (c.decisions?.length) L.push('**Keputusan diperlukan:**', li(c.decisions)); }
  return L.join('\n\n');
}
// paparan kemajuan langsung
const LAYP = { t0: 0, tick: null, a: {}, b: {} };
function layProgress() {
  const el = $('#lay_prog'); if (!el) return;
  const sec = Math.round((Date.now() - LAYP.t0) / 1000), mm = `${Math.floor(sec / 60)}:${String(sec % 60).padStart(2, '0')}`;
  const row = (lbl, x) => `<div class="row" style="gap:8px;margin:3px 0"><span>${x.done ? '✔' : x.err ? '⚠' : '<span class="spin"></span>'}</span><span class="sp"><b>${lbl}</b> <span class="mut">${esc(x.status || '')}</span></span></div>`;
  const titles = LAYP.a.titles || [];
  el.innerHTML = `<div class="card" style="margin-top:10px;border-color:var(--gold)"><div class="row"><b class="sp">⏳ Automated sedang bekerja</b><span class="mut">${mm}</span></div>
    ${row('Senarai tugasan & jalan kerja', LAYP.a)}${row('Maklumat projek (ringkasan, risiko, milestone)', LAYP.b)}
    ${titles.length ? `<div class="mut" style="font-size:12px;margin-top:6px">Tugasan diterima (${titles.length}):</div><ol style="margin:4px 0 0 18px;font-size:12px;max-height:180px;overflow:auto">${titles.map(t => `<li>${esc(t)}</li>`).join('')}</ol>` : ''}
    <div class="mut" style="font-size:11px;margin-top:6px">Berjalan di latar belakang — boleh tutup skrin. Anda akan dimaklumkan bila siap.</div></div>`;
}
function streamState(x, tx) {
  x.chars = tx.length; x.titles = [...tx.matchAll(/"title"\s*:\s*"((?:[^"\\]|\\.)*)"/g)].map(m => m[1].replace(/\\"/g, '"'));
  x.status = tx.length ? `menerima data… ${(tx.length / 1000).toFixed(1)}k aksara` : 'membaca dokumen…';
}
window.layoutAI = async auto => {
  const p = P(); if (!p || LAY.busy) return;
  if (!S.settings.apiKey) { closeModal(); openSettings(); return toast('Masukkan Automated API key dahulu'); }
  const docs = (await docsOf(p.id)).filter(d => LAY.sel.has(d.id));
  if (!docs.length && !p.tasks.length) return toast('Upload PDF atau tambah tugasan dahulu');
  if (!docs.length && !(await confirmBox({ title: 'Tiada dokumen dipilih', ok: 'Teruskan', msg: 'Automated akan melengkapkan semua bahagian berdasarkan data projek & tugasan sahaja. Untuk hasil terbaik, upload PDF (SOW/HLD/BoQ).' }))) return;
  p.layNote = ($('#lay_note')?.value || p.layNote || '').trim();
  if (p.ai?.susunatur && auto !== true && !(await confirmBox({ title: 'Analisa semula?', msg: 'Dokumen susun atur Automated yang lama akan diganti dengan analisa baru.', ok: 'Analisa semula' }))) return;
  const base = docBlocks(docs), ctx = `DATA PROJEK (JSON):\n${projectContext(p)}\n\n`;
  const cA = [...base, { type: 'text', text: ctx + LAY_TASKS_PROMPT(p, p.layNote) }], cB = [...base, { type: 'text', text: ctx + LAY_PROJ_PROMPT(p, p.layNote) }];
  LAY.busy = true; p.ai = p.ai || {};
  const btn = $('#lay_btn'); if (btn) { btn.disabled = true; btn.innerHTML = '<span class="spin"></span> Automated sedang menganalisa dokumen…'; }
  const out = $('#lay_out'); if (out) out.innerHTML = '<div id="lay_prog"></div>';
  Object.assign(LAYP, { t0: Date.now(), a: { status: 'menghantar dokumen…' }, b: { status: 'menghantar dokumen…' } });
  clearInterval(LAYP.tick); LAYP.tick = setInterval(layProgress, 1000); layProgress();
  $('#lay_out')?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  const run = (content, x, maxTokens) => claudeStream({ system: SYS(p), content, maxTokens, onText: tx => { streamState(x, tx); layProgress(); }, onStatus: m => { x.status = m; layProgress(); } })
    .then(t => { x.done = true; x.status = 'siap'; layProgress(); return t; }, e => { x.err = true; x.status = e.message; layProgress(); throw e; });
  try {
    const [rA, rB] = await Promise.allSettled([run(cA, LAYP.a, 32000), run(cB, LAYP.b, 8000)]);
    if (rA.status !== 'fulfilled') throw rA.reason;
    const textA = rA.value, j = parseJsonBlock(textA) || (() => { const a = textA.indexOf('{"tasks"'); try { return a >= 0 ? JSON.parse(textA.slice(a, textA.lastIndexOf('}') + 1)) : null; } catch (e) { return null; } })();
    const plan = Array.isArray(j?.tasks) && j.tasks.length ? j.tasks : null;
    if (!plan) throw new Error('Senarai tugasan tidak dapat dibaca daripada jawapan Automated. Cuba lagi atau pilih model lain di Tetapan.');
    const pj = rB.status === 'fulfilled' ? allJsonBlocks(rB.value).find(o => o.project) : null;
    p.claude = { project: pj?.project || p.claude?.project || {}, duration: null, at: Date.now() };
    p.ai.susunatur = { text: '', at: Date.now(), plan };
    const r = applyLayout(p, plan); autoSchedule(p);
    p.claude.duration = localDuration(p);
    p.ai.susunatur.text = buildLayoutMd(p) + '\n\n```json\n' + JSON.stringify({ tasks: plan }) + '\n```\n\n```json\n' + JSON.stringify({ project: p.claude.project, duration: p.claude.duration }) + '\n```';
    save();
    toast(`Automated: ${r.add} tugasan dicipta, ${r.upd} dikemas kini · carta Gantt dikemas kini${rB.status !== 'fulfilled' ? ' (maklumat projek gagal — cuba Analisa semula)' : ''}`);
  } catch (e) { p.ai.susunatur = { text: `**Ralat:** ${e.message}\n\nSemak API key, model dan sambungan internet.`, at: Date.now() }; save(); }
  finally { clearInterval(LAYP.tick); LAY.busy = false; if (btn) { btn.disabled = false; btn.innerHTML = '✦ Analisa semula'; } layoutOut(p.ai.susunatur.text); render(); }
};
const okDate = s => /^\d{4}-\d{2}-\d{2}$/.test(s || '') ? s : '';
window.layoutPreview = () => {
  const p = P(), plan = p.ai?.susunatur?.plan; if (!plan) return;
  const byId = Object.fromEntries(p.tasks.map(t => [t.id, t]));
  const rows = plan.map((x, i) => {
    const old = byId[x.ref], ch = [];
    if (old) {
      if ((x.desc || '') && x.desc !== old.desc) ch.push('keterangan'); if (okDate(x.start) && x.start !== old.start) ch.push('mula'); if (okDate(x.end) && x.end !== old.end) ch.push('tamat');
      if (x.pic && x.pic !== old.pic) ch.push('PIC'); if (x.phase && x.phase !== old.phase) ch.push('fasa'); if (x.hours && +x.hours !== +old.hours) ch.push('jam');
    }
    return `<tr><td><input type="checkbox" class="lay_ck" data-i="${i}" style="width:auto" ${!old || ch.length ? 'checked' : ''}></td><td>${i + 1}</td>
      <td><b>${esc(x.title || old?.title || '?')}</b><div class="mut" style="font-size:11px">${esc(x.phase || '')} · ${esc(x.pic || '')}</div></td>
      <td style="white-space:nowrap;font-size:11px">${fmtD(okDate(x.start))}<br>${fmtD(okDate(x.end))}</td>
      <td>${old ? (ch.length ? `<span class="chip Berjalan">Kemas kini</span><div class="mut" style="font-size:10px">${ch.join(', ')}</div>` : '<span class="chip">Sama</span>') : '<span class="chip Selesai">Baru</span>'}</td></tr>`;
  }).join('');
  const missing = p.tasks.filter(t => !plan.some(x => x.ref === t.id));
  openModal(`<h2>⤵ Terapkan ke Susun atur & keterangan</h2>
    <div class="mut" style="font-size:12px">Tandakan tugasan yang mahu diterapkan. Tugasan sedia ada dikemas kini; tugasan baru ditambah.</div>
    <div class="card" style="overflow-x:auto;margin-top:8px"><table class="dt"><tr><th></th><th>No</th><th>Tugasan</th><th>Tarikh</th><th>Tindakan</th></tr>${rows}</table></div>
    ${missing.length ? `<div class="issue md">${missing.length} tugasan sedia ada tiada dalam cadangan Automated — ia dikekalkan tanpa perubahan.</div>` : ''}
    <label style="display:flex;gap:8px;color:var(--tx)"><input type="checkbox" id="lay_desc" style="width:auto" checked>Ganti keterangan sedia ada dengan keterangan Automated</label>
    <label style="display:flex;gap:8px;color:var(--tx)"><input type="checkbox" id="lay_order" style="width:auto" checked>Susun semula tugasan ikut urutan Automated</label>
    <div class="grid2" style="margin-top:12px"><button class="btn" onclick="closeModal()">Batal</button><button class="btn pri" onclick="layoutApply()">Terapkan</button></div>`);
};
function allJsonBlocks(text) { return [...String(text).matchAll(/```json\s*([\s\S]*?)```/g)].map(m => { try { return JSON.parse(m[1]); } catch (e) { return null; } }).filter(Boolean); }
function claudeProjectFrom(text) { const b = allJsonBlocks(text).find(o => o.project || o.duration); return b ? { project: b.project || {}, duration: b.duration || null } : null; }
function jkFromPlan(x, md) {
  const L = [], arr = v => Array.isArray(v) ? v.filter(Boolean).map(String) : (v ? String(v).split(/\n+/).filter(Boolean) : []);
  const steps = arr(x.steps), ver = arr(x.verify);
  if (x.objective) L.push(`**Objektif:** ${x.objective}`);
  if (steps.length) L.push('**Langkah kerja:**\n' + steps.map((s, i) => `${i + 1}. ${s.replace(/^\d+[.)]\s*/, '')}`).join('\n'));
  if (ver.length) L.push('**Pengesahan / ujian:**\n' + ver.map(v => `- ${v.replace(/^[-•]\s*/, '')}`).join('\n'));
  if (x.deliverable) L.push(`**Deliverable:** ${x.deliverable}`);
  if (x.done) L.push(`**Kriteria siap:** ${x.done}`);
  if (x.refs) L.push(`*Rujukan: ${x.refs}*`);
  if (!steps.length && md) { // sandaran: ambil bahagian ### dari dokumen Markdown
    const title = String(x.title || '').toLowerCase().slice(0, 25), parts = md.split(/\n(?=###\s)/);
    const sec = parts.find(sc => /^###\s/.test(sc) && title && sc.split('\n')[0].toLowerCase().includes(title));
    if (sec) L.push(sec.replace(/^###[^\n]*\n/, '').replace(/\n##\s[\s\S]*$/, '').trim());
  }
  if (!L.length && x.desc && String(x.desc).trim().split(/\n/).length > 1) L.push('**Langkah kerja:**\n' + String(x.desc).trim());
  return L.join('\n\n');
}
// tugasan tanpa tarikh dijadualkan ikut kebergantungan & PERT supaya carta Gantt lengkap
function autoSchedule(p) {
  const isWork = d => !S.settings.weekend.includes(pd(d).getDay()) && !holidaySet().has(d);
  const nextWork = d => { let x = d; for (let i = 0; i < 30 && !isWork(x); i++) x = fd(addDays(pd(x), 1)); return x; };
  const base = nextWork(p.start || fd(today()));
  for (let pass = 0; pass < 3; pass++) p.tasks.forEach((t, i) => {
    if (t.start && t.end) return;
    const depEnds = (t.deps || []).map(id => p.tasks.find(x => x.id === id)?.end).filter(Boolean).sort();
    const prevEnd = depEnds.pop() || (t.deps?.length ? null : (i ? p.tasks[i - 1].end : null));
    if (!t.start) t.start = prevEnd ? nextWork(fd(addDays(pd(prevEnd), 1))) : base;
    if (!t.end) t.end = endFromWorkDays(t.start, Math.max(1, (pertOf(t) || (+t.hours ? Math.ceil(+t.hours / (S.settings.hoursPerDay || 8)) : 2))));
  });
}
function applyLayout(p, plan, { pick = null, repDesc = true, reorder = true, md: mdIn } = {}) {
  const md = (mdIn ?? p.ai?.susunatur?.text ?? '').replace(/```json[\s\S]*?(```|$)/g, ''), created = [];
  p.layUndo = { tasks: JSON.parse(JSON.stringify(p.tasks)), at: Date.now() };
  const byId = Object.fromEntries(p.tasks.map(t => [t.id, t])), refMap = {};
  plan.forEach(x => { refMap[x.ref] = byId[x.ref] ? x.ref : null; });
  let upd = 0, add = 0, jk = 0; const order = [];
  plan.forEach((x, i) => {
    let t = byId[x.ref];
    if (pick && !pick.has(i)) { if (t) order.push(t); return; }
    const pr = ['Tinggi', 'Sederhana', 'Rendah'].includes(x.priority) ? x.priority : null;
    if (t) {
      if (x.title) t.title = String(x.title); if (x.desc && (repDesc || !t.desc)) t.desc = String(x.desc);
      if (x.phase) t.phase = String(x.phase); if (x.pic) t.pic = String(x.pic);
      if (t.status === 'Belum' || !t.start) { if (okDate(x.start)) t.start = x.start; if (okDate(x.end)) t.end = x.end; }
      else if (!t.end && okDate(x.end)) t.end = x.end;
      if (x.hours) t.hours = Number(x.hours) || t.hours; if (pr) t.priority = pr;
      upd++;
    } else {
      t = { id: uid(), title: String(x.title || 'Tugasan'), desc: String(x.desc || ''), phase: String(x.phase || ''), pic: String(x.pic || ''), start: okDate(x.start), end: okDate(x.end), hours: Number(x.hours) || '', progress: 0, status: 'Belum', priority: pr || 'Sederhana', deps: [] };
      p.tasks.push(t); refMap[x.ref] = t.id; add++; created.push(t);
    }
    const text = jkFromPlan(x, md);
    if (text) { t.ai = { text, at: Date.now(), src: 'susunatur' }; jk++; if (!t.desc) t.desc = String(x.desc || (Array.isArray(x.steps) ? x.steps.slice(0, 6).map((s, k) => `${k + 1}. ${s}`).join('\n') : '')); }
    if (+x.m || +x.o || +x.p) { const m = +x.m || Math.round(((+x.o || 0) + (+x.p || 0)) / 2) || +x.o || +x.p; t.pert = { o: +x.o || m, m, p: +x.p || m }; }
    t.layRef = x.ref; t._deps = x.deps; order.push(t);
  });
  p.tasks.forEach(t => { if (t._deps) { const d = (t._deps || []).map(r => refMap[r] || (byId[r] ? r : null)).filter(id => id && id !== t.id); if (d.length || !t._deps.length) t.deps = d; delete t._deps; } });
  if (reorder) { const rest = p.tasks.filter(t => !order.includes(t)); p.tasks = order.concat(rest); }
  if (p.ai?.susunatur && mdIn === undefined) p.ai.susunatur.applied = Date.now();
  return { upd, add, jk, created };
}
window.layoutApply = () => {
  const p = P(), plan = p.ai?.susunatur?.plan; if (!plan) return;
  const pick = new Set([...document.querySelectorAll('.lay_ck:checked')].map(c => +c.dataset.i));
  const r = applyLayout(p, plan, { pick, repDesc: $('#lay_desc').checked, reorder: $('#lay_order').checked });
  save(); closeModal(); go('tugasan'); toast(`Susun atur dikemas kini: ${r.upd} dikemas kini, ${r.add} ditambah, ${r.jk} jalan kerja dimasukkan`);
};
window.layoutUndo = async () => {
  const p = P(); if (!p?.layUndo) return;
  if (!(await confirmBox({ title: 'Batalkan penerapan Automated?', ok: 'Ya, pulihkan', msg: `Tugasan dipulihkan kepada keadaan sebelum jalan kerja Automated dimasukkan (${new Date(p.layUndo.at).toLocaleString('ms-MY')}).` }))) return;
  p.tasks = p.layUndo.tasks; delete p.layUndo; if (p.ai?.susunatur) delete p.ai.susunatur.applied; save(); render(); toast('Tugasan dipulihkan');
};

/* ================= KEMAS KINI KEMAJUAN (status, remark, lampiran) ================= */
const stColor = s => ({ Belum: 'var(--mut)', Berjalan: 'var(--blu)', Selesai: 'var(--grn)', Tertangguh: 'var(--red)' }[s] || 'var(--mut)');
function updBlock(t) {
  const u = (t.updates || []).slice().sort((a, b) => (b.date || '').localeCompare(a.date || '') || b.at - a.at);
  if (!u.length) return '';
  const chip = x => `<span class="chip" style="color:${stColor(x.status)};border-color:${stColor(x.status)}">${esc(x.status)} · ${x.progress}%</span>`;
  const att = x => (x.docs || []).length ? `<div class="thumbs">${x.docs.map(d => thumbTile(d)).join('')}</div>` : '';
  const one = (x, last) => `<div class="upd${last ? ' last' : ''}"><div class="updrow"><div class="sp" style="min-width:0"><div class="row" style="gap:6px"><b style="font-size:12px">🕒 ${fmtD(x.date)}</b>${chip(x)}<span class="sp"></span><button class="btn sm" style="padding:2px 8px" title="Edit kemas kini" onclick="openUpdate('${t.id}','${x.id}')">✏️ Edit</button>${last ? '' : `<button class="btn sm red" style="padding:2px 7px" onclick="delUpdate('${t.id}','${x.id}')">🗑</button>`}</div>
    ${x.remark ? `<div class="updrm" style="font-size:13px;white-space:pre-wrap;margin-top:3px" onclick="openUpdate('${t.id}','${x.id}')">${esc(x.remark)}</div>` : ''}</div>${att(x)}</div></div>`;
  return `<div onclick="event.stopPropagation()" style="margin-top:8px">${one(u[0], true)}
    ${u.length > 1 ? `<details class="updh"><summary>Sejarah kemas kini (${u.length})</summary>${u.map(x => one(x, false)).join('')}</details>` : `<div class="row" style="justify-content:flex-end"><button class="btn sm red" style="padding:2px 7px;margin-top:4px" onclick="delUpdate('${t.id}','${u[0].id}')">🗑 Padam kemas kini</button></div>`}</div>`;
}
/* ---- thumbnail lampiran ---- */
const EXT_COL = { PDF: '#E53E3E', DOC: '#3182CE', DOCX: '#3182CE', XLS: '#38A169', XLSX: '#38A169', CSV: '#38A169', PPT: '#DD6B20', PPTX: '#DD6B20', TXT: '#718096' };
function thumbTile(d) {
  const ext = (d.name.split('.').pop() || '').toUpperCase().slice(0, 4), img = /^(PNG|JPG|JPEG|WEBP|GIF|HEIC)$/.test(ext);
  return `<button class="thumb" onclick="viewAtt('${d.id}')" title="${esc(d.name)}">${img ? `<img data-att="${d.id}" alt="">` : `<span class="tico" style="background:${EXT_COL[ext] || '#4A5568'}">${esc(ext || 'FAIL')}</span>`}<span class="tname">${esc(d.name.replace(/\.[^.]+$/, ''))}</span></button>`;
}
const THUMB = {};
async function hydrateThumbs() {
  const imgs = [...document.querySelectorAll('img[data-att]:not([src])')]; if (!imgs.length) return;
  const p = P(); if (!p) return;
  const docs = Object.fromEntries((await docsOf(p.id)).map(d => [d.id, d]));
  imgs.forEach(im => {
    const id = im.dataset.att, d = docs[id];
    if (THUMB[id]) { im.src = THUMB[id]; return; }
    if (d && d.kind === 'image' && d.data) { THUMB[id] = `data:${d.mime || 'image/jpeg'};base64,${d.data}`; im.src = THUMB[id]; }
    else im.replaceWith(Object.assign(document.createElement('span'), { className: 'tico', style: 'background:#4A5568', textContent: '🖼' }));
  });
}
window.viewAtt = async id => {
  const p = P(), d = (await docsOf(p.id)).find(x => x.id === id);
  if (!d || d.kind !== 'image') return openAtt(id);
  const src = THUMB[id] || `data:${d.mime || 'image/jpeg'};base64,${d.data}`;
  const lb = document.createElement('div'); lb.className = 'lightbox';
  lb.innerHTML = `<div class="lbbar"><span class="sp" style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap">${esc(d.name)}</span><button class="btn sm" id="lb_open">↗ Buka / Kongsi</button><button class="btn sm" id="lb_x">✕</button></div><div class="lbimg"><img src="${src}"></div>`;
  document.body.appendChild(lb);
  const close = () => { lb.remove(); window.removeEventListener('popstate', close); };
  lb.querySelector('#lb_x').onclick = close; lb.querySelector('.lbimg').onclick = e => { if (e.target.tagName !== 'IMG') close(); };
  lb.querySelector('#lb_open').onclick = () => openAtt(id);
  const im = lb.querySelector('img'); let z = 1; im.onclick = () => { z = z === 1 ? 2.2 : 1; im.style.transform = `scale(${z})`; im.style.cursor = z > 1 ? 'zoom-out' : 'zoom-in'; };
};
let UPD = null;
window.openUpdate = (id, eid) => {
  const p = P(), t = p.tasks.find(x => x.id === id); if (!t) return;
  const e = eid ? (t.updates || []).find(x => x.id === eid) : null;
  UPD = { tid: id, files: [], eid: e?.id || '', keep: e ? (e.docs || []).slice() : [] };
  const st = e ? e.status : t.status === 'Belum' && !(t.progress > 0) ? 'Berjalan' : t.status;
  const pv = e ? e.progress : t.status === 'Selesai' ? 100 : (t.progress || 0);
  openModal(`<h2>${e ? '✏️ Edit kemas kini' : '📝 Kemas kini kemajuan'}</h2><div class="mut">${esc(t.title)}</div>
    <div class="grid3"><div><label>Tarikh</label><input type="date" id="u_date" value="${e?.date || fd(today())}"></div>
      <div><label>Status</label><select id="u_st">${['Belum', 'Berjalan', 'Selesai', 'Tertangguh'].map(x => `<option ${x === st ? 'selected' : ''}>${x}</option>`).join('')}</select></div>
      <div><label>Kemajuan %</label><input type="number" id="u_pr" min="0" max="100" value="${pv}"></div></div>
    <input type="range" id="u_rng" min="0" max="100" step="5" value="${pv}" style="padding:0;margin-top:8px">
    <label style="display:flex;gap:8px;align-items:center;color:var(--gold);margin-top:8px"><input type="checkbox" id="u_auto" style="width:auto" ${S.settings.apiKey && S.settings.autoProg !== false ? 'checked' : ''} ${S.settings.apiKey ? '' : 'disabled'}>✦ Kemajuan % automatik — Automated analisa remark, lampiran & jadual selepas simpan</label>
    <label>Remark / catatan kemajuan</label><textarea id="u_rm" style="min-height:110px" placeholder="cth: Cabling inter-rack siap 80%. Fiber MM 25m ke PDSA menunggu patch panel — dijangka siap Jumaat.">${esc(e?.remark || '')}</textarea>
    <div class="aibox"><h3>📎 Lampiran (pilihan)</h3><div id="u_files" class="mut" style="font-size:12px">Tiada lampiran.</div>
      <div class="grid2" style="margin-top:6px"><button class="btn" onclick="updPick(false)">📎 Dokumen / gambar</button><button class="btn" onclick="updPick(true)">📷 Kamera</button></div>
      <div class="mut" style="font-size:11px;margin-top:4px">Lampiran disimpan dalam app dan ke Box: ANUAR_PLAN/${esc(safeFolder(p.name))}/kemaskini/</div></div>
    <div class="grid2" style="margin-top:12px"><button class="btn" onclick="closeModal()">Batal</button><button class="btn pri" id="u_save" onclick="saveUpdate()">${e ? 'Simpan perubahan' : 'Simpan kemas kini'}</button></div>`);
  updPick.refresh();
  const pr = $('#u_pr'), rg = $('#u_rng'), sel = $('#u_st');
  rg.oninput = () => { pr.value = rg.value; if (+rg.value === 100) sel.value = 'Selesai'; else if (sel.value === 'Selesai') sel.value = 'Berjalan'; };
  pr.oninput = () => { rg.value = pr.value; };
  sel.onchange = () => { if (sel.value === 'Selesai') { pr.value = rg.value = 100; } };
};
window.updPick = cam => {
  const inp = document.createElement('input'); inp.type = 'file'; inp.multiple = !cam;
  inp.accept = cam ? 'image/*' : '.pdf,application/pdf,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.txt,.csv,image/*'; if (cam) inp.setAttribute('capture', 'environment');
  inp.onchange = () => { UPD.files = UPD.files.concat([...inp.files]); updPick.refresh(); };
  inp.click();
};
updPick.refresh = () => {
  const el = $('#u_files'); if (!el || !UPD) return;
  const row = (ic, nm, extra, rm) => `<div class="row" style="gap:6px;margin:3px 0"><span class="sp">${ic} ${esc(nm)}${extra}</span><button class="btn sm red" style="padding:2px 7px" onclick="${rm};updPick.refresh()">✕</button></div>`;
  const a = UPD.keep.map((d, i) => row('📎', d.name, ' <span class="mut">(sedia ada)</span>', `UPD.keep.splice(${i},1)`)), b = UPD.files.map((f, i) => row('📄', f.name, ` <span class="mut">(${(f.size / 1024).toFixed(0)} KB · baru)</span>`, `UPD.files.splice(${i},1)`));
  el.innerHTML = a.length + b.length ? a.concat(b).join('') : 'Tiada lampiran.';
};
window.saveUpdate = async () => {
  const p = P(), t = p.tasks.find(x => x.id === UPD?.tid); if (!t) return;
  const status = $('#u_st').value, progress = status === 'Selesai' ? 100 : Math.max(0, Math.min(100, +$('#u_pr').value || 0)), remark = $('#u_rm').value.trim(), date = $('#u_date').value || fd(today());
  const old = UPD.eid ? (t.updates || []).find(x => x.id === UPD.eid) : null;
  if (!old && !remark && !UPD.files.length && status === t.status && progress === (t.progress || 0)) return toast('Tiada perubahan untuk disimpan');
  const btn = $('#u_save'); btn.disabled = true; btn.innerHTML = '<span class="spin"></span> Menyimpan…';
  const u = old ? Object.assign(old, { date, status, progress, remark, edited: Date.now() }) : { id: uid(), at: Date.now(), date, status, progress, remark, docs: [], by: p.owner || '' };
  if (old) { const keepIds = new Set(UPD.keep.map(d => d.id)); for (const d of old.docs || []) if (!keepIds.has(d.id)) { try { await delDoc(d.id); } catch (e) {} delete THUMB[d.id]; } u.docs = UPD.keep.slice(); }
  for (const f of UPD.files) {
    try {
      const raw = await f.arrayBuffer(), d = await readDoc(f, p.id);
      Object.assign(d, { taskId: t.id, updId: u.id, orig: raw.byteLength <= 15e6 ? b64(raw) : '', origMime: f.type || mimeOf(f.name) });
      if (boxOn()) { try { d.boxPath = await boxPutDoc(d, f, `kemaskini/${date}_${safeFolder(t.title).slice(0, 40)}`); } catch (er) { toast('Box: ' + er.message); } }
      await putDoc(d); u.docs.push({ id: d.id, name: d.name, boxPath: d.boxPath || '' });
    } catch (e) { alert('Gagal lampir ' + f.name + ': ' + e.message); }
  }
  if (!old) (t.updates = t.updates || []).push(u);
  const last = t.updates.slice().sort((a, b) => (b.date || '').localeCompare(a.date || '') || b.at - a.at)[0];
  t.status = last.status; t.progress = last.progress;
  const auto = $('#u_auto')?.checked; if ($('#u_auto') && S.settings.apiKey) S.settings.autoProg = !!auto;
  save(); closeModal(); render(); toast(`${old ? 'Perubahan disimpan' : 'Kemas kini disimpan'}${u.docs.length ? ` · ${u.docs.length} lampiran` : ''}${boxOn() ? ' · Box' : ''}`);
  if (auto && S.settings.apiKey) aiProgress(t.id, { updId: u.id });
};
/* ✦ Kemajuan automatik: Automated menilai % siap daripada keterangan, semua kemas kini (remark + lampiran) & jadual */
const PROG_RUN = {};
const PROG_PROMPT = `Anda pengurus projek IT yang menilai kemajuan SATU tugasan.
Berdasarkan keterangan/jalan kerja tugasan, SEMUA kemas kini kemajuan (remark) dan lampiran (screenshot/dokumen bukti), anggarkan peratus SIAP sebenar tugasan (0-100) — nilai berdasarkan bukti kerja yang telah dibuat berbanding skop jalan kerja, BUKAN berdasarkan masa berlalu.
- Kelulusan/permohonan sahaja tanpa kerja fizikal = kemajuan rendah. Skop siap sepenuhnya dengan bukti = 100.
- Jika ada halangan (cth respond negatif, menunggu kelulusan) nyatakan dalam sebab dan cadang status "Tertangguh" hanya jika kerja benar-benar terhenti.
Jawab HANYA JSON satu baris: {"progress":<0-100 integer>,"status":"Belum|Berjalan|Selesai|Tertangguh","reason":"<1-2 ayat Bahasa Melayu ringkas: apa yang telah siap & apa yang berbaki>"}`;
async function aiProgress(tid, { updId, silent = true, onDone } = {}) {
  const p = P(), t = p?.tasks.find(x => x.id === tid); if (!t || PROG_RUN[tid]) return;
  if (!S.settings.apiKey) { openSettings(); return toast('Masukkan Automated API key dahulu'); }
  PROG_RUN[tid] = 1; render();
  try {
    const us = (t.updates || []).slice().sort((a, b) => (a.date || '').localeCompare(b.date || '') || a.at - b.at);
    const info = { tugasan: t.title, keterangan_jalan_kerja: t.desc || '', jalan_kerja_ai: (t.ai?.text || '').slice(0, 4000), mula: t.start, tamat: t.end, hari_ini: fd(today()), status_semasa: t.status, kemajuan_semasa: t.progress || 0,
      bergantung_pada: (t.deps || []).map(d => { const x = p.tasks.find(y => y.id === d); return x ? `${x.title} (${x.status}, ${x.progress || 0}%)` : ''; }),
      kemas_kini: us.map(u => ({ tarikh: u.date, status: u.status, kemajuan_dilapor: u.progress, remark: u.remark, lampiran: (u.docs || []).map(d => d.name) })) };
    const ids = new Set(us.flatMap(u => (u.docs || []).map(d => d.id)));
    const docs = (await docsOf(p.id)).filter(d => ids.has(d.id) && d.data).slice(-8);
    const content = [...docBlocks(docs, 60000), { type: 'text', text: `MAKLUMAT TUGASAN (JSON):
${JSON.stringify(info, null, 1)}

Nilai kemajuan tugasan ini. Jawab JSON sahaja.` }];
    const out = await claudeStream({ system: PROG_PROMPT, content, maxTokens: 600, onStatus: m => !silent && toast(m) });
    const m = out.match(/\{[\s\S]*\}/); const j = m ? JSON.parse(m[0]) : null;
    if (!j || isNaN(+j.progress)) throw new Error('Jawapan tidak sah');
    const pr = Math.max(0, Math.min(100, Math.round(+j.progress))), st = ['Belum', 'Berjalan', 'Selesai', 'Tertangguh'].includes(j.status) ? j.status : (pr >= 100 ? 'Selesai' : pr > 0 ? 'Berjalan' : t.status);
    const t2 = P()?.tasks.find(x => x.id === tid) || t;
    t2.aiProg = { progress: pr, status: st, reason: String(j.reason || '').slice(0, 400), at: Date.now() };
    if (onDone) onDone(t2.aiProg);
    else {
      t2.progress = pr; t2.status = st;
      const u = updId ? (t2.updates || []).find(x => x.id === updId) : null; if (u) { u.progress = pr; u.status = st; u.aiProg = 1; }
      save(); render(); toast(`✦ Kemajuan automatik: ${t2.title} → ${pr}%`);
    }
  } catch (e) { toast('✦ Kemajuan automatik gagal: ' + (e.message || e)); }
  finally { delete PROG_RUN[tid]; render(); }
}
window.aiProgress = aiProgress;
window.aiProgForm = id => {
  if (!id) return toast('Simpan tugasan dahulu');
  const b = $('#t_pauto'); if (b) { b.disabled = true; b.innerHTML = '<span class="spin"></span>'; }
  aiProgress(id, { silent: false, onDone: r => { if ($('#t_p')) { $('#t_p').value = r.progress; $('#t_st').value = r.status; $('#t_preason').innerHTML = `✦ ${r.progress}% · ${esc(r.status)} — ${esc(r.reason)}`; } } })
    .finally(() => { const b = $('#t_pauto'); if (b) { b.disabled = false; b.innerHTML = '✦ Auto'; } });
};
window.delUpdate = async (tid, uidd) => {
  const p = P(), t = p.tasks.find(x => x.id === tid), u = t?.updates?.find(x => x.id === uidd); if (!u) return;
  if (!(await confirmBox({ danger: true, title: 'Padam kemas kini?', ok: 'Ya, padam', msg: `${fmtD(u.date)} · ${esc(u.status)} ${u.progress}%\n${esc(u.remark || '')}\n\nLampiran dalam app turut dipadam (salinan di Box kekal).` }))) return;
  for (const d of u.docs || []) await delDoc(d.id);
  t.updates = t.updates.filter(x => x.id !== uidd);
  const last = t.updates.slice().sort((a, b) => (b.date || '').localeCompare(a.date || '') || b.at - a.at)[0];
  if (last) { t.status = last.status; t.progress = last.progress; }
  save(); render(); toast('Kemas kini dipadam');
};
window.openAtt = async id => {
  const p = P(), d = (await docsOf(p.id)).find(x => x.id === id);
  if (!d) {
    const u = p.tasks.flatMap(t => t.updates || []).flatMap(x => x.docs || []).find(x => x.id === id);
    if (u?.boxPath && boxOn()) { try { toast('Memuat turun dari Box…'); const b = await box('getB64', { path: u.boxPath }); return isAndroid ? Android.openBase64(u.name, mimeOf(u.name), b) : null; } catch (e) { return alert('Gagal muat turun: ' + e.message); } }
    return toast('Lampiran tiada dalam telefon ini');
  }
  const data = d.orig || (d.kind === 'pdf' || d.kind === 'image' ? d.data : btoa(unescape(encodeURIComponent(d.data || ''))));
  const mime = d.orig ? (d.origMime || d.mime || mimeOf(d.name)) : d.kind === 'pdf' ? 'application/pdf' : d.kind === 'image' ? (d.mime || 'image/jpeg') : 'text/plain';
  if (isAndroid && Android.openBase64) Android.openBase64(d.orig || d.kind !== 'text' ? d.name : d.name + '.txt', mime, data);
  else { const a = document.createElement('a'); a.href = `data:${mime};base64,${data}`; a.download = d.name; a.click(); }
};
const mimeOf = n => ({ pdf: 'application/pdf', png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', webp: 'image/webp', docx: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', xlsx: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet', pptx: 'application/vnd.openxmlformats-officedocument.presentationml.presentation', doc: 'application/msword', xls: 'application/vnd.ms-excel', txt: 'text/plain', csv: 'text/csv' })[(n.split('.').pop() || '').toLowerCase()] || 'application/octet-stream';
const updRows = p => p.tasks.flatMap((t, i) => (t.updates || []).map(u => [p.id, p.name, t.id, i + 1, t.title, u.id, u.date, u.status, u.progress, u.remark, (u.docs || []).map(d => d.name).join('; '), (u.docs || []).map(d => d.boxPath).filter(Boolean).join('; '), u.by, iso(u.at), JSON.stringify(u.docs || [])]));
const UPD_HEAD = ['projek_id', 'projek', 'tugasan_id', 'no_tugasan', 'tugasan', 'id', 'tarikh', 'status', 'kemajuan', 'remark', 'lampiran', 'lampiran_box', 'oleh', 'direkod', 'lampiran_json'];

/* ================= VIEW: TIMEPLAN (Gantt + time vs date) ================= */
let zoom = 'hari';
function vTimeplan() {
  const p = P(), sp = projectSpan(p);
  let h = `<div class="row"><h2 class="sp">Timeplan</h2><div class="seg">${['hari', 'minggu', 'bulan'].map(z => `<button class="${z === zoom ? 'on' : ''}" onclick="zoom='${z}';render()">${z[0].toUpperCase() + z.slice(1)}</button>`).join('')}</div></div>`;
  const tasks = p.tasks.filter(t => t.start && t.end);
  if (!tasks.length) { $('#view').innerHTML = h + `<div class="empty">Tambah tugasan bertarikh untuk lihat carta Gantt.</div>`; return; }
  h += `<div class="mut" style="margin-bottom:8px">${fmtD(sp.start)} → ${fmtD(sp.end)} · ${calDays(sp.start, sp.end)} hari kalendar · ${workDays(sp.start, sp.end)} hari kerja</div>`;
  const G = gantt(p, tasks, sp);
  h += `${ganttBox(G)}
    <div class="row wrap mut" style="font-size:11px;margin-top:6px;gap:10px"><span style="color:#63B3ED">■ Biasa</span><span style="color:#F5B93A">■ Keutamaan tinggi</span><span style="color:#48BB78">■ Selesai</span><span style="color:#F56565">■ Lewat</span><span style="color:#B794F4">─ Kebergantungan</span></div>`;
  h += claudeTimeplan(p);
  h += `<h3>Masa vs tarikh (jam dirancang ${zoom === 'bulan' ? 'sebulan' : 'seminggu'})</h3><div class="card">${hoursChart(p, sp)}</div>${capTable(p)}`;
  h += `<h3>Jadual durasi</h3><div class="card" style="overflow-x:auto"><table class="dt"><tr><th>Tugasan</th><th>Mula</th><th>Tamat</th><th>Hari</th><th>H.Kerja</th><th>Jam</th><th>PERT ✦</th></tr>
    ${p.tasks.map(t => `<tr><td>${esc(t.title)}</td><td>${fmtD(t.start)}</td><td>${fmtD(t.end)}</td><td>${calDays(t.start, t.end)}</td><td>${workDays(t.start, t.end)}</td><td>${taskHours(t)}</td><td style="color:var(--gold)">${pertOf(t) ? `${pertOf(t)} <span class="mut" style="font-size:10px">(${t.pert.o}/${t.pert.m}/${t.pert.p})</span>` : '-'}</td></tr>`).join('')}
    <tr><th>Jumlah</th><th>${fmtD(sp.start)}</th><th>${fmtD(sp.end)}</th><th>${calDays(sp.start, sp.end)}</th><th>${workDays(sp.start, sp.end)}</th><th>${p.tasks.reduce((a, t) => a + taskHours(t), 0)}</th><th></th></tr></table></div>
    <h3>Eksport timeplan</h3>
    <div class="grid3"><button class="btn pri" onclick="timeplanPdfOut('open')">PDF</button><button class="btn" onclick="timeplanPdfOut('share')">Kongsi PDF</button><button class="btn" onclick="exportCSV()">CSV</button></div>
    <div class="mut" style="margin-top:6px">PDF mengandungi carta Gantt, jadual durasi, jam seminggu & analisis. Disimpan ke Download/ANUAR PLAN dan dibuka untuk paparan.</div>`;
  $('#view').innerHTML = h;
  const tl = document.getElementById('todayLine'); if (tl) $('#ganttR').scrollLeft = Math.max(0, Number(tl.getAttribute('x1')) - 100);
}
/* Lajur nama tugasan boleh dilaraskan (seret pemegang atau butang ◀ ▶) */
const ganttLbl = () => Math.max(130, Math.min(560, +S.settings.ganttLbl || 168));
function ganttBox(G) {
  return `<div class="row" style="justify-content:flex-end;gap:6px;margin-bottom:6px"><span class="mut" style="font-size:11px">Lebar lajur tugasan</span>
      <button class="btn sm" onclick="setGanttLbl(-60)" title="Kecilkan">◀</button><button class="btn sm" onclick="setGanttLbl(60)" title="Lebarkan">▶</button><button class="btn sm" onclick="setGanttLbl(0, true)" title="Penuh">⇔ Penuh</button></div>
    <div class="gantt-wrap"><div class="gl" style="width:${ganttLbl()}px">${G.left}<div class="grip" title="Seret untuk laraskan lebar"></div></div><div class="gr" id="ganttR">${G.right}</div></div>`;
}
window.setGanttLbl = (d, full) => {
  const p = P(); let w = ganttLbl() + d;
  if (full) { const longest = Math.max(...p.tasks.map(t => t.title.length), 20); w = ganttLbl() >= Math.min(560, longest * 6.2 / 2 + 30) ? 168 : Math.min(560, Math.round(longest * 6.2 / 2 + 30)); }
  S.settings.ganttLbl = Math.max(130, Math.min(560, w)); persist(); keepGanttScroll(render);
};
function keepGanttScroll(fn) { const r = $('#ganttR'), sl = r?.scrollLeft, y = window.scrollY, b = $('.boxC'), by = b?.scrollTop; fn(); const r2 = $('#ganttR'); if (r2 && sl != null) r2.scrollLeft = sl; window.scrollTo(0, y); const b2 = $('.boxC'); if (b2 && by != null) b2.scrollTop = by; }
// seret pemegang
document.addEventListener('pointerdown', e => {
  const g = e.target.closest?.('.grip'); if (!g) return;
  e.preventDefault(); const col = g.parentElement, x0 = e.clientX, w0 = col.offsetWidth;
  g.setPointerCapture?.(e.pointerId); g.classList.add('on');
  const mv = ev => { const w = Math.max(130, Math.min(560, w0 + ev.clientX - x0)); col.style.width = w + 'px'; S.settings.ganttLbl = w; };
  const up = () => { g.removeEventListener('pointermove', mv); g.removeEventListener('pointerup', up); g.removeEventListener('pointercancel', up); g.classList.remove('on'); persist(); keepGanttScroll(render); };
  g.addEventListener('pointermove', mv); g.addEventListener('pointerup', up); g.addEventListener('pointercancel', up);
});
function gantt(p, tasks, sp) {
  const LBL = ganttLbl(), CPL = Math.max(14, Math.floor((LBL - 16) / 6.1)), PCL = Math.floor((LBL - 26) / 5.2);
  const wrap = (txt, n, max) => { const ln = ['']; String(txt).split(/\s+/).forEach(w => { const c = ln[ln.length - 1]; if ((c + ' ' + w).trim().length > n && c) ln.push(w); else ln[ln.length - 1] = (c + ' ' + w).trim(); });
    if (ln.length > max) { ln.length = max; ln[max - 1] = ln[max - 1].slice(0, n - 1) + '…'; } return ln; };
  const maxL = p.tasks.reduce((a, t) => Math.max(a, wrap(t.title, CPL, 3).length), 1), RH = maxL >= 3 ? 62 : 48;
  const px = { hari: 26, minggu: 9, bulan: 3.2 }[zoom], LW = 0, HH = 40;
  const s0 = addDays(pd(sp.start), -2), e0 = addDays(pd(sp.end), 3);
  const nd = Math.round((e0 - s0) / DAY) + 1, W = LW + nd * px;
  const rows = [];
  phases(p).forEach(f => { rows.push({ phase: f }); p.tasks.filter(t => (t.phase || 'Umum') === f && t.start && t.end).forEach(t => rows.push({ t })); });
  const H = HH + rows.length * RH + 8, X = d => LW + Math.round((pd(d) - s0) / DAY) * px;
  let g = `<svg width="${W}" height="${H}" xmlns="http://www.w3.org/2000/svg" font-family="system-ui" font-size="11">`;
  let lf = `<svg width="${LBL}" height="${H}" xmlns="http://www.w3.org/2000/svg" font-family="system-ui" font-size="11"><text x="6" y="30" fill="#8A9BB8">Tugasan</text>`;
  for (let i = 0; i < nd; i++) {
    const d = addDays(s0, i), x = LW + i * px;
    if (S.settings.weekend.includes(d.getDay()) && zoom !== 'bulan') g += `<rect x="${x}" y="${HH}" width="${px}" height="${H - HH}" fill="#0D1526"/>`;
    if (zoom === 'hari') { g += `<text x="${x + px / 2}" y="30" text-anchor="middle" fill="#8A9BB8">${d.getDate()}</text>`; if (d.getDate() === 1 || (i === 0 && d.getDate() < new Date(d.getFullYear(), d.getMonth() + 1, 0).getDate() - 3)) g += `<text x="${x + 2}" y="14" fill="#F5B93A">${BULAN[d.getMonth()]} ${d.getFullYear()}</text>`; g += `<line x1="${x}" y1="${HH}" x2="${x}" y2="${H}" stroke="#1B2740"/>`; }
    else if (zoom === 'minggu') { if (d.getDay() === 1) { g += `<line x1="${x}" y1="${HH - 14}" x2="${x}" y2="${H}" stroke="#1B2740"/><text x="${x + 2}" y="32" fill="#8A9BB8">${d.getDate()}/${d.getMonth() + 1}</text>`; } if (d.getDate() === 1 || (i === 0 && d.getDate() < new Date(d.getFullYear(), d.getMonth() + 1, 0).getDate() - 3)) g += `<text x="${x + 2}" y="14" fill="#F5B93A">${BULAN[d.getMonth()]} ${d.getFullYear()}</text>`; }
    else if (d.getDate() === 1 || (i === 0 && d.getDate() < new Date(d.getFullYear(), d.getMonth() + 1, 0).getDate() - 3)) g += `<line x1="${x}" y1="${HH - 20}" x2="${x}" y2="${H}" stroke="#24314D"/><text x="${x + 2}" y="30" fill="#F5B93A">${BULAN[d.getMonth()]} ${String(d.getFullYear()).slice(2)}</text>`;
  }
  const pos = {}; let bars = '';
  const mix = (c, a) => '#' + [1, 3, 5].map(i => Math.round(parseInt(c.slice(i, i + 2), 16) * a + [15, 26, 46][(i - 1) / 2] * (1 - a)).toString(16).padStart(2, '0')).join('');
  rows.forEach((r, i) => {
    const y = HH + i * RH;
    if (r.phase) { g += `<rect x="0" y="${y}" width="${W}" height="${RH}" fill="#4FD1C512"/>`; lf += `<rect x="0" y="${y}" width="${LBL}" height="${RH}" fill="#4FD1C512"/><text x="6" y="${y + RH / 2 + 4}" fill="#4FD1C5" font-weight="700">Fasa: ${esc(wrap(r.phase, CPL - 6, 1)[0])}</text>`; return; }
    const t = r.t, x1 = X(t.start), x2 = X(t.end) + px, prog = t.status === 'Selesai' ? 100 : (t.progress || 0);
    const late = t.end < fd(today()) && t.status !== 'Selesai';
    const col = t.status === 'Selesai' ? '#48BB78' : late ? '#F56565' : t.priority === 'Tinggi' ? '#F5B93A' : '#63B3ED';
    pos[t.id] = { x1, x2, y: y + RH / 2 };
    { // nama penuh dalam 2 baris + PIC
      const ln = wrap(t.title, CPL, RH > 48 ? 3 : 2), blockH = ln.length * 13 + (t.pic ? 12 : 0), ty = y + (RH - blockH) / 2 + 10;
      lf += `<text x="8" y="${ty}" fill="#E2E8F0" font-size="11">${ln.map((l, k) => `<tspan x="8" dy="${k ? 13 : 0}">${esc(l)}</tspan>`).join('')}</text>`;
      if (t.pic) lf += `<text x="8" y="${ty + ln.length * 13 + 1}" fill="#8A9BB8" font-size="9">👤 ${esc(t.pic.length > PCL ? t.pic.slice(0, PCL - 1) + '…' : t.pic)}</text>`;
      lf += `<line x1="0" x2="${LBL}" y1="${y + RH}" y2="${y + RH}" stroke="#1B2740"/>`;
    }
    // bar legap (garisan kebergantungan di belakang) + label kontras tinggi
    bars += `<rect x="${x1}" y="${y + RH / 2 - 11}" width="${Math.max(3, x2 - x1)}" height="22" rx="4" fill="${mix(col, .4)}" stroke="${col}" stroke-width="1"/>`;
    if (prog) bars += `<rect x="${x1}" y="${y + RH / 2 - 11}" width="${Math.max(0, (x2 - x1) * prog / 100)}" height="22" rx="4" fill="${col}"/>`;
    const lab = `${workDays(t.start, t.end)} h.k · ${prog}%`;
    if (x2 - x1 > 66) bars += `<text x="${x1 + 7}" y="${y + RH / 2 + 4}" fill="#FFFFFF" font-weight="700" font-size="11.5" stroke="#0B1220" stroke-width="2.6" paint-order="stroke" stroke-linejoin="round">${lab}</text>`;
    else bars += `<text x="${x2 + 5}" y="${y + RH / 2 + 4}" fill="#E2E8F0" font-weight="600" font-size="11" stroke="#0B1220" stroke-width="2.6" paint-order="stroke">${lab}</text>`;
  });
  p.tasks.forEach(t => (t.deps || []).forEach(d => { const a = pos[d], b = pos[t.id]; if (a && b) g += `<path d="M${a.x2} ${a.y} H${a.x2 + 6} V${b.y} H${b.x1}" fill="none" stroke="#B794F4" stroke-width="1.2" opacity=".8"/><circle cx="${b.x1}" cy="${b.y}" r="2.5" fill="#B794F4"/>`; }));
  g += bars;
  const tx = LW + Math.round((today() - s0) / DAY) * px + px / 2;
  if (tx > LW && tx < W) g += `<line id="todayLine" x1="${tx}" y1="${HH - 6}" x2="${tx}" y2="${H}" stroke="#F56565" stroke-width="1.5" stroke-dasharray="4 3"/><text x="${tx + 3}" y="${H - 4}" fill="#F56565">Hari ini</text>`;
  g += `</svg>`; lf += `</svg>`;
  return { left: lf, right: g };
}
function capBuckets(p, byMonth) {
  const buckets = {};
  p.tasks.filter(t => t.start && t.end).forEach(t => {
    const wd = workDays(t.start, t.end) || 1, per = taskHours(t) / wd;
    for (let d = pd(t.start); d <= pd(t.end); d = addDays(d, 1)) {
      if (S.settings.weekend.includes(d.getDay())) continue;
      const k = byMonth ? fd(d).slice(0, 7) : fd(addDays(d, -((d.getDay() + 6) % 7)));
      buckets[k] = (buckets[k] || 0) + per;
    }
  });
  return buckets;
}
/* Nota respond & tindakan bagi setiap minggu (jadual Masa vs Tarikh) */
function capTable(p) {
  const b = capBuckets(p, false), keys = Object.keys(b).sort(), cap = 5 * S.settings.hoursPerDay, N = p.capNotes || {};
  if (!keys.length) return '';
  return `<div class="card" style="overflow-x:auto;margin-top:8px"><div class="mut" style="font-size:12px;margin-bottom:6px">Ketik baris untuk tulis nota respond & tindakan (disimpan ke CSV & Box, dipaparkan dalam PDF).</div><table class="dt captb"><tr><th>Minggu bermula</th><th>Jam</th><th>Kapasiti</th><th>Status</th><th>Nota respond & tindakan</th></tr>
    ${keys.map(k => { const over = b[k] > cap + 0.01, n = N[k] || {}; return `<tr class="${over ? 'over' : ''}" onclick="editCapNote('${k}')"><td>${fmtD(k)}</td><td>${Math.round(b[k])}</td><td>${cap}</td><td style="color:${over ? '#F56565' : '#48BB78'};font-weight:600">${over ? 'Melebihi kapasiti' : 'OK'}</td>
      <td class="capn">${n.respond || n.action ? `${n.respond ? `<div><b>Respond:</b> ${esc(n.respond)}</div>` : ''}${n.action ? `<div><b>Tindakan:</b> ${esc(n.action)}</div>` : ''}` : `<span class="mut">${over ? '✏️ Tambah nota…' : '＋'}</span>`}</td></tr>`; }).join('')}</table></div>`;
}
window.editCapNote = k => {
  const p = P(); if (!p) return; const b = capBuckets(p, false), cap = 5 * S.settings.hoursPerDay, n = (p.capNotes || {})[k] || {};
  openModal(`<h2>📝 Nota respond & tindakan</h2><div class="mut">Minggu bermula ${fmtD(k)} · ${Math.round(b[k] || 0)} jam dirancang / kapasiti ${cap} jam${(b[k] || 0) > cap + 0.01 ? ' · <b style="color:#F56565">Melebihi kapasiti</b>' : ''}</div>
    <label>Respond</label><textarea id="cn_r" style="min-height:80px" placeholder="cth: Dimaklumkan kepada PM, beban minggu ini ditanggung 2 orang (Empire + IE Convergence).">${esc(n.respond || '')}</textarea>
    <label>Tindakan</label><textarea id="cn_a" style="min-height:80px" placeholder="cth: Tambah 1 jurutera dari FHSB; anjak Sangfor SCP 2 hari.">${esc(n.action || '')}</textarea>
    <div class="grid2" style="margin-top:12px"><button class="btn" onclick="closeModal()">Batal</button><button class="btn pri" onclick="saveCapNote('${k}')">Simpan nota</button></div>`);
};
window.saveCapNote = k => {
  const p = P(); if (!p) return; const respond = $('#cn_r').value.trim(), action = $('#cn_a').value.trim();
  p.capNotes = p.capNotes || {};
  if (respond || action) p.capNotes[k] = { respond, action, at: Date.now() }; else delete p.capNotes[k];
  save(); closeModal(); render(); toast('Nota disimpan' + (boxOn() ? ' · Box' : ''));
};
const CAPN_HEAD = ['projek_id', 'projek', 'minggu_bermula', 'jam_dirancang', 'kapasiti', 'status', 'respond', 'tindakan', 'dikemaskini'];
const capRows = p => { const b = capBuckets(p, false), cap = 5 * S.settings.hoursPerDay; return Object.entries(p.capNotes || {}).map(([k, n]) => [p.id, p.name, k, Math.round(b[k] || 0), cap, (b[k] || 0) > cap + 0.01 ? 'Melebihi kapasiti' : 'OK', n.respond || '', n.action || '', iso(n.at)]); };
function hoursChart(p, sp) {
  const byMonth = zoom === 'bulan', buckets = {};
  p.tasks.filter(t => t.start && t.end).forEach(t => {
    const wd = workDays(t.start, t.end) || 1, per = taskHours(t) / wd;
    for (let d = pd(t.start); d <= pd(t.end); d = addDays(d, 1)) {
      if (S.settings.weekend.includes(d.getDay())) continue;
      const k = byMonth ? fd(d).slice(0, 7) : fd(addDays(d, -((d.getDay() + 6) % 7)));
      buckets[k] = (buckets[k] || 0) + per;
    }
  });
  const keys = Object.keys(buckets).sort(); if (!keys.length) return '<span class="mut">Tiada data</span>';
  const cap = (byMonth ? 21 : 5) * S.settings.hoursPerDay, max = Math.max(cap, ...Object.values(buckets));
  const bw = 34, W = keys.length * bw + 40, H = 170;
  let s = `<div style="overflow-x:auto"><svg width="${W}" height="${H}" font-family="system-ui" font-size="10">`;
  const cy = 140 - cap / max * 120;
  keys.forEach((k, i) => {
    const v = buckets[k], h = v / max * 120, x = 30 + i * bw;
    s += `<rect x="${x}" y="${140 - h}" width="${bw - 8}" height="${h}" rx="3" fill="${v > cap ? '#F56565' : '#4FD1C5'}"/><text x="${x + (bw - 8) / 2}" y="${136 - h}" text-anchor="middle" fill="#E2E8F0">${Math.round(v)}</text>`;
    const d = pd(byMonth ? k + '-01' : k);
    s += `<text x="${x + (bw - 8) / 2}" y="156" text-anchor="middle" fill="#8A9BB8">${byMonth ? BULAN[d.getMonth()] : d.getDate() + '/' + (d.getMonth() + 1)}</text>`;
  });
  s += `<line x1="26" x2="${W}" y1="${cy}" y2="${cy}" stroke="#F5B93A" stroke-dasharray="4 3"/><text x="0" y="${cy + 3}" fill="#F5B93A">${cap}</text></svg></div>
    <div class="mut">Garis kuning = kapasiti 1 orang (${cap} jam). Merah = melebihi kapasiti.</div>`;
  return s;
}
window.exportCSV = () => {
  const p = P(), q = v => `"${String(v ?? '').replace(/"/g, '""')}"`;
  const rows = [['Fasa', 'Tugasan', 'Keterangan', 'PIC', 'Mula', 'Tamat', 'Hari', 'Hari Kerja', 'Jam', 'Kemajuan %', 'Status', 'Keutamaan', 'Bergantung Pada']];
  p.tasks.forEach(t => rows.push([t.phase, t.title, t.desc, t.pic, t.start, t.end, calDays(t.start, t.end), workDays(t.start, t.end), taskHours(t), t.progress, t.status, t.priority, (t.deps || []).map(d => p.tasks.find(x => x.id === d)?.title).join('; ')]));
  saveFile(safeName(p.name) + '_timeplan.csv', 'text/csv', '\ufeff' + rows.map(r => r.map(q).join(',')).join('\r\n'));
};

/* ================= VIEW: ANALISIS AUTOMATIK ================= */
function vAnalisis() {
  const p = P(), a = analyse(p);
  const sc = a.score >= 75 ? 'var(--grn)' : a.score >= 50 ? 'var(--gold)' : 'var(--red)';
  let h = `<h2>Analisis automatik</h2>
    <div class="card row"><div class="score" style="border:4px solid ${sc};color:${sc}">${a.score}</div>
      <div class="sp" style="padding-left:12px"><b>Skor kesihatan plan</b><div class="mut">${a.score >= 75 ? 'Plan dalam landasan.' : a.score >= 50 ? 'Ada risiko — perlu perhatian.' : 'Kritikal — tindakan segera diperlukan.'}</div>
      <div class="mut">Dikemas kini automatik setiap kali data berubah.</div></div></div>
    <div class="kpis">
      <div class="kpi"><b>${a.prog.toFixed(0)}%</b><span>Kemajuan sebenar</span></div>
      <div class="kpi"><b>${a.planned.toFixed(0)}%</b><span>Kemajuan dirancang (hari ini)</span></div>
      <div class="kpi"><b style="color:${a.spi >= 0.95 ? 'var(--grn)' : a.spi >= 0.8 ? 'var(--gold)' : 'var(--red)'}">${a.spi.toFixed(2)}</b><span>Indeks jadual (SPI)</span></div>
      <div class="kpi"><b>${a.done}/${a.n}</b><span>Tugasan selesai</span></div>
      <div class="kpi"><b style="color:${a.overdue.length ? 'var(--red)' : 'var(--grn)'}">${a.overdue.length}</b><span>Tugasan lewat</span></div>
      <div class="kpi"><b>${Math.round(a.totH)}</b><span>Jumlah jam dirancang</span></div>
      <div class="kpi"><b>${calDays(a.span.start, a.span.end)}</b><span>Hari kalendar</span></div>
      <div class="kpi"><b>${workDays(a.span.start, a.span.end)}</b><span>Hari kerja</span></div>
    </div>
    ${claudeAnalisis(p)}
    <h3>Isu & risiko dikesan (automatik)</h3>${a.issues.map(i => `<div class="issue ${i.lv}">${i.m}</div>`).join('') || '<div class="mut">Tiada tugasan.</div>'}
    <h3>Laluan kritikal</h3><div class="card">${a.crit.path.length ? a.crit.path.map(t => `${esc(t.title)} <span class="mut">(${calDays(t.start, t.end)}h)</span>`).join(' → ') + `<div class="mut" style="margin-top:6px">Jumlah ${a.crit.len} hari. Kelewatan pada rantai ini melewatkan projek.</div>` : '<span class="mut">Tetapkan kebergantungan tugasan untuk kira laluan kritikal.</span>'}</div>
    <h3>7 hari akan datang</h3><div class="card">${a.next7.length ? a.next7.map(t => `<div>▸ ${fmtD(t.start)} — ${esc(t.title)} ${t.pic ? `<span class="mut">(${esc(t.pic)})</span>` : ''}</div>`).join('') : '<span class="mut">Tiada tugasan bermula minggu ini.</span>'}</div>
    <h3>Status tugasan</h3><div class="card">${statusBars(p)}</div>
    <button class="btn gold full" onclick="go('ai');setTimeout(()=>runAI('analisis'),50)">✦ Analisis mendalam dengan Automated</button>`;
  $('#view').innerHTML = h;
}
function statusBars(p) {
  const st = ['Belum', 'Berjalan', 'Selesai', 'Tertangguh'], col = { Belum: '#8A9BB8', Berjalan: '#63B3ED', Selesai: '#48BB78', Tertangguh: '#F56565' }, n = p.tasks.length || 1;
  return st.map(s => { const c = p.tasks.filter(t => t.status === s).length; return `<div class="row" style="margin:4px 0"><span style="width:84px" class="mut">${s}</span><div class="sp bar" style="margin:0;height:10px"><div style="width:${c / n * 100}%;background:${col[s]}"></div></div><span style="width:26px;text-align:right">${c}</span></div>`; }).join('');
}

/* ================= VIEW: AI CLOUD ================= */
const AI_ACTIONS = {
  struktur: { t: 'Jana struktur plan', d: 'Fasa, tugasan, tarikh & PIC daripada dokumen', icon: '▤' },
  analisis: { t: 'Analisis AI', d: 'Risiko, jurang, kebolehlaksanaan', icon: '◉' },
  cadangan: { t: 'Cadangan & usulan', d: 'Penambahbaikan & tindakan', icon: '✧' },
  dokumen: { t: 'Dokumen planning lengkap', d: 'Laporan penuh sedia cetak', icon: '▣' },
  tugasan: { t: 'Jalan kerja tugasan (Automated)', d: 'Daripada borang tugasan', icon: '☰' },
  durasi: { t: 'Anggaran durasi plan', d: 'Berapa lama projek — PERT, fasa, tarikh siap', icon: '⏱' },
  susunatur: { t: 'Susun atur & keterangan lengkap', d: 'Upload PDF — Automated lengkapkan butiran tugasan', icon: '📄' }
};
let busy = false;
async function vAI() {
  const p = P(); p.ai = p.ai || {};
  const docs = await docsOf(p.id);
  if (view !== 'ai') return;
  let h = `<h2>AI Cloud (Automated)</h2>
    ${S.settings.apiKey ? '' : `<div class="issue hi">API key belum ditetapkan. <a href="#" onclick="openSettings();return false" style="color:var(--acc)">Tetapkan sekarang</a></div>`}
    <h3>Dokumen rujukan (${docs.length})</h3><div class="card">
      ${docs.map(d => `<div class="doc"><div class="ic">${esc(d.ext)}</div><div class="sp"><div>${esc(d.name)}</div><div class="mut">${(d.size / 1024).toFixed(0)} KB · ${d.kind === 'text' ? (d.data.length / 1000).toFixed(1) + 'k aksara' : d.kind}</div></div><button class="btn sm red" onclick="removeDoc('${d.id}')">✕</button></div>`).join('') || '<div class="mut">Muat naik dokumen (PDF, Word, Excel, gambar, teks) — Automated akan mengkaji kandungannya.</div>'}
      <button class="btn full" onclick="$('#fileInput').click()">+ Tambah dokumen</button></div>
    <label>Arahan tambahan kepada Automated (pilihan)</label><textarea id="aiNote" style="min-height:60px" placeholder="cth: Go-live sebelum 31 Mac, 2 jurutera sistem + vendor Huawei, cutover hanya hujung minggu (maintenance window)">${esc(p.aiNote || '')}</textarea>
    <h3>Tindakan</h3>
    ${Object.keys(AI_ACTIONS).some(k => p.ai[k]) ? `<button class="btn gold full" style="margin:0 0 8px" onclick="regenAll()" ${busy ? 'disabled' : ''}>⟳ Jana semula semua laporan AI (padam laporan lama)<small style="display:block;font-weight:400;font-size:11px">Analisis → Cadangan → Dokumen planning, dibuat dari mula berdasarkan data plan terkini</small></button>` : ''}
    <div class="aibtns">${Object.entries(AI_ACTIONS).filter(([k]) => k !== 'tugasan').map(([k, a]) => `<button class="btn ${k === 'struktur' ? 'pri' : k === 'susunatur' ? 'gold' : ''}" onclick="${k === 'susunatur' ? 'openLayoutAI()' : `runAI('${k}')`}" ${busy ? 'disabled' : ''}>${a.icon} ${a.t}<small>${a.d}</small></button>`).join('')}</div>
    <div id="aiOut">${outputsHtml(p)}</div>`;
  $('#view').innerHTML = h;
  $('#aiNote').onchange = e => { p.aiNote = e.target.value; save(); };
}
function outputsHtml(p) {
  return Object.keys(AI_ACTIONS).filter(k => p.ai[k]).map(k => `<h3>${AI_ACTIONS[k].icon} ${AI_ACTIONS[k].t} <span class="mut">· ${new Date(p.ai[k].at).toLocaleString('ms-MY')}</span></h3>
    <div class="out" id="out_${k}">${md(p.ai[k].text)}</div>
    <div class="row wrap" style="margin-top:6px">
      ${k === 'struktur' && p.ai[k].plan ? `<button class="btn sm pri" onclick="importPlan()">Import ke tugasan</button>` : ''}${k === 'susunatur' && p.ai[k].plan ? `<button class="btn sm pri" onclick="layoutPreview()">⤵ Terapkan ke tugasan</button>` : ''}${k === 'durasi' && p.ai[k].plan?.tasks?.length ? `<button class="btn sm pri" onclick="durPreview()">⤵ Terapkan durasi</button>` : ''}
      <button class="btn sm pri" onclick="aiPdfOut('${k}','open')">PDF</button><button class="btn sm" onclick="aiPdfOut('${k}','share')">Kongsi PDF</button>
      <button class="btn sm" onclick="exportOut('${k}','doc')">Word</button><button class="btn sm" onclick="exportOut('${k}','md')">MD</button>
      <button class="btn sm" onclick="copyOut('${k}')">Salin</button><button class="btn sm gold" onclick="regenAI('${k}')" ${busy ? 'disabled' : ''}>⟳ Jana semula</button><button class="btn sm red" onclick="delAIReport('${k}')">🗑 Padam</button></div>`).join('');
}

/* ---- muat naik dokumen ---- */
$('#fileInput').onchange = async e => {
  const p = P(), files = [...e.target.files]; e.target.value = '';
  for (const f of files) {
    try {
      toast('Memproses ' + f.name + '…');
      const d = await readDoc(f, p.id);
      if (boxOn()) { try { d.boxPath = await boxPutDoc(d, f); } catch (er) { toast('Box: ' + er.message); } }
      await putDoc(d); schedulePush();
    }
    catch (err) { alert('Gagal baca ' + f.name + ': ' + err.message); }
  }
  render();
};
const b64 = buf => { let s = '', b = new Uint8Array(buf); for (let i = 0; i < b.length; i += 0x8000) s += String.fromCharCode.apply(null, b.subarray(i, i + 0x8000)); return btoa(s); };
async function readDoc(f, pid) {
  const ext = (f.name.split('.').pop() || '').toLowerCase(), buf = await f.arrayBuffer();
  const base = { id: uid(), projectId: pid, name: f.name, size: f.size, ext: ext.toUpperCase().slice(0, 4), addedAt: Date.now() };
  if (ext === 'pdf' || f.type === 'application/pdf') { if (f.size > 30e6) throw new Error('PDF melebihi 30MB'); return { ...base, kind: 'pdf', mime: 'application/pdf', data: b64(buf) }; }
  if (/^(png|jpe?g|webp|gif)$/.test(ext) || f.type.startsWith('image/')) return { ...base, kind: 'image', mime: await imgMime(f, ext), data: await shrinkImage(f) };
  if (ext === 'docx') return { ...base, kind: 'text', data: await docxText(buf) };
  if (ext === 'xlsx') return { ...base, kind: 'text', data: await xlsxText(buf) };
  if (ext === 'pptx') return { ...base, kind: 'text', data: await pptxText(buf) };
  if (/^(doc|xls|ppt)$/.test(ext)) throw new Error('Format lama (.' + ext + ') tidak disokong — simpan semula sebagai .' + ext + 'x atau PDF');
  return { ...base, kind: 'text', data: new TextDecoder('utf-8').decode(buf) };
}
async function imgMime() { return 'image/jpeg'; }
function shrinkImage(f) {
  return new Promise((res, rej) => {
    const img = new Image(), u = URL.createObjectURL(f);
    img.onload = () => { const m = 1568, r = Math.min(1, m / Math.max(img.width, img.height)), c = document.createElement('canvas'); c.width = img.width * r; c.height = img.height * r; const x = c.getContext('2d'); x.fillStyle = '#fff'; x.fillRect(0, 0, c.width, c.height); x.drawImage(img, 0, 0, c.width, c.height); URL.revokeObjectURL(u); res(c.toDataURL('image/jpeg', 0.85).split(',')[1]); };
    img.onerror = () => rej(new Error('Gambar tidak dapat dibaca')); img.src = u;
  });
}
const xmlText = x => x.replace(/<w:tab\/>/g, '\t').replace(/<\/w:p>/g, '\n').replace(/<w:br\/>/g, '\n').replace(/<[^>]+>/g, '').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&apos;/g, "'").replace(/&amp;/g, '&');
async function docxText(buf) {
  const z = await JSZip.loadAsync(buf), x = await z.file('word/document.xml')?.async('string'); if (!x) throw new Error('Fail Word rosak');
  return xmlText(x.replace(/<\/w:tc>/g, ' | ').replace(/<\/w:tr>/g, '\n')).replace(/\n{3,}/g, '\n\n').trim();
}
async function pptxText(buf) {
  const z = await JSZip.loadAsync(buf), names = Object.keys(z.files).filter(n => /^ppt\/slides\/slide\d+\.xml$/.test(n)).sort((a, b) => parseInt(a.match(/\d+/)) - parseInt(b.match(/\d+/)));
  let out = ''; for (const [i, n] of names.entries()) out += `--- Slaid ${i + 1} ---\n` + xmlText((await z.file(n).async('string')).replace(/<\/a:p>/g, '\n')).trim() + '\n';
  return out;
}
async function xlsxText(buf) {
  const z = await JSZip.loadAsync(buf), ssx = await z.file('xl/sharedStrings.xml')?.async('string') || '';
  const ss = [...ssx.matchAll(/<si>([\s\S]*?)<\/si>/g)].map(m => xmlText(m[1]));
  const wb = await z.file('xl/workbook.xml')?.async('string') || '', names = [...wb.matchAll(/<sheet [^>]*name="([^"]+)"/g)].map(m => m[1]);
  const sheets = Object.keys(z.files).filter(n => /^xl\/worksheets\/sheet\d+\.xml$/.test(n)).sort((a, b) => parseInt(a.match(/\d+/)) - parseInt(b.match(/\d+/)));
  let out = '';
  for (const [i, n] of sheets.entries()) {
    const x = await z.file(n).async('string'); out += `=== Sheet: ${names[i] || i + 1} ===\n`;
    for (const r of x.matchAll(/<row[^>]*>([\s\S]*?)<\/row>/g)) {
      const cells = [...r[1].matchAll(/<c ([^>]*?)(?:\/>|>([\s\S]*?)<\/c>)/g)].map(c => { const v = (c[2] || '').match(/<v>([\s\S]*?)<\/v>/)?.[1] ?? xmlText((c[2] || '').match(/<is>([\s\S]*?)<\/is>/)?.[1] || ''); return /t="s"/.test(c[1]) ? ss[+v] ?? '' : v; });
      out += cells.join(' | ') + '\n';
    }
  }
  return out;
}
window.removeDoc = async id => { const d = (await docsOf(P().id)).find(x => x.id === id); if (await confirmBox({ danger: true, title: 'Padam dokumen?', ok: 'Ya, padam', msg: `<b style="color:var(--tx)">${esc(d?.name || '')}</b>\n\nDokumen dibuang daripada app. Fail asal di Box tidak dipadam.` })) { await delDoc(id); P().updatedAt = Date.now(); save(false); schedulePush(); render(); } };

/* ---- panggilan Automated API (streaming) ---- */
function projectContext(p) {
  const a = analyse(p);
  return JSON.stringify({
    projek: { nama: p.name, jenis_projek: projType(p), objektif: p.objective, keterangan: p.desc, pemilik: p.owner, tarikh_mula: p.start, tarikh_sasaran: p.end },
    tetapan: { hari_cuti_mingguan: S.settings.weekend.map(d => HARI[d]), jam_sehari: S.settings.hoursPerDay, cuti_umum: S.settings.holidays },
    tarikh_hari_ini: fd(today()),
    tugasan: p.tasks.map((t, i) => ({ no: i + 1, fasa: t.phase, tajuk: t.title, keterangan: t.desc, pic: t.pic, mula: t.start, tamat: t.end, hari: calDays(t.start, t.end), hari_kerja: workDays(t.start, t.end), jam: taskHours(t), kemajuan: t.progress, status: t.status, keutamaan: t.priority, bergantung_pada: (t.deps || []).map(d => p.tasks.findIndex(x => x.id === d) + 1) })),
    analisis_automatik: { kemajuan_sebenar: +a.prog.toFixed(1), kemajuan_dirancang: +a.planned.toFixed(1), spi: +a.spi.toFixed(2), skor: a.score, isu: a.issues.map(i => i.m.replace(/<[^>]+>/g, '')) }
  }, null, 1);
}
const SYS_BASE = `Jawab dalam Bahasa Melayu profesional (istilah teknikal Inggeris dibenarkan). Kaji SEMUA dokumen rujukan yang diberi dengan teliti dan rujuk nama dokumen apabila menggunakan maklumatnya. Gunakan format Markdown (tajuk #, jadual |, senarai -). Jangan reka fakta yang tiada dalam dokumen — nyatakan andaian dengan jelas.`;
const SYS_TYPE = {
  'IT': `Anda ialah Pengurus Projek IT kanan (PMP, PRINCE2, ITIL) di Malaysia. Projek ini ialah PROJEK IT — BUKAN projek tapak/pembinaan. Skop lazim: infrastruktur rangkaian (switch, router, firewall, cabling rangkaian/rak), pelayan & storan (SAN/NAS, NetApp), virtualisasi/HCI (Sangfor, VMware), platform kontena (Kubernetes, SKE, Rancher), sistem aplikasi & pangkalan data, keselamatan siber, backup/DRC dan migrasi data. Gunakan kitaran hayat & istilah projek IT: keperluan, reka bentuk penyelesaian (HLD/LLD), perolehan & penerimaan perkakasan/lesen, pemasangan rak & cabling, konfigurasi, integrasi, migrasi, pengujian (SIT, UAT, ujian failover/DR, ujian keselamatan), change request & tetingkap penyelenggaraan, cutover/go-live dengan pelan rollback, serah terima, dokumentasi as-built, latihan, hypercare & sokongan. Risiko IT yang perlu dinilai: kebergantungan vendor/lesen/support, keserasian firmware & versi, downtime perkhidmatan, keselamatan & integriti data, kapasiti/prestasi, IP/VLAN/DNS/sijil, akses & kebenaran. Jangan gunakan konteks kerja tapak, pembinaan sivil atau cuaca melainkan dokumen menyatakannya.`,
  'Tapak / Kejuruteraan': `Anda ialah perancang projek kejuruteraan kanan (PMP) di Malaysia untuk kerja tapak/pemasangan di lapangan. Ambil kira akses tapak, logistik, keselamatan (HSE/permit kerja), cuaca dan kebergantungan pihak ketiga.`,
  'Umum': `Anda ialah perancang projek kanan (PMP) di Malaysia.`
};
const SYS = p => SYS_TYPE[projType(p)] + ' ' + SYS_BASE;
const PHASES = {
  'IT': 'Inisiasi & Keperluan, Reka Bentuk (HLD/LLD), Perolehan & Penerimaan Perkakasan/Lesen, Pemasangan & Konfigurasi, Integrasi & Migrasi, Pengujian (SIT/UAT/DR), Go-Live & Cutover, Serah Terima & Hypercare',
  'Tapak / Kejuruteraan': 'Perancangan, Perolehan, Mobilisasi, Pelaksanaan Tapak, Pengujian & Pentauliahan, Penyerahan',
  'Umum': 'Perancangan, Persediaan, Pelaksanaan, Semakan, Penutupan'
};
const PROMPTS = {
  durasi: p => `ANGGARKAN DURASI PLAN projek ${projType(p)} "${p.name}" — berapa lama sebenarnya projek ini akan mengambil masa, berdasarkan tugasan, keterangan/jalan kerja, PIC, kebergantungan, dokumen rujukan, hari cuti & jam kerja dalam tetapan.

TUGASAN (ref = id):
${JSON.stringify(p.tasks.map(t => ({ ref: t.id, fasa: t.phase, tajuk: t.title, keterangan: (t.desc || '').slice(0, 600), pic: t.pic, mula: t.start, tamat: t.end, hari_kerja_semasa: workDays(t.start, t.end), jam: t.hours, status: t.status, kemajuan: t.progress, bergantung: t.deps })), null, 1)}

Keluarkan dalam Markdown:
## 1. Jawapan ringkas — berapa lama? (jumlah hari kerja, hari kalendar, minggu; tarikh mula; tarikh siap paling mungkin; berbanding tarikh sasaran${p.end ? ' ' + p.end : ''})
## 2. Anggaran setiap tugasan — jadual: No | Tugasan | Semasa (h.k) | Optimistik | Paling mungkin | Pesimistik | Anggaran PERT | Justifikasi ringkas
## 3. Durasi mengikut fasa — jadual
## 4. Laluan kritikal & tugasan yang boleh diselari
## 5. Risiko yang memanjangkan jadual & buffer yang disyorkan
## 6. Cadangan jadual (tarikh mula/tamat setiap tugasan) & tahap keyakinan
Gunakan formula PERT (O + 4M + P) / 6. Bundarkan ke hari kerja penuh. Tugasan yang tiada tarikh perlu dianggarkan juga.

AKHIRI dengan satu blok \`\`\`json (tiada komen):
{"summary":{"workdays":0,"calendar_days":0,"weeks":0,"start":"YYYY-MM-DD","end_optimistic":"YYYY-MM-DD","end_likely":"YYYY-MM-DD","end_pessimistic":"YYYY-MM-DD","buffer_days":0,"confidence":"Tinggi|Sederhana|Rendah"},"tasks":[{"ref":"","o":0,"m":0,"p":0,"workdays":0,"start":"YYYY-MM-DD","end":"YYYY-MM-DD"}]}`,
  struktur: p => `Berdasarkan dokumen rujukan dan maklumat projek, hasilkan STRUKTUR PLAN KERJA yang lengkap dan realistik untuk projek ${projType(p)}.
Mula tarikh pada tarikh mula projek (atau hari ini jika tiada). Patuhi hari cuti mingguan, cuti umum & jam sehari dalam tetapan (tugasan tidak bermula/tamat pada hari cuti kecuali kerja cutover yang dirancang dalam maintenance window). Pecahkan kepada fasa logik (cth: ${PHASES[projType(p)]}). Setiap tugasan mesti boleh diukur dan ada deliverable yang jelas.${projType(p) === 'IT' ? ' Sertakan milestone teknikal (cth: HLD diluluskan, perkakasan diterima, SIT lulus, UAT ditandatangani, go-live) serta tugasan dokumentasi as-built & serah terima.' : ''}
Keluarkan DUA bahagian:
1) Ringkasan Markdown: objektif, skop, andaian, fasa & jadual ringkas (jadual Markdown), milestone utama.
2) Blok kod \`\`\`json mengikut skema TEPAT ini (tiada komen):
{"tasks":[{"phase":"","title":"","desc":"","pic":"","start":"YYYY-MM-DD","end":"YYYY-MM-DD","hours":0,"priority":"Tinggi|Sederhana|Rendah","depends_on":[nombor_indeks_tugasan_bermula_1]}]}`,
  analisis: p => `Buat ANALISIS MENDALAM terhadap plan projek ${projType(p)} semasa berbanding dokumen rujukan:
- Status keseluruhan & tafsiran SPI/kemajuan
- Kebolehlaksanaan jadual (durasi realistik? timeplan vs tarikh sasaran)
- Jurang: keperluan dalam dokumen yang TIADA dalam plan${projType(p) === 'IT' ? ' (cth: reka bentuk, ujian SIT/UAT/DR, pelan rollback, backup, keselamatan, lesen, dokumentasi, latihan)' : ''}
- Daftar risiko (jadual: Risiko | Kebarangkalian | Impak | Mitigasi | Pemilik)
- Beban kerja PIC & kesesakan sumber${projType(p) === 'IT' ? ' (termasuk kebergantungan vendor)' : ''}
- Laluan kritikal & titik kegagalan
Akhiri dengan 5 dapatan utama.`,
  cadangan: p => `Berikan CADANGAN DAN USULAN konkrit untuk menambah baik plan projek ${projType(p)} ini berdasarkan dokumen rujukan dan analisis automatik:
- Tindakan segera (7 hari) — jadual: Tindakan | PIC | Tarikh sasaran
- Cadangan penjadualan semula (tugasan mana dianjak/dipendekkan/diselari, dengan tarikh baru)
- Cadangan sumber & kos (jika ada data)
- Usulan penambahbaikan ${projType(p) === 'IT' ? 'teknikal (seni bina, keselamatan, ketersediaan tinggi, backup/DR, pemantauan) dan proses (change management, ujian, dokumentasi)' : 'proses/teknikal'}
- Cadangan kepada pengurusan (keputusan yang diperlukan)
Nyatakan justifikasi setiap cadangan.`,
  dokumen: p => projType(p) === 'IT' ? `Hasilkan DOKUMEN PERANCANGAN PROJEK IT LENGKAP, sedia untuk dibentang kepada pengurusan. Struktur:
# [Nama Projek] — Pelan Pelaksanaan Projek IT
Disediakan oleh, tarikh, versi
1. Ringkasan Eksekutif
2. Latar Belakang & Objektif
3. Skop Kerja (dalam/luar skop) & Senarai Perkakasan/Perisian
4. Seni Bina Penyelesaian (ringkasan HLD: rangkaian, storan, virtualisasi/kontena, keselamatan)
5. Struktur Pecahan Kerja (WBS) — jadual
6. Jadual Pelaksanaan / Timeplan — jadual: No | Fasa | Aktiviti | Mula | Tamat | Durasi | PIC
7. Milestone & Deliverables
8. Pelan Pengujian & Penerimaan (SIT, UAT, DR/failover) — jadual
9. Pelan Cutover / Go-Live & Rollback
10. Sumber & Tanggungjawab (matriks RACI, termasuk vendor)
11. Pengurusan Risiko — jadual
12. Pengurusan Perubahan, Pemantauan & Pelaporan (KPI, kekerapan laporan)
13. Serah Terima, Dokumentasi As-Built, Latihan & Hypercare
14. Kesimpulan & Keperluan Keputusan Pengurusan
Gunakan data sebenar daripada plan dan dokumen rujukan.` : `Hasilkan DOKUMEN PERANCANGAN PROJEK LENGKAP, sedia untuk dibentang kepada pengurusan. Struktur:
# [Nama Projek] — Pelan Pelaksanaan Projek
Disediakan oleh, tarikh, versi
1. Ringkasan Eksekutif
2. Latar Belakang & Objektif
3. Skop Kerja (dalam/luar skop)
4. Struktur Pecahan Kerja (WBS) — jadual
5. Jadual Pelaksanaan / Timeplan — jadual: No | Fasa | Aktiviti | Mula | Tamat | Durasi | PIC
6. Milestone & Deliverables
7. Sumber & Tanggungjawab (matriks RACI ringkas)
8. Pengurusan Risiko — jadual
9. Pemantauan & Pelaporan (KPI, kekerapan laporan)
10. Kesimpulan & Keperluan Keputusan Pengurusan
Gunakan data sebenar daripada plan dan dokumen rujukan.`
};
/* ---- Automated umum: strim teks ---- */
/* ===== Panggilan Automated yang tahan gangguan: native (Android) + cuba semula + sambung ===== */
const AI_CB = {};
window.__ai = (id, kind, data) => { const c = AI_CB[id]; if (!c) return; if (kind === 'delta') c.delta(data); else if (kind === 'done') { delete AI_CB[id]; c.done(data); } else { delete AI_CB[id]; c.fail(data); } };
function aiAttempt({ system, messages, maxTokens, onDelta }) {
  const body = JSON.stringify({ model: S.settings.model, max_tokens: maxTokens, stream: true, system, messages });
  if (isAndroid && Android.aiStart) return new Promise((res, rej) => {
    const id = uid(); let text = '';
    AI_CB[id] = { delta: d => { text += d; onDelta(d); }, done: stop => res({ text, stop }), fail: j => { let e; try { e = JSON.parse(j); } catch (x) { e = { message: j, retry: true }; } const er = new Error(e.message); er.retry = e.retry; er.status = e.status; er.partial = text; rej(er); } };
    Android.aiStart(id, S.settings.apiKey, body);
  });
  return (async () => {
    let text = '', stop = '';
    try {
      const r = await fetch('https://api.anthropic.com/v1/messages', { method: 'POST', headers: { 'content-type': 'application/json', 'x-api-key': S.settings.apiKey, 'anthropic-version': '2023-06-01', 'anthropic-dangerous-direct-browser-access': 'true' }, body });
      if (!r.ok) { const e = await r.json().catch(() => ({})); const er = new Error(`${r.status} ${e.error?.message || r.statusText}`); er.status = r.status; er.retry = r.status === 429 || r.status === 408 || r.status >= 500; throw er; }
      const rd = r.body.getReader(), dec = new TextDecoder(); let buf = '';
      while (true) {
        const { done, value } = await rd.read(); if (done) break;
        buf += dec.decode(value, { stream: true });
        let i; while ((i = buf.indexOf('\n')) >= 0) {
          const line = buf.slice(0, i).trim(); buf = buf.slice(i + 1);
          if (!line.startsWith('data:')) continue;
          let ev; try { ev = JSON.parse(line.slice(5)); } catch (e) { continue; }
          if (ev.type === 'content_block_delta' && ev.delta?.text) { text += ev.delta.text; onDelta(ev.delta.text); }
          if (ev.type === 'message_delta' && ev.delta?.stop_reason) stop = ev.delta.stop_reason;
          if (ev.type === 'error') { const er = new Error(ev.error?.message || 'Ralat strim'); er.retry = true; throw er; }
        }
      }
      return { text, stop };
    } catch (e) { if (e.retry === undefined) { e.retry = true; e.message = 'Sambungan terputus (' + e.message + ')'; } e.partial = text; throw e; }
  })();
}
let NO_PREFILL = false;
async function claudeStream({ system, content, maxTokens = 8000, onText, onStatus }) {
  const MAX_TRY = 4, WAIT = [3000, 8000, 15000, 25000];
  let acc = '', tries = 0, conts = 0, last = 0;
  const emit = () => { if (onText && Date.now() - last > 250) { onText(acc); last = Date.now(); } };
  const status = m => { onStatus ? onStatus(m) : toast(m); };
  if (isAndroid && Android.keepAwake) Android.keepAwake(true);
  try {
    while (true) {
      const canPrefill = !NO_PREFILL && acc.trim().length > 200;
      const messages = [{ role: 'user', content }];
      if (canPrefill) messages.push({ role: 'assistant', content: acc.replace(/\s+$/, '') });
      else acc = '';
      const base = acc.replace(/\s+$/, ''); if (canPrefill) acc = base;
      try {
        const r = await aiAttempt({ system, messages, maxTokens, onDelta: d => { acc += d; emit(); } });
        if (r.stop === 'max_tokens' && conts < 2 && !NO_PREFILL) { conts++; status(`Jawapan panjang — menyambung (${conts}/2)…`); continue; }
        break;
      } catch (e) {
        // model tidak menyokong sambungan (prefill) -> mula semula tanpa prefill
        if (canPrefill && e.status === 400 && /prefill|assistant|final message|continu/i.test(e.message)) { NO_PREFILL = true; acc = ''; continue; }
        if (!e.retry || ++tries >= MAX_TRY) throw e;
        status(`${/^\d/.test(e.message) && +e.message.slice(0, 3) === 529 || /overload/i.test(e.message) ? 'Server sibuk' : 'Sambungan terputus'} — mencuba semula ${tries + 1}/${MAX_TRY}${acc.trim().length > 200 && !NO_PREFILL ? ' (sambung dari teks diterima)' : ''}…`);
        await new Promise(r => setTimeout(r, WAIT[tries - 1]));
      }
    }
  } finally { if (isAndroid && Android.keepAwake) Android.keepAwake(false); }
  onText?.(acc);
  return acc;
}
function docBlocks(docs, budget = 300000) {
  const content = [];
  docs.forEach(d => {
    if (d.kind === 'pdf') content.push({ type: 'document', source: { type: 'base64', media_type: 'application/pdf', data: d.data }, title: d.name });
    else if (d.kind === 'image') { content.push({ type: 'text', text: `Gambar rujukan: ${d.name}` }); content.push({ type: 'image', source: { type: 'base64', media_type: d.mime, data: d.data } }); }
    else { const t = d.data.slice(0, Math.max(0, budget)); budget -= t.length; content.push({ type: 'text', text: `<dokumen nama="${d.name}">\n${t}${t.length < d.data.length ? '\n[...dipotong]' : ''}\n</dokumen>` }); }
  });
  return content;
}
function parseJsonBlock(text) {
  const all = allJsonBlocks(text), wt = all.find(o => Array.isArray(o.tasks)) || all.find(o => o.title || o.summary);
  if (wt) return wt;
  const m = [...String(text).matchAll(/```json\s*([\s\S]*?)```/g)].pop();
  let j = m ? m[1] : null;
  if (!j) { const a = text.lastIndexOf('{"title"'); if (a >= 0) j = text.slice(a, text.lastIndexOf('}') + 1); }
  try { return JSON.parse(j); } catch (e) { return null; }
}
window.runAI = async kind => {
  if (busy) return;
  const p = P(); if (!p) return;
  if (!S.settings.apiKey) { openSettings(); return toast('Masukkan Automated API key dahulu'); }
  if (kind !== 'struktur' && !p.tasks.length && !(await docsOf(p.id)).length) return toast('Tambah tugasan atau dokumen dahulu');
  p.aiNote = $('#aiNote')?.value || p.aiNote || ''; save();
  const docs = await docsOf(p.id);
  const content = [];
  let textBudget = 400000;
  docs.forEach(d => {
    if (d.kind === 'pdf') content.push({ type: 'document', source: { type: 'base64', media_type: 'application/pdf', data: d.data }, title: d.name });
    else if (d.kind === 'image') { content.push({ type: 'text', text: `Gambar rujukan: ${d.name}` }); content.push({ type: 'image', source: { type: 'base64', media_type: d.mime, data: d.data } }); }
    else { const t = d.data.slice(0, Math.max(0, textBudget)); textBudget -= t.length; content.push({ type: 'text', text: `<dokumen nama="${d.name}">\n${t}${t.length < d.data.length ? '\n[...dipotong]' : ''}\n</dokumen>` }); }
  });
  content.push({ type: 'text', text: `DATA PROJEK SEMASA (JSON):\n${projectContext(p)}\n\n${p.aiNote ? 'ARAHAN TAMBAHAN PENGGUNA: ' + p.aiNote + '\n\n' : ''}TUGASAN:\n${PROMPTS[kind](p)}` });

  busy = true; p.ai = p.ai || {}; p.ai[kind] = { text: '', at: Date.now() }; save(); render();
  const setOut = (txt, live) => { const el = document.getElementById('out_' + kind); if (el) el.innerHTML = md(txt) + (live ? ' <span class="spin"></span>' : ''); };
  setTimeout(() => { if (busy) setOut('', true); document.getElementById('out_' + kind)?.scrollIntoView({ behavior: 'smooth' }); }, 60);
  let text = '', ok = false;
  try {
    text = await claudeStream({ system: SYS(p), content, maxTokens: kind === 'dokumen' ? 16000 : 10000, onText: tx => { text = tx; setOut(tx, true); } });
    p.ai[kind] = { text, at: Date.now() };
    if (kind === 'durasi') { const j = parseJsonBlock(text); if (j?.summary || j?.tasks) p.ai[kind].plan = j; else toast('Anggaran JSON tidak ditemui — rujuk teks'); }
    if (kind === 'struktur') { const plan = parsePlan(text); if (plan) p.ai[kind].plan = plan; else toast('Struktur JSON tidak ditemui — lihat teks'); }
    save(); toast('Siap: ' + AI_ACTIONS[kind].t); ok = true;
  } catch (e) {
    p.ai[kind] = { text: (text ? text + '\n\n' : '') + `**Ralat:** ${e.message}\n\nSemak API key, model dan sambungan internet.`, at: Date.now() };
    save();
  } finally { busy = false; if (view === 'ai') render(); }
  return ok;
};
/* Jana semula: padam laporan lama dan buat baru dari mula */
window.regenAI = async kind => {
  if (kind === 'tugasan') { go('tugasan'); return editTask(); }
  if (kind === 'susunatur') return openLayoutAI();
  const p = P(); if (!p || busy) return;
  if (!S.settings.apiKey) { openSettings(); return toast('Masukkan Automated API key dahulu'); }
  if (p.ai?.[kind] && !(await confirmBox({ danger: true, icon: '⟳', title: 'Jana semula?', ok: 'Padam & jana semula', msg: `Laporan "${esc(AI_ACTIONS[kind].t)}" lama dipadam dan laporan baru dijana dari mula.` }))) return;
  delete p.ai[kind]; save(); render();
  await runAI(kind);
};
window.regenAll = async () => {
  const p = P(); if (!p || busy) return;
  if (!S.settings.apiKey) { openSettings(); return toast('Masukkan Automated API key dahulu'); }
  const list = ['analisis', 'cadangan', 'dokumen'];
  if (!(await confirmBox({ danger: true, icon: '⟳', title: 'Jana semula semua?', ok: 'Padam & jana semula', msg: 'Semua laporan AI lama (Analisis, Cadangan, Dokumen planning) dipadam dan dijana semula dari mula.\n\nIni mengambil beberapa minit.' }))) return;
  list.forEach(k => delete p.ai[k]); save(); render();
  for (const [i, k] of list.entries()) {
    toast(`Menjana ${i + 1}/${list.length}: ${AI_ACTIONS[k].t}…`);
    if (!(await runAI(k))) { toast('Dihentikan — ralat pada ' + AI_ACTIONS[k].t); return; }
  }
  toast('Semua laporan AI baru siap');
};
function parsePlan(text) {
  let m = text.match(/```json\s*([\s\S]*?)```/), j = m ? m[1] : null;
  if (!j) { const a = text.indexOf('{"tasks"'); if (a >= 0) j = text.slice(a, text.lastIndexOf('}') + 1); }
  try { const o = JSON.parse(j); return Array.isArray(o.tasks) && o.tasks.length ? o.tasks : null; } catch (e) { return null; }
}
window.importPlan = () => {
  const p = P(), plan = p.ai.struktur?.plan; if (!plan) return;
  const mode = p.tasks.length ? (confirm(`Import ${plan.length} tugasan.\nOK = GANTI tugasan sedia ada\nBatal = TAMBAH di hujung`) ? 'ganti' : 'tambah') : 'ganti';
  const ok = s => /^\d{4}-\d{2}-\d{2}$/.test(s || '') ? s : '';
  const nt = plan.map(t => ({ id: uid(), title: String(t.title || 'Tugasan'), desc: String(t.desc || ''), phase: String(t.phase || ''), pic: String(t.pic || ''), start: ok(t.start), end: ok(t.end), hours: Number(t.hours) || '', progress: 0, status: 'Belum', priority: ['Tinggi', 'Sederhana', 'Rendah'].includes(t.priority) ? t.priority : 'Sederhana', deps: [] }));
  plan.forEach((t, i) => nt[i].deps = (t.depends_on || []).map(n => nt[n - 1]?.id).filter(Boolean));
  p.tasks = mode === 'ganti' ? nt : p.tasks.concat(nt);
  if (!p.start) p.start = projectSpan(p).start;
  save(); toast(`${nt.length} tugasan diimport`); go('tugasan');
};

/* ---- eksport ---- */
const safeName = s => (s || 'plan').replace(/[^\w\- ]+/g, '').trim().replace(/\s+/g, '_').slice(0, 50) || 'plan';
function saveFile(name, mime, text) {
  if (isAndroid) { const r = Android.saveText(name, mime, text); if (String(r).startsWith('ERR')) alert(r); return; }
  const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([text], { type: mime })); a.download = name; a.click();
}
function printableHtml(title, body) {
  return `<!DOCTYPE html><html><head><meta charset="utf-8"><title>${esc(title)}</title><style>
  body{font-family:Calibri,Arial,sans-serif;font-size:11pt;color:#111;margin:18mm 16mm;line-height:1.4}
  h1{font-size:18pt;color:#0B3B5C;border-bottom:2px solid #0B3B5C;padding-bottom:4px}h2{font-size:14pt;color:#0B3B5C;margin-top:18px}h3{font-size:12pt}
  table{border-collapse:collapse;width:100%;margin:8px 0;font-size:9.5pt}th,td{border:1px solid #999;padding:4px 6px;vertical-align:top}th{background:#DCE8F2}
  .ft{margin-top:24px;font-size:8.5pt;color:#666;border-top:1px solid #ccc;padding-top:4px}</style></head>
  <body>${body}<div class="ft">Dijana oleh ANUAR PLAN · ${new Date().toLocaleString('ms-MY')}</div></body></html>`;
}
window.exportOut = (k, type) => {
  const p = P(), o = p.ai[k]; if (!o) return;
  const title = `${p.name} - ${AI_ACTIONS[k].t}`, fn = safeName(p.name) + '_' + k;
  const body = md(o.text.replace(/```json[\s\S]*?```/g, ''));
  if (type === 'pdf') aiPdfOut(k, 'open');
  else if (type === 'share') aiPdfOut(k, 'share');
  else if (type === 'doc') saveFile(fn + '.doc', 'application/msword', `<html xmlns:o="urn:schemas-microsoft-com:office:office" xmlns:w="urn:schemas-microsoft-com:office:word">` + printableHtml(title, body).replace(/^<!DOCTYPE html><html>/, ''));
  else if (type === 'md') saveFile(fn + '.md', 'text/markdown', o.text);
};
window.copyOut = k => { const t = P().ai[k].text; (navigator.clipboard?.writeText(t) || Promise.reject()).then(() => toast('Disalin'), () => { const a = document.createElement('textarea'); a.value = t; document.body.appendChild(a); a.select(); document.execCommand('copy'); a.remove(); toast('Disalin'); }); };

/* ================= MARKDOWN RINGKAS ================= */
function md(src) {
  if (!src) return '';
  const inl = s => esc(s).replace(/`([^`]+)`/g, '<code>$1</code>').replace(/\*\*([^*]+)\*\*/g, '<b>$1</b>').replace(/(^|[^*])\*([^*\s][^*]*)\*/g, '$1<i>$2</i>');
  const L = src.replace(/\r/g, '').split('\n'); let h = '', i = 0;
  while (i < L.length) {
    let l = L[i];
    if (/^```/.test(l)) { let c = ''; i++; while (i < L.length && !/^```/.test(L[i])) c += L[i++] + '\n'; i++; h += `<pre class="out" style="font-size:11px;max-height:220px;overflow:auto">${esc(c)}</pre>`; continue; }
    if (/^#{1,6}\s/.test(l)) { const n = Math.min(4, l.match(/^#+/)[0].length); h += `<h${n}>${inl(l.replace(/^#+\s*/, ''))}</h${n}>`; i++; continue; }
    if (/^\s*(-{3,}|\*{3,})\s*$/.test(l)) { h += '<hr>'; i++; continue; }
    if (/^\s*\|/.test(l)) {
      const rows = []; while (i < L.length && /^\s*\|/.test(L[i])) rows.push(L[i++]);
      const cells = r => r.trim().replace(/^\||\|$/g, '').split('|').map(c => c.trim());
      let t = '<table>'; rows.forEach((r, j) => { if (/^\s*\|?\s*:?-{2,}/.test(r)) return; const tag = j === 0 ? 'th' : 'td'; t += '<tr>' + cells(r).map(c => `<${tag}>${inl(c)}</${tag}>`).join('') + '</tr>'; });
      h += t + '</table>'; continue;
    }
    if (/^\s*([-*+]|\d+[.)])\s+/.test(l)) {
      const ol = /^\s*\d/.test(l); h += ol ? '<ol>' : '<ul>';
      while (i < L.length && /^\s*([-*+]|\d+[.)])\s+/.test(L[i])) { const ind = L[i].match(/^\s*/)[0].length; h += `<li${ind >= 2 ? ' style="margin-left:14px"' : ''}>${inl(L[i].replace(/^\s*([-*+]|\d+[.)])\s+/, ''))}</li>`; i++; }
      h += ol ? '</ol>' : '</ul>'; continue;
    }
    if (!l.trim()) { i++; continue; }
    let para = []; while (i < L.length && L[i].trim() && !/^(#|\s*\||\s*([-*+]|\d+[.)])\s|```)/.test(L[i])) para.push(L[i++]);
    if (!para.length) { para.push(L[i++]); }
    h += `<p>${para.map(inl).join('<br>')}</p>`;
  }
  return h;
}

/* ================= TETAPAN ================= */
window.openSettings = function () {
  const s = S.settings;
  openModal(`<h2>Tetapan</h2>
    <label>Automated API key</label><input id="s_key" type="password" value="${esc(s.apiKey)}" placeholder="sk-ant-...">
    <div class="mut">Disimpan dalam telefon sahaja. Dapatkan di platform.claude.com.</div>
    <label>Model</label><select id="s_model">${['claude-sonnet-5-5', 'claude-opus-5-5', 'claude-haiku-5-5'].map(m => `<option ${m === s.model ? 'selected' : ''}>${m}</option>`).join('')}</select>
    <label>Hari cuti mingguan</label><div class="row wrap">${HARI.map((h, i) => `<label style="display:flex;gap:4px;margin:0;color:var(--tx)"><input type="checkbox" class="s_we" value="${i}" style="width:auto" ${s.weekend.includes(i) ? 'checked' : ''}>${h}</label>`).join('')}</div>
    <label>Jam kerja sehari</label><input id="s_hpd" type="number" min="1" max="24" value="${s.hoursPerDay}">
    <label>Cuti umum (YYYY-MM-DD, asing dengan koma)</label><textarea id="s_hol" style="min-height:60px" placeholder="2027-01-01, 2027-02-17">${esc(s.holidays)}</textarea>
    <h3>Storan Box (CSV)</h3>
    <label>Pautan kongsi Box</label><input id="s_box" value="${esc(s.boxLink)}" placeholder="https://box.fhsbatwork.com.my/s/...">
    <div class="grid2"><div><label>Kata laluan pautan (jika ada)</label><input id="s_boxp" type="password" value="${esc(s.boxPass)}"></div>
    <div><label>Folder dalam Box</label><input id="s_boxf" value="${esc(s.boxFolder)}"></div></div>
    <label style="display:flex;gap:8px;color:var(--tx)"><input type="checkbox" id="s_boxa" style="width:auto" ${s.boxAuto ? 'checked' : ''}>Simpan ke Box secara automatik setiap perubahan</label>
    <div class="mut" id="s_boxst">${esc(syncMsg())}</div>
    <div class="grid2" style="margin-top:6px"><button class="btn" onclick="saveSettings(true);syncNow(true)">⟳ Sync sekarang</button><button class="btn" onclick="saveSettings(true);boxTest()">Uji sambungan</button></div>
    <button class="btn pri full" onclick="saveSettings()">Simpan tetapan</button>
    <h3>Sandaran data</h3>
    <div class="grid2"><button class="btn" onclick="backup()">Eksport sandaran</button><button class="btn" onclick="restorePick()">Pulih sandaran</button></div>
    <div class="mut" style="margin-top:6px">Sandaran mengandungi projek & tugasan (tanpa dokumen rujukan dan API key).</div>
    <h3>Kemas kini</h3><button class="btn full" onclick="checkUpdate(true)">Semak kemas kini</button>
    <div class="mut" style="margin-top:14px;text-align:center">ANUAR PLAN ${isAndroid && Android.versionName ? 'v' + Android.versionName() : 'v1'} · KHAIRUL ANUAR JOHARI</div>`);
};
window.saveSettings = keepOpen => {
  Object.assign(S.settings, { apiKey: $('#s_key').value.trim(), model: $('#s_model').value, weekend: [...document.querySelectorAll('.s_we:checked')].map(c => +c.value), hoursPerDay: Math.max(1, +$('#s_hpd').value || 8), holidays: $('#s_hol').value.trim(),
    boxLink: $('#s_box').value.trim(), boxPass: $('#s_boxp').value, boxFolder: ($('#s_boxf').value.trim() || 'ANUAR_PLAN').replace(/^\/+|\/+$/g, ''), boxAuto: $('#s_boxa').checked });
  S.settingsAt = Date.now(); persist(); schedulePush();
  if (keepOpen !== true) { closeModal(); render(); toast('Tetapan disimpan'); }
};
window.backup = () => { const o = JSON.parse(JSON.stringify(S)); o.settings.apiKey = ''; saveFile(`ANUAR_PLAN_sandaran_${fd(today())}.json`, 'application/json', JSON.stringify(o, null, 1)); };
window.restorePick = () => {
  const inp = document.createElement('input'); inp.type = 'file';
  inp.onchange = async () => {
    try { const o = JSON.parse(await inp.files[0].text()); if (!Array.isArray(o.projects)) throw 0;
      if (!confirm(`Pulih ${o.projects.length} projek? Projek dengan ID sama akan ditimpa.`)) return;
      o.projects.forEach(np => { const i = S.projects.findIndex(x => x.id === np.id); i >= 0 ? S.projects[i] = np : S.projects.push(np); });
      S.currentId = S.currentId || o.currentId; save(); closeModal(); render(); toast('Sandaran dipulihkan');
    } catch (e) { alert('Fail sandaran tidak sah'); }
  };
  inp.click();
};

/* ================= STORAN BOX (CSV) ================= */
const boxOn = () => isAndroid && !!S.settings.boxLink;
const boxCalls = {};
window.__box = (id, ok, data) => { const c = boxCalls[id]; if (!c) return; delete boxCalls[id]; ok ? c.res(data) : c.rej(new Error(data)); };
function box(op, args) {
  return new Promise((res, rej) => {
    if (!isAndroid) return rej(new Error('Box hanya tersedia dalam app Android'));
    const id = uid(); boxCalls[id] = { res, rej };
    Android.box(id, op, JSON.stringify({ link: S.settings.boxLink, pass: S.settings.boxPass || '', ...args }));
  });
}
const bp = f => `${S.settings.boxFolder || 'ANUAR_PLAN'}/${f}`;
// CSV
const csvCell = v => { const s = v === null || v === undefined ? '' : String(v); return /[",\r\n]/.test(s) || /^\s|\s$/.test(s) ? `"${s.replace(/"/g, '""')}"` : s; };
const toCSV = (head, rows) => '\ufeff' + [head, ...rows].map(r => r.map(csvCell).join(',')).join('\r\n') + '\r\n';
function parseCSV(t) {
  t = t.replace(/^\ufeff/, ''); const rows = []; let row = [], f = '', q = false;
  for (let i = 0; i < t.length; i++) {
    const c = t[i];
    if (q) { if (c === '"') { if (t[i + 1] === '"') { f += '"'; i++; } else q = false; } else f += c; }
    else if (c === '"') q = true;
    else if (c === ',') { row.push(f); f = ''; }
    else if (c === '\n' || c === '\r') { if (c === '\r' && t[i + 1] === '\n') i++; row.push(f); f = ''; if (row.length > 1 || row[0] !== '') rows.push(row); row = []; }
    else f += c;
  }
  if (f !== '' || row.length) { row.push(f); rows.push(row); }
  const h = rows.shift() || [];
  return rows.map(r => Object.fromEntries(h.map((k, i) => [k.trim(), r[i] ?? ''])));
}
const iso = ms => ms ? new Date(+ms).toISOString() : '';
const ms = s => { const n = Date.parse(s); return isNaN(n) ? 0 : n; };

async function buildCSVs() {
  const P_ = S.projects, out = {};
  out['projek.csv'] = toCSV(['id', 'nama', 'objektif', 'keterangan', 'pemilik', 'tarikh_mula', 'tarikh_sasaran', 'dicipta', 'dikemaskini', 'arahan_ai', 'jenis', 'diduplicate_daripada_id', 'diduplicate_daripada', 'diduplicate_pada'],
    P_.map(p => [p.id, p.name, p.objective, p.desc, p.owner, p.start, p.end, iso(p.createdAt), iso(p.updatedAt || p.createdAt), p.aiNote, projType(p), p.dupFrom?.id || '', p.dupFrom?.name || '', iso(p.dupFrom?.at)]));
  const tr = [];
  P_.forEach(p => p.tasks.forEach((t, i) => tr.push([p.id, p.name, t.id, i + 1, t.phase, t.title, t.desc, t.pic, t.start, t.end, calDays(t.start, t.end), workDays(t.start, t.end), t.hours, taskHours(t), t.progress, t.status, t.priority, (t.deps || []).join(';'), (t.deps || []).map(d => p.tasks.find(x => x.id === d)?.title || '').join('; '), t.ai?.text ? JSON.stringify(t.ai) : '', t.pert ? JSON.stringify(t.pert) : '', t.aiProg ? JSON.stringify(t.aiProg) : ''])));
  out['tugasan.csv'] = toCSV(['projek_id', 'projek', 'id', 'susunan', 'fasa', 'tugasan', 'keterangan', 'pic', 'mula', 'tamat', 'hari', 'hari_kerja', 'jam_ditetapkan', 'jam', 'kemajuan', 'status', 'keutamaan', 'bergantung_id', 'bergantung_pada', 'jalan_kerja', 'pert', 'kemajuan_ai'], tr);
  const ar = [];
  P_.forEach(p => p.claude && ar.push([p.id, p.name, 'claude_projek', iso(p.claude.at), JSON.stringify(p.claude)]));
  P_.forEach(p => Object.entries(p.ai || {}).forEach(([k, o]) => o && o.text && ar.push([p.id, p.name, k, iso(o.at), o.text])));
  out['analisis_ai.csv'] = toCSV(['projek_id', 'projek', 'jenis', 'masa', 'teks'], ar);
  const dr = [];
  for (const p of P_) (await docsOf(p.id)).forEach(d => dr.push([p.id, p.name, d.id, d.name, d.ext, d.kind, d.mime || '', d.size, iso(d.addedAt), d.boxPath || '', d.taskId || '', d.updId || '']));
  out['dokumen.csv'] = toCSV(['projek_id', 'projek', 'id', 'nama', 'jenis', 'kategori', 'mime', 'saiz', 'ditambah', 'laluan_box', 'tugasan_id', 'kemaskini_id'], dr);
  const st = S.settings;
  out['tetapan.csv'] = toCSV(['kunci', 'nilai'], [['model', st.model], ['cuti_mingguan', st.weekend.join(';')], ['jam_sehari', st.hoursPerDay], ['cuti_umum', st.holidays], ['dikemaskini', iso(S.settingsAt)]]);
  out['kemaskini.csv'] = toCSV(UPD_HEAD, P_.flatMap(updRows));
  out['nota_kapasiti.csv'] = toCSV(CAPN_HEAD, P_.flatMap(capRows));
  out['dipadam.csv'] = toCSV(['projek_id', 'dipadam'], Object.entries(S.deleted || {}).map(([k, v]) => [k, iso(v)]));
  return out;
}
let pushT = null, syncing = false, syncState = { st: 'idle', at: S.lastSync || 0, err: '' };
function syncMsg() {
  if (!S.settings.boxLink) return 'Box belum ditetapkan.';
  if (!isAndroid) return 'Box hanya berfungsi dalam app Android.';
  if (syncState.st === 'busy') return 'Sedang sync dengan Box…';
  if (syncState.st === 'err') return 'Ralat Box: ' + syncState.err;
  return syncState.at ? 'Disimpan ke Box: ' + new Date(syncState.at).toLocaleString('ms-MY') : 'Belum sync.';
}
function showSync() {
  let el = $('#syncSt'); if (!el) { el = document.createElement('span'); el.id = 'syncSt'; el.style.cssText = 'font-size:11px;margin-left:6px'; $('#projName').after(el); }
  const st = !boxOn() ? '' : syncState.st === 'busy' ? '⟳ Box' : syncState.st === 'err' ? '⚠ Box' : '☁ Box';
  el.textContent = st; el.style.color = syncState.st === 'err' ? 'var(--red)' : 'var(--acc)'; el.style.display = 'block'; el.onclick = () => openSettings();
  const m = $('#s_boxst'); if (m) m.textContent = syncMsg();
}
function setSync(st, err) { syncState.st = st; if (err !== undefined) syncState.err = err; if (st === 'ok') { syncState.at = Date.now(); S.lastSync = syncState.at; persist(); } showSync(); }
function schedulePush() { if (!boxOn() || !S.settings.boxAuto) return; clearTimeout(pushT); pushT = setTimeout(() => pushAll().catch(() => {}), 3000); }
async function pushAll() {
  if (!boxOn()) return; if (syncing) { schedulePush(); return; }
  syncing = true; setSync('busy');
  try {
    const files = await buildCSVs(); for (const [n, t] of Object.entries(files)) await box('putText', { path: bp(n), text: t, mime: 'text/csv' });
    await pushProjectFolders(); setSync('ok');
  }
  catch (e) { setSync('err', e.message); throw e; } finally { syncing = false; }
}
const safeFolder = n => String(n || 'Projek').replace(/[\\/:*?"<>|#%]+/g, '_').replace(/\s+/g, ' ').trim().slice(0, 80) || 'Projek';
const projFolder = p => bp(safeFolder(p?.name || 'Projek'));
async function boxPutDoc(d, file, sub) {
  const p = S.projects.find(x => x.id === d.projectId);
  const path = `${projFolder(p)}/${sub || 'dokumen'}/${d.id}_${(d.name || 'fail').replace(/[\\/:*?"<>|#%]+/g, '_')}`;
  return await box('putB64', { path, b64: b64(await file.arrayBuffer()), mime: file.type || d.mime || 'application/octet-stream' });
}
/* Subfolder Box bagi setiap projek: ANUAR_PLAN/<Nama Projek>/ */
const strHash = s => { let h = 0; for (let i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) | 0; return String(h); };
async function projectFiles(p) {
  const a = analyse(p), sp = projectSpan(p), out = {};
  out['projek.csv'] = toCSV(['perkara', 'nilai'], [['Nama', p.name], ['Jenis', projType(p)], ['Objektif', p.objective], ['Keterangan', p.desc], ['Pemilik', p.owner], ['Tarikh mula', p.start], ['Tarikh sasaran', p.end],
    ['Jadual tugasan', `${sp.start || ''} → ${sp.end || ''}`], ['Hari kalendar', calDays(sp.start, sp.end)], ['Hari kerja', workDays(sp.start, sp.end)], ['Jumlah jam', Math.round(a.totH)],
    ['Kemajuan %', a.prog.toFixed(0)], ['SPI', a.spi.toFixed(2)], ['Skor kesihatan', a.score], ['ID projek', p.id], ['Dikemaskini', iso(p.updatedAt || p.createdAt)]]);
  out['susun_atur_tugasan.csv'] = toCSV(['no', 'fasa', 'tugasan', 'keterangan', 'pic', 'mula', 'tamat', 'hari', 'hari_kerja', 'jam', 'kemajuan', 'status', 'keutamaan', 'bergantung_pada', 'kemajuan_automatik_sebab'],
    p.tasks.map((t, i) => [i + 1, t.phase, t.title, t.desc, t.pic, t.start, t.end, calDays(t.start, t.end), workDays(t.start, t.end), taskHours(t), t.status === 'Selesai' ? 100 : (t.progress || 0), t.status, t.priority, (t.deps || []).map(d => p.tasks.find(x => x.id === d)?.title || '').join('; '), t.aiProg ? `${t.aiProg.progress}% — ${t.aiProg.reason}` : '']));
  const docs = await docsOf(p.id);
  const cl = p.claude?.project;
  if (cl) {
    out['claude_ringkasan.csv'] = toCSV(['perkara', 'nilai'], [['Ringkasan', cl.summary], ['Dalam skop', (cl.scope_in || []).join('\n')], ['Luar skop', (cl.scope_out || []).join('\n')], ['Andaian', (cl.assumptions || []).join('\n')], ['Keputusan diperlukan', (cl.decisions || []).join('\n')],
      ...(p.claude.duration ? [['Durasi (hari kerja)', p.claude.duration.workdays], ['Siap paling mungkin', p.claude.duration.end_likely], ['Optimistik', p.claude.duration.end_optimistic], ['Pesimistik', p.claude.duration.end_pessimistic], ['Laluan kritikal', (p.claude.duration.critical_path || []).join(' → ')]] : [])]);
    if (cl.risks?.length) out['risiko.csv'] = toCSV(['risiko', 'kebarangkalian', 'impak', 'mitigasi', 'pemilik'], cl.risks.map(x => [x.risk, x.prob, x.impact, x.mitigation, x.owner]));
    if (cl.milestones?.length) out['milestone.csv'] = toCSV(['milestone', 'tarikh', 'deliverable'], cl.milestones.map(x => [x.name, x.date, x.deliverable]));
  }
  out['kemaskini.csv'] = toCSV(UPD_HEAD.slice(1).filter(h => h !== 'lampiran_json'), updRows(p).map(r => r.slice(1, 14)));
  if (Object.keys(p.capNotes || {}).length) out['nota_kapasiti.csv'] = toCSV(CAPN_HEAD.slice(1), capRows(p).map(r => r.slice(1)));
  out['dokumen.csv'] = toCSV(['nama', 'jenis', 'saiz', 'tugasan', 'ditambah', 'laluan_box'], docs.map(d => [d.name, d.ext, d.size, d.taskId ? (p.tasks.find(t => t.id === d.taskId)?.title || '') : '(projek)', iso(d.addedAt), d.boxPath || '']));
  Object.entries(p.ai || {}).forEach(([k, o]) => { if (o?.text) out[`laporan_${k}.md`] = `# ${AI_ACTIONS[k]?.t || k} — ${p.name}\n_Dijana: ${new Date(o.at).toLocaleString('ms-MY')}_\n\n` + o.text.replace(/```json[\s\S]*?```/g, '').trim() + '\n'; });
  p.tasks.filter(t => t.ai?.text).forEach(t => { out[`jalan_kerja/${safeFolder(t.title)}.md`] = `# Jalan kerja — ${t.title}\n\n` + t.ai.text.replace(/```json[\s\S]*?```/g, '').trim() + '\n'; });
  return out;
}
async function pushProjectFolders() {
  S.boxHash = S.boxHash || {};
  for (const p of S.projects) {
    const folder = projFolder(p), files = await projectFiles(p);
    for (const [n, t] of Object.entries(files)) {
      const key = `${p.id}|${folder}/${n}`, h = strHash(t);
      if (S.boxHash[key] === h) continue;
      await box('putText', { path: `${folder}/${n}`, text: t, mime: n.endsWith('.csv') ? 'text/csv' : 'text/markdown' });
      S.boxHash[key] = h;
    }
  }
  persist();
}
async function getCSV(n) { try { return parseCSV(await box('getText', { path: bp(n) })); } catch (e) { return null; } }
async function pullMerge() {
  const pr = await getCSV('projek.csv'); if (!pr) return { found: false };
  const ur = await getCSV('kemaskini.csv') || [], cn = await getCSV('nota_kapasiti.csv') || [];
  const tr = await getCSV('tugasan.csv') || [], ar = await getCSV('analisis_ai.csv') || [], dr = await getCSV('dokumen.csv') || [], st = await getCSV('tetapan.csv') || [], dl = await getCSV('dipadam.csv') || [];
  S.deleted = S.deleted || {};
  dl.forEach(r => { const t = ms(r.dipadam); if (t > (S.deleted[r.projek_id] || 0)) S.deleted[r.projek_id] = t; });
  let changed = 0;
  pr.forEach(r => {
    const rUpd = ms(r.dikemaskini), del = S.deleted[r.id] || 0;
    if (del && del >= rUpd) return;
    const loc = S.projects.find(p => p.id === r.id);
    if (loc && (loc.updatedAt || loc.createdAt || 0) >= rUpd) return;
    const tasks = tr.filter(t => t.projek_id === r.id).sort((a, b) => (+a.susunan) - (+b.susunan)).map(t => ({ id: t.id, phase: t.fasa, title: t.tugasan, desc: t.keterangan, pic: t.pic, start: t.mula, end: t.tamat,
      hours: t.jam_ditetapkan === '' ? '' : Number(t.jam_ditetapkan), progress: Number(t.kemajuan) || 0, status: t.status || 'Belum', priority: t.keutamaan || 'Sederhana', deps: (t.bergantung_id || '').split(';').filter(Boolean), ...(t.jalan_kerja ? (() => { try { return { ai: JSON.parse(t.jalan_kerja) }; } catch (e) { return {}; } })() : {}), ...(t.pert ? (() => { try { return { pert: JSON.parse(t.pert) }; } catch (e) { return {}; } })() : {}), ...(t.kemajuan_ai ? (() => { try { return { aiProg: JSON.parse(t.kemajuan_ai) }; } catch (e) { return {}; } })() : {}) }));
    let claude = null; const ai = {}; ar.filter(a => a.projek_id === r.id).forEach(a => { if (a.jenis === 'claude_projek') { try { claude = JSON.parse(a.teks); } catch (e) {} return; } ai[a.jenis] = { text: a.teks, at: ms(a.masa) }; if (a.jenis === 'struktur') { const pl = parsePlan(a.teks); if (pl) ai[a.jenis].plan = pl; } if (a.jenis === 'durasi') { const j = parseJsonBlock(a.teks); if (j) ai[a.jenis].plan = j; } if (a.jenis === 'susunatur') { const j = parseJsonBlock(a.teks); if (Array.isArray(j?.tasks)) ai[a.jenis].plan = j.tasks; } });
    const np = { id: r.id, name: r.nama, objective: r.objektif, desc: r.keterangan, owner: r.pemilik, start: r.tarikh_mula, end: r.tarikh_sasaran, createdAt: ms(r.dicipta), updatedAt: rUpd, aiNote: r.arahan_ai, type: r.jenis || 'IT', dupFrom: r.diduplicate_daripada_id ? { id: r.diduplicate_daripada_id, name: r.diduplicate_daripada, at: ms(r.diduplicate_pada) } : undefined, tasks, ai };
    np.tasks.forEach(t => { const us = ur.filter(u => u.projek_id === r.id && u.tugasan_id === t.id); if (us.length) t.updates = us.map(u => ({ id: u.id, date: u.tarikh, status: u.status, progress: +u.kemajuan || 0, remark: u.remark, by: u.oleh, at: ms(u.direkod) || Date.now(), docs: (() => { try { return JSON.parse(u.lampiran_json || '[]'); } catch (e) { return []; } })() })); });
    np.capNotes = Object.fromEntries(cn.filter(x => x.projek_id === r.id).map(x => [x.minggu_bermula, { respond: x.respond, action: x.tindakan, at: ms(x.dikemaskini) }]));
    if (claude) np.claude = claude; else if (loc) delete loc.claude;
    if (loc) Object.assign(loc, np); else S.projects.push(np);
    changed++;
  });
  S.projects = S.projects.filter(p => !(S.deleted[p.id] && S.deleted[p.id] >= (p.updatedAt || p.createdAt || 0)));
  const sRow = Object.fromEntries(st.map(r => [r.kunci, r.nilai]));
  if (ms(sRow.dikemaskini) > (S.settingsAt || 0)) {
    Object.assign(S.settings, { model: sRow.model || S.settings.model, weekend: (sRow.cuti_mingguan || '').split(';').filter(x => x !== '').map(Number), hoursPerDay: +sRow.jam_sehari || 8, holidays: sRow.cuti_umum || '' });
    S.settingsAt = ms(sRow.dikemaskini);
  }
  // muat turun dokumen rujukan yang belum ada dalam telefon
  let docs = 0;
  for (const r of dr) {
    if (!r.laluan_box || !S.projects.some(p => p.id === r.projek_id)) continue;
    if ((await docsOf(r.projek_id)).some(d => d.id === r.id)) continue;
    try {
      const b = await box('getB64', { path: r.laluan_box }), bin = atob(b), u8 = new Uint8Array(bin.length);
      for (let i = 0; i < bin.length; i++) u8[i] = bin.charCodeAt(i);
      const d = await readDoc(new File([u8], r.nama, { type: r.mime || '' }), r.projek_id);
      d.id = r.id; d.boxPath = r.laluan_box; d.addedAt = ms(r.ditambah) || Date.now(); if (r.tugasan_id) d.taskId = r.tugasan_id; if (r.kemaskini_id) d.updId = r.kemaskini_id; if (r.mime && r.mime !== 'application/pdf' && d.kind === 'text') d.orig = b; await putDoc(d); docs++;
    } catch (e) { /* abaikan fail yang gagal */ }
  }
  if (!S.projects.some(p => p.id === S.currentId)) S.currentId = S.projects[0]?.id || null;
  persist();
  return { found: true, changed, docs };
}
window.syncNow = async manual => {
  if (!boxOn()) { if (manual) toast(isAndroid ? 'Tetapkan pautan Box dahulu' : 'Box hanya dalam app Android'); return; }
  if (syncing) return; syncing = true; setSync('busy');
  try {
    const r = await pullMerge(); syncing = false;
    await pushAll(); render();
    if (manual) toast(r.found ? `Sync siap · ${r.changed} projek dikemas kini dari Box${r.docs ? ', ' + r.docs + ' dokumen dimuat turun' : ''}` : 'Folder Box baru — data disimpan ke Box');
  } catch (e) { syncing = false; setSync('err', e.message); if (manual) alert('Sync Box gagal:\n' + e.message); }
};
window.boxTest = async () => {
  try { const l = await box('list', { path: '' }); toast(`Box OK · ${l.length} item dalam folder kongsi`); }
  catch (e) { alert('Sambungan Box gagal:\n' + e.message); }
};

/* ================= KEMAS KINI AUTOMATIK (GitHub Releases) ================= */
const REPO = 'anuarjohari1977/claude', TAG = 'anuarplan-build-';
const myVer = () => isAndroid && Android.versionCode ? Number(Android.versionCode()) : 0;
let upd = { rel: null, stage: 'idle', pct: 0, err: '' }, lastCheck = 0;
async function latestRelease() {
  const r = await fetch(`https://api.github.com/repos/${REPO}/releases?per_page=40`, { headers: { Accept: 'application/vnd.github+json' } });
  if (!r.ok) throw new Error('GitHub HTTP ' + r.status);
  return (await r.json()).filter(x => x.tag_name.startsWith(TAG) && !x.draft)
    .map(x => ({ n: +x.tag_name.slice(TAG.length), at: x.published_at, notes: x.body || '', url: x.assets.find(a => a.name.endsWith('.apk'))?.browser_download_url, size: x.assets.find(a => a.name.endsWith('.apk'))?.size || 0 }))
    .filter(x => x.url).sort((a, b) => b.n - a.n)[0] || null;
}
window.checkUpdate = async manual => {
  if (upd.stage === 'downloading') { showUpd(); return; }
  lastCheck = Date.now();
  try {
    const rel = await latestRelease();
    if (rel && rel.n > myVer()) { upd = { rel, stage: 'available', pct: 0, err: '' }; showUpd(); }
    else if (manual) toast(rel ? `Sudah versi terkini (build ${myVer()})` : 'Tiada release ditemui');
  } catch (e) { if (manual) toast('Semakan gagal: ' + e.message); }
};
function showUpd() {
  const r = upd.rel; if (!r) return;
  const mb = r.size ? ` · ${(r.size / 1048576).toFixed(1)} MB` : '';
  let body = '';
  if (upd.stage === 'available') body = `<button class="btn pri full" onclick="startUpd()">⬇ Muat turun & pasang</button><button class="btn full" onclick="closeModal()">Nanti</button>`;
  else if (upd.stage === 'downloading') body = `<div class="bar" style="height:12px"><div id="updBar" style="width:${upd.pct}%"></div></div><div class="mut" id="updPct" style="margin-top:6px">Memuat turun… ${upd.pct}%</div>`;
  else if (upd.stage === 'perm') body = `<div class="issue md">Benarkan <b>"Pasang apps tidak diketahui"</b> untuk ANUAR PLAN dalam tetapan yang dibuka, kemudian kembali ke sini dan tekan PASANG.</div><button class="btn pri full" onclick="Android.updInstall()">Pasang</button>`;
  else if (upd.stage === 'ready' || upd.stage === 'installing') body = `<div class="issue ok">Muat turun siap. Ikut arahan pemasang Android — data projek anda kekal.</div><button class="btn pri full" onclick="Android.updInstall()">Pasang</button>`;
  else if (upd.stage === 'error') body = `<div class="issue hi">${esc(upd.err)}</div><button class="btn pri full" onclick="startUpd()">Cuba semula</button><button class="btn full" onclick="Android.openUrl('${r.url}')">Muat turun melalui pelayar</button>`;
  openModal(`<h2>⟳ Kemas kini ANUAR PLAN</h2>
    <div class="card"><div class="row"><div class="sp"><b>Build ${r.n}</b> tersedia<div class="mut">Versi anda: build ${myVer() || '-'}${mb}${r.at ? ' · ' + new Date(r.at).toLocaleDateString('ms-MY') : ''}</div></div><span class="chip Berjalan">BARU</span></div></div>${body}`);
}
window.startUpd = () => {
  if (!isAndroid || !Android.updDownload) { window.open(upd.rel.url); return; }
  upd.stage = 'downloading'; upd.pct = 0; showUpd(); Android.updDownload(upd.rel.url, upd.rel.n);
};
window.__upd = (stage, v) => {
  if (stage === 'progress') { upd.pct = +v; const b = $('#updBar'), t = $('#updPct'); if (b) b.style.width = v + '%'; if (t) t.textContent = `Memuat turun… ${v}%`; return; }
  upd.stage = stage; if (stage === 'error') upd.err = v;
  if (!$('#modal').classList.contains('hidden') || stage !== 'installing') showUpd();
};
// semak semula bila kembali ke app (selepas beri kebenaran pasang, atau setiap 6 jam)
window.onAppResume = () => {
  if (upd.stage === 'perm') { Android.updInstall(); return; }
  if (Date.now() - lastCheck > 6 * 3600e3 && upd.stage !== 'downloading') checkUpdate(false);
};

/* ================= MULA ================= */
if (!S.currentId && S.projects.length) S.currentId = S.projects[0].id;
render();
if (isAndroid) setTimeout(() => checkUpdate(false), 2500);
if (boxOn()) setTimeout(() => syncNow(false), 800);
