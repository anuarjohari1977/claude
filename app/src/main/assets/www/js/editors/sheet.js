/* AnuarDoc AI — Spreadsheet editor (xlsx / xls / csv / ods) with live formulas */
'use strict';
(function () {
  const { h, icon } = Nova;
  Nova.editors = Nova.editors || {};
  const loadLibs = async () => { await Nova.loadScript('lib/xlsx.full.min.js'); await Nova.loadScript('lib/formula-parser.min.js'); };

  const colName = (c) => { let s = ''; c++; while (c > 0) { const m = (c - 1) % 26; s = String.fromCharCode(65 + m) + s; c = Math.floor((c - 1) / 26); } return s; };
  const addr = (r, c) => colName(c) + (r + 1);

  /** Shift A1 references in a formula when rows/cols are inserted (delta>0) or deleted (delta<0). */
  function shiftFormula(f, axis, at, delta) {
    return f.split('"').map((seg, i) => (i % 2 ? seg : seg.replace(/(?<![A-Za-z0-9_.!])(\$?)([A-Z]{1,3})(\$?)(\d+)(?![A-Za-z0-9_(])/g, (m, d1, col, d2, row) => {
      let r = parseInt(row, 10) - 1, c = XLSX.utils.decode_col(col);
      if (axis === 'r' && r >= at) { if (delta < 0 && r < at - delta) return '#REF!'; r += delta; }
      if (axis === 'c' && c >= at) { if (delta < 0 && c < at - delta) return '#REF!'; c += delta; }
      return d1 + colName(c) + d2 + (r + 1);
    }))).join('"');
  }

  Nova.dataToWorkbook = (data) => {
    const wb = XLSX.utils.book_new();
    const sheets = (data && data.sheets && data.sheets.length) ? data.sheets : [{ name: 'Sheet1', rows: [[]] }];
    const used = new Set();
    for (const s of sheets) {
      const ws = XLSX.utils.aoa_to_sheet(s.rows || [[]]);
      for (const k of Object.keys(ws)) {
        if (k[0] === '!') continue;
        const cell = ws[k];
        if (cell.t === 's' && typeof cell.v === 'string' && cell.v.startsWith('=') && cell.v.length > 1) { ws[k] = { t: 'n', f: cell.v.slice(1), v: 0 }; }
      }
      let name = String(s.name || 'Sheet').replace(/[\\/?*[\]:]/g, ' ').slice(0, 31) || 'Sheet';
      while (used.has(name)) name = name.slice(0, 28) + ' ' + (used.size + 1);
      used.add(name);
      XLSX.utils.book_append_sheet(wb, ws, name);
    }
    return wb;
  };

  Nova.editors.sheet = {
    async mount(el, doc, shell) {
      await loadLibs();
      let wb;
      const e = Nova.ext(doc.name);
      if (doc.init && doc.init.data) wb = Nova.dataToWorkbook(doc.init.data);
      else if (doc.bytes && (e === 'csv' || e === 'tsv')) wb = XLSX.read(Nova.text.dec(doc.bytes), { type: 'string', FS: e === 'tsv' ? '\t' : undefined, cellDates: true });
      else if (doc.bytes) wb = XLSX.read(doc.bytes, { type: 'array', cellFormula: true, cellDates: true, cellNF: true });
      else wb = Nova.dataToWorkbook(null);

      let cur = wb.SheetNames[0];
      let sel = { r: 0, c: 0, kind: 'cell' };
      let rowLimit = 400;
      const undoStack = [], redoStack = [];

      /* ---------------- formula engine */
      const parser = new formulaParser.Parser();
      let memo = new Map(), visiting = new Set();
      const ws = () => wb.Sheets[cur];
      function rawVal(sheet, r, c) {
        const cell = sheet[addr(r, c)];
        if (!cell) return null;
        if (cell.f) return evalCell(sheet, r, c);
        if (cell.t === 'd' && cell.v instanceof Date) return cell.v;
        return cell.v === undefined ? null : cell.v;
      }
      let evalSheet = null;
      parser.on('callCellValue', (cc, done) => done(rawVal(evalSheet, cc.row.index, cc.column.index)));
      parser.on('callRangeValue', (s, en, done) => {
        const out = [];
        for (let r = s.row.index; r <= en.row.index; r++) { const row = []; for (let c = s.column.index; c <= en.column.index; c++) row.push(rawVal(evalSheet, r, c)); out.push(row); }
        done(out);
      });
      function evalCell(sheet, r, c) {
        const key = cur + '!' + addr(r, c);
        if (memo.has(key)) return memo.get(key);
        if (visiting.has(key)) return '#CYCLE!';
        visiting.add(key);
        const prev = evalSheet; evalSheet = sheet;
        const res = parser.parse(sheet[addr(r, c)].f);
        evalSheet = prev;
        visiting.delete(key);
        const v = res.error ? res.error : res.result;
        memo.set(key, v);
        return v;
      }
      const recalc = () => { memo = new Map(); visiting = new Set(); };
      function display(cell, r, c) {
        if (!cell) return { text: '', cls: '' };
        if (cell.f) {
          const v = evalCell(ws(), r, c);
          if (typeof v === 'string' && v.startsWith('#')) return { text: v, cls: 'err fx' };
          return { text: fmtVal(v), cls: 'fx' + (typeof v === 'number' ? ' num' : '') };
        }
        if (cell.w != null && cell.t !== 's') return { text: cell.w, cls: cell.t === 'n' ? 'num' : '' };
        if (cell.t === 'n') return { text: fmtVal(cell.v), cls: 'num' };
        if (cell.t === 'b') return { text: cell.v ? 'TRUE' : 'FALSE', cls: '' };
        if (cell.t === 'd' || cell.v instanceof Date) return { text: fmtVal(cell.v), cls: 'num' };
        return { text: cell.v == null ? '' : String(cell.v), cls: '' };
      }
      function fmtVal(v) {
        if (v == null) return '';
        if (v instanceof Date) return isNaN(v) ? '' : v.toISOString().slice(0, 10);
        if (typeof v === 'number') return Number.isInteger(v) ? String(v) : String(+v.toFixed(8));
        if (typeof v === 'boolean') return v ? 'TRUE' : 'FALSE';
        return String(v);
      }

      /* ---------------- DOM */
      const addrEl = h('div', { class: 'addr' }, 'A1');
      const bar = h('input', { placeholder: 'Value or =formula', autocapitalize: 'off', autocomplete: 'off', spellcheck: 'false' });
      const top = h('div', { class: 'sheet-top' }, addrEl, Nova.iconBtn(icon.fx, 'Functions', pickFunction), bar, Nova.iconBtn(icon.check, 'Enter', () => commit(true)));
      const toolbar = h('div', { class: 'toolbar' },
        Nova.iconBtn(icon.undo, 'Undo', undo), Nova.iconBtn(icon.redo, 'Redo', redo), h('span', { class: 'sep' }),
        Nova.iconBtn(icon.rowPlus, 'Insert row', () => insertRow()), Nova.iconBtn(icon.colPlus, 'Insert column', () => insertCol()),
        Nova.iconBtn(icon.rowDel, 'Delete row', () => deleteRow()), Nova.iconBtn(icon.colDel, 'Delete column', () => deleteCol()),
        h('span', { class: 'sep' }),
        Nova.iconBtn(icon.sort, 'Sort by column', sortCol),
        h('button', { class: 'btn sm ghost', onclick: autoSum, title: 'AutoSum' }, 'Σ Sum'),
        Nova.iconBtn(icon.eraser, 'Clear cell', () => { pushUndo(); delete ws()[addr(sel.r, sel.c)]; changed(); }));
      const gridWrap = h('div', { class: 'grid-wrap' });
      const tabs = h('div', { class: 'tabs' });
      el.append(toolbar, top, gridWrap, tabs);

      const range = () => { const ref = ws()['!ref']; return ref ? XLSX.utils.decode_range(ref) : { s: { r: 0, c: 0 }, e: { r: 0, c: 0 } }; };
      function ensureRef(r, c) {
        const rg = range();
        rg.e.r = Math.max(rg.e.r, r); rg.e.c = Math.max(rg.e.c, c); rg.s.r = 0; rg.s.c = 0;
        ws()['!ref'] = XLSX.utils.encode_range(rg);
      }

      function renderGrid() {
        recalc();
        const rg = range();
        const nRows = Math.min(Math.max(rg.e.r + 25, 60), rowLimit);
        const nCols = Math.min(Math.max(rg.e.c + 6, 12), 702);
        const sh = ws();
        let html = '<table class="grid"><thead><tr><th class="rh corner"></th>';
        for (let c = 0; c < nCols; c++) html += `<th data-c="${c}"${sel.c === c ? ' class="hl"' : ''}>${colName(c)}</th>`;
        html += '</tr></thead><tbody>';
        for (let r = 0; r < nRows; r++) {
          html += `<tr><td class="rh${sel.r === r ? ' hl' : ''}" data-rh="${r}">${r + 1}</td>`;
          for (let c = 0; c < nCols; c++) {
            const d = display(sh[addr(r, c)], r, c);
            const isSel = (sel.kind === 'cell' && sel.r === r && sel.c === c) || (sel.kind === 'row' && sel.r === r) || (sel.kind === 'col' && sel.c === c);
            html += `<td data-r="${r}" data-c="${c}" class="${d.cls}${isSel ? ' sel' : ''}">${Nova.esc(d.text)}</td>`;
          }
          html += '</tr>';
        }
        html += '</tbody></table>';
        if (rg.e.r + 25 > rowLimit) html += `<div class="pad" style="padding:14px"><button class="btn sm" data-more="1">Show more rows (${rg.e.r + 1} total)</button></div>`;
        const st = gridWrap.scrollTop, sl = gridWrap.scrollLeft;
        gridWrap.innerHTML = html;
        gridWrap.scrollTop = st; gridWrap.scrollLeft = sl;
        renderTabs();
        syncBar();
      }
      function syncBar() {
        addrEl.textContent = sel.kind === 'row' ? 'Row ' + (sel.r + 1) : sel.kind === 'col' ? 'Col ' + colName(sel.c) : addr(sel.r, sel.c);
        const cell = ws()[addr(sel.r, sel.c)];
        bar.value = !cell ? '' : cell.f ? '=' + cell.f : cell.v instanceof Date ? fmtVal(cell.v) : cell.v == null ? '' : String(cell.v);
      }
      function renderTabs() {
        tabs.innerHTML = '';
        for (const n of wb.SheetNames) {
          const b = h('button', { class: n === cur ? 'on' : '' }, n);
          let timer;
          b.addEventListener('pointerdown', () => { timer = setTimeout(() => { timer = null; sheetMenu(n); }, 550); });
          b.addEventListener('pointerup', () => { if (timer) { clearTimeout(timer); if (n === cur) sheetMenu(n); else { cur = n; sel = { r: 0, c: 0, kind: 'cell' }; renderGrid(); } } });
          b.addEventListener('pointerleave', () => timer && clearTimeout(timer));
          tabs.append(b);
        }
        tabs.append(h('button', { onclick: addSheet, title: 'Add sheet' }, '+'));
      }

      let lastTap = 0;
      gridWrap.addEventListener('click', (ev) => {
        const t = ev.target;
        if (t.dataset.more) { rowLimit += 400; renderGrid(); return; }
        if (t.dataset.rh != null) { commit(false); sel = { r: +t.dataset.rh, c: 0, kind: 'row' }; renderGrid(); return; }
        if (t.tagName === 'TH' && t.dataset.c != null) { commit(false); sel = { r: 0, c: +t.dataset.c, kind: 'col' }; renderGrid(); return; }
        if (t.tagName !== 'TD' || t.dataset.r == null) return;
        const r = +t.dataset.r, c = +t.dataset.c;
        const same = sel.kind === 'cell' && sel.r === r && sel.c === c;
        if (!same) { commit(false); sel = { r, c, kind: 'cell' }; gridWrap.querySelectorAll('td.sel').forEach((x) => x.classList.remove('sel')); gridWrap.querySelectorAll('th.hl,td.rh.hl').forEach((x) => x.classList.remove('hl')); t.classList.add('sel'); syncBar(); }
        if (same || Date.now() - lastTap < 350) { bar.focus(); bar.setSelectionRange(bar.value.length, bar.value.length); }
        lastTap = Date.now();
      });
      bar.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); commit(true); } });

      let barDirty = false;
      bar.addEventListener('input', () => (barDirty = true));
      function parseInput(s) {
        if (s === '') return null;
        if (s.startsWith('=') && s.length > 1) return { t: 'n', f: s.slice(1).replace(/^\s+/, ''), v: 0 };
        const num = s.replace(/,/g, '');
        if (/^[-+]?(\d+\.?\d*|\.\d+)(e[-+]?\d+)?$/i.test(num)) return { t: 'n', v: parseFloat(num) };
        if (/^[-+]?(\d+\.?\d*)%$/.test(num)) return { t: 'n', v: parseFloat(num) / 100, z: '0%' };
        if (/^(true|false)$/i.test(s)) return { t: 'b', v: /^true$/i.test(s) };
        return { t: 's', v: s };
      }
      function commit(move) {
        if (barDirty && sel.kind === 'cell') {
          pushUndo();
          const cell = parseInput(bar.value);
          const k = addr(sel.r, sel.c);
          if (cell) { ws()[k] = cell; ensureRef(sel.r, sel.c); } else delete ws()[k];
          barDirty = false;
          if (move) sel.r++;
          changed();
          if (move) setTimeout(() => { bar.focus(); }, 0);
        } else if (move) { sel.r++; renderGrid(); }
      }
      function changed() { shell.dirty(); renderGrid(); }

      const cloneSheet = () => JSON.parse(JSON.stringify(ws(), (k, v) => (v instanceof Date ? { __d: v.toISOString() } : v)));
      const revive = (o) => JSON.parse(JSON.stringify(o), (k, v) => (v && v.__d ? new Date(v.__d) : v));
      function pushUndo() { undoStack.push({ sheet: cur, data: cloneSheet() }); if (undoStack.length > 60) undoStack.shift(); redoStack.length = 0; }
      function undo() { const u = undoStack.pop(); if (!u) return Nova.toast('Nothing to undo'); cur = u.sheet; redoStack.push({ sheet: cur, data: cloneSheet() }); wb.Sheets[cur] = revive(u.data); changed(); }
      function redo() { const u = redoStack.pop(); if (!u) return; cur = u.sheet; undoStack.push({ sheet: cur, data: cloneSheet() }); wb.Sheets[cur] = revive(u.data); changed(); }

      function moveCells(axis, at, delta) {
        const sh = ws(); const rg = range();
        const cells = Object.keys(sh).filter((k) => k[0] !== '!').map((k) => [XLSX.utils.decode_cell(k), sh[k]]);
        for (const k of Object.keys(sh)) if (k[0] !== '!') delete sh[k];
        for (const [p, cell] of cells) {
          let { r, c } = p;
          if (axis === 'r') { if (r >= at) { if (delta < 0 && r < at - delta) continue; r += delta; } }
          else if (c >= at) { if (delta < 0 && c < at - delta) continue; c += delta; }
          if (cell.f) cell.f = shiftFormula(cell.f, axis, at, delta);
          sh[addr(r, c)] = cell;
        }
        // also fix formulas in other sheets? (cross-sheet refs are rare on mobile; skipped)
        if (axis === 'r') rg.e.r = Math.max(0, rg.e.r + delta); else rg.e.c = Math.max(0, rg.e.c + delta);
        sh['!ref'] = XLSX.utils.encode_range(rg);
        if (sh['!merges']) delete sh['!merges'];
      }
      function insertRow() { pushUndo(); moveCells('r', sel.r + 1, 1); sel = { r: sel.r + 1, c: sel.c, kind: 'row' }; changed(); }
      function insertCol() { pushUndo(); moveCells('c', sel.c + 1, 1); sel = { r: sel.r, c: sel.c + 1, kind: 'col' }; changed(); }
      function deleteRow() { pushUndo(); moveCells('r', sel.r, -1); changed(); }
      function deleteCol() { pushUndo(); moveCells('c', sel.c, -1); changed(); }

      async function sortCol() {
        const dir = await Nova.choose('Sort by column ' + colName(sel.c), [{ label: 'A → Z / smallest first', value: 1 }, { label: 'Z → A / largest first', value: -1 }]);
        if (!dir) return;
        pushUndo();
        const sh = ws(), rg = range();
        const header = await Nova.confirm('Header row?', 'Keep row 1 as a header (not sorted)?', 'Yes, keep');
        const start = header ? 1 : 0;
        const rows = [];
        for (let r = start; r <= rg.e.r; r++) { const row = []; for (let c = 0; c <= rg.e.c; c++) row.push(sh[addr(r, c)]); rows.push(row); }
        recalc();
        const key = (row, idx) => { const cell = row[sel.c]; if (!cell) return null; return cell.f ? evalCell(sh, start + idx, sel.c) : cell.v; };
        const keyed = rows.map((row, i) => ({ row, k: key(row, i) }));
        keyed.sort((a, b) => { if (a.k == null) return 1; if (b.k == null) return -1; if (typeof a.k === 'number' && typeof b.k === 'number') return (a.k - b.k) * dir; return String(a.k).localeCompare(String(b.k), undefined, { numeric: true }) * dir; });
        keyed.forEach((x, i) => x.row.forEach((cell, c) => { const k = addr(start + i, c); if (cell) sh[k] = cell; else delete sh[k]; }));
        changed();
      }
      function autoSum() {
        const sh = ws(), rg = range();
        const c = sel.c;
        let last = -1; for (let r = 0; r <= rg.e.r; r++) if (sh[addr(r, c)]) last = r;
        if (last < 1) return Nova.toast('No numbers above to sum');
        let first = 0; while (first < last && !(sh[addr(first, c)] && sh[addr(first, c)].t === 'n')) first++;
        pushUndo();
        sh[addr(last + 1, c)] = { t: 'n', f: `SUM(${addr(first, c)}:${addr(last, c)})`, v: 0 };
        ensureRef(last + 1, c);
        sel = { r: last + 1, c, kind: 'cell' };
        changed();
      }
      async function pickFunction() {
        const f = await Nova.choose('Insert function', ['SUM', 'AVERAGE', 'COUNT', 'MIN', 'MAX', 'IF', 'ROUND', 'CONCATENATE', 'VLOOKUP', 'TODAY'].map((x) => ({ label: x, value: x })));
        if (!f) return;
        bar.value = '=' + f + (f === 'TODAY' ? '()' : '(');
        barDirty = true; bar.focus();
      }

      async function addSheet() {
        const name = await Nova.prompt('New sheet name', 'Sheet' + (wb.SheetNames.length + 1));
        if (!name) return;
        if (wb.SheetNames.includes(name)) return Nova.toast('Name already used', 'err');
        XLSX.utils.book_append_sheet(wb, XLSX.utils.aoa_to_sheet([[]]), name.slice(0, 31));
        cur = name.slice(0, 31); shell.dirty(); renderGrid();
      }
      async function sheetMenu(n) {
        const act = await Nova.choose('Sheet “' + n + '”', [{ label: 'Rename', icon: icon.edit, value: 'ren' }, { label: 'Duplicate', icon: icon.dup, value: 'dup' }, { label: 'Delete', icon: icon.trash, value: 'del', color: '#ff5470' }]);
        if (act === 'ren') {
          const nn = await Nova.prompt('Rename sheet', n);
          if (!nn || nn === n || wb.SheetNames.includes(nn)) return;
          const i = wb.SheetNames.indexOf(n); wb.SheetNames[i] = nn.slice(0, 31); wb.Sheets[nn.slice(0, 31)] = wb.Sheets[n]; delete wb.Sheets[n]; cur = nn.slice(0, 31);
        } else if (act === 'dup') {
          let nn = n.slice(0, 26) + ' (2)'; let k = 2; while (wb.SheetNames.includes(nn)) nn = n.slice(0, 26) + ` (${++k})`;
          XLSX.utils.book_append_sheet(wb, JSON.parse(JSON.stringify(wb.Sheets[n])), nn); cur = nn;
        } else if (act === 'del') {
          if (wb.SheetNames.length === 1) return Nova.toast('A workbook needs one sheet');
          if (!(await Nova.confirm('Delete sheet?', 'Delete “' + n + '” permanently?', 'Delete', true))) return;
          const i = wb.SheetNames.indexOf(n); wb.SheetNames.splice(i, 1); delete wb.Sheets[n]; cur = wb.SheetNames[0];
        } else return;
        shell.dirty(); renderGrid();
      }

      /* ---------------- export */
      function finalizeValues() {
        const keep = cur;
        for (const n of wb.SheetNames) {
          cur = n; recalc();
          const sh = wb.Sheets[n];
          for (const k of Object.keys(sh)) {
            if (k[0] === '!' || !sh[k].f) continue;
            const p = XLSX.utils.decode_cell(k);
            const v = evalCell(sh, p.r, p.c);
            delete sh[k].w;
            if (typeof v === 'number') { sh[k].t = 'n'; sh[k].v = v; }
            else if (typeof v === 'boolean') { sh[k].t = 'b'; sh[k].v = v; }
            else if (typeof v === 'string' && v.startsWith('#')) { sh[k].t = 'e'; sh[k].v = 0x0f; sh[k].w = v; }
            else { sh[k].t = 's'; sh[k].v = v == null ? '' : String(v); }
          }
        }
        cur = keep; recalc();
      }
      function sheetHtml(n) {
        const keep = cur; cur = n; recalc();
        const sh = wb.Sheets[n], rg = range();
        let html = `<h3>${Nova.esc(n)}</h3><table>`;
        for (let r = 0; r <= rg.e.r; r++) { html += '<tr>'; for (let c = 0; c <= rg.e.c; c++) { const d = display(sh[addr(r, c)], r, c); html += `<td style="${d.cls.includes('num') ? 'text-align:right' : ''}">${Nova.esc(d.text)}</td>`; } html += '</tr>'; }
        cur = keep; recalc();
        return html + '</table>';
      }
      function sheetCsv(n) { const keep = cur; cur = n; finalizeValues(); const s = XLSX.utils.sheet_to_csv(wb.Sheets[n]); cur = keep; return s; }

      renderGrid();

      return {
        kind: 'sheet',
        formats: [{ ext: 'xlsx', label: 'Excel workbook (.xlsx)' }, { ext: 'pdf', label: 'PDF', print: true }, { ext: 'csv', label: 'CSV — current sheet (.csv)' }, { ext: 'ods', label: 'OpenDocument (.ods)' }],
        async export(ext) {
          commit(false);
          finalizeValues();
          if (ext === 'csv') return Nova.text.enc('﻿' + XLSX.utils.sheet_to_csv(ws()));
          const out = XLSX.write(wb, { bookType: ext === 'ods' ? 'ods' : 'xlsx', type: 'array', compression: true });
          return new Uint8Array(out);
        },
        print() { Nova.printDoc(Nova.baseName(shell.name()), wb.SheetNames.map(sheetHtml).join('<div style="page-break-after:always"></div>'), 'body{font-family:Arial,sans-serif;font-size:9pt}table{border-collapse:collapse}td{border:1px solid #999;padding:2px 5px}h3{font-size:11pt}@page{size:A4 landscape;margin:12mm}'); },
        beforeSave() { commit(false); },
        ai: {
          kind: 'sheet',
          name: () => shell.name(),
          async context() {
            const parts = wb.SheetNames.map((n) => `### Sheet "${n}"\n` + sheetCsv(n).slice(0, 40000));
            return { text: parts.join('\n\n'), note: `Selected cell: ${addr(sel.r, sel.c)} on sheet "${cur}". Data is shown as CSV (computed values).` };
          },
          snapshot: () => ({ names: [...wb.SheetNames], sheets: JSON.parse(JSON.stringify(wb.Sheets, (k, v) => (v instanceof Date ? { __d: v.toISOString() } : v))), cur }),
          restore: (s) => { wb.SheetNames = [...s.names]; wb.Sheets = revive(s.sheets); cur = s.cur; changed(); },
          async transform(instr, progress) {
            const map = {};
            for (const n of wb.SheetNames) { const sh = wb.Sheets[n]; for (const k of Object.keys(sh)) if (k[0] !== '!' && sh[k].t === 's' && !sh[k].f && sh[k].v) map[n + '!' + k] = sh[k].v; }
            if (!Object.keys(map).length) return { message: 'No text cells to change.' };
            const res = await Nova.ai.transformMap(map, instr, progress, 'spreadsheet cell texts');
            for (const [key, v] of Object.entries(res)) { const i = key.lastIndexOf('!'); const sh = wb.Sheets[key.slice(0, i)]; const k = key.slice(i + 1); if (sh && sh[k] && typeof v === 'string') { sh[k].v = v; delete sh[k].w; delete sh[k].h; delete sh[k].r; } }
            changed();
          },
          async insert(markdown) {
            const rows = [];
            for (const line of markdown.split('\n')) {
              if (!/^\s*\|.*\|\s*$/.test(line) || /^\s*\|[\s:|-]+\|\s*$/.test(line)) continue;
              rows.push(line.trim().replace(/^\||\|$/g, '').split('|').map((c) => c.trim().replace(/\*\*/g, '')));
            }
            pushUndo();
            if (!rows.length) { ws()[addr(sel.r, sel.c)] = { t: 's', v: markdown.trim() }; ensureRef(sel.r, sel.c); }
            else rows.forEach((row, i) => row.forEach((v, j) => { const cell = parseInput(v); if (cell) { ws()[addr(sel.r + i, sel.c + j)] = cell; ensureRef(sel.r + i, sel.c + j); } }));
            changed();
          },
          actions: [
            { id: 'analyze', label: '📈 Analyse data', prompt: 'Analyse this spreadsheet: describe what it contains, compute key totals/averages, highlight trends, outliers and possible errors, and suggest useful charts or formulas. Use a short table where helpful.' },
            { id: 'formula', label: 'ƒ Formula helper', run: async () => {
              const want = await Nova.prompt('What should cell ' + addr(sel.r, sel.c) + ' calculate?', '', 'e.g. total of column C where column B is "Paid"');
              if (!want) return { message: 'Cancelled' };
              const ctx = sheetCsv(cur).split('\n').slice(0, 40).join('\n');
              const res = await Nova.ai.call({ maxTokens: 1500, system: 'You are an Excel formula expert. Return ONLY JSON {"formula":"=...","explanation":"one sentence"}. Use only common functions (SUM, SUMIF, SUMIFS, COUNTIF, AVERAGE, AVERAGEIF, IF, AND, OR, ROUND, MIN, MAX, VLOOKUP, CONCATENATE, LEFT, RIGHT, MID, LEN, TODAY, YEAR, MONTH). Use A1 references matching the data (row 1 is the first CSV line).', messages: [{ role: 'user', content: `Sheet "${cur}" (first rows as CSV):\n${ctx}\n\nTarget cell: ${addr(sel.r, sel.c)}\nRequest: ${want}` }] });
              const j = Nova.ai.extractJson(res);
              pushUndo();
              ws()[addr(sel.r, sel.c)] = { t: 'n', f: String(j.formula).replace(/^=/, ''), v: 0 };
              ensureRef(sel.r, sel.c); changed();
              return { text: `**${addr(sel.r, sel.c)}** ← \`${j.formula}\`\n\n${j.explanation || ''}` };
            } },
            { id: 'gen', label: '➕ Generate sheet', run: async (status) => {
              const want = await Nova.prompt('Describe the new sheet', '', 'e.g. monthly summary of the data by category');
              if (!want) return { message: 'Cancelled' };
              status('Building sheet');
              const ctx = wb.SheetNames.map((n) => `Sheet "${n}":\n` + sheetCsv(n).slice(0, 20000)).join('\n\n');
              const data = await Nova.ai.generate('sheet', want, { context: ctx });
              pushUndo();
              const add = Nova.dataToWorkbook(data);
              for (const n of add.SheetNames) { let nn = n; let k = 1; while (wb.SheetNames.includes(nn)) nn = n.slice(0, 27) + ' ' + (++k); XLSX.utils.book_append_sheet(wb, add.Sheets[n], nn); cur = nn; }
              changed();
              return { message: 'Added new sheet “' + cur + '” ✓' };
            } },
          ],
        },
      };
    },
  };
})();
