/* AnuarDoc AI — cloud: WebDAV client for a Nextcloud / ownCloud public share link
   (e.g. https://cloud.example.com/s/AbC123xyz). Requests go through the native
   bridge, so there are no CORS restrictions inside the app. */
'use strict';
(function () {
  const basic = (u, p) => 'Basic ' + btoa(unescape(encodeURIComponent(u + ':' + p)));
  const encPath = (p) => (p || '/').split('/').map((s) => encodeURIComponent(s)).join('/');
  const PROPFIND_BODY = '<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:displayname/><d:getcontentlength/><d:getlastmodified/><d:resourcetype/><d:getcontenttype/><d:getetag/></d:prop></d:propfind>';

  const cloud = {
    _ep: null,
    _key: '',

    info() {
      const url = Nova.settings.get('cloudUrl') || '';
      try {
        const u = new URL(url);
        const i = u.pathname.indexOf('/s/');
        if (i < 0) return null;
        const token = u.pathname.slice(i + 3).split('/')[0];
        const prefix = u.pathname.slice(0, i).replace(/\/index\.php$/, '');
        return { base: u.origin + prefix, token, host: u.host, url };
      } catch (e) { return null; }
    },

    label() { const i = cloud.info(); return i ? i.host : 'Cloud'; },

    candidates() {
      const i = cloud.info();
      if (!i) throw new Error('Cloud share link is not set (Settings → Cloud).');
      const pass = Nova.settings.get('cloudPass') || '';
      return [
        { url: i.base + '/public.php/dav/files/' + i.token, auth: pass ? basic('anonymous', pass) : null },
        { url: i.base + '/public.php/webdav', auth: basic(i.token, pass) },
        { url: i.base + '/remote.php/dav/public-files/' + i.token, auth: pass ? basic('public', pass) : null },
      ];
    },

    headers(ep, extra) {
      const h = Object.assign({ 'X-Requested-With': 'XMLHttpRequest' }, extra || {});
      if (ep.auth) h.Authorization = ep.auth;
      return h;
    },

    async endpoint() {
      const key = Nova.settings.get('cloudUrl') + '|' + Nova.settings.get('cloudPass');
      if (cloud._ep && cloud._key === key) return cloud._ep;
      let lastErr = null;
      for (const ep of cloud.candidates()) {
        try {
          const r = await Nova.native.http({ method: 'PROPFIND', url: ep.url + '/', headers: cloud.headers(ep, { Depth: '0', 'Content-Type': 'application/xml' }), body: PROPFIND_BODY });
          if (r.status === 207) { cloud._ep = ep; cloud._key = key; return ep; }
          if (r.status === 401) lastErr = new Error('This share needs a password. Add it in Settings → Cloud.');
          else if (!lastErr) lastErr = new Error('Cloud responded HTTP ' + r.status);
        } catch (e) { lastErr = e; }
      }
      throw lastErr || new Error('Cannot reach the cloud share');
    },

    url(ep, path) { return path === '#file' ? ep.url : ep.url + encPath(path); },

    async list(path = '/') {
      const ep = await cloud.endpoint();
      if (!path.endsWith('/')) path += '/';
      const r = await Nova.native.http({ method: 'PROPFIND', url: cloud.url(ep, path), headers: cloud.headers(ep, { Depth: '1', 'Content-Type': 'application/xml' }), body: PROPFIND_BODY });
      if (r.status !== 207) throw new Error('Cannot list folder (HTTP ' + r.status + ')');
      const doc = new DOMParser().parseFromString(r.text, 'application/xml');
      const D = 'DAV:';
      const basePath = decodeURIComponent(new URL(ep.url).pathname).replace(/\/$/, '');
      const items = [];
      const all = doc.getElementsByTagNameNS(D, 'response');
      if (path === '/' && all.length === 1 && !all[0].getElementsByTagNameNS(D, 'collection').length) {
        // The link shares a single file, not a folder
        const dn = all[0].getElementsByTagNameNS(D, 'displayname')[0];
        const name = (dn && dn.textContent) || 'Shared file';
        const len = all[0].getElementsByTagNameNS(D, 'getcontentlength')[0];
        return [{ name, path: '#file', isDir: false, size: len ? parseInt(len.textContent, 10) : null, mtime: 0, type: Nova.typeOf(name) }];
      }
      for (const resp of all) {
        const hrefEl = resp.getElementsByTagNameNS(D, 'href')[0];
        if (!hrefEl) continue;
        let href = hrefEl.textContent;
        try { href = new URL(href, ep.url).pathname; } catch (e) {}
        href = decodeURIComponent(href);
        let rel = href.startsWith(basePath) ? href.slice(basePath.length) : href;
        if (!rel.startsWith('/')) rel = '/' + rel;
        const isDir = resp.getElementsByTagNameNS(D, 'collection').length > 0;
        const norm = rel.replace(/\/$/, '') || '/';
        const self = path.replace(/\/$/, '') || '/';
        if (norm === self) continue;
        const get = (n) => { const e = resp.getElementsByTagNameNS(D, n)[0]; return e ? e.textContent : ''; };
        const name = norm.split('/').pop();
        items.push({
          name, path: norm, isDir,
          size: isDir ? null : parseInt(get('getcontentlength') || '0', 10),
          mtime: Date.parse(get('getlastmodified')) || 0,
          mime: get('getcontenttype'), etag: get('getetag'),
          type: isDir ? 'folder' : Nova.typeOf(name),
        });
      }
      items.sort((a, b) => (b.isDir - a.isDir) || a.name.localeCompare(b.name, undefined, { numeric: true, sensitivity: 'base' }));
      return items;
    },

    async get(path) {
      const ep = await cloud.endpoint();
      const r = await Nova.native.http({ method: 'GET', url: cloud.url(ep, path), headers: cloud.headers(ep), responseType: 'bytes' });
      if (r.status !== 200) throw new Error('Download failed (HTTP ' + r.status + ')');
      return r.bytes;
    },

    async put(path, bytes, mime) {
      const ep = await cloud.endpoint();
      const r = await Nova.native.http({ method: 'PUT', url: cloud.url(ep, path), headers: cloud.headers(ep, { 'Content-Type': mime || Nova.mimeOf(path) }), body: bytes });
      if (r.status === 403 || r.status === 401) throw new Error('Upload refused — the share link is read-only. Ask the owner to enable "Allow upload and editing".');
      if (r.status === 507) throw new Error('Cloud storage is full.');
      if (r.status < 200 || r.status >= 300) throw new Error('Upload failed (HTTP ' + r.status + ')');
      return true;
    },

    async exists(path) {
      const ep = await cloud.endpoint();
      const r = await Nova.native.http({ method: 'PROPFIND', url: cloud.url(ep, path), headers: cloud.headers(ep, { Depth: '0', 'Content-Type': 'application/xml' }), body: PROPFIND_BODY });
      return r.status === 207;
    },

    async mkdir(path) {
      const ep = await cloud.endpoint();
      const r = await Nova.native.http({ method: 'MKCOL', url: cloud.url(ep, path), headers: cloud.headers(ep) });
      if (r.status !== 201) throw new Error('Cannot create folder (HTTP ' + r.status + ')');
    },

    async remove(path) {
      const ep = await cloud.endpoint();
      const r = await Nova.native.http({ method: 'DELETE', url: cloud.url(ep, path), headers: cloud.headers(ep) });
      if (r.status < 200 || r.status >= 300) throw new Error('Delete failed (HTTP ' + r.status + ')');
    },

    async move(from, to) {
      const ep = await cloud.endpoint();
      const r = await Nova.native.http({ method: 'MOVE', url: cloud.url(ep, from), headers: cloud.headers(ep, { Destination: cloud.url(ep, to), Overwrite: 'F' }) });
      if (r.status < 200 || r.status >= 300) throw new Error('Rename failed (HTTP ' + r.status + ')');
    },

    async test() {
      cloud._ep = null;
      const ep = await cloud.endpoint();
      const items = await cloud.list('/');
      return { endpoint: ep.url, count: items.length };
    },
  };
  Nova.cloud = cloud;
})();
