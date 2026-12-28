/* AnuarDoc AI — app: home, cloud & library browsers, editor shell, save flows, settings */
'use strict';
(function () {
  const { h, icon } = Nova;
  const EXT_FOR = { docx: 'docx', sheet: 'xlsx', slides: 'pptx', drawio: 'drawio', pdf: 'pdf', image: 'jpg' };
  const EDITOR_FOR = { docx: 'docx', text: 'docx', pdf: 'pdf', sheet: 'sheet', slides: 'slides', drawio: 'drawio', image: 'image' };

  /* ================================================================== open helpers */
  Nova.openDoc = async ({ name, bytes, source, path, type }) => {
    type = type || Nova.typeOf(name);
    if (Nova.ext(name) === 'doc') return Nova.modal({ title: 'OLD WORD FORMAT', body: 'Legacy .doc files cannot be edited. Open it in Word or Google Docs and save as .docx, or open the PDF version.', actions: [{ label: 'OK', primary: true, value: true }] });
    if (Nova.ext(name) === 'ppt') return Nova.toast('Legacy .ppt is not supported — save it as .pptx', 'err');
    if (!EDITOR_FOR[type]) return Nova.toast('This file type can’t be opened here', 'err');
    Nova.recents.add({ name, source, path: path || null, type });
    return Nova.go('editor', { doc: { name, bytes, source, path, type } });
  };
  /** Print any supported file: PDFs and pictures go straight to the printer, office files are rendered first. */
  Nova.printFile = async ({ name, bytes, source, path }) => {
    const type = Nova.typeOf(name);
    try {
      if (type === 'pdf') return Nova.native.printPdf(bytes, Nova.baseName(name));
      if (type === 'image') { Nova.loading('PREPARING PRINT'); const pdf = await Nova.imagesToPdf([bytes]); Nova.loading(false); return Nova.native.printPdf(pdf, Nova.baseName(name)); }
      if (!EDITOR_FOR[type]) return Nova.toast('This file type can’t be printed', 'err');
      const inst = await Nova.openDoc({ name, bytes, source, path });
      if (inst && inst.printNow) setTimeout(() => inst.printNow(), 400);
    } catch (e) { Nova.loading(false); Nova.error(e); }
  };
  async function printFromDevice() {
    try {
      const files = await Nova.native.openFiles(['application/pdf', Nova.types.docx.mime, Nova.types.sheet.mime, 'application/vnd.ms-excel', 'text/csv', Nova.types.slides.mime, 'image/*', 'text/plain', '*/*']);
      if (files.length) Nova.printFile({ name: files[0].name, bytes: files[0].bytes, source: 'device' });
    } catch (e) { Nova.error(e); }
  }

  Nova.openNew = (kind, init = {}) => {
    const ext = EXT_FOR[kind];
    let name = (init.name || 'Untitled').replace(/[\\/:*?"<>|]/g, ' ').trim();
    if (!name.toLowerCase().endsWith('.' + ext)) name += '.' + ext;
    return Nova.go('editor', { doc: { name, source: 'new', type: kind, init, dirty: !!(init.html || init.data || init.deck || init.xml || init.pages || init.images) } });
  };
  async function openRecent(r) {
    try {
      Nova.loading('OPENING');
      let bytes;
      if (r.source === 'cloud') bytes = await Nova.cloud.get(r.path);
      else if (r.source === 'lib') bytes = await Nova.library.read(r.name);
      else { Nova.loading(false); return Nova.toast('Open device files again from “Device”'); }
      Nova.loading(false);
      Nova.openDoc({ name: r.name, bytes, source: r.source, path: r.path });
    } catch (e) { Nova.loading(false); Nova.error(e); }
  }
  async function openFromDevice() {
    try {
      const files = await Nova.native.openFiles(['application/pdf', Nova.types.docx.mime, Nova.types.sheet.mime, 'application/vnd.ms-excel', 'text/csv', Nova.types.slides.mime, 'image/*', 'text/plain', 'application/xml', 'text/xml', 'application/octet-stream', '*/*']);
      if (!files.length) return;
      const f = files[0];
      Nova.openDoc({ name: f.name, bytes: f.bytes, source: 'device' });
    } catch (e) { Nova.error(e); }
  }
  async function startScan() {
    try {
      const r = await Nova.native.scan();
      if (!r || !r.pages.length) return;
      const stamp = new Date().toISOString().slice(0, 16).replace('T', ' ').replace(':', '');
      Nova.go('editor', { doc: { name: 'Scan ' + stamp + '.pdf', source: 'new', type: 'image', init: { pages: r.pages }, dirty: true } });
    } catch (e) { Nova.error(e); }
  }
  async function openPictures() {
    const files = await Nova.native.openFiles(['image/*'], true);
    if (!files.length) return;
    Nova.go('editor', { doc: { name: Nova.baseName(files[0].name) + '.jpg', source: 'new', type: 'image', init: { pages: files.map((f) => f.bytes) }, dirty: true } });
  }
  Nova.startScan = startScan;

  /* ================================================================== HOME */
  Nova.views.home = async ({ root, top }) => {
    Nova.topbar(top, { brand: true, back: false, actions: [Nova.iconBtn(icon.settings, 'Settings', () => Nova.go('settings'))] });
    const sc = h('div', { class: 'scroll' });
    const page = h('div', { class: 'home' });
    sc.append(page); root.append(sc);
    const tile = (label, sub, ic, color, fn) => h('button', { class: 'tile', style: { '--c': color }, onclick: () => { Nova.native.haptic(); fn(); } }, h('span', { class: 'ic', html: ic }), h('b', null, label), sub ? h('small', null, sub) : null);
    const recentList = h('div', { class: 'list' });
    const statusRow = h('div', { class: 'status' });

    page.append(
      h('div', { class: 'hero' },
        h('h1', null, 'ANUAR', h('span', null, '//'), 'DOC'),
        h('p', null, 'Intelligent office for PDF, Word, Excel, Slides & draw.io — with Claude as your assistant for writing, translating and scanning.'),
        statusRow),
      h('div', { class: 'section-h' }, 'Create'),
      h('div', { class: 'tiles' },
        tile('Document', 'Word .docx', icon.doc, Nova.types.docx.c, () => Nova.openNew('docx', { name: 'New document', html: '<h1>Title</h1><p></p>' })),
        tile('Spreadsheet', 'Excel .xlsx', icon.sheet, Nova.types.sheet.c, () => Nova.openNew('sheet', { name: 'New spreadsheet' })),
        tile('Slides', 'PowerPoint', icon.slides, Nova.types.slides.c, () => Nova.openNew('slides', { name: 'New presentation' })),
        tile('Diagram', 'draw.io', icon.diagram, Nova.types.drawio.c, () => Nova.openNew('drawio', { name: 'New diagram' })),
        tile('PDF', 'from pictures', icon.pdf, Nova.types.pdf.c, async () => { const f = await Nova.native.openFiles(['image/*'], true); if (f.length) Nova.openNew('pdf', { name: Nova.baseName(f[0].name), images: f.map((x) => x.bytes) }); }),
        tile('Scan', 'documents', icon.scan, '#22e4ff', startScan)),
      h('button', { class: 'btn primary block', style: { marginTop: '14px', height: '50px', fontFamily: 'var(--display)', letterSpacing: '.12em', fontSize: '12.5px' }, onclick: () => Nova.ai.open({ mode: 'docx' }) }, '✦ CREATE WITH INTELLIGENCE'),
      h('div', { class: 'section-h' }, 'Open'),
      h('div', { class: 'tiles' },
        tile('Cloud', Nova.cloud.label(), icon.cloud, '#22e4ff', () => Nova.go('cloud', { path: '/' })),
        tile('Device', 'phone storage', icon.device, '#8b5cff', openFromDevice),
        tile('Library', 'in this app', icon.library, '#ff3df2', () => Nova.go('library')),
        tile('Picture', 'read with AI', icon.image, Nova.types.image.c, openPictures),
        tile('Print', 'any document', icon.print, '#6bffb8', printFromDevice)),
      h('div', { class: 'section-h' }, 'Recent'),
      recentList);

    function refresh() {
      statusRow.innerHTML = '';
      const key = Nova.ai.hasKey();
      statusRow.append(
        h('button', { class: 'chip act', onclick: () => Nova.go('settings') }, h('span', { class: 'dot ' + (key ? 'ok' : 'warn') }), key ? 'Claude • ' + (Nova.settings.get('model') || '').replace('claude-', '') : 'Add Claude API key'),
        h('span', { class: 'chip' }, h('span', { class: 'dot ok' }), Nova.cloud.label()),
        h('span', { class: 'chip' }, '🌐 ' + Nova.settings.get('lang')));
      recentList.innerHTML = '';
      const rec = Nova.recents.list().filter((r) => r.source !== 'device').slice(0, 12);
      if (!rec.length) recentList.append(h('div', { class: 'empty' }, 'Files you open from the cloud or library appear here.'));
      for (const r of rec) {
        const t = Nova.types[r.type] || Nova.types.other;
        const row = h('div', { class: 'row', style: { '--c': t.c }, onclick: () => openRecent(r) },
          h('span', { class: 'fic', html: Nova.fileIcon(r.type) }),
          h('div', { class: 'meta' }, h('b', null, r.name), h('small', null, (r.source === 'cloud' ? '☁ ' + Nova.cloud.label() + (r.path || '') : '📚 Library') + ' • ' + Nova.fmtDate(r.t))),
          Nova.iconBtn(icon.close, 'Remove', (e) => { e.stopPropagation(); Nova.recents.remove(r); refresh(); }));
        recentList.append(row);
      }
    }
    refresh();
    return { show: refresh };
  };

  /* ================================================================== CLOUD */
  function fileRow(item, onOpen, onMenu) {
    const t = Nova.types[item.type] || Nova.types.other;
    return h('div', { class: 'row', style: { '--c': t.c }, onclick: onOpen },
      h('span', { class: 'fic', html: Nova.fileIcon(item.type) }),
      h('div', { class: 'meta' }, h('b', null, item.name), h('small', null, item.isDir ? 'Folder' : [Nova.fmtSize(item.size), Nova.fmtDate(item.mtime)].filter(Boolean).join(' • '))),
      onMenu ? Nova.iconBtn(icon.menu, 'More', (e) => { e.stopPropagation(); onMenu(); }) : null);
  }

  Nova.views.cloud = async ({ root, top, params }) => {
    const path = params.path || '/';
    Nova.native.pref('lastCloudDir', path);
    const parts = path.split('/').filter(Boolean);
    Nova.topbar(top, { title: Nova.cloud.label(), sub: path === '/' ? 'Shared folder' : parts[parts.length - 1], actions: [Nova.iconBtn(icon.refresh, 'Refresh', () => load())] });
    const crumbs = h('div', { class: 'crumbs' });
    const go = (p) => Nova.go('cloud', { path: p }, { replace: true });
    crumbs.append(h('button', { onclick: () => go('/') }, '☁ root'));
    parts.forEach((p, i) => { crumbs.append(' / ', h('button', { onclick: () => go('/' + parts.slice(0, i + 1).join('/')) }, p)); });
    const list = h('div', { class: 'list pad' });
    const actions = h('div', { class: 'bar-actions' },
      h('button', { class: 'btn sm', onclick: upload }, h('span', { html: icon.upload }), 'Upload'),
      h('button', { class: 'btn sm', onclick: newFolder }, h('span', { html: icon.folderPlus }), 'New folder'),
      h('button', { class: 'btn sm', onclick: () => newHere() }, h('span', { html: icon.plus }), 'New file'));
    root.append(h('div', { class: 'scroll' }, crumbs, actions, list));

    async function load() {
      list.innerHTML = '';
      list.append(h('div', { class: 'empty' }, 'Connecting to ' + Nova.cloud.label() + '…'));
      try {
        const items = await Nova.cloud.list(path);
        list.innerHTML = '';
        if (!items.length) list.append(h('div', { class: 'empty' }, 'This folder is empty.'));
        for (const it of items) list.append(fileRow(it, () => open(it), () => menu(it)));
      } catch (e) {
        list.innerHTML = '';
        list.append(h('div', { class: 'empty' }, h('div', null, '⚠ ' + e.message), h('div', { class: 'hint', style: { marginTop: '8px' } }, 'Check your internet connection and the share link / password in Settings.'),
          h('div', { style: { marginTop: '12px' } }, h('button', { class: 'btn sm', onclick: () => Nova.go('settings') }, 'Open Settings'))));
      }
    }
    async function open(it) {
      if (it.isDir) return Nova.go('cloud', { path: it.path });
      try { Nova.loading('DOWNLOADING'); const bytes = await Nova.cloud.get(it.path); Nova.loading(false); Nova.openDoc({ name: it.name, bytes, source: 'cloud', path: it.path }); }
      catch (e) { Nova.loading(false); Nova.error(e); }
    }
    async function menu(it) {
      const a = await Nova.choose(it.name, [
        ...(it.isDir ? [] : [{ label: 'Print', icon: icon.print, value: 'print' }, { label: 'Save to device', icon: icon.download, value: 'dl' }, { label: 'Share', icon: icon.share, value: 'share' }, { label: 'Copy to library', icon: icon.library, value: 'lib' }]),
        { label: 'Rename', icon: icon.edit, value: 'ren' }, { label: 'Delete', icon: icon.trash, value: 'del', color: '#ff5470' }]);
      try {
        if (a === 'print') {
          Nova.loading('DOWNLOADING'); const b = await Nova.cloud.get(it.path); Nova.loading(false);
          Nova.printFile({ name: it.name, bytes: b, source: 'cloud', path: it.path });
        } else if (a === 'dl' || a === 'share' || a === 'lib') {
          Nova.loading('DOWNLOADING'); const b = await Nova.cloud.get(it.path); Nova.loading(false);
          if (a === 'dl') await Nova.native.saveToDevice(it.name, Nova.mimeOf(it.name), b);
          else if (a === 'share') Nova.native.share(it.name, Nova.mimeOf(it.name), b);
          else { await Nova.library.write(it.name, b); Nova.toast('Copied to library', 'ok'); }
        } else if (a === 'ren') {
          const n = await Nova.prompt('Rename', it.name); if (!n || n === it.name) return;
          await Nova.cloud.move(it.path, path.replace(/\/$/, '') + '/' + n); load();
        } else if (a === 'del') {
          if (!(await Nova.confirm('Delete?', `Delete “${it.name}” from the cloud?`, 'Delete', true))) return;
          await Nova.cloud.remove(it.path); load();
        }
      } catch (e) { Nova.loading(false); Nova.error(e); }
    }
    async function upload() {
      const files = await Nova.native.openFiles([], true);
      if (!files.length) return;
      try {
        for (let i = 0; i < files.length; i++) { Nova.loading(`UPLOADING ${i + 1}/${files.length}`); await Nova.cloud.put(path.replace(/\/$/, '') + '/' + files[i].name, files[i].bytes, files[i].mime); }
        Nova.loading(false); Nova.toast('Uploaded ✓', 'ok'); load();
      } catch (e) { Nova.loading(false); Nova.error(e); }
    }
    async function newFolder() {
      const n = await Nova.prompt('New folder name', 'New folder'); if (!n) return;
      try { await Nova.cloud.mkdir(path.replace(/\/$/, '') + '/' + n); load(); } catch (e) { Nova.error(e); }
    }
    async function newHere() {
      const k = await Nova.choose('New file in this folder', [
        { label: 'Document', icon: icon.doc, color: Nova.types.docx.c, value: 'docx' }, { label: 'Spreadsheet', icon: icon.sheet, color: Nova.types.sheet.c, value: 'sheet' },
        { label: 'Slides', icon: icon.slides, color: Nova.types.slides.c, value: 'slides' }, { label: 'Diagram', icon: icon.diagram, color: Nova.types.drawio.c, value: 'drawio' }]);
      if (k) { Nova.native.pref('lastCloudDir', path); Nova.openNew(k, { name: 'Untitled', html: k === 'docx' ? '<p></p>' : undefined }); }
    }
    load();
    return { show: load };
  };

  /* ================================================================== LIBRARY */
  Nova.views.library = async ({ root, top }) => {
    Nova.topbar(top, { title: 'Library', sub: 'Saved privately in this app' });
    const list = h('div', { class: 'list pad', style: { paddingTop: '14px' } });
    root.append(h('div', { class: 'scroll' }, list));
    async function load() {
      list.innerHTML = '';
      const items = await Nova.library.list();
      if (!items.length) list.append(h('div', { class: 'empty' }, 'Nothing here yet. Use “Save as → App library” in any editor.'));
      for (const it of items) {
        const item = { ...it, type: Nova.typeOf(it.name) };
        list.append(fileRow(item, async () => { try { Nova.openDoc({ name: it.name, bytes: await Nova.library.read(it.name), source: 'lib' }); } catch (e) { Nova.error(e); } }, async () => {
          const a = await Nova.choose(it.name, [{ label: 'Print', icon: icon.print, value: 'print' }, { label: 'Save to device', icon: icon.download, value: 'dl' }, { label: 'Upload to cloud', icon: icon.upload, value: 'up' }, { label: 'Share', icon: icon.share, value: 'share' }, { label: 'Delete', icon: icon.trash, value: 'del', color: '#ff5470' }]);
          try {
            if (!a) return;
            const b = a === 'del' ? null : await Nova.library.read(it.name);
            if (a === 'print') Nova.printFile({ name: it.name, bytes: b, source: 'lib' });
            if (a === 'dl') await Nova.native.saveToDevice(it.name, Nova.mimeOf(it.name), b);
            if (a === 'share') Nova.native.share(it.name, Nova.mimeOf(it.name), b);
            if (a === 'up') { const dir = await Nova.pickCloudFolder(); if (dir == null) return; Nova.loading('UPLOADING'); await Nova.cloud.put(dir.replace(/\/$/, '') + '/' + it.name, b); Nova.loading(false); Nova.toast('Uploaded ✓', 'ok'); }
            if (a === 'del' && (await Nova.confirm('Delete?', `Delete “${it.name}”?`, 'Delete', true))) { await Nova.library.remove(it.name); load(); }
          } catch (e) { Nova.loading(false); Nova.error(e); }
        }));
      }
    }
    load();
    return { show: load };
  };

  /* ================================================================== cloud folder picker */
  Nova.pickCloudFolder = (start) => new Promise((resolve) => {
    let path = start || Nova.native.pref('lastCloudDir') || '/';
    const label = h('div', { class: 'hint', style: { fontFamily: 'var(--mono)' } });
    const list = h('div', { class: 'opt-list', style: { maxHeight: '45vh', overflowY: 'auto' } });
    let done = false;
    const load = async () => {
      label.textContent = '☁ ' + path;
      list.innerHTML = '<div class="hint">Loading…</div>';
      try {
        const items = (await Nova.cloud.list(path)).filter((i) => i.isDir);
        list.innerHTML = '';
        if (path !== '/') list.append(h('button', { class: 'opt', onclick: () => { path = path.replace(/\/[^/]+\/?$/, '') || '/'; load(); } }, h('span', { class: 'fic', html: icon.back }), h('b', null, '.. (up)')));
        for (const f of items) list.append(h('button', { class: 'opt', onclick: () => { path = f.path; load(); } }, h('span', { class: 'fic', html: icon.folder }), h('b', null, f.name)));
        if (!items.length) list.append(h('div', { class: 'hint' }, 'No sub-folders'));
      } catch (e) { list.innerHTML = ''; list.append(h('div', { class: 'hint' }, '⚠ ' + e.message)); }
    };
    Nova.modal({
      title: 'CHOOSE CLOUD FOLDER', body: h('div', { class: 'body' }, label, list),
      actions: [{ label: 'Cancel', value: null }, { label: 'Save here', primary: true, value: () => path }],
    }).then((v) => { if (!done) { done = true; if (v != null) Nova.native.pref('lastCloudDir', v); resolve(v); } });
    load();
  });

  /* ================================================================== EDITOR SHELL */
  Nova.views.editor = async ({ root, top, params }) => {
    const d = params.doc;
    let name = d.name;
    let dirty = !!d.dirty;
    const type = d.type || Nova.typeOf(name);
    const edKey = EDITOR_FOR[type];
    let inst = null;

    const titleEl = Nova.topbar(top, { title: '' });
    const sub = () => (d.source === 'cloud' ? '☁ ' + Nova.cloud.label() + (d.path || '') : d.source === 'lib' ? '📚 Library' : d.source === 'device' ? '📱 Device copy — use Save as' : '✦ New — not saved yet');
    const updateTitle = () => {
      titleEl.innerHTML = '';
      titleEl.append(document.createTextNode(name));
      if (dirty) titleEl.append(h('span', { class: 'dirty' }));
      titleEl.append(h('small', null, sub()));
    };
    titleEl.addEventListener('click', rename);
    top.append(
      Nova.iconBtn(icon.print, 'Print', () => printDoc()),
      Nova.iconBtn(icon.save, 'Save', () => save(false)),
      Nova.iconBtn(icon.menu, 'More', menu));
    updateTitle();

    const container = h('div', { class: 'editor' });
    root.append(container);
    const shell = {
      name: () => name,
      dirty: () => { if (!dirty) { dirty = true; updateTitle(); } },
      save: () => save(false),
    };
    Nova.loading('OPENING');
    try {
      inst = await Nova.editors[edKey].mount(container, d, shell);
    } catch (e) {
      Nova.loading(false);
      console.error(e);
      container.append(h('div', { class: 'overlay-msg' }, h('div', null, h('h3', null, 'Cannot open this file'), h('p', { class: 'hint' }, e.message))));
      return { canLeave: async () => true };
    }
    Nova.loading(false);
    d.bytes = null; // free memory; the editor owns the content now

    async function rename() {
      const n = await Nova.prompt('Rename', Nova.baseName(name));
      if (!n) return;
      const newName = n.replace(/[\\/:*?"<>|]/g, ' ').trim() + '.' + Nova.ext(name);
      if (d.source === 'cloud' && d.path) {
        try {
          if (!dirty || (await Nova.confirm('Rename in cloud?', 'The file will be renamed in the shared folder.', 'Rename'))) {
            const np = d.path.replace(/[^/]+$/, newName);
            await Nova.cloud.move(d.path, np); d.path = np;
          }
        } catch (e) { return Nova.error(e); }
      }
      name = newName; updateTitle();
    }

    const aliases = { xml: 'drawio', jpeg: 'jpg', dio: 'drawio' };
    const fmtFor = (ext) => inst.formats.find((f) => f.ext === (aliases[ext] || ext) && !f.print);

    async function save(asNew) {
      if (inst.beforeSave) inst.beforeSave();
      const ext = Nova.ext(name);
      const canSameFormat = !!fmtFor(ext) && !(inst.exportName && inst.exportName(ext));
      if (!asNew && canSameFormat && (d.source === 'cloud' || d.source === 'lib')) {
        try {
          Nova.loading('SAVING');
          const bytes = await inst.export(fmtFor(ext).ext);
          if (d.source === 'cloud') await Nova.cloud.put(d.path, bytes, Nova.mimeOf(name));
          else await Nova.library.write(name, bytes);
          Nova.loading(false);
          dirty = false; updateTitle();
          Nova.toast(d.source === 'cloud' ? 'Saved to ' + Nova.cloud.label() + ' ✓' : 'Saved ✓', 'ok');
          Nova.recents.add({ name, source: d.source, path: d.path || null, type });
        } catch (e) { Nova.loading(false); Nova.error(e); }
        return;
      }
      return saveAs();
    }

    async function saveAs() {
      const curExt = Nova.ext(name);
      let fmt = fmtFor(curExt) || inst.formats.find((f) => f.ext === inst.defaultExt) || inst.formats[0];
      const nameIn = h('input', { value: Nova.baseName(name) });
      const seg = h('div', { class: 'seg' });
      for (const f of inst.formats) seg.append(h('button', { class: f === fmt ? 'on' : '', onclick: (e) => { fmt = f; seg.querySelectorAll('button').forEach((b) => b.classList.toggle('on', b === e.currentTarget)); } }, f.ext.toUpperCase()));
      const dests = h('div', { class: 'opt-list' });
      const lastDir = Nova.native.pref('lastCloudDir') || '/';
      const dest = await Nova.modal({
        title: 'SAVE AS',
        body: h('div', { class: 'body' }, h('div', { class: 'field' }, h('label', null, 'File name'), nameIn), h('div', { class: 'field' }, h('label', null, 'Format'), seg), h('div', { class: 'field' }, h('label', null, 'Save to'), dests)),
        onOpen: (box, close) => {
          const opt = (label, s, ic, c, v) => dests.append(h('button', { class: 'opt', style: { '--c': c }, onclick: () => close(v) }, h('span', { class: 'fic', html: ic }), h('span', null, h('b', null, label), h('small', null, s))));
          opt(Nova.cloud.label(), 'Cloud folder ' + (d.source === 'cloud' && d.path ? d.path.replace(/[^/]+$/, '') : lastDir), icon.cloud, '#22e4ff', 'cloud');
          opt('Choose cloud folder…', 'Browse the shared folder', icon.folder, '#22e4ff', 'cloudPick');
          opt('This device', 'Downloads, Drive, any folder', icon.device, '#8b5cff', 'device');
          opt('App library', 'Private storage in AnuarDoc', icon.library, '#ff3df2', 'lib');
          opt('Share…', 'WhatsApp, email, Telegram…', icon.share, '#6bffb8', 'share');
        },
      });
      if (!dest) return;
      const base = (nameIn.value || 'Untitled').replace(/[\\/:*?"<>|]/g, ' ').trim();
      if (fmt.print) { inst.print(); Nova.toast('Choose “Save as PDF” as the printer'); return; }
      let fname = base + '.' + fmt.ext;
      if (inst.exportName) { const en = inst.exportName(fmt.ext); if (en) fname = base + '.' + Nova.ext(en); }
      try {
        Nova.loading('EXPORTING');
        const bytes = await inst.export(fmt.ext);
        const mime = Nova.mimeOf(fname);
        if (dest === 'cloud' || dest === 'cloudPick') {
          let dir = d.source === 'cloud' && d.path ? d.path.replace(/[^/]+$/, '') : lastDir;
          if (dest === 'cloudPick') { Nova.loading(false); dir = await Nova.pickCloudFolder(dir); if (dir == null) return; Nova.loading('UPLOADING'); }
          const path = dir.replace(/\/$/, '') + '/' + fname;
          if (!(d.source === 'cloud' && d.path === path) && (await Nova.cloud.exists(path))) {
            Nova.loading(false);
            if (!(await Nova.confirm('Replace file?', `“${fname}” already exists in this folder. Replace it?`, 'Replace', true))) return;
            Nova.loading('UPLOADING');
          }
          await Nova.cloud.put(path, bytes, mime);
          if (fmtFor(fmt.ext) && fmt.ext === (aliases[Nova.ext(fname)] || Nova.ext(fname))) { d.source = 'cloud'; d.path = path; name = fname; dirty = false; }
          Nova.recents.add({ name: fname, source: 'cloud', path, type: Nova.typeOf(fname) });
          Nova.toast('Saved to ' + Nova.cloud.label() + ' ✓', 'ok');
        } else if (dest === 'lib') {
          await Nova.library.write(fname, bytes);
          d.source = 'lib'; d.path = null; name = fname; dirty = false;
          Nova.recents.add({ name: fname, source: 'lib', type: Nova.typeOf(fname) });
          Nova.toast('Saved to library ✓', 'ok');
        } else if (dest === 'device') {
          Nova.loading(false);
          if (await Nova.native.saveToDevice(fname, mime, bytes)) { dirty = false; Nova.toast('Saved ✓', 'ok'); }
        } else if (dest === 'share') {
          Nova.native.share(fname, mime, bytes);
        }
        Nova.loading(false);
        updateTitle();
      } catch (e) { Nova.loading(false); Nova.error(e); }
    }

    async function printDoc() {
      try {
        if (inst.beforeSave) inst.beforeSave();
        if (inst.print) { inst.print(); return; }
        const pdfFmt = inst.formats.find((f) => f.ext === 'pdf' && !f.print);
        if (pdfFmt) {
          Nova.loading('PREPARING PRINT');
          const bytes = await inst.export('pdf');
          Nova.loading(false);
          Nova.native.printPdf(bytes, Nova.baseName(name));
          return;
        }
        if (inst.formats.some((f) => f.ext === 'png')) {
          Nova.loading('PREPARING PRINT');
          const png = await inst.export('png');
          Nova.loading(false);
          Nova.printDoc(Nova.baseName(name), `<img src="data:image/png;base64,${Nova.b64.fromBytes(png)}" style="max-width:100%">`, 'body{margin:0;text-align:center}@page{size:A4;margin:10mm}');
          return;
        }
        Nova.toast('Printing is not available for this file', 'err');
      } catch (e) { Nova.loading(false); Nova.error(e); }
    }

    async function menu() {
      const items = [
        { label: 'Save as / Export…', sub: inst.formats.map((f) => f.ext.toUpperCase()).join(' • '), icon: icon.download, value: 'saveas' },
        { label: 'Share', sub: 'Send a copy', icon: icon.share, value: 'share' },
      ];
      items.push({ label: 'Print', sub: 'Printer, or “Save as PDF”', icon: icon.print, value: 'print' });
      items.push({ label: 'Intelligence: recommendations', sub: 'Translation & edit suggestions', icon: icon.spark, value: 'rec', color: '#8b5cff' });
      items.push({ label: 'Rename', icon: icon.edit, value: 'ren' });
      const a = await Nova.choose(name, items);
      if (a === 'saveas') saveAs();
      else if (a === 'share') {
        try {
          const ext = fmtFor(Nova.ext(name)) ? fmtFor(Nova.ext(name)).ext : inst.formats.find((f) => !f.print).ext;
          Nova.loading('PREPARING'); const b = await inst.export(ext); Nova.loading(false);
          const en = inst.exportName && inst.exportName(ext);
          const fname = Nova.baseName(name) + '.' + (en ? Nova.ext(en) : ext);
          Nova.native.share(fname, Nova.mimeOf(fname), b);
        } catch (e) { Nova.loading(false); Nova.error(e); }
      } else if (a === 'print') printDoc();
      else if (a === 'rec') Nova.ai.open({ recommend: true });
      else if (a === 'ren') rename();
    }

    return {
      ai: inst.ai,
      printNow: printDoc,
      async canLeave() {
        if (!dirty) return true;
        const r = await Nova.modal({ title: 'UNSAVED CHANGES', body: h('div', { class: 'hint', style: { fontSize: '14px' } }, `Save changes to “${name}”?`), actions: [{ label: 'Discard', value: 'discard', danger: true }, { label: 'Cancel', value: null }, { label: 'Save', value: 'save', primary: true }] });
        if (r === 'discard') return true;
        if (r === 'save') { await save(false); return !dirty; }
        return false;
      },
      destroy() { if (inst && inst.destroy) inst.destroy(); },
    };
  };

  /* ================================================================== SETTINGS */
  Nova.views.settings = async ({ root, top }) => {
    Nova.topbar(top, { title: 'Settings', sub: 'Intelligence • Cloud • Profile' });
    const S = Nova.settings;
    const field = (label, inputEl, hint) => h('div', { class: 'field' }, h('label', null, label), inputEl, hint ? h('div', { class: 'hint', style: { marginTop: '6px' } }, hint) : null);
    const key = h('input', { type: 'password', value: S.get('apiKey'), placeholder: 'sk-ant-…', autocomplete: 'off', autocapitalize: 'off', spellcheck: 'false' });
    const showKey = h('button', { class: 'btn sm ghost', onclick: () => { key.type = key.type === 'password' ? 'text' : 'password'; } }, 'Show');
    const model = h('select', null, ...Nova.ai.MODELS.map((m) => h('option', { value: m.id }, m.label)), h('option', { value: '__custom' }, 'Custom model ID…'));
    const custom = h('input', { placeholder: 'e.g. claude-sonnet-5-5', value: S.get('model') });
    const known = Nova.ai.MODELS.some((m) => m.id === S.get('model'));
    model.value = known ? S.get('model') : '__custom';
    custom.style.display = known ? 'none' : '';
    model.addEventListener('change', () => { custom.style.display = model.value === '__custom' ? '' : 'none'; if (model.value !== '__custom') custom.value = model.value; });
    const lang = h('select', null, ...Nova.ai.LANGS.map((l) => h('option', { value: l }, l)));
    lang.value = S.get('lang');
    const cloudUrl = h('input', { value: S.get('cloudUrl'), placeholder: 'https://…/s/TOKEN', autocapitalize: 'off', spellcheck: 'false' });
    const cloudPass = h('input', { type: 'password', value: S.get('cloudPass'), placeholder: '(only if the link has a password)' });
    const author = h('input', { value: S.get('author'), placeholder: 'Your name (document author)' });
    const upRepo = h('input', { value: S.get('updateRepo'), placeholder: Nova.updater.builtInRepo() || 'owner/repository', autocapitalize: 'off', spellcheck: 'false' });
    const ghToken = h('input', { type: 'password', value: S.get('ghToken'), placeholder: '(only for a private repository)', autocapitalize: 'off', spellcheck: 'false' });
    const autoUp = h('select', null, h('option', { value: 'on' }, 'Check automatically when the app opens'), h('option', { value: 'off' }, 'Only when I tap “Check for updates”'));
    autoUp.value = S.get('autoUpdate');
    const upStatus = h('div', { class: 'hint' });
    const aiStatus = h('div', { class: 'hint' }), cloudStatus = h('div', { class: 'hint' });

    const persist = () => {
      S.set('apiKey', key.value.trim());
      S.set('model', model.value === '__custom' ? (custom.value.trim() || 'claude-sonnet-5-5') : model.value);
      S.set('lang', lang.value);
      S.set('cloudUrl', cloudUrl.value.trim());
      S.set('cloudPass', cloudPass.value);
      S.set('author', author.value.trim());
      S.set('updateRepo', upRepo.value.trim());
      S.set('ghToken', ghToken.value.trim());
      S.set('autoUpdate', autoUp.value);
      Nova.cloud._ep = null;
    };
    [key, model, custom, lang, cloudUrl, cloudPass, author, upRepo, ghToken, autoUp].forEach((x) => x.addEventListener('change', persist));

    root.append(h('div', { class: 'scroll' }, h('div', { class: 'settings' },
      h('div', { class: 'card' }, h('h4', null, '✦ CLAUDE INTELLIGENCE'),
        field('Anthropic API key', h('div', { class: 'inline' }, h('div', { style: { flex: 1 } }, key), showKey), 'Create a key at console.anthropic.com → API keys. It is stored only on this phone.'),
        field('Model', model), custom,
        field('Default translation language', lang),
        h('div', { class: 'inline' }, h('button', { class: 'btn sm primary', onclick: async () => {
          persist(); aiStatus.textContent = 'Testing…';
          try { const r = await Nova.ai.call({ maxTokens: 30, messages: [{ role: 'user', content: 'Reply with exactly: ANUAR ONLINE' }] }); aiStatus.textContent = '✓ Connected — ' + r.trim(); } catch (e) { aiStatus.textContent = '⚠ ' + e.message; }
        } }, 'Test connection')), aiStatus),
      h('div', { class: 'card' }, h('h4', null, '☁ CLOUD FOLDER'),
        field('Share link (Nextcloud / ownCloud)', cloudUrl, 'Files are opened from and saved back to this shared folder. The link owner must allow “upload and editing” for saving to work.'),
        field('Share password', cloudPass),
        h('div', { class: 'inline' }, h('button', { class: 'btn sm primary', onclick: async () => {
          persist(); cloudStatus.textContent = 'Connecting…';
          try { const r = await Nova.cloud.test(); cloudStatus.textContent = `✓ Connected — ${r.count} item(s) in the root folder`; } catch (e) { cloudStatus.textContent = '⚠ ' + e.message; }
        } }, 'Test cloud'), h('button', { class: 'btn sm', onclick: () => { cloudUrl.value = Nova.settings.defaults.cloudUrl; persist(); } }, 'Reset link')), cloudStatus),
      h('div', { class: 'card' }, h('h4', null, '⟳ APP UPDATES'),
        h('div', { class: 'hint', style: { fontSize: '14px', color: 'var(--text)' } }, `Installed: v1.0.${Nova.updater.current() || '—'}`),
        field('Update source (GitHub repository)', upRepo, Nova.updater.builtInRepo() ? `Leave empty to use ${Nova.updater.builtInRepo()} (where this APK was built).` : 'Format: owner/repository'),
        field('GitHub token', ghToken, 'Needed only if the repository is private: a fine-grained token with read access to “Contents”.'),
        field('Automatic check', autoUp),
        h('div', { class: 'inline' }, h('button', { class: 'btn sm primary', onclick: async () => {
          persist(); upStatus.textContent = 'Checking GitHub…';
          const r = await Nova.updater.check();
          upStatus.textContent = !r ? '' : r.error ? '⚠ ' + r.error : r.upToDate ? `✓ Up to date — newest release is ${r.rel.name}` : r.available ? `New version: ${r.rel.name}` : '';
        } }, 'Check for updates')), upStatus),
      h('div', { class: 'card' }, h('h4', null, '◎ PROFILE'), field('Author name', author)),
      h('div', { class: 'card' }, h('h4', null, 'ⓘ ABOUT'),
        h('div', { class: 'hint' }, `AnuarDoc AI ${Nova.native.version()} • PDF, Word, Excel, PowerPoint, draw.io, scanner. AI by Anthropic Claude. Diagram editing uses diagrams.net (needs internet).`)))));
    return { destroy: persist, hide: persist };
  };

  /* ================================================================== boot & native hooks */
  window.NovaApp = {
    back() { Nova.back().then((handled) => { if (!handled && Nova.isNative) { /* nothing more to go back to: let Android close */ window.NovaNative.toast('Press back again to exit'); window.__exitArmed = true; setTimeout(() => (window.__exitArmed = false), 2000); } }); return !window.__exitArmed; },
    onIncoming(id) {
      try {
        const r = JSON.parse(window.NovaNative.take(id));
        const f = r && r.files && r.files[0];
        if (f) Nova.openDoc({ name: f.name, bytes: Nova.b64.toBytes(f.b64), source: 'device' });
      } catch (e) { Nova.error(e); }
    },
  };

  window.addEventListener('error', (e) => console.error('Uncaught', e.message, e.filename, e.lineno));
  window.addEventListener('unhandledrejection', (e) => console.error('Unhandled', e.reason));
  document.addEventListener('DOMContentLoaded', () => { Nova.go('home'); Nova.updater.autoCheck(); });
})();
