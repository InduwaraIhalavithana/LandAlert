// Shows the alerts, also when no page of this site is open. It keeps no pages and touches no request, so it cannot show an old warning.
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (event) => event.waitUntil(self.clients.claim()));

self.addEventListener('push', (event) => {
  let alert = {};
  try {
    alert = event.data.json();
  } catch {
    // Nothing that we sent. A browser wants to see something anyway, or it takes the permission away.
  }
  event.waitUntil(
    self.registration.showNotification(alert.title || 'LandAlert', {
      body: alert.body || '',
      icon: '/icon-192.png',
      tag: alert.tag || 'landalert',
      renotify: alert.again === true,
      data: alert.url,
    }),
  );
});

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  // Only a page of this site, whatever the message says.
  const page = new URL(event.notification.data || '/warnings', self.location.origin);
  const url = page.origin === self.location.origin ? page.href : self.location.origin;
  event.waitUntil(open(url));
});

/** In a window of this site that is open already, or else in a new one. Not in one where something may be half written. */
async function open(url) {
  const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
  const same = windows.find((w) => w.url === url);
  if (same) return same.focus();
  return self.clients.openWindow(url);
}
