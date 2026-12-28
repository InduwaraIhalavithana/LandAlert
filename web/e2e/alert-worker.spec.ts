import { expect, test } from './base';
import { fakeReports } from './reports';

// The cut-down Chrome that Playwright takes on GitHub shows no notifications. The full one is installed beside it.
test.use({ channel: process.env['CI'] ? 'chromium' : 'chrome' });

test('the service worker shows an alert, replaces it by the next, and opens the warning', async ({
  page,
  context,
}) => {
  await context.grantPermissions(['notifications']);
  await fakeReports(page);
  await page.goto('/help');
  await page.evaluate(async () => {
    await navigator.serviceWorker.register('/sw.js');
    await navigator.serviceWorker.ready;
  });
  const tools = await context.newCDPSession(page);
  let id = '';
  tools.on('ServiceWorker.workerRegistrationUpdated', ({ registrations }) => {
    id = registrations[0]?.registrationId ?? id;
  });
  await tools.send('ServiceWorker.enable');
  await expect.poll(() => id).not.toBe('');
  const push = (data: string) =>
    tools.send('ServiceWorker.deliverPushMessage', {
      origin: new URL(page.url()).origin,
      registrationId: id,
      data,
    });
  const shown = () =>
    page.evaluate(async () => {
      const worker = await navigator.serviceWorker.ready;
      return (await worker.getNotifications()).map((n) => [n.title, n.body, n.tag, n.data]);
    });
  const alert = (title: string, again = false) =>
    JSON.stringify({ title, body: 'Near “ගෙදර”.', url: '/warnings/7', tag: 'warning-7', again });
  await push(alert('COMMUNITY: Flood'));
  await expect
    .poll(shown)
    .toEqual([['COMMUNITY: Flood', 'Near “ගෙදර”.', 'warning-7', '/warnings/7']]);
  await push(alert('COMMUNITY: Flood, cleared', true));
  await expect
    .poll(async () => (await shown()).map(([title]) => title))
    .toEqual(['COMMUNITY: Flood, cleared']);
  // Not in the shape of ours: the browser still shows something, or it would take the permission away.
  await push('not JSON');
  await expect.poll(async () => (await shown()).length).toBe(2);
  // It keeps nothing: every page still comes from the server.
  expect(await page.evaluate(() => caches.keys())).toEqual([]);
});
