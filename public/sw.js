/* Offline shell for the standalone/PWA deployment only (never registered
   inside the APK, where bundled assets are the shell and any stale
   worker/cache is cleared on boot).
   Rules that must never change without a safety review:
   - Only allow-listed static assets (by extension) are cached.
   - API calls (POST, and anything under /actions) are NEVER cached and
     never answered from cache: a stale medical log must not look fresh.
   - A navigation response is cached only when res.ok, so an error page
     can never become the offline shell.
   Bump CACHE_VERSION on every release so old shells are dropped. */
const CACHE_VERSION = "diabetes-app-shell-v4";
const SHELL = ["./index.html", "./manifest.webmanifest",
  "./icons/icon-192.png", "./icons/icon-512.png"];
const STATIC_EXT = /\.(?:js|css|png|jpg|jpeg|webp|svg|woff2|webmanifest)$/i;

self.addEventListener("install", (event) => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE_VERSION);
    await cache.addAll(SHELL);
    /* Precache the hashed JS/CSS the fresh index.html points at, so an
       update can never leave an offline page whose assets were never
       cached. If any asset fails, install fails and the previous
       worker/cache keeps serving the old, complete shell. */
    const indexRes = await cache.match("./index.html");
    const html = indexRes ? await indexRes.text() : "";
    const assets = [...html.matchAll(/(?:src|href)="([^"]+)"/g)]
      .map((m) => m[1])
      .filter((u) => STATIC_EXT.test(u.split("?")[0]));
    if (assets.length > 0) await cache.addAll(assets);
    await self.skipWaiting();
  })());
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(
        keys.filter((k) => k !== CACHE_VERSION).map((k) => caches.delete(k))))
      .then(() => self.clients.claim()),
  );
});

self.addEventListener("fetch", (event) => {
  const req = event.request;
  if (req.method !== "GET") return; // writes always go to the network/queue
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;
  if (url.pathname.includes("/actions")) return;

  if (req.mode === "navigate") {
    // Network first for the page itself; cached shell only when offline,
    // and only a healthy (res.ok) page may replace the cached shell.
    event.respondWith(
      fetch(req)
        .then((res) => {
          if (res.ok) {
            const copy = res.clone();
            caches.open(CACHE_VERSION).then((c) => c.put("./index.html", copy));
          }
          return res;
        })
        .catch(() => caches.match("./index.html")),
    );
    return;
  }

  // Allow-listed static assets only: cache first, refresh in background.
  if (!STATIC_EXT.test(url.pathname)) return;
  event.respondWith(
    caches.match(req).then((cached) => {
      const network = fetch(req)
        .then((res) => {
          if (res.ok) {
            const copy = res.clone();
            caches.open(CACHE_VERSION).then((c) => c.put(req, copy));
          }
          return res;
        })
        .catch(() => cached);
      return cached || network;
    }),
  );
});
