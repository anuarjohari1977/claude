/* AnuarDoc AI — Word (.docx) editor: mammoth import → rich editor → docx export */
'use strict';
(function () {
  const { h, icon } = Nova;
  Nova.editors = Nova.editors || {};

  const PAPER_CSS = `body{font-family:'Times New Roman',Georgia,serif;font-size:12pt;line-height:1.5;color:#111;margin:0}
h1{font-size:20pt}h2{font-size:16pt}h3{font-size:13pt}table{border-collapse:collapse;width:100%}td,th{border:1px solid #888;padding:4px 6px;vertical-align:top}img{max-width:100%}p{margin:0 0 8pt}
@page{size:A4;margin:22mm 20mm}`;

  Nova.printDoc = (title, bodyHtml, css = PAPER_CSS) => {
    Nova.native.printHtml(`<!doctype html><html><head><meta charset="utf-8"><title>${Nova.esc(title)}</title><style>${css}</style></head><body>${bodyHtml}</body></html>`, title);
  };

  async function loadDocxLibs() {
    await Nova.loadScript('lib/docx.iife.js');
    await Nova.loadScript('lib/docx-math.iife.js');
    await Nova.loadScript('lib/docx-html.iife.js');
  }

  Nova.htmlToDocx = async (html, title) => {
    await loadDocxLibs();
    const children = docxHtml.htmlToContent(html || '<p></p>', { stylesheet: PAPER_CSS.replace(/@page[^}]*}/, '') });
    const doc = new docx.Document({
      creator: Nova.settings.get('author') || 'AnuarDoc AI',
      title: title || 'Document',
      styles: { default: { document: { run: { font: 'Times New Roman', size: 24 } } } },
      sections: [{ properties: { page: { margin: { top: 1247, bottom: 1247, left: 1134, right: 1134 } } }, children: children.length ? children : [new docx.Paragraph('')] }],
    });
    const blob = await docx.Packer.toBlob(doc);
    return new Uint8Array(await blob.arrayBuffer());
  };

  Nova.editors.docx = {
    async mount(el, doc, shell) {
      let html = '';
      const e = Nova.ext(doc.name);
      if (doc.init && doc.init.html != null) html = doc.init.html;
      else if (doc.bytes && ['docx', 'docm', 'dotx'].includes(e)) {
        await Nova.loadScript('lib/mammoth.browser.min.js');
        const res = await mammoth.convertToHtml({ arrayBuffer: doc.bytes.buffer.slice(doc.bytes.byteOffset, doc.bytes.byteOffset + doc.bytes.byteLength) });
        html = res.value;
      } else if (doc.bytes && (e === 'html' || e === 'htm')) {
        const d = new DOMParser().parseFromString(Nova.text.dec(doc.bytes), 'text/html');
        d.querySelectorAll('script,style').forEach((x) => x.remove());
        html = d.body.innerHTML;
      } else if (doc.bytes && e === 'md') html = Nova.ai.md(Nova.text.dec(doc.bytes));
      else if (doc.bytes) html = Nova.text.dec(doc.bytes).split(/\n{2,}/).map((p) => `<p>${Nova.esc(p).replace(/\n/g, '<br>')}</p>`).join('');
      if (!html.trim()) html = '<p><br></p>';
      html = DOMPurify.sanitize(html);

      let savedRange = null;
      const paper = h('div', { class: 'paper', contenteditable: 'true', spellcheck: 'true', html });
      const wrap = h('div', { class: 'edit-body' }, h('div', { class: 'paper-wrap' }, paper));

      const keep = (fn) => (ev) => { ev.preventDefault(); restore(); fn(ev); paper.focus(); };
      const restore = () => {
        if (!savedRange) return;
        const s = window.getSelection();
        s.removeAllRanges(); s.addRange(savedRange);
      };
      const exec = (cmd, val) => { document.execCommand(cmd, false, val); shell.dirty(); };
      const tb = (ic, title, fn) => { const b = Nova.iconBtn(ic, title, null); b.addEventListener('pointerdown', keep(fn)); return b; };

      const block = h('select', { title: 'Style' },
        h('option', { value: 'p' }, 'Normal'), h('option', { value: 'h1' }, 'Heading 1'), h('option', { value: 'h2' }, 'Heading 2'),
        h('option', { value: 'h3' }, 'Heading 3'), h('option', { value: 'blockquote' }, 'Quote'), h('option', { value: 'pre' }, 'Code'));
      block.addEventListener('change', () => { restore(); exec('formatBlock', block.value); paper.focus(); });

      const color = h('input', { type: 'color', value: '#d8203a', style: { width: '0', height: '0', opacity: '0', position: 'absolute' } });
      const hilite = h('input', { type: 'color', value: '#fff36b', style: { width: '0', height: '0', opacity: '0', position: 'absolute' } });
      color.addEventListener('input', () => { restore(); exec('foreColor', color.value); });
      hilite.addEventListener('input', () => { restore(); exec('hiliteColor', hilite.value); });

      const toolbar = h('div', { class: 'toolbar' },
        tb(icon.undo, 'Undo', () => exec('undo')), tb(icon.redo, 'Redo', () => exec('redo')), h('span', { class: 'sep' }),
        block,
        tb(icon.bold, 'Bold', () => exec('bold')), tb(icon.italic, 'Italic', () => exec('italic')),
        tb(icon.underline, 'Underline', () => exec('underline')), tb(icon.strike, 'Strikethrough', () => exec('strikeThrough')),
        tb('<b style="font-family:serif;font-size:17px;color:#ff5470;border-bottom:3px solid #ff5470;line-height:1">A</b>', 'Text colour', () => color.click()),
        tb('<b style="font-family:serif;font-size:17px;background:#fff36b;color:#000;padding:0 3px;border-radius:3px">A</b>', 'Highlight', () => hilite.click()),
        h('span', { class: 'sep' }),
        tb(icon.alignL, 'Align left', () => exec('justifyLeft')), tb(icon.alignC, 'Center', () => exec('justifyCenter')),
        tb(icon.alignR, 'Align right', () => exec('justifyRight')), tb(icon.alignJ, 'Justify', () => exec('justifyFull')),
        h('span', { class: 'sep' }),
        tb(icon.ul, 'Bullets', () => exec('insertUnorderedList')), tb(icon.ol, 'Numbering', () => exec('insertOrderedList')),
        tb(icon.outdent, 'Outdent', () => exec('outdent')), tb(icon.indent, 'Indent', () => exec('indent')),
        h('span', { class: 'sep' }),
        tb(icon.table, 'Insert table', insertTable), tb(icon.image, 'Insert picture', insertImage), tb(icon.link, 'Link', insertLink),
        tb(icon.eraser, 'Clear formatting', () => { exec('removeFormat'); exec('formatBlock', 'p'); }),
        color, hilite);

      async function insertTable() {
        const spec = await Nova.prompt('Insert table (columns x rows)', '3x4');
        if (!spec) return;
        const [c, r] = spec.toLowerCase().split('x').map((n) => Math.max(1, Math.min(20, parseInt(n, 10) || 2)));
        let t = '<table><thead><tr>' + '<th>Header</th>'.repeat(c) + '</tr></thead><tbody>';
        for (let i = 1; i < r; i++) t += '<tr>' + '<td>&nbsp;</td>'.repeat(c) + '</tr>';
        restore(); paper.focus(); exec('insertHTML', t + '</tbody></table><p><br></p>');
      }
      async function insertImage() {
        const files = await Nova.native.openFiles(['image/*']);
        if (!files.length) return;
        const f = files[0];
        const url = 'data:' + (f.mime || 'image/jpeg') + ';base64,' + Nova.b64.fromBytes(f.bytes);
        restore(); paper.focus(); exec('insertHTML', `<img src="${url}" alt="${Nova.esc(f.name)}">`);
      }
      async function insertLink() {
        const url = await Nova.prompt('Link address', 'https://');
        if (!url) return;
        restore(); paper.focus(); exec('createLink', url);
      }

      const onSel = () => {
        const s = window.getSelection();
        if (s.rangeCount && paper.contains(s.anchorNode)) {
          savedRange = s.getRangeAt(0).cloneRange();
          let n = s.anchorNode; while (n && n !== paper && !(n.nodeType === 1 && /^(P|H1|H2|H3|BLOCKQUOTE|PRE)$/.test(n.tagName))) n = n.parentNode;
          if (n && n !== paper) block.value = n.tagName.toLowerCase();
        }
      };
      document.addEventListener('selectionchange', onSel);
      paper.addEventListener('input', () => shell.dirty());
      paper.addEventListener('paste', (ev) => {
        const htmlData = ev.clipboardData && ev.clipboardData.getData('text/html');
        if (htmlData) { ev.preventDefault(); exec('insertHTML', DOMPurify.sanitize(htmlData, { FORBID_TAGS: ['style', 'script'], FORBID_ATTR: ['class'] })); }
      });

      el.append(toolbar, wrap);

      const selectionHtml = () => {
        if (!savedRange || savedRange.collapsed || !paper.contains(savedRange.commonAncestorContainer)) return null;
        const d = document.createElement('div');
        d.append(savedRange.cloneContents());
        return d.innerHTML.trim() ? d.innerHTML : null;
      };
      const insertAt = (frag) => {
        if (savedRange && paper.contains(savedRange.commonAncestorContainer)) {
          restore(); paper.focus(); document.execCommand('insertHTML', false, frag);
        } else paper.insertAdjacentHTML('beforeend', frag);
        shell.dirty();
      };

      return {
        kind: 'docx',
        formats: [{ ext: 'docx', label: 'Word document (.docx)' }, { ext: 'pdf', label: 'PDF', print: true }, { ext: 'html', label: 'Web page (.html)' }, { ext: 'txt', label: 'Plain text (.txt)' }],
        async export(ext) {
          if (ext === 'docx') return Nova.htmlToDocx(paper.innerHTML, Nova.baseName(shell.name()));
          if (ext === 'html') return Nova.text.enc(`<!doctype html><html><head><meta charset="utf-8"><title>${Nova.esc(shell.name())}</title><style>${PAPER_CSS}</style></head><body>${paper.innerHTML}</body></html>`);
          if (ext === 'txt') return Nova.text.enc(paper.innerText);
          throw new Error('Unsupported format');
        },
        print() { Nova.printDoc(Nova.baseName(shell.name()), paper.innerHTML); },
        destroy() { document.removeEventListener('selectionchange', onSel); },
        ai: {
          kind: 'docx',
          name: () => shell.name(),
          async context() { const sel = selectionHtml(); return { text: paper.innerText, selection: sel ? savedRange.toString() : null }; },
          snapshot: () => paper.innerHTML,
          restore: (s) => { paper.innerHTML = s; shell.dirty(); },
          async transform(instr, progress) {
            const sel = selectionHtml();
            if (sel) {
              const out = await Nova.ai.transformHtml(sel, instr, progress);
              restore(); paper.focus();
              document.execCommand('insertHTML', false, DOMPurify.sanitize(out));
              shell.dirty();
              return { message: 'Applied to your selection ✓' };
            }
            const out = await Nova.ai.transformHtml(paper.innerHTML, instr, progress);
            paper.innerHTML = DOMPurify.sanitize(out);
            shell.dirty();
          },
          async insert(markdown) { insertAt(Nova.ai.md(markdown)); },
          actions: [
            { id: 'continue', label: '✍ Continue writing', run: async () => {
              const res = await Nova.ai.call({ maxTokens: 6000, system: 'You continue documents. Output ONLY the next 2-4 paragraphs as HTML (p, ul, li, h2, b, i). Match the language, tone and style of the document. No fences.', messages: [{ role: 'user', content: 'Document so far:\n' + paper.innerHTML.slice(-30000) }] });
              paper.insertAdjacentHTML('beforeend', DOMPurify.sanitize(Nova.ai.stripFence(res))); shell.dirty();
              return { message: 'Added new paragraphs at the end ✓' };
            } },
            { id: 'structure', label: '🧱 Improve structure', run: async (status) => {
              const snap = paper.innerHTML;
              const out = await Nova.ai.transformHtml(paper.innerHTML, 'Improve the structure and formatting: add clear headings, split very long paragraphs, convert enumerations into bullet or numbered lists, and use tables where data is tabular. Do not change the language or facts. (You MAY change tags for this task.)', (i, n) => status(`Restructuring ${i + 1}/${n}`));
              paper.innerHTML = DOMPurify.sanitize(out); shell.dirty();
              return { message: 'Structure improved ✓', undo: snap };
            } },
            { id: 'letter', label: '✉ Format as letter', run: async () => {
              const snap = paper.innerHTML;
              const res = await Nova.ai.call({ maxTokens: 12000, system: 'Rewrite the content as a properly formatted formal letter (Malaysian business letter conventions: sender, date, recipient, "Tuan/Puan," or "Dear Sir/Madam", subject line in bold caps, body, closing, signature block). Keep the original language. Output ONLY HTML body content, no fences.', messages: [{ role: 'user', content: paper.innerHTML.slice(0, 60000) }] });
              paper.innerHTML = DOMPurify.sanitize(Nova.ai.stripFence(res)); shell.dirty();
              return { message: 'Formatted as a letter ✓', undo: snap };
            } },
          ],
        },
      };
    },
  };
})();
