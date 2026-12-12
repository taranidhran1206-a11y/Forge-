// Forge's service worker: the site opens offline, and a new version shows up on the next visit.
// Pages and code come from the network first (falling back to the copy kept here); fonts,
// pictures and the exercise list come from the copy kept here first.
const CACHE = "forge-web-v1";
const SHELL = ["./", "index.html", "web/app.css", "web/js/app.js", "web/js/ui.js", "web/js/store.js", "web/js/logic.js",
  "web/js/sync.js", "web/js/welcome.js", "web/js/gemini.js", "web/js/icons.js", "web/js/sha1.js", "web/js/focus-state.js", "web/js/firebase-config.js",
  "web/img/forge_axe.png", "web/img/coach_hercules.png", "web/img/icon-192.png", "manifest.webmanifest"];

self.addEventListener("install", (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(SHELL)).then(() => self.skipWaiting()));
});
self.addEventListener("activate", (e) => {
  e.waitUntil(caches.keys().then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener("fetch", (e) => {
  const url = new URL(e.request.url);
  if (e.request.method !== "GET" || url.origin !== location.origin) return;
  const stable = /\/web\/(fonts|img|data)\/|\/web\/js\/vendor\//.test(url.pathname);
  if (stable) {
    e.respondWith(caches.match(e.request).then((hit) => hit || fetch(e.request).then((res) => {
      if (res.ok) { const copy = res.clone(); caches.open(CACHE).then((c) => c.put(e.request, copy)); }
      return res;
    })));
    return;
  }
  e.respondWith(fetch(e.request).then((res) => {
    if (res.ok) { const copy = res.clone(); caches.open(CACHE).then((c) => c.put(e.request, copy)); }
    return res;
  }).catch(() => caches.match(e.request).then((hit) => hit || caches.match("index.html"))));
});
