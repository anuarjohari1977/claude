/* AnuarDoc AI — PDF editor: pdf.js rendering + annotation layer + pdf-lib writer */
'use strict';
(function () {
  const { h, icon } = Nova;
  Nova.editors = Nova.editors || {};

  let pdfjsLib = null;
  Nova.loadPdfJs = async () => {
    if (!pdfjsLib) {
      pdfjsLib = await import(Nova.abs('lib/pdf.min.mjs'));
      pdfjsLib.GlobalWorkerOptions.workerSrc = Nova.abs('lib/pdf.worker.min.mjs');
    }
    return pdfjsLib;
  };
  Nova.openPdfJs = async (bytes) => {
    const lib = await Nova.loadPdfJs();
    return lib.getDocument({ data: bytes.slice(), cMapUrl: Nova.abs('lib/cmaps/'), cMapPacked: true, standardFontDataUrl: Nova.abs('lib/standard_fonts/'), isEvalSupported: false }).promise;
  };
  Nova.pdfText = async (doc) => {
    const out = [];
    for (let i = 1; i <= doc.numPages; i++) {
      const p = await doc.getPage(i);
      const tc = await p.getTextContent();
      let s = '', lastY = null;
      for (const it of tc.items) {
        if (lastY != null && it.transform && Math.abs(it.transform[5] - lastY) > 2) s += '\n';
        s += it.str + (it.hasEOL ? '\n' : '');
        if (it.transform) lastY = it.transform[5];
      }
      out.push(s.replace(/\n{3,}/g, '\n\n').trim());
    }
    return out;
  };
  const loadPdfLib = () => Nova.loadScript('lib/pdf-lib.min.js');

  /** Build a PDF from JPEG/PNG images (one page per image, page = image aspect, A4 width). */
  Nova.imagesToPdf = async (images) => {
    await loadPdfLib();
    const out = await PDFLib.PDFDocument.create();
    for (const im of images) {
      const bytes = im.bytes || im;
      const isPng = bytes[0] === 0x89 && bytes[1] === 0x50;
      let emb;
      try { emb = isPng ? await out.embedPng(bytes) : await out.embedJpg(bytes); }
      catch (e) { emb = await out.embedPng(await toPng(bytes)); }
      const w = 595.28, hgt = (emb.height / emb.width) * w;
      const page = out.addPage([w, hgt]);
      page.drawImage(emb, { x: 0, y: 0, width: w, height: hgt });
    }
    return out.save();
  };
  async function toPng(bytes) {
    const bmp = await createImageBitmap(new Blob([bytes]));
    const c = document.createElement('canvas'); c.width = bmp.width; c.height = bmp.height;
    c.getContext('2d').drawImage(bmp, 0, 0);
    const blob = await new Promise((r) => c.toBlob(r, 'image/png'));
    return new Uint8Array(await blob.arrayBuffer());
  }

  const COLORS = ['#111111', '#d8203a', '#1f6feb', '#0a8f4e', '#ff9f1c', '#ffffff'];
  const hexRgb = (hex) => { const n = parseInt(hex.slice(1), 16); return PDFLib.rgb(((n >> 16) & 255) / 255, ((n >> 8) & 255) / 255, (n & 255) / 255); };

  Nova.editors.pdf = {
    async mount(el, doc, shell) {
      await loadPdfLib();
      const sources = []; // {bytes, js}
      let pages = []; // {src, index, rot, w, h (unrotated pts), orig, anns:[]}
      let tool = 'hand', color = COLORS[1], sizeIdx = 1, selected = null;
      const undoStack = [];
      let textCache = null;

      async function addSource(bytes) {
        const js = await Nova.openPdfJs(bytes);
        const src = sources.length;
        sources.push({ bytes, js });
        const list = [];
        for (let i = 0; i < js.numPages; i++) {
          const p = await js.getPage(i + 1);
          const vp = p.getViewport({ scale: 1, rotation: 0 });
          list.push({ src, index: i, rot: 0, orig: p.rotate || 0, w: vp.width, h: vp.height, anns: [] });
        }
        textCache = null;
        return list;
      }

      let initial = doc.bytes;
      if (!initial && doc.init && doc.init.images) initial = await Nova.imagesToPdf(doc.init.images);
      if (!initial) initial = await (async () => { const d = await PDFLib.PDFDocument.create(); d.addPage([595.28, 841.89]); return d.save(); })();
      pages = await addSource(initial);

      /* ---------------- toolbar */
      const toolBtns = {};
      const tbtn = (id, ic, title) => (toolBtns[id] = Nova.iconBtn(ic, title, () => setTool(id), id === tool ? 'on' : ''));
      const swatches = COLORS.map((c) => h('button', { class: 'swatch' + (c === color ? ' on' : ''), style: { background: c, color: c }, title: c, onclick: (e) => { color = c; swatches.forEach((s) => s.classList.toggle('on', s === e.currentTarget)); if (selected) recolor(selected); } }));
      const sizeBtn = h('button', { class: 'ibtn', title: 'Size', style: { fontFamily: 'var(--display)', fontSize: '12px' }, onclick: () => { sizeIdx = (sizeIdx + 1) % 3; sizeBtn.textContent = ['S', 'M', 'L'][sizeIdx]; } }, 'M');
      const toolbar = h('div', { class: 'toolbar' },
        Nova.iconBtn(icon.undo, 'Undo', undo),
        h('span', { class: 'sep' }),
        tbtn('hand', icon.hand, 'Select / scroll'), tbtn('text', icon.text, 'Add text'), tbtn('pen', icon.pen, 'Draw'),
        tbtn('hl', icon.highlight, 'Highlighter'), tbtn('rect', icon.square, 'Rectangle'), tbtn('white', icon.whiteout, 'White-out (cover text, then type over)'),
        Nova.iconBtn(icon.sign, 'Signature / picture', addPicture),
        h('span', { class: 'sep' }), ...swatches, sizeBtn,
        h('span', { class: 'sep' }),
        Nova.iconBtn(icon.plus, 'Add blank page', addBlank), Nova.iconBtn(icon.image, 'Add pages from pictures', addImages), Nova.iconBtn(icon.merge, 'Merge another PDF', mergePdf));

      const pagesEl = h('div', { class: 'pdf-pages' });
      const body = h('div', { class: 'edit-body' }, pagesEl);
      el.append(toolbar, body);

      function setTool(id) {
        tool = id;
        for (const [k, b] of Object.entries(toolBtns)) b.classList.toggle('on', k === id);
        pagesEl.querySelectorAll('.ov').forEach((o) => o.classList.toggle('draw', ['pen', 'hl', 'rect', 'white'].includes(id)));
        select(null);
        if (id === 'text') Nova.toast('Tap on the page to add text');
        if (id === 'white') Nova.toast('Drag over text to cover it, then type the new text. Note: white-out hides text visually but is not secure redaction.');
      }

      const snapshot = () => JSON.stringify(pages.map((p) => ({ ...p })));
      function pushUndo() { undoStack.push(snapshot()); if (undoStack.length > 40) undoStack.shift(); shell.dirty(); }
      function undo() { const s = undoStack.pop(); if (!s) return Nova.toast('Nothing to undo'); pages = JSON.parse(s); render(); }

      /* ---------------- rendering */
      let observer = null;
      const viewSize = (p) => { const r = (p.orig + p.rot) % 360; return r % 180 === 0 ? [p.w, p.h] : [p.h, p.w]; };

      function render() {
        if (observer) observer.disconnect();
        pagesEl.innerHTML = '';
        const avail = Math.min(body.clientWidth || window.innerWidth, 920) - 24;
        observer = new IntersectionObserver((entries) => {
          for (const en of entries) if (en.isIntersecting) { observer.unobserve(en.target); drawBase(en.target); }
        }, { root: body, rootMargin: '600px 0px' });
        pages.forEach((p, i) => {
          const [vw, vh] = viewSize(p);
          const cssW = avail, cssH = (vh / vw) * avail;
          const pageEl = h('div', { class: 'pdf-page', style: { width: cssW + 'px', height: cssH + 'px' } });
          pageEl._p = p; pageEl._i = i; pageEl._scale = cssW / vw;
          const canvas = h('canvas', { class: 'base' });
          const ov = h('div', { class: 'ov' + (['pen', 'hl', 'rect', 'white'].includes(tool) ? ' draw' : '') });
          const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
          svg.setAttribute('class', 'ink'); svg.setAttribute('viewBox', `0 0 ${vw} ${vh}`); svg.setAttribute('preserveAspectRatio', 'none');
          ov.append(svg);
          pageEl.append(canvas, ov,
            h('div', { class: 'pg-tools' },
              h('button', { title: 'Move up', html: icon.left.replace('M15 18l-6-6 6-6', 'M18 15l-6-6-6 6'), onclick: () => movePage(i, -1) }),
              h('button', { title: 'Rotate', html: icon.rotate, onclick: () => rotatePage(i) }),
              h('button', { title: 'Delete page', html: icon.trash, onclick: () => deletePage(i) })),
            h('div', { class: 'pg-no' }, `${i + 1} / ${pages.length}`));
          pagesEl.append(pageEl);
          drawAnns(pageEl);
          bindOverlay(pageEl, ov);
          observer.observe(pageEl);
        });
      }

      async function drawBase(pageEl) {
        const p = pageEl._p;
        try {
          const pg = await sources[p.src].js.getPage(p.index + 1);
          const rot = (p.orig + p.rot) % 360;
          const dpr = Math.min(window.devicePixelRatio || 1, 2.5);
          const base = pg.getViewport({ scale: 1, rotation: rot });
          const vp = pg.getViewport({ scale: (pageEl._scale * dpr), rotation: rot });
          const c = pageEl.querySelector('canvas.base');
          c.width = Math.round(vp.width); c.height = Math.round(vp.height);
          await pg.render({ canvasContext: c.getContext('2d'), viewport: vp }).promise;
          void base;
        } catch (e) { console.warn('render', e); }
      }

      function drawAnns(pageEl) {
        const p = pageEl._p, s = pageEl._scale;
        const ov = pageEl.querySelector('.ov'), svg = ov.querySelector('svg');
        ov.querySelectorAll('.ann').forEach((a) => a.remove());
        svg.innerHTML = '';
        const [vw, vh] = viewSize(p);
        for (const a of p.anns) {
          if (a.t === 'ink') {
            const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
            path.setAttribute('d', inkPath(a, vw, vh));
            path.setAttribute('fill', 'none'); path.setAttribute('stroke', a.color); path.setAttribute('stroke-width', a.w);
            path.setAttribute('stroke-linecap', 'round'); path.setAttribute('stroke-linejoin', 'round');
            if (a.op < 1) path.setAttribute('stroke-opacity', a.op);
            svg.append(path);
            continue;
          }
          const d = h('div', { class: 'ann ' + a.t });
          d._a = a;
          Object.assign(d.style, { left: a.x * 100 + '%', top: a.y * 100 + '%' });
          if (a.t === 'text') {
            d.textContent = a.text;
            Object.assign(d.style, { color: a.color, fontSize: a.size * s + 'px' });
            d.addEventListener('input', () => { a.text = d.innerText; shell.dirty(); });
            d.addEventListener('blur', () => { d.contentEditable = 'false'; if (!a.text.trim()) { p.anns.splice(p.anns.indexOf(a), 1); d.remove(); } });
          } else {
            Object.assign(d.style, { width: a.w * 100 + '%', height: a.h * 100 + '%' });
            if (a.t === 'rect') Object.assign(d.style, a.fill ? { background: a.color } : { border: `${Math.max(1, a.sw * s)}px solid ${a.color}` });
            if (a.t === 'img') d.append(h('img', { src: a.dataUrl }));
          }
          ov.append(d);
        }
      }
      const inkPath = (a, vw, vh) => a.pts.map((pt, i) => (i ? 'L' : 'M') + (pt[0] * vw).toFixed(2) + ' ' + (pt[1] * vh).toFixed(2)).join(' ');

      /* ---------------- interaction */
      function select(d) {
        pagesEl.querySelectorAll('.ann.sel').forEach((x) => x.classList.remove('sel'));
        pagesEl.querySelectorAll('.ann-del,.ann-rs').forEach((x) => x.remove());
        selected = d;
        if (!d) return;
        d.classList.add('sel');
        const ov = d.parentNode;
        const del = h('button', { class: 'ann-del', html: '×', onclick: (e) => { e.stopPropagation(); pushUndo(); const pg = ov.parentNode._p; pg.anns.splice(pg.anns.indexOf(d._a), 1); d.remove(); select(null); } });
        const place = () => { del.style.left = `calc(${d.style.left} - 13px)`; del.style.top = `calc(${d.style.top} - 30px)`; };
        place(); ov.append(del);
        if (d._a.t !== 'text') {
          const rs = h('div', { class: 'ann-rs ann-del', style: { background: 'var(--cyan)', cursor: 'nwse-resize' }, html: '⤡' });
          const placeR = () => { rs.style.left = `calc(${(d._a.x + d._a.w) * 100}% - 13px)`; rs.style.top = `calc(${(d._a.y + d._a.h) * 100}% - 13px)`; };
          placeR(); ov.append(rs);
          rs.addEventListener('pointerdown', (e) => {
            e.preventDefault(); e.stopPropagation(); pushUndo();
            const r = ov.getBoundingClientRect();
            const mv = (ev) => { d._a.w = Math.max(0.02, (ev.clientX - r.left) / r.width - d._a.x); d._a.h = Math.max(0.01, (ev.clientY - r.top) / r.height - d._a.y); d.style.width = d._a.w * 100 + '%'; d.style.height = d._a.h * 100 + '%'; placeR(); };
            const up = () => { window.removeEventListener('pointermove', mv); window.removeEventListener('pointerup', up); };
            window.addEventListener('pointermove', mv); window.addEventListener('pointerup', up);
          });
        }
        d._place = place;
      }
      function recolor(d) { pushUndo(); d._a.color = color; drawAnns(d.parentNode.parentNode); }

      function bindOverlay(pageEl, ov) {
        const p = pageEl._p;
        const frac = (e) => { const r = ov.getBoundingClientRect(); return [(e.clientX - r.left) / r.width, (e.clientY - r.top) / r.height]; };
        const [vw, vh] = viewSize(p);
        ov.addEventListener('pointerdown', (e) => {
          const annEl = e.target.closest && e.target.closest('.ann');
          if (tool === 'hand') {
            if (!annEl) { select(null); return; }
            if (annEl === selected && annEl._a.t === 'text') { annEl.contentEditable = 'true'; annEl.focus(); return; }
            select(annEl);
            // drag to move
            const start = frac(e), a = annEl._a, ox = a.x, oy = a.y;
            let moved = false;
            const mv = (ev) => {
              const f = frac(ev);
              if (!moved && Math.hypot(f[0] - start[0], f[1] - start[1]) < 0.01) return;
              if (!moved) { pushUndo(); moved = true; }
              ev.preventDefault();
              a.x = ox + f[0] - start[0]; a.y = oy + f[1] - start[1];
              annEl.style.left = a.x * 100 + '%'; annEl.style.top = a.y * 100 + '%';
              annEl._place && annEl._place();
              ov.querySelectorAll('.ann-rs').forEach((x) => x.remove());
            };
            const up = () => { window.removeEventListener('pointermove', mv); window.removeEventListener('pointerup', up); if (moved) select(annEl); };
            window.addEventListener('pointermove', mv, { passive: false }); window.addEventListener('pointerup', up);
            return;
          }
          if (tool === 'text') {
            const f = frac(e);
            pushUndo();
            const a = { t: 'text', x: f[0], y: f[1] - 0.01, text: '', color, size: [10, 13, 18][sizeIdx] };
            p.anns.push(a);
            drawAnns(pageEl);
            const d = Array.from(ov.querySelectorAll('.ann.text')).find((x) => x._a === a);
            setTool('hand');
            select(d);
            d.contentEditable = 'true';
            setTimeout(() => d.focus(), 30);
            return;
          }
          if (tool === 'pen' || tool === 'hl') {
            e.preventDefault();
            ov.setPointerCapture(e.pointerId);
            pushUndo();
            const hl = tool === 'hl';
            const a = { t: 'ink', pts: [frac(e)], color: hl ? (color === '#111111' ? '#ffe600' : color) : color, w: hl ? [8, 14, 22][sizeIdx] : [1.2, 2.4, 4.5][sizeIdx], op: hl ? 0.38 : 1 };
            p.anns.push(a);
            const svg = ov.querySelector('svg');
            const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
            path.setAttribute('fill', 'none'); path.setAttribute('stroke', a.color); path.setAttribute('stroke-width', a.w);
            path.setAttribute('stroke-linecap', hl ? 'square' : 'round'); path.setAttribute('stroke-linejoin', 'round'); path.setAttribute('stroke-opacity', a.op);
            svg.append(path);
            const mv = (ev) => { a.pts.push(frac(ev)); path.setAttribute('d', inkPath(a, vw, vh)); };
            const up = () => { ov.removeEventListener('pointermove', mv); ov.removeEventListener('pointerup', up); ov.removeEventListener('pointercancel', up); if (a.pts.length < 2) a.pts.push([a.pts[0][0] + 0.002, a.pts[0][1]]); };
            ov.addEventListener('pointermove', mv); ov.addEventListener('pointerup', up); ov.addEventListener('pointercancel', up);
            return;
          }
          if (tool === 'rect' || tool === 'white') {
            e.preventDefault();
            ov.setPointerCapture(e.pointerId);
            pushUndo();
            const s0 = frac(e);
            const a = tool === 'white' ? { t: 'rect', x: s0[0], y: s0[1], w: 0, h: 0, color: '#ffffff', fill: true } : { t: 'rect', x: s0[0], y: s0[1], w: 0, h: 0, color, fill: false, sw: [1, 2, 3.5][sizeIdx] };
            p.anns.push(a);
            const d = h('div', { class: 'ann rect' }); d._a = a; ov.append(d);
            Object.assign(d.style, a.fill ? { background: '#fff', outline: '1px dashed #22e4ff' } : { border: `${Math.max(1, a.sw * pageEl._scale)}px solid ${a.color}` });
            const mv = (ev) => { const f = frac(ev); a.x = Math.min(s0[0], f[0]); a.y = Math.min(s0[1], f[1]); a.w = Math.abs(f[0] - s0[0]); a.h = Math.abs(f[1] - s0[1]); Object.assign(d.style, { left: a.x * 100 + '%', top: a.y * 100 + '%', width: a.w * 100 + '%', height: a.h * 100 + '%' }); };
            const up = () => { ov.removeEventListener('pointermove', mv); ov.removeEventListener('pointerup', up); if (a.w < 0.005 || a.h < 0.003) p.anns.splice(p.anns.indexOf(a), 1); drawAnns(pageEl); if (tool === 'white') setTool('text'); };
            ov.addEventListener('pointermove', mv); ov.addEventListener('pointerup', up);
          }
        });
      }

      function visiblePageEl() {
        const els = Array.from(pagesEl.querySelectorAll('.pdf-page'));
        const mid = body.getBoundingClientRect().top + body.clientHeight / 2;
        return els.find((x) => { const r = x.getBoundingClientRect(); return r.top <= mid && r.bottom >= mid; }) || els[0];
      }

      async function addPicture() {
        const choice = await Nova.choose('Add to page', [
          { label: 'Draw signature', sub: 'Sign with your finger', icon: icon.sign, value: 'draw' },
          { label: 'Picture / stamp', sub: 'From your gallery or files', icon: icon.image, value: 'pick' },
        ]);
        if (!choice) return;
        let dataUrl, ratio;
        if (choice === 'draw') {
          const r = await signaturePad(); if (!r) return; dataUrl = r.dataUrl; ratio = r.ratio;
        } else {
          const f = (await Nova.native.openFiles(['image/*']))[0]; if (!f) return;
          const png = await toPng(f.bytes);
          const bmp = await createImageBitmap(new Blob([png]));
          ratio = bmp.height / bmp.width;
          dataUrl = 'data:image/png;base64,' + Nova.b64.fromBytes(png);
        }
        const pe = visiblePageEl(); if (!pe) return;
        pushUndo();
        const [vw, vh] = viewSize(pe._p);
        const w = 0.35, hh = w * ratio * (vw / vh);
        pe._p.anns.push({ t: 'img', x: 0.5 - w / 2, y: 0.5 - hh / 2, w, h: hh, dataUrl });
        drawAnns(pe); setTool('hand');
        Nova.toast('Drag to position, use ⤡ to resize');
      }

      function signaturePad() {
        const c = h('canvas', { style: { width: '100%', height: '200px', background: '#fff', borderRadius: '12px', touchAction: 'none' } });
        let ctx, drawing = false, any = false;
        return Nova.modal({
          title: 'SIGN BELOW', body: h('div', null, c),
          actions: [{ label: 'Clear', value: () => { ctx.clearRect(0, 0, c.width, c.height); any = false; return 'clear'; } }, { label: 'Cancel', value: null }, { label: 'Use signature', primary: true, value: () => {
            if (!any) return null;
            const out = h('canvas'); const b = trimCanvas(c); out.width = b.w; out.height = b.h;
            out.getContext('2d').drawImage(c, b.x, b.y, b.w, b.h, 0, 0, b.w, b.h);
            return { dataUrl: out.toDataURL('image/png'), ratio: b.h / b.w };
          } }],
          onOpen: () => {
            setTimeout(() => {
              const r = c.getBoundingClientRect(); c.width = r.width * 2; c.height = r.height * 2;
              ctx = c.getContext('2d'); ctx.lineWidth = 5; ctx.lineCap = 'round'; ctx.lineJoin = 'round'; ctx.strokeStyle = '#0b2a8a';
              const pos = (e) => { const b = c.getBoundingClientRect(); return [(e.clientX - b.left) * 2, (e.clientY - b.top) * 2]; };
              c.addEventListener('pointerdown', (e) => { drawing = true; any = true; c.setPointerCapture(e.pointerId); const p = pos(e); ctx.beginPath(); ctx.moveTo(p[0], p[1]); });
              c.addEventListener('pointermove', (e) => { if (!drawing) return; const p = pos(e); ctx.lineTo(p[0], p[1]); ctx.stroke(); });
              c.addEventListener('pointerup', () => (drawing = false));
            }, 50);
          },
        }).then((v) => (v === 'clear' ? signaturePad() : v));
      }
      function trimCanvas(c) {
        const d = c.getContext('2d').getImageData(0, 0, c.width, c.height).data;
        let x0 = c.width, y0 = c.height, x1 = 0, y1 = 0;
        for (let y = 0; y < c.height; y += 2) for (let x = 0; x < c.width; x += 2) if (d[(y * c.width + x) * 4 + 3] > 10) { if (x < x0) x0 = x; if (y < y0) y0 = y; if (x > x1) x1 = x; if (y > y1) y1 = y; }
        if (x1 <= x0) return { x: 0, y: 0, w: c.width, h: c.height };
        const pad = 10; x0 = Math.max(0, x0 - pad); y0 = Math.max(0, y0 - pad);
        return { x: x0, y: y0, w: Math.min(c.width - x0, x1 - x0 + pad * 2), h: Math.min(c.height - y0, y1 - y0 + pad * 2) };
      }

      function rotatePage(i) { pushUndo(); pages[i].rot = (pages[i].rot + 90) % 360; pages[i].anns = []; render(); Nova.toast('Rotated (annotations on this page were cleared)'); }
      async function deletePage(i) {
        if (pages.length === 1) return Nova.toast('A PDF needs at least one page');
        if (!(await Nova.confirm('Delete page ' + (i + 1) + '?', 'You can undo this.', 'Delete', true))) return;
        pushUndo(); pages.splice(i, 1); render();
      }
      function movePage(i, d) { const j = i + d; if (j < 0 || j >= pages.length) return; pushUndo(); [pages[i], pages[j]] = [pages[j], pages[i]]; render(); }
      async function addBlank() {
        const d = await PDFLib.PDFDocument.create(); d.addPage([595.28, 841.89]);
        pushUndo(); pages.push(...(await addSource(await d.save()))); render();
        setTimeout(() => (body.scrollTop = body.scrollHeight), 50);
      }
      async function addImages() {
        const files = await Nova.native.openFiles(['image/*'], true);
        if (!files.length) return;
        Nova.loading('ADDING PAGES');
        try { pushUndo(); pages.push(...(await addSource(await Nova.imagesToPdf(files)))); render(); } catch (e) { Nova.error(e); }
        Nova.loading(false);
      }
      async function mergePdf() {
        const files = await Nova.native.openFiles(['application/pdf'], true);
        if (!files.length) return;
        Nova.loading('MERGING');
        try { pushUndo(); for (const f of files) pages.push(...(await addSource(f.bytes))); render(); Nova.toast('Merged ' + files.length + ' file(s)', 'ok'); } catch (e) { Nova.error(e); }
        Nova.loading(false);
      }

      /* ---------------- writer */
      async function build() {
        const out = await PDFLib.PDFDocument.create();
        const libDocs = [];
        for (const s of sources) libDocs.push(await PDFLib.PDFDocument.load(s.bytes, { ignoreEncryption: true }));
        const font = await out.embedFont(PDFLib.StandardFonts.Helvetica);
        // Render DOM-measured sizes for text rasterisation fallback
        const domText = new Map();
        pagesEl.querySelectorAll('.ann.text').forEach((d) => { const r = d.getBoundingClientRect(), pr = d.parentNode.getBoundingClientRect(); domText.set(d._a, { w: r.width / pr.width, h: r.height / pr.height }); });

        for (const p of pages) {
          const [cp] = await out.copyPages(libDocs[p.src], [p.index]);
          const page = out.addPage(cp);
          const total = ((cp.getRotation().angle || 0) + p.rot) % 360;
          page.setRotation(PDFLib.degrees(total));
          if (!p.anns.length) continue;
          const box = page.getCropBox();
          const W = box.width, H = box.height, bx = box.x, by = box.y;
          const [vw, vh] = total % 180 === 0 ? [W, H] : [H, W];
          const map = (fx, fy) => {
            switch (total) {
              case 90: return [bx + fy * W, by + fx * H];
              case 180: return [bx + W - fx * W, by + fy * H];
              case 270: return [bx + W - fy * W, by + H - fx * H];
              default: return [bx + fx * W, by + H - fy * H];
            }
          };
          const rot = PDFLib.degrees(total);
          for (const a of p.anns) {
            if (a.t === 'rect') {
              const [x, y] = map(a.x, a.y + a.h);
              if (a.fill) page.drawRectangle({ x, y, width: a.w * vw, height: a.h * vh, color: hexRgb(a.color), rotate: rot });
              else page.drawRectangle({ x, y, width: a.w * vw, height: a.h * vh, borderColor: hexRgb(a.color), borderWidth: a.sw, rotate: rot });
            } else if (a.t === 'ink') {
              const [x, y] = map(0, 0);
              const d = a.pts.map((pt, i) => (i ? 'L' : 'M') + (pt[0] * vw).toFixed(2) + ' ' + (pt[1] * vh).toFixed(2)).join(' ');
              page.drawSvgPath(d, { x, y, rotate: rot, borderColor: hexRgb(a.color), borderWidth: a.w, borderOpacity: a.op, borderLineCap: a.op < 1 ? PDFLib.LineCapStyle.Projecting : PDFLib.LineCapStyle.Round, blendMode: a.op < 1 ? PDFLib.BlendMode.Multiply : undefined });
            } else if (a.t === 'img') {
              const bytes = Nova.b64.toBytes(a.dataUrl.split(',')[1]);
              const emb = await out.embedPng(bytes);
              const [x, y] = map(a.x, a.y + a.h);
              page.drawImage(emb, { x, y, width: a.w * vw, height: a.h * vh, rotate: rot });
            } else if (a.t === 'text' && a.text.trim()) {
              const lines = a.text.split('\n');
              let encodable = true;
              try { lines.forEach((l) => font.encodeText(l)); } catch (e) { encodable = false; }
              if (encodable) {
                lines.forEach((line, li) => {
                  const fy = a.y + (a.size * (0.95 + li * 1.25)) / vh;
                  const [x, y] = map(a.x + 1 / vw, fy);
                  page.drawText(line, { x, y, size: a.size, font, color: hexRgb(a.color), rotate: rot });
                });
              } else {
                // Non-Latin scripts: rasterise text at high resolution
                const m = domText.get(a) || { w: 0.4, h: (a.size * 1.3 * lines.length) / vh };
                const pxW = Math.ceil(m.w * vw * 4), pxH = Math.ceil(m.h * vh * 4);
                const c = document.createElement('canvas'); c.width = Math.max(4, pxW); c.height = Math.max(4, pxH);
                const ctx = c.getContext('2d');
                ctx.fillStyle = a.color; ctx.font = `${a.size * 4}px Helvetica, Arial, 'Noto Sans', sans-serif`; ctx.textBaseline = 'top';
                lines.forEach((l, li) => ctx.fillText(l, 2, li * a.size * 1.25 * 4));
                const png = Nova.b64.toBytes(c.toDataURL('image/png').split(',')[1]);
                const emb = await out.embedPng(png);
                const [x, y] = map(a.x, a.y + m.h);
                page.drawImage(emb, { x, y, width: m.w * vw, height: m.h * vh, rotate: rot });
              }
            }
          }
        }
        out.setProducer('AnuarDoc AI');
        return out.save();
      }

      render();
      const onResize = Nova.debounce(render, 300);
      window.addEventListener('resize', onResize);

      async function allText() {
        if (!textCache) {
          const parts = [];
          for (const s of sources) parts.push(...(await Nova.pdfText(s.js)));
          textCache = parts;
        }
        return textCache;
      }

      async function aiToDocx(instr, progress) {
        const texts = await allText();
        const avg = texts.join('').length / Math.max(texts.length, 1);
        const sys = 'You convert PDF content into clean semantic HTML (h1-h3, p, ul, ol, li, table, thead, tbody, tr, th, td, b, i). Reconstruct headings, paragraphs, lists and tables faithfully. Output ONLY HTML body content, no fences, no commentary.';
        let html = '';
        if (avg >= 80) {
          const chunks = []; let cur = '', from = 1;
          texts.forEach((t, i) => { if (cur && cur.length + t.length > 7000) { chunks.push({ from, to: i, t: cur }); cur = ''; from = i + 1; } cur += `\n[Page ${i + 1}]\n` + t; });
          if (cur) chunks.push({ from, to: texts.length, t: cur });
          for (let i = 0; i < chunks.length; i++) {
            progress(i, chunks.length);
            const r = await Nova.ai.call({ maxTokens: 12000, system: sys, messages: [{ role: 'user', content: `Task: ${instr}\nDo not output the [Page n] markers.\n\nText from pages ${chunks[i].from}-${chunks[i].to}:\n${chunks[i].t}` }] });
            html += Nova.ai.stripFence(r) + '\n';
          }
        } else {
          // scanned PDF: send page images via Claude's PDF understanding, 4 pages at a time
          const bytes = await build();
          const src = await PDFLib.PDFDocument.load(bytes);
          const n = src.getPageCount();
          const per = 4;
          for (let i = 0; i < n; i += per) {
            progress(i / per, Math.ceil(n / per));
            const part = await PDFLib.PDFDocument.create();
            const idx = []; for (let k = i; k < Math.min(n, i + per); k++) idx.push(k);
            (await part.copyPages(src, idx)).forEach((pg) => part.addPage(pg));
            const r = await Nova.ai.call({ maxTokens: 12000, system: sys, messages: [{ role: 'user', content: [Nova.ai.pdfBlock(await part.save()), { type: 'text', text: `Task: ${instr}` }] }] });
            html += Nova.ai.stripFence(r) + '\n';
          }
        }
        progress(1, 1);
        return html;
      }

      return {
        kind: 'pdf',
        formats: [{ ext: 'pdf', label: 'PDF document (.pdf)' }],
        async export(ext) { if (ext !== 'pdf') throw new Error('Unsupported'); return build(); },
        destroy() { window.removeEventListener('resize', onResize); if (observer) observer.disconnect(); sources.forEach((s) => s.js.destroy && s.js.destroy()); },
        ai: {
          kind: 'pdf',
          name: () => shell.name(),
          async context() {
            const texts = await allText();
            const joined = texts.map((t, i) => `[Page ${i + 1}]\n${t}`).join('\n\n');
            const avg = texts.join('').length / Math.max(texts.length, 1);
            if (avg < 80 && sources[0].bytes.length < 24e6 && pages.length <= 60) return { text: '', pdf: sources[0].bytes, note: 'This PDF is scanned (no text layer); it is attached as a PDF.' };
            return { text: joined };
          },
          async transform(instr, progress, meta) {
            const html = await aiToDocx(instr + ' Then format the result as a clean document.', progress);
            const suffix = meta && meta.kind === 'translate' ? ` (${meta.lang.replace(/\s*\(.*\)/, '')})` : ' (edited)';
            setTimeout(() => { Nova.ai.close(); Nova.openNew('docx', { name: Nova.baseName(shell.name()) + suffix, html }); }, 600);
            return { message: 'PDFs are rebuilt as an editable Word document — opening it now ✓' };
          },
          actions: [
            { id: 'toword', label: '📝 PDF → Word (AI)', run: async (status) => {
              const html = await aiToDocx('Keep the original language and wording exactly; only reconstruct structure.', (i, n) => status(`Converting ${Math.min(i + 1, n)}/${n}`));
              Nova.ai.close(); Nova.openNew('docx', { name: Nova.baseName(shell.name()), html });
              return { message: 'Opened as editable Word document ✓' };
            } },
            { id: 'toexcel', label: '📊 Tables → Excel', run: async () => { await Nova.ai.convertTo('sheet'); return { message: 'Done' }; } },
            { id: 'form', label: '🖊 Help fill this form', prompt: 'This looks like a form. List every field that must be filled in, explain what to write in each (in simple terms), and point out any signatures, dates or attachments required.' },
          ],
        },
      };
    },
  };
})();
