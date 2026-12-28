import AxeBuilder from '@axe-core/playwright';
import type { BrowserContext, Page } from '@playwright/test';
import { LANGUAGES, THEMES, WCAG, WIDTHS, choose, expect, test, troubles, wide } from './base';
import { fakeReports } from './reports';

/** Alerts on the "My places" page. No test may ask a real push service, so what the browser would say is made up here. */
const KEY =
  'BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4';
const HERE = 'https://fcm.googleapis.com/fcm/send/one';

interface Browser {
  permission: 'default' | 'granted' | 'denied';
  /** What the visitor answers when asked. */
  says: 'default' | 'granted' | 'denied';
  /** The address the browser has already, and the one it would get. */
  has?: string;
  gets?: string;
  key?: string;
  fails?: boolean;
  /** None of it exists, as in Safari on an iPhone. */
  none?: boolean;
}

async function browser(page: Page, more: Partial<Browser> = {}) {
  const start: Browser = { permission: 'default', says: 'granted', gets: HERE, key: KEY, ...more };
  await page.addInitScript((b) => {
    const w = window as unknown as Record<string, unknown>;
    const done: string[] = [];
    w['pushed'] = done;
    if (b.none) {
      delete w['PushManager'];
      return;
    }
    const raw = (t: string) =>
      Uint8Array.from(atob(t.replaceAll('-', '+').replaceAll('_', '/')), (c) => c.charCodeAt(0))
        .buffer;
    const make = (endpoint: string, key: string) => ({
      endpoint,
      options: { applicationServerKey: raw(key) },
      getKey: (name: string) => raw(name === 'auth' ? 'BTBZMqHH6r4Tts7J_aSIgg' : key),
      unsubscribe: () => {
        done.push('unsubscribe');
        now = null;
        return Promise.resolve(true);
      },
    });
    let now = b.has ? make(b.has, b.key ?? '') : null;
    const worker = {
      pushManager: {
        getSubscription: () => Promise.resolve(now),
        subscribe: (o: { userVisibleOnly: boolean; applicationServerKey: Uint8Array }) => {
          done.push(`subscribe ${o.userVisibleOnly} ${o.applicationServerKey.length}`);
          if (b.fails) return Promise.reject(new Error('push service error'));
          now = make(
            b.gets ?? '',
            btoa(String.fromCharCode(...o.applicationServerKey))
              .replaceAll('+', '-')
              .replaceAll('/', '_')
              .replaceAll('=', ''),
          );
          return Promise.resolve(now);
        },
      },
    };
    Object.defineProperty(navigator, 'serviceWorker', {
      value: {
        register: (file: string) => (done.push(`register ${file}`), Promise.resolve(worker)),
        getRegistration: () => Promise.resolve(worker),
        ready: Promise.resolve(worker),
      },
    });
    w['Notification'] = {
      permission: b.permission,
      requestPermission() {
        done.push('asked');
        (this as { permission: string }).permission = b.says;
        return Promise.resolve(b.says);
      },
    };
  }, start);
}

const pushed = (page: Page) =>
  page.evaluate(() => (window as unknown as { pushed: string[] }).pushed);

async function server(page: Page) {
  const state = {
    device: undefined as { endpoint: string; language: string } | undefined,
    sent: [] as string[],
    refuse: undefined as { status: number; json?: object } | undefined,
    slow: 0,
    off: [] as string[],
  };
  await fakeReports(page);
  await page.route('**/api/v1/session', (route) =>
    route.fulfill({ json: { email: 'person@example.com', admin: false } }),
  );
  const place = { id: 1, name: 'Home', latitude: 6.9, longitude: 79.98, areas: ['LK-1109'] };
  await page.route('**/api/v1/me/places', (route) =>
    route.fulfill({ json: [{ ...place, reach: '3', off: state.off }] }),
  );
  await page.route('**/api/v1/me/places/1', (route) => {
    const body = route.request().postDataJSON() as { off: string[] };
    state.sent.push(`PLACE ${JSON.stringify(body)}`);
    state.off = body.off;
    return route.fulfill({ json: { ...place, ...body } });
  });
  await page.route('**/api/v1/me/device', async (route) => {
    const method = route.request().method();
    if (method === 'GET') return route.fulfill({ json: { key: KEY, ...state.device } });
    state.sent.push(`${method} ${route.request().postData() ?? ''}`.trim());
    if (state.slow) await new Promise((done) => setTimeout(done, state.slow));
    if (state.refuse) return route.fulfill(state.refuse);
    state.device =
      method === 'PUT'
        ? (route.request().postDataJSON() as { endpoint: string; language: string })
        : undefined;
    return route.fulfill({ status: 204 });
  });
  return state;
}

const box = (page: Page) => page.locator('app-alerts-card');
const button = (page: Page, name: string) => box(page).getByRole('button', { name });
const IPHONE =
  'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1';

for (const language of LANGUAGES)
  for (const theme of THEMES)
    test(`every state of the alerts is accessible and fits, ${language} ${theme}`, async ({
      page,
      context,
      baseURL,
    }) => {
      test.setTimeout(120_000);
      const check = async (at: Page, what: string) => {
        const { violations } = await new AxeBuilder({ page: at }).withTags(WCAG).analyze();
        expect(violations.map((v) => `${what} ${v.id}: ${v.nodes[0]?.html}`)).toEqual([]);
        for (const width of theme === 'light' ? WIDTHS : [390]) {
          await at.setViewportSize({ width, height: 900 });
          expect(await wide(at), `${what} at ${width}`).toEqual([]);
        }
        await at.setViewportSize({ width: 1280, height: 900 });
      };
      const problems = troubles(page);
      const state = await server(page);
      state.off = ['ROAD', 'POWER'];
      await browser(page);
      await choose(page, language, theme);
      await page.goto('/places');
      await expect(box(page).locator('.button')).toBeVisible();
      await check(page, 'off');
      state.refuse = { status: 503 };
      await box(page).locator('.button').click();
      await expect(box(page).locator('.problem')).toBeVisible();
      await check(page, 'not saved');
      state.refuse = undefined;
      await box(page).locator('.button').click();
      await expect(box(page).locator('.alerts-now.on')).toBeVisible();
      await check(page, 'on');
      await page.locator('.place .button').first().click();
      await expect(page.locator('app-types-pick label')).toHaveCount(7);
      await check(page, 'types');
      expect(problems.filter((p) => !p.includes('503'))).toEqual([]);

      const others: [string, Partial<Browser>, string?][] = [
        ['forbidden', { permission: 'denied' }],
        ['not possible', { none: true }],
        ['iPhone', { none: true }, IPHONE],
      ];
      for (const [what, more, userAgent] of others) {
        const own: BrowserContext | undefined = userAgent
          ? await context.browser()?.newContext({ userAgent, baseURL, reducedMotion: 'reduce' })
          : undefined;
        const other = await (own ?? context).newPage();
        await server(other);
        await browser(other, more);
        await choose(other, language, theme);
        await other.goto('/places');
        await expect(other.locator('.place')).toHaveCount(1);
        await expect(box(other).locator('p').first()).toBeVisible();
        await expect(box(other).locator('.button')).toHaveCount(0);
        await expect(box(other).locator('li')).toHaveCount(what === 'iPhone' ? 3 : 0);
        await check(other, what);
        await (own ?? other).close();
      }
    });

test('turning alerts on asks the visitor, then the browser, then the server; off goes the other way', async ({
  page,
}) => {
  const state = await server(page);
  state.slow = 200;
  await browser(page);
  await page.goto('/places');
  await expect(box(page)).toContainText('Off in this browser');
  // Nobody is asked before they press.
  expect(await pushed(page)).toEqual([]);
  await button(page, 'Turn alerts on').evaluate((b: HTMLElement) => {
    b.click();
    b.click();
  });
  await expect(box(page)).toContainText('On in this browser');
  await expect(page.locator('#alerts')).toBeFocused();
  expect(await pushed(page)).toEqual(['asked', 'register /sw.js', 'subscribe true 65']);
  expect(state.sent).toEqual([
    `PUT ${JSON.stringify({ endpoint: HERE, p256dh: KEY, auth: 'BTBZMqHH6r4Tts7J_aSIgg', language: 'en' })}`,
  ]);
  await button(page, 'Turn alerts off').click();
  await expect(box(page)).toContainText('Off in this browser');
  await expect(page.locator('#alerts')).toBeFocused();
  expect(state.sent.slice(1)).toEqual(['DELETE']);
  await expect.poll(() => pushed(page)).toContain('unsubscribe');
});

test('the language of the alerts starts as that of the page and can be another', async ({
  page,
}) => {
  const state = await server(page);
  await browser(page);
  await choose(page, 'ta', 'light');
  await page.goto('/places');
  const pick = (name: string) => box(page).getByRole('radio', { name });
  await expect(pick('தமிழ்')).toBeChecked();
  await pick('සිංහල').check();
  // Alerts are off, so there is nothing to save yet.
  expect(state.sent).toEqual([]);
  await box(page).locator('.button').click();
  await expect(box(page).locator('.alerts-now.on')).toBeVisible();
  expect(state.device?.language).toBe('si');
  await pick('English').check();
  await expect.poll(() => state.device?.language).toBe('en');
  state.refuse = { status: 503 };
  await pick('தமிழ்').check();
  await expect(box(page).locator('.problem')).toBeVisible();
  await expect(pick('English')).toBeChecked();
});

test('saying no, a browser that cannot, and a refused address each say what to do', async ({
  page,
  context,
}) => {
  const state = await server(page);
  await browser(page, { says: 'default' });
  await page.goto('/places');
  await button(page, 'Turn alerts on').click();
  await expect(box(page).getByRole('alert')).toContainText('You did not allow notifications');
  expect(state.sent).toEqual([]);

  const never = await context.newPage();
  await server(never);
  await browser(never, { says: 'denied' });
  await never.goto('/places');
  await button(never, 'Turn alerts on').click();
  await expect(box(never)).toContainText('This browser blocks messages');
  await expect(never.locator('#alerts')).toBeFocused();

  const fails = await context.newPage();
  await server(fails);
  await browser(fails, { fails: true });
  await fails.goto('/places');
  await button(fails, 'Turn alerts on').click();
  await expect(box(fails).getByRole('alert')).toContainText('could not turn alerts on');

  const strange = await context.newPage();
  (await server(strange)).refuse = { status: 400, json: { reason: 'BAD_DEVICE' } };
  await browser(strange);
  await strange.goto('/places');
  await button(strange, 'Turn alerts on').click();
  await expect(box(strange).getByRole('alert')).toContainText('do not work in this browser');
  await expect(box(strange)).toContainText('Off in this browser');
});

test('a new address of the browser is sent by itself, and a former person’s is not', async ({
  page,
  context,
}) => {
  const state = await server(page);
  state.device = { endpoint: `${HERE}-old`, language: 'si' };
  await browser(page, { permission: 'granted', has: HERE });
  await page.goto('/places');
  await expect(box(page)).toContainText('On in this browser');
  expect(state.sent.length).toBe(1);
  expect(state.device).toMatchObject({ endpoint: HERE, language: 'si' });

  // Someone else was signed in here before: this person must turn them on themselves.
  const second = await context.newPage();
  const other = await server(second);
  await browser(second, { permission: 'granted', has: HERE });
  await second.goto('/places');
  await expect(box(second)).toContainText('Off in this browser');
  expect(other.sent).toEqual([]);
});

test('an iPhone and an iPad are told about the home screen, a Mac is not', async ({
  browser: chrome,
  baseURL,
}) => {
  // An iPad says it is a Mac: only the touch screen gives it away.
  const mac =
    'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 Safari/605.1.15';
  for (const [userAgent, touch, steps] of [
    [IPHONE, 5, 3],
    [mac, 5, 3],
    [mac, 0, 0],
  ] as const) {
    const own = await chrome.newContext({ userAgent, baseURL });
    const page = await own.newPage();
    await page.addInitScript(
      (n) => Object.defineProperty(navigator, 'maxTouchPoints', { value: n }),
      touch,
    );
    await server(page);
    await browser(page, { none: true });
    await page.goto('/places');
    await expect(box(page).locator('p').first()).toBeVisible();
    await expect(box(page).locator('li')).toHaveCount(steps);
    await own.close();
  }
});

test('alerts are off when the browser has lost its address, whatever the server has', async ({
  page,
}) => {
  const state = await server(page);
  state.device = { endpoint: HERE, language: 'en' };
  await browser(page, { permission: 'granted' });
  await page.goto('/places');
  await expect(box(page)).toContainText('Off in this browser');
  await expect(button(page, 'Turn alerts on')).toBeVisible();
  expect(state.sent).toEqual([]);
});

test('an address made with an older key of the server is thrown away first', async ({ page }) => {
  const state = await server(page);
  const old = KEY.replace('BCVx', 'BCVy');
  await browser(page, { permission: 'granted', has: `${HERE}-old`, key: old });
  await page.goto('/places');
  await button(page, 'Turn alerts on').click();
  await expect(box(page)).toContainText('On in this browser');
  expect(await pushed(page)).toEqual([
    'asked',
    'register /sw.js',
    'unsubscribe',
    'subscribe true 65',
  ]);
  expect(state.device?.endpoint).toBe(HERE);
});

test('each place says about which types it sends no alerts, and that can be changed', async ({
  page,
}) => {
  const state = await server(page);
  state.off = ['POWER'];
  await browser(page);
  await page.goto('/places');
  const place = page.locator('.place');
  await expect(place).toContainText('No alerts about: Power cut');
  await place.getByRole('button', { name: 'Change' }).click();
  const type = (name: string) => place.getByRole('checkbox', { name });
  await expect(type('Power cut')).not.toBeChecked();
  await expect(type('Flood')).toBeChecked();
  await type('Power cut').check();
  await type('Blocked road').uncheck();
  await type('Fallen tree').press('Space');
  await place.getByRole('button', { name: 'Save' }).click();
  await expect(place).toContainText('No alerts about: Blocked road, Fallen tree or power line');
  expect(state.sent).toEqual(['PLACE {"name":"Home","reach":"3","off":["ROAD","TREE"]}']);
});

/** The real sw.js in a real browser. The message comes from the developer tools, not from a push service. */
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
