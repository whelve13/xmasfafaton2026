self.addEventListener('install', () => {
  self.skipWaiting();
});

self.addEventListener('activate', (event) => {
  event.waitUntil(self.clients.claim());
});

self.addEventListener('fetch', () => {
  // Pass-through handler satisfies PWA installability criteria
  // without caching authenticated API, GraphQL, or Keycloak responses.
});
