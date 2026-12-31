/* ANUAR PLAN — penjanaan PDF (jsPDF + autoTable + font DejaVu) */
'use strict';

const PDFLIB = { loaded: null, fonts: null };
function loadScript(src) { return new Promise((res, rej) => { const s = document.createElement('script'); s.src = src; s.onload = res; s.onerror = () => rej(new Error('Gagal muat ' + src)); document.head.appendChild(s); }); }
async function pdfLib() {
  if (!PDFLIB.loaded) PDFLIB.loaded = (async () => {
    if (!window.jspdf) await loadScript('jspdf.umd.min.js');
    await loadScript('jspdf.plugin.autotable.min.js');
    const f = async n => b64(await (await fetch('fonts/' + n)).arrayBuffer());
    PDFLIB.fonts = { r: await f('DejaVuSans.ttf'), b: await f('DejaVuSans-Bold.ttf'), i: await f('DejaVuSans-Oblique.ttf') };
  })().catch(e => { PDFLIB.loaded = null; throw e; });
  await PDFLIB.loaded;
}
async function newPdf(orientation) {
  await pdfLib();
  const doc = new window.jspdf.jsPDF({ orientation, unit: 'mm', format: 'a4', compress: true });
  doc.addFileToVFS('DejaVuSans.ttf', PDFLIB.fonts.r); doc.addFont('DejaVuSans.ttf', 'DejaVu', 'normal');
  doc.addFileToVFS('DejaVuSans-Bold.ttf', PDFLIB.fonts.b); doc.addFont('DejaVuSans-Bold.ttf', 'DejaVu', 'bold');
  doc.addFileToVFS('DejaVuSans-Oblique.ttf', PDFLIB.fonts.i); doc.addFont('DejaVuSans-Oblique.ttf', 'DejaVu', 'italic');
  doc.setFont('DejaVu', 'normal');
  return doc;
}
const C = { navy: [11, 59, 92], teal: [44, 122, 123], txt: [30, 30, 30], mut: [110, 110, 110], line: [190, 200, 210], head: [220, 232, 242] };

/* ---------- penulis teks kaya (sokong **tebal**) ---------- */
function runs(text) {
  const out = []; let b = false;
  String(text).split('**').forEach((seg, i) => { if (i) b = !b; if (seg) out.push({ t: seg.replace(/`/g, ''), b }); });
  return out;
}
function wrapRuns(doc, text, maxW, size) {
  doc.setFontSize(size);
  const words = [];
  runs(text).forEach(r => r.t.split(/(\s+)/).forEach(w => { if (w) words.push({ t: w, b: r.b }); }));
  const lines = []; let line = [], w = 0;
  const width = wd => { doc.setFont('DejaVu', wd.b ? 'bold' : 'normal'); return doc.getTextWidth(wd.t); };
  words.forEach(wd => {
    if (/^\s+$/.test(wd.t)) { if (line.length) { line.push({ t: ' ', b: wd.b }); w += width({ t: ' ', b: wd.b }); } return; }
    let ww = width(wd);
    if (w + ww > maxW && line.length) { while (line.length && line[line.length - 1].t === ' ') line.pop(); lines.push(line); line = []; w = 0; }
    while (ww > maxW) { // perkataan terlalu panjang
      let k = wd.t.length; while (k > 1 && width({ t: wd.t.slice(0, k), b: wd.b }) > maxW) k--;
      lines.push([{ t: wd.t.slice(0, k), b: wd.b }]); wd = { t: wd.t.slice(k), b: wd.b }; ww = width(wd);
    }
    line.push(wd); w += ww;
  });
  if (line.length) lines.push(line);
  return lines;
}
function drawRuns(doc, line, x, y, color) {
  doc.setTextColor(...color);
  line.forEach(r => { doc.setFont('DejaVu', r.b ? 'bold' : 'normal'); doc.text(r.t, x, y); x += doc.getTextWidth(r.t); });
}

/* ---------- penulis dokumen ---------- */
function Writer(doc, opt = {}) {
  const W = doc.internal.pageSize.getWidth(), H = doc.internal.pageSize.getHeight();
  const m = { l: 16, r: 16, t: 18, b: 18 };
  const o = { doc, W, H, m, y: m.t, cw: W - m.l - m.r };
  o.ensure = h => { if (o.y + h > H - m.b) { doc.addPage(); o.y = m.t; return true; } return false; };
  o.text = (txt, { size = 10, color = C.txt, indent = 0, gap = 1.5, lh = 1.38, bullet = null } = {}) => {
    const lines = wrapRuns(doc, txt, o.cw - indent, size), step = size * 0.3528 * lh;
    lines.forEach((ln, i) => {
      o.ensure(step);
      if (i === 0 && bullet) { doc.setFont('DejaVu', 'normal'); doc.setFontSize(size); doc.setTextColor(...color); doc.text(bullet, m.l + indent - 5, o.y + step * 0.75); }
      doc.setFontSize(size); drawRuns(doc, ln, m.l + indent, o.y + step * 0.75, color); o.y += step;
    });
    o.y += gap;
  };
  o.heading = (txt, level) => {
    const size = [0, 15, 13, 11.5, 10.5][Math.min(level, 4)], col = level <= 2 ? C.navy : C.teal;
    o.ensure(size * 0.9 + 6 + (level <= 3 ? 13 : 8)); o.y += level === 1 ? 2 : 3;
    o.text(txt.replace(/\*\*/g, ''), { size, color: col, gap: level === 1 ? 1 : 1.2 });
    if (level <= 2) { doc.setDrawColor(...(level === 1 ? C.navy : C.line)); doc.setLineWidth(level === 1 ? 0.6 : 0.25); doc.line(m.l, o.y - 0.5, W - m.r, o.y - 0.5); o.y += 2.5; }
  };
  o.table = (head, body, extra = {}) => {
    o.ensure(14);
    doc.autoTable({
      startY: o.y, head: head ? [head] : undefined, body, theme: 'grid', margin: { left: m.l, right: m.r, top: m.t, bottom: m.b },
      styles: { font: 'DejaVu', fontSize: 8, cellPadding: 1.6, textColor: C.txt, lineColor: C.line, lineWidth: 0.2, overflow: 'linebreak', valign: 'top' },
      headStyles: { font: 'DejaVu', fontStyle: 'bold', fillColor: C.head, textColor: C.navy }, alternateRowStyles: { fillColor: [247, 250, 252] }, ...extra
    });
    o.y = doc.lastAutoTable.finalY + 4;
  };
  o.hr = () => { o.ensure(4); doc.setDrawColor(...C.line); doc.setLineWidth(0.3); doc.line(m.l, o.y + 1, W - m.r, o.y + 1); o.y += 4; };
  o.footer = (title, owner) => {
    const n = doc.getNumberOfPages();
    for (let i = 1; i <= n; i++) {
      doc.setPage(i); doc.setFont('DejaVu', 'normal'); doc.setFontSize(7.5); doc.setTextColor(...C.mut);
      doc.setDrawColor(...C.line); doc.setLineWidth(0.2); doc.line(m.l, H - 11, W - m.r, H - 11);
      doc.text(`${title}`.slice(0, 110), m.l, H - 7);
      doc.text(`Disediakan oleh: ${owner || 'KHAIRUL ANUAR JOHARI'} · ANUAR PLAN · Halaman ${i}/${n}`, W - m.r, H - 7, { align: 'right' });
    }
  };
  return o;
}

/* ---------- Markdown -> PDF ---------- */
const stripMd = s => String(s).replace(/\*\*/g, '').replace(/`/g, '').trim();
function mdToPdf(o, src) {
  const L = String(src || '').replace(/\r/g, '').split('\n'); let i = 0;
  const isList = l => /^\s*([-*+]|\d+[.)])\s+/.test(l);
  while (i < L.length) {
    const l = L[i];
    if (/^```/.test(l)) { let c = []; i++; while (i < L.length && !/^```/.test(L[i])) c.push(L[i++]); i++; if (c.length) o.text(c.join('\n'), { size: 8, color: C.mut }); continue; }
    if (/^#{1,6}\s/.test(l)) { o.heading(l.replace(/^#+\s*/, ''), l.match(/^#+/)[0].length); i++; continue; }
    if (/^\s*(-{3,}|\*{3,}|_{3,})\s*$/.test(l)) { o.hr(); i++; continue; }
    if (/^\s*\|/.test(l)) {
      const rows = []; while (i < L.length && /^\s*\|/.test(L[i])) rows.push(L[i++]);
      const cells = r => r.trim().replace(/^\||\|$/g, '').split('|').map(stripMd);
      const data = rows.filter(r => !/^\s*\|?\s*:?-{2,}/.test(r)).map(cells);
      if (data.length) { const cols = Math.max(...data.map(r => r.length)); const fix = r => { while (r.length < cols) r.push(''); return r; }; o.table(fix(data[0]), data.slice(1).map(fix)); }
      continue;
    }
    if (isList(l)) {
      while (i < L.length && isList(L[i])) {
        const ind = Math.min(2, Math.floor(L[i].match(/^\s*/)[0].length / 2)), ol = L[i].match(/^\s*(\d+)[.)]\s/);
        o.text(L[i].replace(/^\s*([-*+]|\d+[.)])\s+/, ''), { size: 9.5, indent: 6 + ind * 5, gap: 0.6, bullet: ol ? ol[1] + '.' : (ind ? '◦' : '•') });
        i++;
      }
      o.y += 1.2; continue;
    }
    if (!l.trim()) { i++; continue; }
    const para = []; while (i < L.length && L[i].trim() && !/^(#{1,6}\s|\s*\||```)/.test(L[i]) && !isList(L[i])) para.push(L[i++].trim());
    if (para.length) o.text(para.join(' ').replace(/^\*([^*].*)\*$/, '$1'), { size: 9.8 }); else i++;
  }
}

/* ---------- Gantt untuk cetakan (tema cerah) ---------- */
function ganttPrintSvg(p, rows, sp, W) {
  const LBL = 300, RH = 24, HH = 44;
  const s0 = addDays(pd(sp.start), -1), e0 = addDays(pd(sp.end), 2), nd = Math.round((e0 - s0) / DAY) + 1, px = (W - LBL) / nd;
  const H = HH + rows.length * RH + 6, X = d => LBL + Math.round((pd(d) - s0) / DAY) * px;
  let g = `<svg xmlns="http://www.w3.org/2000/svg" width="${W}" height="${H}" font-family="DejaVu Sans, Roboto, Arial, sans-serif" font-size="12"><rect width="${W}" height="${H}" fill="#fff"/>`;
  for (let i = 0; i < nd; i++) {
    const d = addDays(s0, i), x = LBL + i * px;
    if (px >= 3 && S.settings.weekend.includes(d.getDay())) g += `<rect x="${x}" y="${HH}" width="${px}" height="${H - HH}" fill="#F1F4F8"/>`;
    if (d.getDate() === 1 || i === 0) g += `<line x1="${x}" y1="4" x2="${x}" y2="${H}" stroke="#9FB3C8" stroke-width="1"/><text x="${x + 3}" y="17" fill="#0B3B5C" font-weight="700">${BULAN[d.getMonth()]} ${d.getFullYear()}</text>`;
    if (px >= 16) g += `<text x="${x + px / 2}" y="37" text-anchor="middle" fill="#555" font-size="${Math.min(12, px * 0.55)}">${d.getDate()}</text><line x1="${x}" y1="${HH}" x2="${x}" y2="${H}" stroke="#E3E9F0"/>`;
    else if (d.getDay() === 1 && px * 7 >= 28) g += `<text x="${x + 2}" y="37" fill="#555" font-size="11">${d.getDate()}/${d.getMonth() + 1}</text><line x1="${x}" y1="${HH - 12}" x2="${x}" y2="${H}" stroke="#E3E9F0"/>`;
  }
  g += `<text x="8" y="37" fill="#555" font-weight="700">Tugasan</text><line x1="0" y1="${HH}" x2="${W}" y2="${HH}" stroke="#9FB3C8"/>`;
  const pos = {}, ts = fd(today());
  rows.forEach((r, i) => {
    const y = HH + i * RH;
    if (r.phase) { g += `<rect x="0" y="${y}" width="${W}" height="${RH}" fill="#E6F2F2"/><text x="8" y="${y + 16}" fill="#2C7A7B" font-weight="700">${esc(r.phase.slice(0, 40))}</text>`; return; }
    const t = r.t, x1 = X(t.start), x2 = X(t.end) + px, prog = t.status === 'Selesai' ? 100 : (t.progress || 0);
    const late = t.end < ts && t.status !== 'Selesai';
    const col = t.status === 'Selesai' ? '#38A169' : late ? '#E53E3E' : t.priority === 'Tinggi' ? '#D69E2E' : '#3182CE';
    pos[t.id] = { x1, x2, y: y + RH / 2 };
    const ttl = t.title.length > 34 ? t.title.slice(0, 33) + '…' : t.title;
    g += `<text x="14" y="${y + 16}" fill="#222">${esc(ttl)}</text><line x1="0" x2="${W}" y1="${y + RH}" y2="${y + RH}" stroke="#EEF2F6"/>`;
    g += `<rect x="${x1}" y="${y + 5}" width="${Math.max(3, x2 - x1)}" height="${RH - 10}" rx="3" fill="${col}" opacity=".3"/>`;
    g += `<rect x="${x1}" y="${y + 5}" width="${Math.max(0, (x2 - x1) * prog / 100)}" height="${RH - 10}" rx="3" fill="${col}"/>`;
    const lab = `${calDays(t.start, t.end)} hari${prog ? ' · ' + prog + '%' : ''}`;
    if (x2 - x1 > lab.length * 6.6 + 8) g += `<text x="${x1 + 5}" y="${y + 16}" fill="#0B1F33" font-size="11">${lab}</text>`;
    else g += `<text x="${x2 + 4}" y="${y + 16}" fill="#555" font-size="11">${lab}</text>`;
  });
  p.tasks.forEach(t => (t.deps || []).forEach(d => { const a = pos[d], b = pos[t.id]; if (a && b) g += `<path d="M${a.x2} ${a.y} H${a.x2 + 5} V${b.y} H${b.x1}" fill="none" stroke="#805AD5" stroke-width="1.3"/><circle cx="${b.x1}" cy="${b.y}" r="2.6" fill="#805AD5"/>`; }));
  const tx = LBL + Math.round((today() - s0) / DAY) * px + px / 2;
  if (tx > LBL && tx < W) g += `<line x1="${tx}" y1="${HH - 4}" x2="${tx}" y2="${H}" stroke="#E53E3E" stroke-width="1.6" stroke-dasharray="5 3"/><text x="${tx + 3}" y="${HH - 6}" fill="#E53E3E" font-size="11">Hari ini</text>`;
  g += `<line x1="${LBL}" y1="0" x2="${LBL}" y2="${H}" stroke="#9FB3C8"/></svg>`;
  return { svg: g, w: W, h: H };
}
function svgToPng({ svg, w, h }) {
  return new Promise((res, rej) => {
    const img = new Image();
    img.onload = () => { const c = document.createElement('canvas'); c.width = w * 2; c.height = h * 2; const x = c.getContext('2d'); x.scale(2, 2); x.drawImage(img, 0, 0); res(c.toDataURL('image/png')); };
    img.onerror = () => rej(new Error('Gagal lukis carta Gantt'));
    img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg);
  });
}

/* ---------- Gantt vektor terus dalam PDF (nama penuh & butiran) ---------- */
const hex = h => [parseInt(h.slice(1, 3), 16), parseInt(h.slice(3, 5), 16), parseInt(h.slice(5, 7), 16)];
function drawGantt(o, p, rows, sp) {
  const doc = o.doc, L = o.m.l, ts = fd(today());
  const hasSt = p.tasks.some(t => (t.updates || []).length);
  const cols = [{ k: 'no', w: 6, t: 'No' }, { k: 'task', w: hasSt ? 54 : 66, t: 'Tugasan & keterangan' }, { k: 'pic', w: hasSt ? 19 : 24, t: 'PIC' }, { k: 'date', w: hasSt ? 19 : 23, t: hasSt ? 'Mula/Tamat' : 'Mula / Tamat' }, { k: 'hk', w: hasSt ? 8 : 10, t: 'H.K' }];
  const LW = cols.reduce((a, c) => a + c.w, 0), GX = L + LW, SW = hasSt ? 58 : 0, GW = o.cw - LW - SW, SX = L + o.cw - SW;
  const s0 = addDays(pd(sp.start), -1), e0 = addDays(pd(sp.end), 1), nd = Math.round((e0 - s0) / DAY) + 1, px = GW / nd;
  const X = d => GX + Math.round((pd(d) - s0) / DAY) * px, HH = 11;
  const font = (sz, b) => { doc.setFont('DejaVu', b === 'i' ? 'italic' : b ? 'bold' : 'normal'); doc.setFontSize(sz); };
  // Lajur kanan "Status / kemas kini": SEMUA kemas kini (terbaru dahulu) — tarikh · status · % , diikuti remark
  const stLines = (t, w, max) => {
    if (!SW || max <= 0) return [];
    const seen = new Set(), us = (t.updates || []).slice().sort((a, b) => (b.date || '').localeCompare(a.date || '') || b.at - a.at)
      .filter(u => { const k = [u.date, u.status, u.progress, (u.remark || '').trim()].join('|'); if (seen.has(k)) return false; seen.add(k); return true; });
    let out = [];
    us.forEach((u, i) => {
      if (i) out.push({ gap: true });
      out.push({ h: true, s: `${fmtD(u.date)} · ${u.status || ''} · ${u.progress ?? 0}%` });
      font(6, 'i'); (u.remark || '').split(/\n+/).map(x => x.trim()).filter(Boolean).forEach(l => doc.splitTextToSize(l, w).forEach(z => out.push({ s: z })));
    });
    if (out.length > max) { out = out.slice(0, max); const l = out[max - 1]; out[max - 1] = { ...l, s: (l.s || '').replace(/.{0,2}$/, '') + '…' }; }
    return out;
  };
  const slH = (sl, u) => sl.reduce((a, l) => a + (l.gap ? 1.2 : u ? 2.1 : 2.6), 0);
  const cut = (a, n) => { if (a.length > n) { a = a.slice(0, n); a[n - 1] = a[n - 1].replace(/.{0,2}$/, '…'); } return a; };
  const num = {}; p.tasks.forEach((t, i) => num[t.id] = i + 1);
  // ukur tinggi setiap baris
  // ukur baris: mod biasa (keterangan 4 baris) -> padat (1 baris) -> sangat padat (tanpa keterangan)
  const measure = maxD => rows.map(r => {
    if (r.phase) return { ...r, h: maxD < 0 ? 5 : 6.5 };
    font(7.6, true); let tl = doc.splitTextToSize(r.t.title, cols[1].w - 2.5); if (maxD < 0 && tl.length > 2) { tl = tl.slice(0, 2); tl[1] = tl[1].replace(/.{0,2}$/, '…'); }
    font(6.4, false); let dl = maxD > 0 && r.t.desc ? doc.splitTextToSize(r.t.desc.replace(/\\n+/g, ' · '), cols[1].w - 2.5) : [];
    if (dl.length > maxD) { dl = dl.slice(0, maxD); if (dl.length) dl[dl.length - 1] = dl[dl.length - 1].replace(/.{0,2}$/, '…'); }
    const sl = stLines(r.t, SW - 2.5, maxD > 2 ? 40 : maxD > 1 ? 14 : maxD > 0 ? 6 : 3);
    font(6.8, false); let pl = doc.splitTextToSize(r.t.pic || '-', cols[2].w - 2); if (maxD < 0 && pl.length > 2) pl = pl.slice(0, 2);
    return { ...r, tl, dl, sl, pl, h: Math.max(maxD < 0 ? 7 : 9, 2.2 + tl.length * 3.1 + dl.length * 2.7 + 1.2, 2.2 + pl.length * 2.9 + 1, sl.length ? 1.6 + slH(sl) + 1 : 0) };
  });
  const fullPage = o.H - o.m.t - o.m.b - 6 - HH - 9, total = ms => ms.reduce((a, r) => a + r.h, 0);
  // mod satu halaman: tulisan kecil, tajuk maks 2 baris, tanpa keterangan
  const measureU = (st = true) => rows.map(r => {
    if (r.phase) return { ...r, h: 4.2, u: true };
    font(6, true); let tl = doc.splitTextToSize(r.t.title, cols[1].w - 2.5); if (tl.length > 2) { tl = tl.slice(0, 2); tl[1] = tl[1].replace(/.{0,2}$/, '…'); }
    font(5.6, false); let pl = doc.splitTextToSize(r.t.pic || '-', cols[2].w - 2); if (pl.length > 2) { pl = pl.slice(0, 2); pl[1] = pl[1].replace(/.{0,2}$/, '…'); }
    const sl = st ? stLines(r.t, SW - 2.5, 3) : [];
    return { ...r, tl, dl: [], sl, pl, u: true, h: Math.max(5.2, 1.4 + Math.max(tl.length, pl.length, 2) * 2.2, sl.length ? 1.2 + slH(sl, 1) + 0.6 : 0) };
  });
  let meas = measure(4);
  if (total(meas) > fullPage) { const m1 = measure(1), m0 = measure(-1), mu = measureU(), mu0 = measureU(false); meas = [m1, m0, mu, mu0].find(m => total(m) <= fullPage) || m1; }
  // tiada ruang kosong: carta bermula terus di bawah tajuk. Jika muat baki halaman dalam mod terperinci, guna itu;
  // jika tidak, carta disambung ke halaman seterusnya (dengan pengepala) dan bukan dipindah keseluruhan.
  const rem = o.H - o.m.b - 6 - o.y - HH;
  if (total(meas) > rem) { const fit = [measure(4), measure(3), measure(2)].find(m => total(m) <= rem); if (fit) meas = fit; }
  let pageRows = [], y0 = 0;
  const header = () => {
    y0 = o.y; doc.setFillColor(...C.head); doc.rect(L, y0, o.cw, HH, 'F');
    let x = L; font(7, true); doc.setTextColor(...C.navy);
    cols.forEach(c => { doc.text(c.t, x + 1.2, y0 + 7.2); x += c.w; });
    if (SW) doc.text('Status / kemas kini', SX + 1.2, y0 + 7.2);
    // bulan & hari
    for (let i = 0; i < nd; i++) {
      const d = addDays(s0, i), x1 = GX + i * px;
      if (d.getDate() === 1 || i === 0) {
        const lbl = `${BULAN[d.getMonth()]} ${d.getFullYear()}`; font(6.8, true); const lw = doc.getTextWidth(lbl) + 1.5;
        const dim = new Date(d.getFullYear(), d.getMonth() + 1, 0).getDate(), room = Math.min(dim - d.getDate() + 1, nd - i) * px;
        doc.setDrawColor(150, 170, 195); doc.setLineWidth(0.25); doc.line(x1, y0, x1, y0 + HH);
        if (room >= lw) { doc.setTextColor(...C.navy); doc.text(lbl, x1 + 0.6, y0 + 3.6); }
        else if (room >= 6) { const sh = BULAN[d.getMonth()]; if (doc.getTextWidth(sh) + 1 <= room) { doc.setTextColor(...C.navy); doc.text(sh, x1 + 0.6, y0 + 3.6); } }
      }
      if (px >= 3.3) { font(Math.min(6, px * 1.45), false); doc.setTextColor(80, 80, 80); doc.text(String(d.getDate()), x1 + px / 2, y0 + 8.6, { align: 'center' }); }
      else if (d.getDay() === 1 && x1 + 6 < GX + GW) { font(5.6, false); doc.setTextColor(80, 80, 80); doc.text(`${d.getDate()}/${d.getMonth() + 1}`, x1 + 0.4, y0 + 8.6); }
    }
    o.y = y0 + HH; pageRows = [];
  };
  const finishPage = () => {
    const yEnd = o.y;
    // garisan grid lajur kiri & sempadan
    doc.setDrawColor(...C.line); doc.setLineWidth(0.2);
    let x = L; cols.forEach(c => { doc.line(x, y0, x, yEnd); x += c.w; }); doc.line(GX, y0, GX, yEnd); if (SW) doc.line(SX, y0, SX, yEnd); doc.line(L + o.cw, y0, L + o.cw, yEnd); doc.line(L, yEnd, L + o.cw, yEnd);
    pageRows.filter(r => r.phase).forEach(r => { doc.setFillColor(230, 242, 242); doc.rect(L + 0.1, r.y + 0.1, LW - 0.2, r.h - 0.2, 'F'); font(r.u ? 6.4 : 7.4, true); doc.setTextColor(...C.teal); doc.text(`Fasa: ${r.phase}`, L + 1.5, r.y + r.h / 2 + 1.3); });
    // kebergantungan (dalam halaman sama)
    const pos = {}; pageRows.forEach(r => { if (r.t) pos[r.t.id] = r; });
    doc.setDrawColor(128, 90, 213); doc.setLineWidth(0.3);
    pageRows.forEach(r => (r.t?.deps || []).forEach(d => { const a = pos[d]; if (!a) return; const xa = a.x2, xb = r.x1, ya = a.yc, yb = r.yc; doc.line(xa, ya, xa + 1.2, ya); doc.line(xa + 1.2, ya, xa + 1.2, yb); doc.line(xa + 1.2, yb, xb, yb); doc.setFillColor(128, 90, 213); doc.circle(xb, yb, 0.55, 'F'); }));
    // bar & label dilukis selepas garisan supaya tulisan tidak dipotong
    pageRows.forEach(r => r.draw && r.draw());
    // hari ini
    const tx = GX + Math.round((today() - s0) / DAY) * px + px / 2;
    if (tx > GX && tx < SX) { doc.setDrawColor(229, 62, 62); doc.setLineWidth(0.35); doc.setLineDashPattern([1.2, 0.8], 0); doc.line(tx, y0, tx, yEnd); doc.setLineDashPattern([], 0); }
  };
  o.ensure(HH + Math.min(28, (meas[0]?.h || 7) + (meas[1]?.h || 0)) + 2); header();
  meas.forEach((r, i) => {
    if (o.y + r.h + (r.phase && meas[i + 1] ? meas[i + 1].h : 0) > o.H - o.m.b - 6) { finishPage(); doc.addPage(); o.y = o.m.t; font(8.5, true); doc.setTextColor(...C.navy); doc.text('Carta Gantt (sambungan)', L, o.y + 3.5); o.y += 6; header(); }
    const y = o.y;
    // cuti mingguan
    if (px >= 0.9) for (let i = 0; i < nd; i++) { const d = addDays(s0, i); if (S.settings.weekend.includes(d.getDay())) { doc.setFillColor(241, 244, 248); doc.rect(GX + i * px, y, px, r.h, 'F'); } }
    if (r.phase) {
      doc.setFillColor(230, 242, 242); doc.rect(L, y, o.cw, r.h, 'F'); pageRows.push({ phase: r.phase, y, h: r.h, u: r.u });
      o.y += r.h; return;
    }
    const t = r.t, prog = t.status === 'Selesai' ? 100 : (t.progress || 0), late = t.end && t.end < ts && t.status !== 'Selesai';
    const col = hex(t.status === 'Selesai' ? '#38A169' : late ? '#E53E3E' : t.priority === 'Tinggi' ? '#D69E2E' : '#3182CE');
    const F = r.u ? { n: 5.6, t: 6, p: 5.6, ty: 2.3, lh: 1.05 } : { n: 7, t: 7.6, p: 6.8, ty: 3.6, lh: 1.15 };
    let x = L, ty = y + F.ty;
    font(F.n, false); doc.setTextColor(...C.txt); doc.text(String(num[t.id]), x + 1.2, ty); x += cols[0].w;
    font(F.t, true); doc.text(r.tl, x + 1.2, ty, { lineHeightFactor: F.lh });
    font(6.4, false); doc.setTextColor(...C.mut); if (r.dl.length) doc.text(r.dl, x + 1.2, ty + r.tl.length * (r.u ? 2.2 : 3.1), { lineHeightFactor: 1.2 });
    if (r.sl?.length) { let sy = ty; r.sl.forEach(l => { if (l.gap) { sy += 1.2; return; } font(r.u ? 5 : 6, l.h ? true : 'i'); doc.setTextColor(...(l.h ? C.navy : [44, 122, 123])); doc.text(l.s, SX + 1.2, sy); sy += r.u ? 2.1 : 2.6; }); }
    x += cols[1].w; font(F.p, false); doc.setTextColor(...C.txt); doc.text(r.pl, x + 1, ty, { lineHeightFactor: r.u ? 1.1 : 1.2 });
    x += cols[2].w; doc.text([fmtD(t.start), fmtD(t.end)], x + 1, ty, { lineHeightFactor: r.u ? 1.1 : 1.25 });
    x += cols[3].w; doc.text(String(workDays(t.start, t.end)), x + cols[4].w - 1.5, ty, { align: 'right' });
    // bar
    if (t.start && t.end) { const x1 = X(t.start), x2 = X(t.end) + px, yc = y + r.h / 2; pageRows.push({ t, x1, x2, yc, draw: () => {
      const x1 = X(t.start), x2 = X(t.end) + px, yc = y + r.h / 2, bh = r.u ? 3.2 : 4;
      doc.setFillColor(...col.map(v => Math.round(v + (255 - v) * 0.68))); doc.roundedRect(x1, yc - bh / 2, Math.max(0.8, x2 - x1), bh, 0.8, 0.8, 'F');
      if (prog) { doc.setFillColor(...col); doc.roundedRect(x1, yc - bh / 2, Math.max(0.8, (x2 - x1) * prog / 100), bh, 0.8, 0.8, 'F'); }
      const lab = `${workDays(t.start, t.end)} h.k · ${prog}%${late ? ' · LEWAT' : ''}`;
      font(r.u ? 5 : 5.8, true); const lw = doc.getTextWidth(lab);
      if (x2 - x1 > lw + 3) { doc.setTextColor(20, 30, 45); doc.text(lab, x1 + 1.8, yc + 1); }
      else if (x2 + lw + 2 < SX) { doc.setTextColor(...C.mut); doc.text(lab, x2 + 1, yc + 1); }
      else { doc.setTextColor(...C.mut); doc.text(lab, x1 - 1, yc + 1, { align: 'right' }); }
    } }); }
    doc.setDrawColor(228, 234, 240); doc.setLineWidth(0.15); doc.line(L, y + r.h, L + o.cw, y + r.h);
    o.y += r.h;
  });
  finishPage(); o.y += 3;
}

/* ---------- PDF: Timeplan ---------- */
async function timeplanPdf(p) {
  const doc = await newPdf('landscape'), o = Writer(doc), a = analyse(p), sp = projectSpan(p);
  o.heading(`Timeplan Projek — ${p.name}`, 1);
  o.table(null, [
    ['Jenis projek', projType(p), 'Pemilik', p.owner || '-'],
    ['Tempoh', `${fmtD(sp.start)} → ${fmtD(sp.end)}`, 'Tarikh sasaran', fmtD(p.end)],
    ['Durasi', `${calDays(sp.start, sp.end)} hari kalendar · ${workDays(sp.start, sp.end)} hari kerja · ${Math.round(a.totH)} jam`, 'Kemajuan', `${a.prog.toFixed(0)}% sebenar / ${a.planned.toFixed(0)}% dirancang · SPI ${a.spi.toFixed(2)} · Skor ${a.score}`],
    ['Objektif', { content: p.objective || '-', colSpan: 3 }]
  ], { columnStyles: { 0: { fontStyle: 'bold', cellWidth: 32, fillColor: C.head }, 2: { fontStyle: 'bold', cellWidth: 32, fillColor: C.head } } });
  const cl = p.claude?.project, cd = p.claude?.duration;
  if (cl?.summary) o.text(`**Ringkasan (Automated):** ${cl.summary}`, { size: 9, gap: 2 });
  if (cd) o.text(`**Anggaran durasi (Automated):** ${cd.workdays ?? '-'} hari kerja · ${cd.calendar_days ?? '-'} hari kalendar · siap paling mungkin ${fmtD(cd.end_likely)} (optimistik ${fmtD(cd.end_optimistic)}, pesimistik ${fmtD(cd.end_pessimistic)})${cd.buffer_days ? ` · buffer ${cd.buffer_days} hari` : ''}${cd.critical_path?.length ? ` · laluan kritikal: ${cd.critical_path.join(' → ')}` : ''}`, { size: 9, gap: 2 });
  const rows = [];
  phases(p).forEach(f => { const ts = p.tasks.filter(t => (t.phase || 'Umum') === f && t.start && t.end); if (ts.length) { rows.push({ phase: f }); ts.forEach(t => rows.push({ t })); } });
  if (rows.length) {
    o.ensure(58); o.heading('Carta Gantt', 2);
    drawGantt(o, p, rows, sp);
    o.text('Petunjuk: biru = biasa · kuning = keutamaan tinggi · hijau = selesai · merah = lewat · ungu = kebergantungan · bahagian pekat = kemajuan · lajur kelabu = hari cuti mingguan · garis merah = hari ini', { size: 7, color: C.mut });
  }
  o.heading('Jadual Durasi Tugasan', 2);
  o.table(['No', 'Fasa', 'Tugasan', 'PIC', 'Mula', 'Tamat', 'Hari', 'H.Kerja', 'PERT', 'Jam', 'Kemajuan', 'Status', 'Bergantung pada'],
    p.tasks.map((t, i) => [i + 1, t.phase || '-', t.title, t.pic || '-', fmtD(t.start), fmtD(t.end), calDays(t.start, t.end), workDays(t.start, t.end), t.pert ? `${pertOf(t)} (${t.pert.o || '-'}/${t.pert.m || '-'}/${t.pert.p || '-'})` : '-', taskHours(t), (t.status === 'Selesai' ? 100 : t.progress || 0) + '%', t.status, (t.deps || []).map(d => p.tasks.findIndex(x => x.id === d) + 1).filter(n => n > 0).join(', ') || '-'])
      .concat([[{ content: 'Jumlah', colSpan: 4, styles: { fontStyle: 'bold' } }, fmtD(sp.start), fmtD(sp.end), calDays(sp.start, sp.end), workDays(sp.start, sp.end), '', Math.round(a.totH), a.prog.toFixed(0) + '%', '', '']]),
    { columnStyles: { 0: { cellWidth: 9 }, 2: { cellWidth: 56 }, 6: { halign: 'right' }, 7: { halign: 'right' }, 9: { halign: 'right' } } });
  if (cl?.milestones?.length) { o.heading('Milestone (Automated)', 2); o.table(['Milestone', 'Tarikh', 'Deliverable'], cl.milestones.map(m => [m.name, fmtD(m.date), m.deliverable || ''])); }
  // jam seminggu
  const wk = {};
  p.tasks.filter(t => t.start && t.end).forEach(t => { const wd = workDays(t.start, t.end) || 1, per = taskHours(t) / wd; for (let d = pd(t.start); d <= pd(t.end); d = addDays(d, 1)) { if (S.settings.weekend.includes(d.getDay())) continue; const k = fd(addDays(d, -((d.getDay() + 6) % 7))); wk[k] = (wk[k] || 0) + per; } });
  const cap = 5 * S.settings.hoursPerDay;
  if (Object.keys(wk).length) {
    o.heading('Masa vs Tarikh — Jam Dirancang Seminggu', 2);
    const CN = p.capNotes || {}, note = k => { const n = CN[k] || {}; return [n.respond ? 'Respond: ' + n.respond : '', n.action ? 'Tindakan: ' + n.action : ''].filter(Boolean).join('\n'); };
    o.table(['Minggu bermula', 'Jam dirancang', `Kapasiti 1 orang (${cap} jam)`, 'Status', 'Nota respond & tindakan'], Object.keys(wk).sort().map(k => [fmtD(k), Math.round(wk[k]), cap, wk[k] > cap + 0.01 ? 'Melebihi kapasiti' : 'OK', note(k)]),
      { columnStyles: { 0: { cellWidth: 30 }, 1: { cellWidth: 26 }, 2: { cellWidth: 38 }, 3: { cellWidth: 32 } }, didParseCell: d => { if (d.section === 'body' && d.column.index === 3 && d.cell.raw !== 'OK') d.cell.styles.textColor = [200, 30, 30]; if (d.section === 'body' && d.column.index === 4) { d.cell.styles.fontStyle = 'italic'; d.cell.styles.textColor = [44, 122, 123]; } } });
  }
  if (cl?.risks?.length) { o.heading('Daftar Risiko (Automated)', 2); o.table(['Risiko', 'Kebarangkalian', 'Impak', 'Mitigasi', 'Pemilik'], cl.risks.map(x => [x.risk, x.prob || '', x.impact || '', x.mitigation || '', x.owner || ''])); }
  if (cl?.decisions?.length) { o.heading('Keputusan Diperlukan (Automated)', 3); cl.decisions.forEach(d => o.text(d, { size: 9, indent: 6, gap: 0.6, bullet: '•' })); }
  o.heading('Analisis Automatik', 2);
  a.issues.forEach(i => o.text(i.m.replace(/<b>/g, '**').replace(/<\/b>/g, '**').replace(/<[^>]+>/g, '').replace(/&amp;/g, '&').replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&lt;/g, '<').replace(/&gt;/g, '>'), { size: 9, indent: 6, gap: 0.8, bullet: i.lv === 'hi' ? '!' : '•' }));
  if (a.crit.path.length) o.text(`**Laluan kritikal (${a.crit.len} hari):** ` + a.crit.path.map(t => t.title).join(' → '), { size: 9 });
  o.text(`Dijana: ${new Date().toLocaleString('ms-MY')}`, { size: 7.5, color: C.mut });
  o.footer(`Timeplan — ${p.name}`, p.owner);
  return doc;
}

/* ---------- PDF: hasil Automated ---------- */
async function aiPdf(p, k) {
  const doc = await newPdf('portrait'), o = Writer(doc), out = p.ai[k];
  let txt = out.text.replace(/```json[\s\S]*?```/g, '').trim();
  if (!/^#\s/.test(txt)) {
    o.heading(`${p.name}`, 1);
    o.text(`**${AI_ACTIONS[k].t}** · Jenis projek: ${projType(p)} · Disediakan oleh: ${p.owner || 'KHAIRUL ANUAR JOHARI'} · ${new Date(out.at).toLocaleDateString('ms-MY')}`, { size: 9, color: C.mut, gap: 4 });
  }
  mdToPdf(o, txt);
  o.footer(`${p.name} — ${AI_ACTIONS[k].t}`, p.owner);
  return doc;
}

/* ---------- hantar PDF: simpan + papar, atau kongsi ---------- */
async function deliverPdf(makeDoc, name, mode) {
  toast('Menjana PDF…');
  try {
    const doc = await makeDoc(), b = doc.output('datauristring').split(',')[1];
    if (isAndroid) {
      if (mode === 'share') Android.shareBase64(name, 'application/pdf', b);
      else { const r = Android.saveBase64(name, 'application/pdf', b); if (String(r).startsWith('ERR')) alert(r); else toast('Disimpan: ' + r); if (Android.openBase64) Android.openBase64(name, 'application/pdf', b); }
    } else doc.save(name);
    return b;
  } catch (e) { alert('Gagal jana PDF: ' + e.message); }
}
window.timeplanPdfOut = mode => { const p = P(); if (p) deliverPdf(() => timeplanPdf(p), safeName(p.name) + '_timeplan.pdf', mode); };
window.aiPdfOut = (k, mode) => { const p = P(); if (p && p.ai[k]) deliverPdf(() => aiPdf(p, k), `${safeName(p.name)}_${k}.pdf`, mode); };
