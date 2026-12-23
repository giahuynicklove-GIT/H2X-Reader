// Offline support: everything the app needs is cached at install; later visits are served from cache
// first and refreshed in the background. A new build ships a new sw.js, which replaces the old cache.
const BUILD = "__BUILD__";
const CACHE = "h2x-reader-" + BUILD;

self.addEventListener("install", (e) => {
  e.waitUntil(
    (async () => {
      const cache = await caches.open(CACHE);
      try {
        const list = await (await fetch("./precache.json", { cache: "no-store" })).json();
        await cache.addAll(list);
      } catch (err) {
        // Not fatal: files are still cached as they are used.
      }
      await self.skipWaiting();
    })()
  );
});

self.addEventListener("activate", (e) => {
  e.waitUntil(
    (async () => {
      for (const k of await caches.keys()) if (k.startsWith("h2x-reader-") && k !== CACHE) await caches.delete(k);
      await self.clients.claim();
    })()
  );
});

self.addEventListener("fetch", (e) => {
  const req = e.request;
  if (req.method !== "GET") return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;
  if (url.pathname.startsWith("/ghm/")) return; // login/access calls always go to the network
  if (url.pathname.startsWith("/__android_file/")) return; // files handed over by the Android app shell
  e.respondWith(
    (async () => {
      const cache = await caches.open(CACHE);
      const hit = await cache.match(req, { ignoreSearch: true, ignoreVary: true });
      const net = fetch(req)
        .then((res) => {
          if (res && res.ok && res.type === "basic") cache.put(req, res.clone());
          return res;
        })
        .catch(() => hit);
      if (hit) {
        e.waitUntil(net.catch(() => {}));
        return hit;
      }
      return net;
    })()
  );
});
