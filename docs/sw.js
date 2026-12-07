const CACHE_NAME = 'ghazalbook-pwa-v3.5.0';
const SHELL_ASSETS = ['./', './index.html', './style.css', './app.js', './manifest.json', './toc.json'];
self.addEventListener('install', (e) => {
  self.skipWaiting();
  e.waitUntil(caches.open(CACHE_NAME).then((c) => Promise.all(SHELL_ASSETS.map((u) => c.add(u).catch(() => {})))));
});
self.addEventListener('activate', (e) => {
  e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k)))));
  self.clients.claim();
});
self.addEventListener('fetch', (e) => {
  const req = e.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin || req.headers.has('range')) return;
  if (/\.(json|html|js|css)$/.test(url.pathname) || url.pathname.endsWith('/')) {
    e.respondWith(
      fetch(req).then((r) => {
        if (r && r.status === 200) {
          const cl = r.clone();
          caches.open(CACHE_NAME).then((c) => c.put(req, cl));
        }
        return r;
      }).catch(() => caches.match(req))
    );
    return;
  }
  e.respondWith(
    caches.match(req).then((c) => c || fetch(req).then((r) => {
      if (r && r.status === 200) {
        const cl = r.clone();
        caches.open(CACHE_NAME).then((ca) => ca.put(req, cl));
      }
      return r;
    }))
  );
});
