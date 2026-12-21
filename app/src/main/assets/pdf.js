/* ANUAR PLAN — penjanaan PDF (jsPDF + autoTable + font DejaVu) */
'use strict';

const PDFLIB = { loaded: null, fonts: null };
function loadScript(src) { return new Promise((res, rej) => { const s = document.createElement('script'); s.src = src; s.onload = res; s.onerror = () => rej(new Error('Gagal muat ' + src)); document.head.appendChild(s); }); }
async function pdfLib() {
  if (!PDFLIB.loaded) PDFLIB.loaded = (async () => {
    if (!window.jspdf) await loadScript('jspdf.umd.min.js');
    await loadScript('jspdf.plugin.autotable.min.js');
    const f = async n => b64(await (await fetch('fonts/' + n)).arrayBuffer());
    PDFLIB.fonts = { r: await f('DejaVuSans.ttf'), b: await f('DejaVuSans-Bold.ttf') };
  })().catch(e => { PDFLIB.loaded = null; throw e; });
  await PDFLIB.loaded;
}
async function newPdf(orientation) {
  await pdfLib();
  const doc = new window.jspdf.jsPDF({ orientation, unit: 'mm', format: 'a4', compress: true });
  doc.addFileToVFS('DejaVuSans.ttf', PDFLIB.fonts.r); doc.addFont('DejaVuSans.ttf', 'DejaVu', 'normal');
  doc.addFileToVFS('DejaVuSans-Bold.ttf', PDFLIB.fonts.b); doc.addFont('DejaVuSans-Bold.ttf', 'DejaVu', 'bold');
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
    o.ensure(size * 0.9 + 6 + (level <= 3 ? 22 : 10)); o.y += level === 1 ? 2 : 3;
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
  const rows = [];
  phases(p).forEach(f => { const ts = p.tasks.filter(t => (t.phase || 'Umum') === f && t.start && t.end); if (ts.length) { rows.push({ phase: f }); ts.forEach(t => rows.push({ t })); } });
  if (rows.length) {
    o.heading('Carta Gantt', 2);
    const per = 20;
    for (let k = 0; k < rows.length; k += per) {
      const chunk = rows.slice(k, k + per), img = await svgToPng(ganttPrintSvg(p, chunk, sp, 1150));
      const wmm = o.cw, hmm = wmm * (44 + chunk.length * 24 + 6) / 1150;
      o.ensure(hmm + 2);
      doc.addImage(img, 'PNG', o.m.l, o.y, wmm, hmm); o.y += hmm + 2;
    }
    o.text('Petunjuk: biru = biasa · kuning = keutamaan tinggi · hijau = selesai · merah = lewat · ungu = kebergantungan · bahagian pekat = kemajuan · lajur kelabu = hari cuti mingguan', { size: 7.5, color: C.mut });
  }
  o.heading('Jadual Durasi Tugasan', 2);
  o.table(['No', 'Fasa', 'Tugasan', 'PIC', 'Mula', 'Tamat', 'Hari', 'H.Kerja', 'Jam', 'Kemajuan', 'Status', 'Bergantung pada'],
    p.tasks.map((t, i) => [i + 1, t.phase || '-', t.title, t.pic || '-', fmtD(t.start), fmtD(t.end), calDays(t.start, t.end), workDays(t.start, t.end), taskHours(t), (t.status === 'Selesai' ? 100 : t.progress || 0) + '%', t.status, (t.deps || []).map(d => p.tasks.findIndex(x => x.id === d) + 1).filter(n => n > 0).join(', ') || '-'])
      .concat([[{ content: 'Jumlah', colSpan: 4, styles: { fontStyle: 'bold' } }, fmtD(sp.start), fmtD(sp.end), calDays(sp.start, sp.end), workDays(sp.start, sp.end), Math.round(a.totH), a.prog.toFixed(0) + '%', '', '']]),
    { columnStyles: { 0: { cellWidth: 9 }, 2: { cellWidth: 62 }, 6: { halign: 'right' }, 7: { halign: 'right' }, 8: { halign: 'right' } } });
  // jam seminggu
  const wk = {};
  p.tasks.filter(t => t.start && t.end).forEach(t => { const wd = workDays(t.start, t.end) || 1, per = taskHours(t) / wd; for (let d = pd(t.start); d <= pd(t.end); d = addDays(d, 1)) { if (S.settings.weekend.includes(d.getDay())) continue; const k = fd(addDays(d, -((d.getDay() + 6) % 7))); wk[k] = (wk[k] || 0) + per; } });
  const cap = 5 * S.settings.hoursPerDay;
  if (Object.keys(wk).length) {
    o.heading('Masa vs Tarikh — Jam Dirancang Seminggu', 2);
    o.table(['Minggu bermula', 'Jam dirancang', `Kapasiti 1 orang (${cap} jam)`, 'Status'], Object.keys(wk).sort().map(k => [fmtD(k), Math.round(wk[k]), cap, wk[k] > cap + 0.01 ? 'Melebihi kapasiti' : 'OK']),
      { didParseCell: d => { if (d.section === 'body' && d.column.index === 3 && d.cell.raw !== 'OK') d.cell.styles.textColor = [200, 30, 30]; } });
  }
  o.heading('Analisis Automatik', 2);
  a.issues.forEach(i => o.text(i.m.replace(/<b>/g, '**').replace(/<\/b>/g, '**').replace(/<[^>]+>/g, '').replace(/&amp;/g, '&').replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&lt;/g, '<').replace(/&gt;/g, '>'), { size: 9, indent: 6, gap: 0.8, bullet: i.lv === 'hi' ? '!' : '•' }));
  if (a.crit.path.length) o.text(`**Laluan kritikal (${a.crit.len} hari):** ` + a.crit.path.map(t => t.title).join(' → '), { size: 9 });
  o.text(`Dijana: ${new Date().toLocaleString('ms-MY')}`, { size: 7.5, color: C.mut });
  o.footer(`Timeplan — ${p.name}`, p.owner);
  return doc;
}

/* ---------- PDF: hasil Claude ---------- */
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
