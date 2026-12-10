const CACHE_NAME = 'ghazalbook-pwa-v4.0.0';
const PAGE_CACHE = 'ghazalbook-pages-v4.0.0';
const SHELL_ASSETS = [
  './',
  './index.html',
  './style.css',
  './app.js',
  './manifest.json',
  './toc.json',
  './body.json',
  './pages/manifest.json'
];

self.addEventListener('install', (e) => {
  self.skipWaiting();
  e.waitUntil(
    caches.open(CACHE_NAME).then((c) =>
      Promise.all(SHELL_ASSETS.map((u) => c.add(u).catch(() => {})))
    )
  );
});

self.addEventListener('activate', (e) => {
  e.waitUntil(
    Promise.all([
      caches.keys().then((ks) =>
        Promise.all(ks.filter((k) => k !== CACHE_NAME && k !== PAGE_CACHE).map((k) => caches.delete(k)))
      ),
      (self.registration.navigationPreload ? self.registration.navigationPreload.enable().catch(() => {}) : Promise.resolve())
    ])
  );
  self.clients.claim();
});

self.addEventListener('fetch', (e) => {
  const req = e.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin || req.headers.has('range')) return;

  // 300 DPI Lossless WebP pages: instant Cache-First for 0.01s offline opens
  if (url.pathname.includes('/pages/') && url.pathname.endsWith('.webp')) {
    e.respondWith(
      caches.open(PAGE_CACHE).then((cache) =>
        cache.match(req).then((hit) => hit || fetch(req).then((res) => {
          if (res && res.status === 200) cache.put(req, res.clone());
          return res;
        }))
      )
    );
    return;
  }

  // App shell & JSON: Stale-While-Revalidate (instant 0.01s load + background update)
  if (/\.(json|html|js|css)$/.test(url.pathname) || url.pathname.endsWith('/')) {
    e.respondWith(
      caches.open(CACHE_NAME).then(async (cache) => {
        const cached = await cache.match(req);
        const networkPromise = (async () => {
          try {
            const preload = e.preloadResponse ? await e.preloadResponse : null;
            const res = preload || (await fetch(req));
            if (res && res.status === 200) {
              cache.put(req, res.clone());
            }
            return res;
          } catch (_err) {
            return null;
          }
        })();
        if (cached) {
          e.waitUntil(networkPromise);
          return cached;
        }
        return (await networkPromise) || cached;
      })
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
