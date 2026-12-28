/* AnuarDoc AI — Scans & pictures: page manager + AI OCR / translate / table extraction */
'use strict';
(function () {
  const { h, icon } = Nova;
  Nova.editors = Nova.editors || {};

  async function rotateJpeg(bytes) {
    const bmp = await createImageBitmap(new Blob([bytes]));
    const c = document.createElement('canvas'); c.width = bmp.height; c.height = bmp.width;
    const ctx = c.getContext('2d'); ctx.translate(c.width, 0); ctx.rotate(Math.PI / 2); ctx.drawImage(bmp, 0, 0);
    const blob = await new Promise((r) => c.toBlob(r, 'image/jpeg', 0.92));
    return new Uint8Array(await blob.arrayBuffer());
  }
  async function toJpeg(bytes) {
    if (bytes[0] === 0xff && bytes[1] === 0xd8) return bytes;
    const bmp = await createImageBitmap(new Blob([bytes]));
    const c = document.createElement('canvas'); c.width = bmp.width; c.height = bmp.height;
    const ctx = c.getContext('2d'); ctx.fillStyle = '#fff'; ctx.fillRect(0, 0, c.width, c.height); ctx.drawImage(bmp, 0, 0);
    const blob = await new Promise((r) => c.toBlob(r, 'image/jpeg', 0.92));
    return new Uint8Array(await blob.arrayBuffer());
  }

  Nova.editors.image = {
    async mount(el, doc, shell) {
      let pages = [];
      if (doc.init && doc.init.pages) pages = doc.init.pages.slice();
      else if (doc.bytes) pages = [doc.bytes];
      pages = await Promise.all(pages.map(toJpeg));
      let urls = [];

      const grid = h('div', { class: 'scan-grid' });
      const acts = h('div', { class: 'action-grid' });
      const body = h('div', { class: 'edit-body' },
        h('div', { class: 'section-h', style: { margin: '14px 14px 0' } }, 'Pages'), grid,
        h('div', { class: 'section-h', style: { margin: '10px 14px 12px' } }, 'Intelligence'), acts);
      el.append(body);

      function render() {
        urls.forEach(URL.revokeObjectURL);
        urls = pages.map((p) => URL.createObjectURL(new Blob([p], { type: 'image/jpeg' })));
        grid.innerHTML = '';
        pages.forEach((p, i) => grid.append(h('div', { class: 'pg', onclick: () => pageMenu(i) }, h('img', { src: urls[i] }), h('span', null, i + 1))));
        grid.append(h('button', { class: 'pg', style: { minHeight: '120px', display: 'grid', placeItems: 'center', color: 'var(--cyan)', background: 'var(--panel)', border: '1px dashed var(--line-hi)' }, onclick: addMore }, h('div', null, h('div', { html: icon.scan, style: { width: '34px', margin: '0 auto' } }), h('small', null, 'Add pages'))));
      }
      async function pageMenu(i) {
        const a = await Nova.choose('Page ' + (i + 1), [
          { label: 'View full size', icon: icon.image, value: 'view' }, { label: 'Rotate 90°', icon: icon.rotate, value: 'rot' },
          { label: 'Move earlier', icon: icon.left, value: 'up' }, { label: 'Delete page', icon: icon.trash, value: 'del', color: '#ff5470' }]);
        if (a === 'view') { const v = h('div', { style: { position: 'fixed', inset: 0, zIndex: 95, background: '#000', display: 'grid', placeItems: 'center' }, onclick: () => v.remove() }, h('img', { src: urls[i], style: { maxWidth: '100%', maxHeight: '100%' } })); document.body.append(v); return; }
        if (a === 'rot') pages[i] = await rotateJpeg(pages[i]);
        else if (a === 'up' && i > 0) [pages[i - 1], pages[i]] = [pages[i], pages[i - 1]];
        else if (a === 'del') { if (pages.length === 1) return Nova.toast('Keep at least one page'); pages.splice(i, 1); }
        else return;
        shell.dirty(); render();
      }
      async function addMore() {
        try { const r = await Nova.native.scan(); if (!r) return; pages.push(...(await Promise.all(r.pages.map(toJpeg)))); shell.dirty(); render(); } catch (e) { Nova.error(e); }
      }

      const act = (ic, label, sub, fn) => acts.append(h('button', { class: 'btn', onclick: fn }, h('span', { html: ic, style: { color: 'var(--cyan)', flex: '0 0 22px' } }), h('span', null, h('b', { style: { display: 'block' } }, label), h('small', { style: { color: 'var(--muted)', fontWeight: 400 } }, sub))));
      act(icon.pdf, 'Edit / sign as PDF', 'Annotate, sign, merge', async () => { Nova.loading('BUILDING PDF'); try { const pdf = await Nova.imagesToPdf(pages); Nova.loading(false); Nova.openDoc({ name: Nova.baseName(shell.name()) + '.pdf', bytes: pdf, source: 'new' }); } catch (e) { Nova.loading(false); Nova.error(e); } });
      act(icon.doc, 'Text → Word', 'AI reads the text (OCR)', () => runOcr('Transcribe all text exactly as written, preserving headings, paragraphs, lists and tables. Keep the original language.', ''));
      act(icon.translate, 'Translate → Word', 'Read & translate', async () => {
        const lang = await Nova.choose('Translate into', Nova.ai.LANGS.map((l) => ({ label: l, value: l })));
        if (lang) { Nova.settings.set('lang', lang); runOcr(Nova.ai.instructions.translate(lang) + ' Transcribe the text and translate it, preserving structure and tables.', ` (${lang.replace(/\s*\(.*\)/, '')})`); }
      });
      act(icon.sheet, 'Table → Excel', 'Extract tables & numbers', () => convert('sheet'));
      act(icon.slides, 'Make slides', 'Presentation from content', () => convert('slides'));
      act(icon.spark, 'Ask Intelligence', 'Explain, summarise, check', () => Nova.ai.open());

      async function images() { const out = []; for (const p of pages.slice(0, 20)) out.push(await Nova.ai.imageBlock(p)); return out; }
      async function ocrHtml(instr, progress) {
        const per = 4; let html = '';
        for (let i = 0; i < pages.length; i += per) {
          progress && progress(i / per, Math.ceil(pages.length / per));
          const blocks = []; for (const p of pages.slice(i, i + per)) blocks.push(await Nova.ai.imageBlock(p));
          const r = await Nova.ai.call({ maxTokens: 12000, system: 'You are an OCR and document reconstruction engine. Output ONLY clean semantic HTML body content (h1-h3, p, ul, ol, li, table, thead, tbody, tr, th, td, b, i). Mark unreadable words as [?]. No commentary, no fences.', messages: [{ role: 'user', content: [...blocks, { type: 'text', text: `Pages ${i + 1}-${Math.min(pages.length, i + per)} of ${pages.length}. Task: ${instr}` }] }] });
          html += Nova.ai.stripFence(r) + '\n';
        }
        return html;
      }
      async function runOcr(instr, suffix) {
        Nova.loading('READING PAGES');
        try {
          const html = await ocrHtml(instr, (i, n) => Nova.loading(`READING ${Math.min(i + 1, n)} / ${n}`));
          Nova.loading(false);
          Nova.openNew('docx', { name: Nova.baseName(shell.name()) + suffix, html });
        } catch (e) { Nova.loading(false); Nova.error(e); }
      }
      async function convert(kind) {
        Nova.loading('ANALYSING');
        try {
          const content = await images();
          const data = await Nova.ai.generate(kind, kind === 'sheet' ? 'Extract every table and all numeric data from these images into sheets with clear headers. Add totals with formulas where sensible.' : 'Create a presentation from the content of these images.', { content });
          Nova.loading(false);
          Nova.openNew(kind, Object.assign({ name: Nova.baseName(shell.name()) }, kind === 'sheet' ? { data } : { deck: data }));
        } catch (e) { Nova.loading(false); Nova.error(e); }
      }

      render();
      return {
        kind: 'image',
        formats: [{ ext: 'pdf', label: 'PDF document (.pdf)' }, { ext: 'jpg', label: pages.length > 1 ? 'JPEG images (.zip)' : 'JPEG image (.jpg)' }],
        exportName(ext) { return ext === 'jpg' && pages.length > 1 ? Nova.baseName(shell.name()) + '.zip' : null; },
        async export(ext) {
          if (ext === 'pdf') return Nova.imagesToPdf(pages);
          if (pages.length === 1) return pages[0];
          await Nova.loadScript('lib/jszip.min.js');
          const z = new JSZip(); pages.forEach((p, i) => z.file(`page-${String(i + 1).padStart(2, '0')}.jpg`, p));
          return z.generateAsync({ type: 'uint8array' });
        },
        defaultExt: 'pdf',
        destroy() { urls.forEach(URL.revokeObjectURL); },
        ai: {
          kind: 'image',
          name: () => shell.name(),
          async context() { return { images: await images(), note: `${pages.length} scanned page(s)/picture(s) attached as images.` }; },
          async transform(instr, progress, meta) {
            const html = await ocrHtml(instr + ' Transcribe the text from the images and apply the task, preserving structure and tables.', progress);
            const suffix = meta && meta.kind === 'translate' ? ` (${meta.lang.replace(/\s*\(.*\)/, '')})` : ' (edited)';
            setTimeout(() => { Nova.ai.close(); Nova.openNew('docx', { name: Nova.baseName(shell.name()) + suffix, html }); }, 600);
            return { message: 'Opening the result as an editable Word document ✓' };
          },
          actions: [
            { id: 'describe', label: '👁 Describe picture', prompt: 'Describe what is in these images in detail. If they contain text, summarise it; if they show a scene or object, explain it; point out anything important (dates, amounts, warnings, signatures).' },
            { id: 'verify', label: '🔍 Check details', prompt: 'Extract all key details (names, IC/ID numbers, dates, amounts, addresses, reference numbers) as a table, and flag anything that looks inconsistent, missing or suspicious.' },
          ],
        },
      };
    },
  };
})();
