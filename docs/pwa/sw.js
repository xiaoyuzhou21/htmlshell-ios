const CACHE = 'stardock-pwa-v6';
const ASSETS = ['./', './index.html', './manifest.webmanifest', './icon.png', '../stardock-play.js', './stardock-api.js', './permission-core.js', './identity-core.js', './perf-core.js', './backup-core.js', './widget-template.json', './widget-data.json'];
self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(ASSETS)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', (e) => {
  e.waitUntil(caches.keys().then((keys) =>
    Promise.all(keys
      .filter((k) => k !== CACHE && !k.startsWith('stardock-sync-'))
      .map((k) => caches.delete(k)))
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
 * this worker on connectivity return (one-off sync) or on its
 * own schedule (periodic sync, where granted). If the
 * registration carries an https url, the worker GETs it here —
 * page JS never runs in the background. Fired events go to
 * open clients, or are parked in Cache Storage for the page's
 * backgroundSync.onSync() pull on next open. Content pages in
 * the sandboxed iframe register through the shell host bridge. */
async function sdHandleSync(tag) {
  let status = 'fired';
  try {
    const regs = await caches.open('stardock-sync-regs');
    const hit = await regs.match('sync-reg/' + encodeURIComponent(tag));
    if (hit) {
      const reg = await hit.json().catch(() => null);
      if (reg && typeof reg.url === 'string' &&
          reg.url.startsWith('https://')) {
        const res = await fetch(reg.url, { method: 'GET' });
        status = 'http-' + res.status;
      }
    }
  } catch (err) { status = 'error'; }
  const event = { tag, firedAt: Date.now(),
    source: 'service-worker', status };
  const clients = await self.clients.matchAll({ type: 'window' });
  if (clients.length) {
    clients.forEach((c) => c.postMessage({ sdSync: event }));
  } else {
    const cache = await caches.open('stardock-sync-tags');
    await cache.put('sync-tag/' + encodeURIComponent(tag),
      new Response(JSON.stringify(event),
        { headers: { 'Content-Type': 'application/json' } }));
  }
}
self.addEventListener('sync', (e) => {
  e.waitUntil(sdHandleSync(e.tag || ''));
});
self.addEventListener('periodicsync', (e) => {
  e.waitUntil(sdHandleSync(e.tag || ''));
});

/* PWA widgets (manifest "widgets", Edge / Windows Widgets
 * Board): the shell pushes title/text via updateByTag; other
 * browsers never fire these events and capabilities().widget
 * stays false there. */
function sdWidgetTemplate() {
  return {
    type: 'AdaptiveCard',
    $schema: 'http://adaptivecards.io/schemas/adaptive-card.json',
    version: '1.5',
    body: [
      { type: 'TextBlock', text: '${title}', weight: 'Bolder',
        size: 'Medium', wrap: true, maxLines: 1 },
      { type: 'TextBlock', text: '${text}', wrap: true,
        maxLines: 3, isSubtle: true }
    ],
    actions: [
      { type: 'Action.OpenUrl', title: '打开星坞',
        url: new URL('./', self.location.href).href }
    ]
  };
}
async function sdUpdateWidget(title, text) {
  if (!self.widgets || !self.widgets.updateByTag) return false;
  await self.widgets.updateByTag('stardock-widget', {
    template: JSON.stringify(sdWidgetTemplate()),
    data: JSON.stringify({
      title: String(title || '星坞 StarDock').slice(0, 60),
      text: String(text || '').slice(0, 200)
    })
  });
  return true;
}
self.addEventListener('widgetinstall', (e) => {
  e.waitUntil(sdUpdateWidget('星坞 StarDock',
    '打开星坞，内容页推送后这里会更新'));
});
self.addEventListener('widgetuninstall', () => {});
self.addEventListener('widgetclick', (e) => {
  e.waitUntil(self.clients.openWindow('./'));
});
self.addEventListener('message', (e) => {
  const data = e.data || {};
  if (data.sdWidgetUpdate) {
    e.waitUntil(sdUpdateWidget(
      data.sdWidgetUpdate.title, data.sdWidgetUpdate.text));
  }
});
