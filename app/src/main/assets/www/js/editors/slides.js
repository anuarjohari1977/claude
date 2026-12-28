/* AnuarDoc AI — Slides editor: editable deck model ⇄ PowerPoint (.pptx) */
'use strict';
(function () {
  const { h, icon } = Nova;
  Nova.editors = Nova.editors || {};

  const THEMES = {
    nova: { name: 'Nova Neon', bg: '0B1026', title: '22E4FF', text: 'E8ECFF', accent: '8B5CFF', grad: 'linear-gradient(135deg,#0b1026,#1a0f45)' },
    aurora: { name: 'Aurora', bg: '120A3A', title: 'FFFFFF', text: 'D9D2FF', accent: 'FF3DF2', grad: 'linear-gradient(135deg,#120a3a,#3a0c55 70%,#0b2a5c)' },
    corporate: { name: 'Corporate', bg: 'FFFFFF', title: '0B3D91', text: '1F2937', accent: '0EA5E9' },
    minimal: { name: 'Minimal', bg: 'F8FAFC', title: '111827', text: '374151', accent: 'F43F5E' },
    malaysia: { name: 'Jalur Gemilang', bg: 'FFFFFF', title: '010066', text: '1F2937', accent: 'CC0001', accent2: 'FFCC00' },
  };
  const LAYOUTS = { title: 'Title', section: 'Section header', content: 'Title + bullets', two: 'Two columns', image: 'Picture + bullets', quote: 'Quote / statement' };

  async function importPptx(bytes) {
    await Nova.loadScript('lib/jszip.min.js');
    const zip = await JSZip.loadAsync(bytes);
    const parse = (s) => new DOMParser().parseFromString(s, 'application/xml');
    const A = 'http://schemas.openxmlformats.org/drawingml/2006/main';
    const PN = 'http://schemas.openxmlformats.org/presentationml/2006/main';
    const R = 'http://schemas.openxmlformats.org/officeDocument/2006/relationships';
    const rels = (xml) => { const m = {}; for (const r of parse(xml).getElementsByTagName('Relationship')) m[r.getAttribute('Id')] = r.getAttribute('Target'); return m; };
    const presRels = rels(await zip.file('ppt/_rels/presentation.xml.rels').async('string'));
    const pres = parse(await zip.file('ppt/presentation.xml').async('string'));
    const order = Array.from(pres.getElementsByTagNameNS(PN, 'sldId')).map((s) => 'ppt/' + presRels[s.getAttributeNS(R, 'id')].replace(/^\/?ppt\//, ''));
    const slides = [];
    for (const path of order) {
      const f = zip.file(path); if (!f) continue;
      const x = parse(await f.async('string'));
      let title = '', body = [], image = null, notes = '';
      for (const sp of x.getElementsByTagNameNS(PN, 'sp')) {
        const ph = sp.getElementsByTagNameNS(PN, 'ph')[0];
        const type = ph ? ph.getAttribute('type') || 'body' : 'shape';
        const paras = Array.from(sp.getElementsByTagNameNS(A, 'p')).map((p) => Array.from(p.getElementsByTagNameNS(A, 't')).map((t) => t.textContent).join('')).filter((t) => t.trim());
        if (!paras.length) continue;
        if ((type === 'title' || type === 'ctrTitle') && !title) title = paras.join(' ');
        else body.push(...paras);
      }
      // first picture
      const pic = x.getElementsByTagNameNS(PN, 'pic')[0];
      const relPath = path.replace(/slides\/(slide\d+\.xml)$/, 'slides/_rels/$1.rels');
      const relFile = zip.file(relPath);
      let srels = {};
      if (relFile) srels = rels(await relFile.async('string'));
      if (pic) {
        const blip = pic.getElementsByTagNameNS(A, 'blip')[0];
        const rid = blip && blip.getAttributeNS(R, 'embed');
        if (rid && srels[rid]) {
          const ip = 'ppt/' + srels[rid].replace(/^\.\.\//, '');
          const imf = zip.file(ip);
          if (imf && /\.(png|jpe?g|gif)$/i.test(ip)) image = 'data:image/' + (/png$/i.test(ip) ? 'png' : /gif$/i.test(ip) ? 'gif' : 'jpeg') + ';base64,' + (await imf.async('base64'));
        }
      }
      const noteRel = Object.values(srels).find((t) => /notesSlide/.test(t));
      if (noteRel) {
        const nf = zip.file('ppt/' + noteRel.replace(/^\.\.\//, ''));
        if (nf) { const nx = parse(await nf.async('string')); notes = Array.from(nx.getElementsByTagNameNS(PN, 'sp')).filter((sp) => { const ph = sp.getElementsByTagNameNS(PN, 'ph')[0]; return ph && ph.getAttribute('type') === 'body'; }).map((sp) => Array.from(sp.getElementsByTagNameNS(A, 't')).map((t) => t.textContent).join(' ')).join('\n'); }
      }
      const layout = image ? 'image' : (!body.length ? 'section' : slides.length === 0 && body.length <= 2 ? 'title' : 'content');
      slides.push({ layout, title, subtitle: layout === 'title' || layout === 'section' ? body.join('\n') : '', bullets: layout === 'title' || layout === 'section' ? [] : body, bullets2: [], image, notes });
    }
    return { theme: 'corporate', slides: slides.length ? slides : [blank('title')] };
  }

  const blank = (layout = 'content') => ({ layout, title: layout === 'title' ? 'Presentation title' : 'Slide title', subtitle: layout === 'title' ? 'Subtitle' : '', bullets: layout === 'content' || layout === 'image' || layout === 'two' ? ['First point', 'Second point'] : [], bullets2: layout === 'two' ? ['Point', 'Point'] : [], image: null, notes: '' });

  function slideEl(s, theme) {
    const t = THEMES[theme] || THEMES.nova;
    const el = h('div', { class: 'slide l-' + s.layout, style: { background: t.grad || '#' + t.bg, color: '#' + t.text } });
    el.append(h('div', { class: 's-accent', style: { background: '#' + t.accent } }));
    if (t.accent2) el.append(h('div', { style: { position: 'absolute', left: 0, right: 0, bottom: 0, height: '1.6cqw', background: `linear-gradient(90deg,#${t.accent} 0 50%,#${t.accent2} 50%)` } }));
    el.append(h('div', { class: 's-title', style: { color: '#' + t.title } }, s.layout === 'quote' ? '“' + (s.title || '') + '”' : s.title || ''));
    const body = h('div', { class: 's-body' });
    if (s.layout === 'title' || s.layout === 'section' || s.layout === 'quote') body.textContent = s.subtitle || '';
    else {
      const ul = (list) => h('ul', null, ...(list || []).filter((b) => b.trim()).map((b) => h('li', null, b)));
      body.append(ul(s.bullets));
      if (s.layout === 'two') body.append(ul(s.bullets2));
    }
    el.append(body);
    if (s.layout === 'image' && s.image) el.append(h('img', { class: 's-img', src: s.image }));
    return el;
  }

  async function exportPptx(deck, title) {
    await Nova.loadScript('lib/pptxgen.bundle.js');
    const t = THEMES[deck.theme] || THEMES.nova;
    const pptx = new PptxGenJS();
    pptx.layout = 'LAYOUT_WIDE';
    pptx.title = title; pptx.author = Nova.settings.get('author') || 'AnuarDoc AI';
    const W = 13.333, H = 7.5;
    for (const s of deck.slides) {
      const sl = pptx.addSlide();
      sl.background = { color: t.bg };
      const font = 'Arial';
      if (t.accent2) { sl.addShape(pptx.ShapeType.rect, { x: 0, y: H - 0.2, w: W / 2, h: 0.2, fill: { color: t.accent }, line: { color: t.accent } }); sl.addShape(pptx.ShapeType.rect, { x: W / 2, y: H - 0.2, w: W / 2, h: 0.2, fill: { color: t.accent2 }, line: { color: t.accent2 } }); }
      if (s.layout === 'title' || s.layout === 'section' || s.layout === 'quote') {
        sl.addText(s.layout === 'quote' ? '“' + (s.title || '') + '”' : s.title || '', { x: 0.8, y: 2.1, w: W - 1.6, h: 1.6, fontFace: font, fontSize: s.layout === 'quote' ? 32 : 44, bold: s.layout !== 'quote', italic: s.layout === 'quote', color: t.title, align: 'center', valign: 'middle' });
        sl.addShape(pptx.ShapeType.rect, { x: W / 2 - 0.7, y: 3.9, w: 1.4, h: 0.07, fill: { color: t.accent }, line: { color: t.accent } });
        if (s.subtitle) sl.addText(s.subtitle, { x: 1, y: 4.2, w: W - 2, h: 1.3, fontFace: font, fontSize: 22, color: t.text, align: 'center', valign: 'top' });
      } else {
        sl.addText(s.title || '', { x: 0.8, y: 0.45, w: W - 1.6, h: 1.0, fontFace: font, fontSize: 32, bold: true, color: t.title, valign: 'middle' });
        sl.addShape(pptx.ShapeType.rect, { x: 0.8, y: 1.5, w: 1.3, h: 0.07, fill: { color: t.accent }, line: { color: t.accent } });
        const bl = (list) => (list || []).filter((b) => b.trim()).map((b) => ({ text: b, options: { bullet: true, breakLine: true } }));
        const twoCol = s.layout === 'two', img = s.layout === 'image' && s.image;
        const bw = twoCol || img ? (W - 1.6) / 2 - 0.2 : W - 1.6;
        const b1 = bl(s.bullets);
        if (b1.length) sl.addText(b1, { x: 0.8, y: 1.8, w: bw, h: H - 2.5, fontFace: font, fontSize: 20, color: t.text, valign: 'top', paraSpaceAfter: 8 });
        if (twoCol) { const b2 = bl(s.bullets2); if (b2.length) sl.addText(b2, { x: 0.8 + bw + 0.4, y: 1.8, w: bw, h: H - 2.5, fontFace: font, fontSize: 20, color: t.text, valign: 'top', paraSpaceAfter: 8 }); }
        if (img) sl.addImage({ data: s.image, x: 0.8 + bw + 0.4, y: 1.8, w: bw, h: H - 2.6, sizing: { type: 'contain', w: bw, h: H - 2.6 } });
      }
      if (s.notes) sl.addNotes(s.notes);
    }
    const out = await pptx.write({ outputType: 'uint8array' });
    return out instanceof Uint8Array ? out : new Uint8Array(out);
  }

  Nova.editors.slides = {
    async mount(el, doc, shell) {
      let deck;
      if (doc.init && doc.init.deck) deck = normalize(doc.init.deck);
      else if (doc.bytes) deck = await importPptx(doc.bytes);
      else deck = { theme: 'nova', slides: [blank('title'), blank('content')] };
      if (doc.bytes && !(doc.init && doc.init.deck)) Nova.toast('Opened in editable mode — complex PowerPoint layouts are simplified', '');
      let cur = 0;
      const undoStack = [];
      const snap = () => JSON.stringify(deck);
      const pushUndo = Nova.debounce(() => { undoStack.push(lastSnap); if (undoStack.length > 50) undoStack.shift(); lastSnap = snap(); }, 600);
      let lastSnap = snap();

      const themeSel = h('select', { title: 'Theme' }, ...Object.entries(THEMES).map(([k, t]) => h('option', { value: k }, t.name)));
      themeSel.value = deck.theme;
      themeSel.addEventListener('change', () => { deck.theme = themeSel.value; changed(true); });
      const toolbar = h('div', { class: 'toolbar' },
        Nova.iconBtn(icon.undo, 'Undo', () => { const s = undoStack.pop(); if (!s) return Nova.toast('Nothing to undo'); deck = JSON.parse(s); lastSnap = s; cur = Math.min(cur, deck.slides.length - 1); renderAll(); }),
        h('span', { class: 'sep' }),
        Nova.iconBtn(icon.plus, 'New slide', () => { deck.slides.splice(cur + 1, 0, blank('content')); cur++; changed(true); }),
        Nova.iconBtn(icon.dup, 'Duplicate slide', () => { deck.slides.splice(cur + 1, 0, JSON.parse(JSON.stringify(deck.slides[cur]))); cur++; changed(true); }),
        Nova.iconBtn(icon.left, 'Move left', () => move(-1)), Nova.iconBtn(icon.right, 'Move right', () => move(1)),
        Nova.iconBtn(icon.trash, 'Delete slide', async () => { if (deck.slides.length === 1) return; if (!(await Nova.confirm('Delete slide ' + (cur + 1) + '?', 'You can undo this.', 'Delete', true))) return; deck.slides.splice(cur, 1); cur = Math.max(0, cur - 1); changed(true); }),
        h('span', { class: 'sep' }), Nova.iconBtn(icon.palette, 'Theme', () => themeSel.focus()), themeSel,
        Nova.iconBtn(icon.play, 'Present', present));

      const thumbs = h('div', { class: 'thumbs' });
      const stage = h('div', { class: 'stage' });
      const form = h('div', { class: 'form' });
      el.append(toolbar, h('div', { class: 'edit-body' }, h('div', { class: 'slides-wrap' }, thumbs, stage, form)));

      function move(d) { const j = cur + d; if (j < 0 || j >= deck.slides.length) return; [deck.slides[cur], deck.slides[j]] = [deck.slides[j], deck.slides[cur]]; cur = j; changed(true); }
      function changed(full) { shell.dirty(); pushUndo(); if (full) renderAll(); else { renderStage(); renderThumbs(); } }

      function renderThumbs() {
        thumbs.innerHTML = '';
        deck.slides.forEach((s, i) => {
          const t = h('div', { class: 'thumb' + (i === cur ? ' on' : ''), onclick: () => { cur = i; renderAll(); } }, h('span', { class: 'n' }, i + 1), slideEl(s, deck.theme));
          thumbs.append(t);
        });
        thumbs.append(h('div', { class: 'thumb add', onclick: () => { deck.slides.push(blank('content')); cur = deck.slides.length - 1; changed(true); } }, '+'));
        const on = thumbs.children[cur]; if (on) on.scrollIntoView({ block: 'nearest', inline: 'nearest' });
      }
      function renderStage() { stage.innerHTML = ''; stage.append(slideEl(deck.slides[cur], deck.theme)); }
      function renderForm() {
        const s = deck.slides[cur];
        form.innerHTML = '';
        const layout = h('select', null, ...Object.entries(LAYOUTS).map(([k, v]) => h('option', { value: k }, v)));
        layout.value = s.layout;
        layout.addEventListener('change', () => { s.layout = layout.value; if (['title', 'section', 'quote'].includes(s.layout) && !s.subtitle && s.bullets.length) s.subtitle = s.bullets.join('\n'); changed(); renderForm(); });
        const title = h('input', { value: s.title || '' }); title.addEventListener('input', () => { s.title = title.value; changed(); });
        form.append(h('div', { class: 'field' }, h('label', null, 'Layout'), layout), h('div', { class: 'field' }, h('label', null, s.layout === 'quote' ? 'Quote' : 'Title'), title));
        if (['title', 'section', 'quote'].includes(s.layout)) {
          const sub = h('textarea', { style: { minHeight: '70px' } }); sub.value = s.subtitle || '';
          sub.addEventListener('input', () => { s.subtitle = sub.value; changed(); });
          form.append(h('div', { class: 'field' }, h('label', null, s.layout === 'quote' ? 'Attribution' : 'Subtitle'), sub));
        } else {
          const b = h('textarea'); b.value = (s.bullets || []).join('\n');
          b.addEventListener('input', () => { s.bullets = b.value.split('\n'); changed(); });
          form.append(h('div', { class: 'field' }, h('label', null, s.layout === 'two' ? 'Left column — one point per line' : 'Bullet points — one per line'), b));
          if (s.layout === 'two') {
            const b2 = h('textarea'); b2.value = (s.bullets2 || []).join('\n');
            b2.addEventListener('input', () => { s.bullets2 = b2.value.split('\n'); changed(); });
            form.append(h('div', { class: 'field' }, h('label', null, 'Right column — one point per line'), b2));
          }
          if (s.layout === 'image') form.append(h('div', { class: 'inline' },
            h('button', { class: 'btn sm', onclick: async () => { const f = (await Nova.native.openFiles(['image/*']))[0]; if (!f) return; s.image = 'data:' + (f.mime || 'image/jpeg') + ';base64,' + Nova.b64.fromBytes(f.bytes); changed(); } }, h('span', { html: icon.image }), s.image ? 'Change picture' : 'Add picture'),
            s.image ? h('button', { class: 'btn sm danger', onclick: () => { s.image = null; changed(); renderForm(); } }, 'Remove') : null));
        }
        const notes = h('textarea', { style: { minHeight: '70px' }, placeholder: 'Speaker notes (not shown on slide)' }); notes.value = s.notes || '';
        notes.addEventListener('input', () => { s.notes = notes.value; shell.dirty(); });
        form.append(h('div', { class: 'field' }, h('label', null, 'Speaker notes'), notes));
      }
      function renderAll() { renderThumbs(); renderStage(); renderForm(); }

      function present() {
        let i = cur;
        const box = h('div', { style: { position: 'fixed', inset: '0', zIndex: 95, background: '#000', display: 'grid', placeItems: 'center' } });
        const holder = h('div', { class: 'stage', style: { maxWidth: '100vw', width: 'min(100vw, calc(100vh * 16 / 9))' } });
        const show = () => { holder.innerHTML = ''; holder.append(slideEl(deck.slides[i], deck.theme)); };
        box.append(holder);
        box.addEventListener('click', (e) => { if (e.clientX < window.innerWidth / 3) i = Math.max(0, i - 1); else if (i < deck.slides.length - 1) i++; else { box.remove(); return; } show(); });
        document.body.append(box); show();
        Nova.toast('Tap right → next, left ← back. Tap at the end to exit.');
      }

      renderAll();
      const deckText = () => deck.slides.map((s, i) => `Slide ${i + 1} [${s.layout}]: ${s.title}\n${s.subtitle || ''}\n${(s.bullets || []).filter(Boolean).map((b) => '- ' + b).join('\n')}${s.layout === 'two' ? '\n' + (s.bullets2 || []).filter(Boolean).map((b) => '- ' + b).join('\n') : ''}${s.notes ? '\nNotes: ' + s.notes : ''}`).join('\n\n');

      return {
        kind: 'slides',
        formats: [{ ext: 'pptx', label: 'PowerPoint (.pptx)' }, { ext: 'pdf', label: 'PDF (slides)', print: true }],
        async export(ext) { if (ext !== 'pptx') throw new Error('Unsupported'); return exportPptx(deck, Nova.baseName(shell.name())); },
        print() {
          const wrap = document.createElement('div');
          deck.slides.forEach((s) => { const st = h('div', { class: 'stage', style: { width: '1000px', pageBreakAfter: 'always', marginBottom: '0' } }); const se = slideEl(s, deck.theme); se.style.borderRadius = '0'; se.style.boxShadow = 'none'; st.append(se); wrap.append(st); });
          const css = Array.from(document.styleSheets).map((ss) => { try { return Array.from(ss.cssRules).map((r) => r.cssText).join('\n'); } catch (e) { return ''; } }).join('\n');
          Nova.printDoc(Nova.baseName(shell.name()), wrap.innerHTML, css + '\nbody{background:#fff;margin:0;overflow:visible;height:auto}@page{size:A4 landscape;margin:8mm}.stage{width:100%!important}*{-webkit-print-color-adjust:exact;print-color-adjust:exact}');
        },
        ai: {
          kind: 'slides',
          name: () => shell.name(),
          async context() { return { text: deckText(), note: `Currently viewing slide ${cur + 1}.` }; },
          snapshot: () => snap(),
          restore: (s) => { deck = JSON.parse(s); cur = Math.min(cur, deck.slides.length - 1); shell.dirty(); renderAll(); },
          async transform(instr, progress) {
            const map = {};
            deck.slides.forEach((s, i) => {
              if (s.title) map[`s${i}.title`] = s.title;
              if (s.subtitle) map[`s${i}.subtitle`] = s.subtitle;
              if (s.notes) map[`s${i}.notes`] = s.notes;
              (s.bullets || []).forEach((b, j) => b.trim() && (map[`s${i}.b${j}`] = b));
              (s.bullets2 || []).forEach((b, j) => b.trim() && (map[`s${i}.c${j}`] = b));
            });
            const res = await Nova.ai.transformMap(map, instr, progress, 'presentation slide texts');
            for (const [k, v] of Object.entries(res)) {
              const m = /^s(\d+)\.(title|subtitle|notes|b(\d+)|c(\d+))$/.exec(k); if (!m || typeof v !== 'string') continue;
              const s = deck.slides[+m[1]]; if (!s) continue;
              if (m[3] != null) s.bullets[+m[3]] = v; else if (m[4] != null) s.bullets2[+m[4]] = v; else s[m[2]] = v;
            }
            shell.dirty(); renderAll();
          },
          async insert(markdown) {
            const lines = markdown.split('\n').map((l) => l.trim()).filter(Boolean);
            const title = (lines.find((l) => /^#/.test(l)) || 'New slide').replace(/^#+\s*/, '');
            const bullets = lines.filter((l) => /^[-*•]|\d+\./.test(l)).map((l) => l.replace(/^([-*•]|\d+\.)\s*/, '').replace(/\*\*/g, '')).slice(0, 8);
            deck.slides.splice(cur + 1, 0, { ...blank('content'), title, bullets: bullets.length ? bullets : lines.slice(0, 6) });
            cur++; changed(true);
          },
          actions: [
            { id: 'notes', label: '🎤 Write speaker notes', run: async (status) => {
              const snapBefore = snap();
              status('Writing notes');
              const res = await Nova.ai.call({ maxTokens: 8000, system: 'Write natural speaker notes (60-120 words each) for every slide, in the language of the deck. Return ONLY JSON {"notes":["slide 1 notes", ...]} with one entry per slide.', messages: [{ role: 'user', content: deckText() }] });
              const j = Nova.ai.extractJson(res);
              (j.notes || []).forEach((n, i) => { if (deck.slides[i]) deck.slides[i].notes = n; });
              shell.dirty(); renderAll();
              return { message: 'Speaker notes added to every slide ✓', undo: snapBefore };
            } },
            { id: 'improve', label: '✨ Improve deck', run: async (status) => {
              const snapBefore = snap();
              status('Redesigning');
              const res = await Nova.ai.generate('slides', 'Improve this presentation: sharper titles, concise parallel bullets, logical flow, add a summary slide if missing. Keep the language and all key facts. Choose the best theme.', { context: deckText() });
              const imgs = deck.slides.map((s) => s.image);
              deck = normalize(res);
              deck.slides.forEach((s, i) => { if (imgs[i] && !s.image) s.image = imgs[i]; });
              cur = 0; shell.dirty(); renderAll(); themeSel.value = deck.theme;
              return { message: 'Deck improved ✓', undo: snapBefore };
            } },
            { id: 'addslide', label: '➕ Add slide about…', run: async () => {
              const want = await Nova.prompt('New slide about…', '', 'e.g. budget timeline');
              if (!want) return { message: 'Cancelled' };
              const res = await Nova.ai.call({ maxTokens: 2000, system: 'Return ONLY JSON for one slide: {"layout":"content|two|quote","title":"...","bullets":["..."],"bullets2":[],"notes":"..."} matching the deck language and style.', messages: [{ role: 'user', content: `Deck:\n${deckText()}\n\nAdd a slide about: ${want}` }] });
              deck.slides.splice(cur + 1, 0, normalize({ slides: [Nova.ai.extractJson(res)] }).slides[0]); cur++; changed(true);
              return { message: 'Slide added ✓' };
            } },
          ],
        },
      };
    },
  };

  function normalize(d) {
    const slides = (d.slides || []).map((s) => ({ layout: LAYOUTS[s.layout] ? s.layout : 'content', title: s.title || '', subtitle: s.subtitle || '', bullets: Array.isArray(s.bullets) ? s.bullets.map(String) : [], bullets2: Array.isArray(s.bullets2) ? s.bullets2.map(String) : [], image: s.image || null, notes: s.notes || '' }));
    return { theme: THEMES[d.theme] ? d.theme : 'nova', slides: slides.length ? slides : [blank('title')] };
  }
  Nova.slidesExport = exportPptx;
})();
