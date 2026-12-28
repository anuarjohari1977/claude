/* AnuarDoc AI — draw.io diagrams via the official diagrams.net embed protocol */
'use strict';
(function () {
  const { h } = Nova;
  Nova.editors = Nova.editors || {};
  const EMBED = 'https://embed.diagrams.net/?embed=1&proto=json&spin=1&ui=dark&dark=1&libraries=1&noSaveBtn=1&noExitBtn=1&saveAndExit=0&configure=1&lang=en';
  const BLANK = '<mxfile host="AnuarDoc"><diagram id="p1" name="Page-1"><mxGraphModel dx="800" dy="600" grid="1" gridSize="10" guides="1" tooltips="1" connect="1" arrows="1" fold="1" page="1" pageScale="1" pageWidth="827" pageHeight="1169"><root><mxCell id="0"/><mxCell id="1" parent="0"/></root></mxGraphModel></diagram></mxfile>';

  async function inflate(b64) {
    const bytes = Nova.b64.toBytes(b64);
    const ds = new DecompressionStream('deflate-raw');
    const out = await new Response(new Blob([bytes]).stream().pipeThrough(ds)).text();
    return decodeURIComponent(out);
  }
  /** Return an <mxfile> with every diagram uncompressed. */
  async function normalizeXml(xml) {
    xml = xml.trim();
    if (/^<mxGraphModel/.test(xml)) return `<mxfile host="AnuarDoc"><diagram id="p1" name="Page-1">${xml}</diagram></mxfile>`;
    const doc = new DOMParser().parseFromString(xml, 'application/xml');
    if (doc.getElementsByTagName('parsererror').length) throw new Error('Not a valid draw.io file');
    for (const d of Array.from(doc.getElementsByTagName('diagram'))) {
      if (!d.getElementsByTagName('mxGraphModel').length && d.textContent.trim()) {
        try { const inner = await inflate(d.textContent.trim()); d.textContent = ''; d.append(new DOMParser().parseFromString(inner, 'application/xml').documentElement); } catch (e) { console.warn('inflate', e); }
      }
    }
    return new XMLSerializer().serializeToString(doc);
  }
  const plain = (v) => { const d = document.createElement('div'); d.innerHTML = v; return d.textContent; };

  Nova.editors.drawio = {
    async mount(el, doc, shell) {
      let xml = BLANK;
      if (doc.init && doc.init.xml) xml = await normalizeXml(doc.init.xml);
      else if (doc.bytes) xml = await normalizeXml(Nova.text.dec(doc.bytes));
      let ready = false, pendingExport = null;

      const frame = h('iframe', { class: 'drawio-frame', src: EMBED, allow: 'clipboard-read; clipboard-write' });
      const msg = h('div', { class: 'overlay-msg' }, h('div', null, h('div', { class: 'loader', style: { position: 'static', background: 'none', backdropFilter: 'none' } }, h('div', { class: 'box', style: { boxShadow: 'none', border: 0, background: 'none' } }, h('div', { class: 'spin' }), h('div', { class: 't' }, 'LOADING DIAGRAM ENGINE'))),
        h('p', { class: 'hint' }, 'The draw.io editor needs an internet connection.')));
      const body = h('div', { class: 'edit-body', style: { overflow: 'hidden' } }, frame, msg);
      el.append(body);
      const timeout = setTimeout(() => { if (!ready) msg.querySelector('.t').textContent = 'STILL CONNECTING… CHECK YOUR INTERNET'; }, 15000);

      const post = (o) => frame.contentWindow && frame.contentWindow.postMessage(JSON.stringify(o), '*');
      const load = (x) => post({ action: 'load', xml: x, autosave: 1, title: shell.name() });
      const onMsg = (ev) => {
        if (ev.source !== frame.contentWindow || typeof ev.data !== 'string') return;
        let m; try { m = JSON.parse(ev.data); } catch (e) { return; }
        if (m.event === 'configure') post({ action: 'configure', config: { compressXml: false, defaultFonts: ['Inter', 'Helvetica', 'Arial'] } });
        else if (m.event === 'init') { ready = true; clearTimeout(timeout); msg.remove(); load(xml); }
        else if (m.event === 'autosave' || m.event === 'save') { if (m.xml && m.xml !== xml) { xml = m.xml; shell.dirty(); } if (m.event === 'save') shell.save(); }
        else if (m.event === 'export' && pendingExport) { const p = pendingExport; pendingExport = null; p(m.data); }
      };
      window.addEventListener('message', onMsg);

      const exportFmt = (format) => new Promise((resolve, reject) => {
        if (!ready) return reject(new Error('Diagram editor not ready'));
        pendingExport = resolve;
        post({ action: 'export', format, spinKey: 'saving', scale: 2, background: '#ffffff' });
        setTimeout(() => { if (pendingExport === resolve) { pendingExport = null; reject(new Error('Export timed out')); } }, 30000);
      });
      const labels = () => {
        const d = new DOMParser().parseFromString(xml, 'application/xml');
        return Array.from(d.getElementsByTagName('mxCell')).map((c) => c.getAttribute('value')).filter((v) => v && plain(v).trim());
      };

      return {
        kind: 'drawio',
        formats: [{ ext: 'drawio', label: 'draw.io diagram (.drawio)' }, { ext: 'png', label: 'PNG image' }, { ext: 'svg', label: 'SVG image' }],
        async export(ext) {
          if (ext === 'drawio') return Nova.text.enc(xml);
          const data = await exportFmt(ext === 'svg' ? 'svg' : 'png');
          if (data.startsWith('data:')) {
            const [head, body64] = data.split(',');
            return /base64/.test(head) ? Nova.b64.toBytes(body64) : Nova.text.enc(decodeURIComponent(body64));
          }
          return Nova.text.enc(data);
        },
        destroy() { window.removeEventListener('message', onMsg); clearTimeout(timeout); },
        ai: {
          kind: 'drawio',
          name: () => shell.name(),
          async context() { return { text: 'Diagram labels:\n' + labels().map((v) => '- ' + plain(v)).join('\n') + '\n\nDiagram XML (draw.io):\n' + xml.slice(0, 40000) }; },
          snapshot: () => xml,
          restore: (s) => { xml = s; load(xml); shell.dirty(); },
          async transform(instr, progress) {
            const d = new DOMParser().parseFromString(xml, 'application/xml');
            const cells = Array.from(d.getElementsByTagName('mxCell')).filter((c) => c.getAttribute('value') && plain(c.getAttribute('value')).trim());
            const map = {}; cells.forEach((c, i) => (map['c' + i] = c.getAttribute('value')));
            const pages = Array.from(d.getElementsByTagName('diagram')); pages.forEach((p, i) => p.getAttribute('name') && (map['p' + i] = p.getAttribute('name')));
            const res = await Nova.ai.transformMap(map, instr, progress, 'diagram labels');
            cells.forEach((c, i) => { if (typeof res['c' + i] === 'string') c.setAttribute('value', res['c' + i]); });
            pages.forEach((p, i) => { if (typeof res['p' + i] === 'string') p.setAttribute('name', res['p' + i]); });
            xml = new XMLSerializer().serializeToString(d);
            load(xml); shell.dirty();
          },
          actions: [
            { id: 'gen', label: '🔷 Generate diagram', run: async (status) => {
              const want = await Nova.prompt('Describe the diagram', '', 'e.g. org chart: CEO → 3 managers → teams', true);
              if (!want) return { message: 'Cancelled' };
              status('Drawing');
              const before = xml;
              const r = await Nova.ai.generate('drawio', want);
              xml = await normalizeXml(r.xml); load(xml); shell.dirty();
              return { message: 'Diagram generated ✓', undo: before, close: true };
            } },
            { id: 'extend', label: '➕ Extend diagram', run: async (status) => {
              const want = await Nova.prompt('What should be added or changed?', '', 'e.g. add an approval step after review', true);
              if (!want) return { message: 'Cancelled' };
              status('Updating');
              const before = xml;
              const r = await Nova.ai.generate('drawio', 'Modify this existing diagram as requested and return the COMPLETE updated <mxGraphModel>. Keep existing ids, positions and styles where possible. Request: ' + want, { context: xml });
              xml = await normalizeXml(r.xml); load(xml); shell.dirty();
              return { message: 'Diagram updated ✓', undo: before, close: true };
            } },
            { id: 'explain', label: '💡 Explain diagram', prompt: 'Explain this diagram step by step in plain language, then point out any missing steps, unclear labels or logical issues.' },
          ],
        },
      };
    },
  };
  Nova.drawioBlank = BLANK;
})();
