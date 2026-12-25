const CACHE = 'stardock-pwa-v2';
const ASSETS = ['./', './index.html', './manifest.webmanifest', './icon.png', '../stardock-play.js', './stardock-api.js', './permission-core.js'];
self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(ASSETS)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', (e) => {
  e.waitUntil(caches.keys().then((keys) =>
    Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k)))
  ).then(() => self.clients.claim()));
});
/* stale-while-revalidate：先给缓存秒开，后台刷新，下次就是新版；
 * 纯 cache-first 会让 PWA 永远停在旧版。只缓存同源 GET。 */
self.addEventListener('fetch', (e) => {
  if (e.request.method !== 'GET' || new URL(e.request.url).origin !== location.origin) return;
  e.respondWith(caches.open(CACHE).then(async (cache) => {
    const hit = await cache.match(e.request);
    const refresh = fetch(e.request).then((res) => {
      if (res.ok) cache.put(e.request, res.clone());
      return res;
    }).catch(() => hit);
    return hit || refresh;
  }));
});

/* StarDock API v2 backgroundSync (PWA shell): the browser wakes
 * this worker when connectivity returns; pending tags are handed
 * to open clients, or parked in Cache Storage for the next open.
 * Content pages run in a sandboxed iframe and cannot register
 * sync themselves — their StarDock.backgroundSync honestly
 * returns false. */
self.addEventListener('sync', (e) => {
  const tag = e.tag || '';
  e.waitUntil((async () => {
    const clients = await self.clients.matchAll({ type: 'window' });
    if (clients.length) {
      clients.forEach((c) => c.postMessage({ sdSync: tag }));
    } else {
      const cache = await caches.open('stardock-sync-tags');
      await cache.put('sync-tag/' + encodeURIComponent(tag),
        new Response(String(Date.now())));
    }
  })());
});
