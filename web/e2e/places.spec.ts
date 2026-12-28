import AxeBuilder from '@axe-core/playwright';
import type { Page, Route } from '@playwright/test';
import { LANGUAGES, THEMES, WCAG, WIDTHS, choose, expect, test, troubles, wide } from './base';
import { fakeReports, report } from './reports';

type Answer = Parameters<Route['fulfill']>[0];
interface Place {
  id: number;
  name: string;
  latitude: number;
  longitude: number;
  reach: string;
  areas: string[];
  off: string[];
}
const refusal = (status: number, reason: string, headers = {}): Answer => ({
  status,
  json: { reason, detail: 'English text of the server' },
  headers,
});
const LONG = 'அம்மாவின் வீடு மற்றும் தோட்டம் 🏡 மாத்தளை';

/** A server in memory, in the shape of the real one, for the cases the real one cannot give on demand. */
async function fake(page: Page, start: Partial<Place>[] = [{}, { name: LONG, reach: 'AREA' }]) {
  const state = {
    email: 'person@example.com' as string | undefined,
    places: start.map((p, i): Place => ({
      id: i + 1,
      name: 'Home',
      latitude: 6.9,
      longitude: 79.98,
      reach: '3',
      areas: ['LK-1109'],
      off: [],
      ...p,
    })),
    /** The next writes get this answer. */
    answer: undefined as Answer | undefined,
    sent: [] as { method: string; path: string; body: Record<string, unknown> }[],
    delay: 0,
  };
  // One near both places. Never those of the real server, which may have samples.
  await fakeReports(page, [report(1, { state: 'CONFIRMED', sample: true })]);
  await page.route(
    '**/api/v1/{session,account,account/**,password,password/**,me/**}',
    async (route) => {
      const request = route.request();
      const method = request.method();
      const path = new URL(request.url()).pathname.replace('/api/v1', '');
      if (method !== 'GET') {
        state.sent.push({ method, path, body: (request.postDataJSON() ?? {}) as never });
        if (state.delay) await new Promise((done) => setTimeout(done, state.delay));
        if (state.answer) return route.fulfill(state.answer);
      }
      const id = Number(path.split('/')[3]);
      const body = (request.postDataJSON() ?? {}) as Partial<Place> & { email?: string };
      if (path === '/session') {
        if (method === 'POST') state.email = body.email;
        if (method === 'DELETE') state.email = undefined;
        return route.fulfill({ json: { email: state.email, admin: false } });
      }
      if (path === '/me/places' && method === 'POST') {
        const place = {
          id: 90 + state.places.length,
          areas: ['LK-1109'],
          off: [],
          ...body,
        } as Place;
        state.places.push(place);
        return route.fulfill({ status: 201, json: place });
      }
      if (path === '/me/device') return route.fulfill({ json: { key: 'none' } });
      if (path === '/me/places')
        return route.fulfill(state.email ? { json: state.places } : refusal(401, 'SIGNED_OUT'));
      if (id && method === 'PUT') {
        const place = { ...(state.places.find((p) => p.id === id) as Place), ...body };
        state.places = state.places.map((p) => (p.id === id ? place : p));
        return route.fulfill({ json: place });
      }
      if (id) state.places = state.places.filter((p) => p.id !== id);
      return route.fulfill({ status: path.endsWith('code') ? 202 : 204 });
    },
  );
  return state;
}

const way = (page: Page, name: string) => page.getByRole('radio', { name, exact: true });
const save = (page: Page) => page.getByRole('button', { name: 'Save the place' });
const add = (page: Page) => page.getByRole('button', { name: 'Add a place' });
/** Leaflet sets the map's place on its layers a moment after each move. */
const zoom = (page: Page) => page.locator('.street-map').getAttribute('data-zoom');

for (const language of LANGUAGES) {
  for (const theme of THEMES) {
    test(`every state of the pages for people is accessible and fits, ${language} ${theme}`, async ({
      page,
      context,
      tiles,
    }) => {
      test.slow();
      await context.grantPermissions(['geolocation']);
      await context.setGeolocation({ latitude: 6.9036, longitude: 79.9547 });
      const problems = troubles(page);
      const state = await fake(page);
      await choose(page, language, theme);
      const check = async (what: string) => {
        const result = await new AxeBuilder({ page }).withTags(WCAG).analyze();
        expect(result.violations.map((v) => `${what} ${v.id}: ${v.nodes[0]?.html}`)).toEqual([]);
        for (const width of theme === 'light' ? WIDTHS : [390]) {
          await page.setViewportSize({ width, height: 900 });
          expect(await wide(page), `${what} at ${width}`).toEqual([]);
        }
        await page.setViewportSize({ width: 1280, height: 900 });
      };
      await page.goto('/places');
      await expect(page.locator('.place')).toHaveCount(2);
      await check('list');
      await page.locator('.place .button').first().click();
      await page.locator('#rename').fill('');
      await page.locator('.place form .button').first().click();
      await expect(page.locator('#rename-wrong')).toBeVisible();
      await check('change');
      await page.locator('.place .button').last().click();
      await expect(page.locator('#sure')).toBeFocused();
      await check('delete');
      await page.locator('.place .button').last().click();
      await page.locator('.button:has(use[href$="#plus"])').click();
      await check('add');
      await page.locator('.ways input').nth(2).check();
      await page.locator('#area').fill('ma');
      await page.locator('.where .choices button').first().click();
      await check('area');
      await page.locator('.ways input').nth(0).check();
      await page.locator('.map-state .button').click();
      await expect.poll(() => zoom(page)).toBe('16');
      await expect(page.locator('.leaflet-tile-loaded').first()).toBeVisible();
      await check('street map');
      expect(tiles.length).toBeGreaterThan(0);
      await page.goto('/account');
      await expect(page.locator('.me')).toBeVisible();
      await page.locator('button.link').click();
      await check('account');
      state.email = undefined;
      await page.goto('/sign-up');
      await page.locator('#email').fill('a.very.long.name.of.a.person@a-long-name.example.com');
      await page.locator('.form .button').first().click();
      await page.locator('#code').fill('12');
      await page.locator('.form > .button').click();
      await expect(page.locator('.problem')).toHaveCount(2);
      await check('code');
      expect(problems).toEqual([]);
    });
  }
}

test('nothing of the street map is loaded before it is chosen, and then OpenStreetMap learns the site only', async ({
  page,
  tiles,
}) => {
  await fake(page, []);
  const scripts: string[] = [];
  page.on('response', async (r) => {
    if (r.url().endsWith('.js') && (await r.text()).includes('leaflet-')) scripts.push(r.url());
  });
  await page.goto('/places');
  await way(page, 'List of areas').check();
  await way(page, 'Where I am now').check();
  await page.waitForLoadState('networkidle');
  // Our own page holds a few class names; Leaflet itself holds its container's.
  expect(tiles).toEqual([]);
  await expect(page.locator('link[href="/street-map.css"]')).toHaveCount(0);
  await way(page, 'Street map').check();
  await expect.poll(() => tiles.length).toBeGreaterThan(0);
  for (const tile of tiles) expect(tile.referer).toBe(new URL('/', page.url()).href);
  await expect(page.getByRole('link', { name: '© OpenStreetMap contributors' })).toBeVisible();
});

test('the spot under the tip of the pin is sent, after a tap, a drag and the arrow keys', async ({
  page,
  context,
  tiles,
}) => {
  expect(tiles).toEqual([]);
  await context.grantPermissions(['geolocation']);
  await context.setGeolocation({ latitude: 6.9036, longitude: 79.9547 });
  const state = await fake(page, []);
  await page.goto('/places');
  await page.getByRole('button', { name: 'Home', exact: true }).click();
  await way(page, 'Street map').check();
  await expect.poll(() => zoom(page)).not.toBe('0');

  // From far away the pin is not exact, so nothing is sent.
  await save(page).click();
  await expect(
    page.getByRole('alert').getByText('Zoom in until you see the streets.'),
  ).toBeVisible();
  expect(state.sent).toEqual([]);

  await page.getByRole('button', { name: 'Find where I am' }).click();
  await expect.poll(() => zoom(page)).toBe('16');
  const map = await page.locator('.street-map').boundingBox();
  const pin = await page.locator('.street-pin svg').boundingBox();
  if (!map || !pin) throw new Error('No map');
  // The tip is drawn at 21 of 24.
  expect(Math.abs(pin.x + pin.width / 2 - (map.x + map.width / 2))).toBeLessThan(1.5);
  expect(Math.abs(pin.y + (pin.height * 21) / 24 - (map.y + map.height / 2))).toBeLessThan(1.5);

  const degrees = 360 / (256 * 2 ** 16);
  const cos = Math.cos((6.9036 * Math.PI) / 180);
  let [x, y] = [0, 0];
  const middle = [map.x + map.width / 2, map.y + map.height / 2] as const;
  await page.locator('.street-map').scrollIntoViewIfNeeded();
  const box = await page.locator('.street-map').boundingBox();
  if (!box) throw new Error('No map');
  const centre = [box.x + box.width / 2, box.y + box.height / 2] as const;
  expect(middle[0]).toBe(centre[0]);
  // A tap 100 to the right and 50 down: the map comes to that spot.
  await page.mouse.click(centre[0] + 100, centre[1] + 50);
  [x, y] = [x + 100, y + 50];
  await page.waitForTimeout(500);
  // A drag 60 to the right: the spot goes 60 to the left, and does not glide on.
  await page.mouse.move(centre[0] - 100, centre[1]);
  await page.mouse.down();
  await page.mouse.move(centre[0] - 40, centre[1], { steps: 4 });
  await page.mouse.up();
  x -= 60;
  await page.waitForTimeout(500);
  await page.locator('.street-map').focus();
  await page.keyboard.press('ArrowDown');
  y += 80;
  await page.waitForTimeout(500);
  await save(page).click();
  await expect(page.getByText('The place is saved.')).toBeVisible();
  const body = state.sent[0]?.body as unknown as Place;
  expect(body.name).toBe('Home');
  expect(body.reach).toBe('3');
  expect(Math.abs(body.longitude - (79.9547 + x * degrees))).toBeLessThan(3 * degrees);
  expect(Math.abs(body.latitude - (6.9036 - y * degrees * cos))).toBeLessThan(3 * degrees);
});

test('a small map on a phone works with a finger, and the search goes to an area', async ({
  browser,
  baseURL,
}) => {
  const context = await browser.newContext({
    baseURL,
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    reducedMotion: 'reduce',
  });
  const page = await context.newPage();
  await page.route('https://tile.openstreetmap.org/**', (r) => r.fulfill({ status: 404 }));
  const state = await fake(page, []);
  await page.goto('/places');
  await page.locator('#place').fill('Mango garden');
  await page.locator('.ways label').first().tap();
  await page.getByLabel('Go to an area').fill('මාතලේ');
  await page.locator('.where .choices button').first().tap();
  await expect.poll(() => zoom(page)).toBe('13');
  await page.locator('.street-map').tap({ position: { x: 100, y: 100 } });
  await expect.poll(() => zoom(page)).toBe('15');
  // Without its pictures the page says so, and the place can still be saved.
  await expect(page.getByText('The map pictures are not loading.')).toBeVisible();
  // The real radio button lies over the words, so this is where a finger lands.
  await page.getByRole('radio', { name: '10 km' }).tap();
  await save(page).tap();
  await expect(page.locator('.place')).toHaveCount(1);
  expect(state.sent[0]?.body).toMatchObject({ name: 'Mango garden', reach: '10' });
  await context.close();
});

test('the browser may refuse the location, or know it only roughly', async ({ page, context }) => {
  const state = await fake(page, []);
  await page.goto('/places');
  await page.locator('#place').fill('Home');
  await way(page, 'Where I am now').check();
  await save(page).click();
  await expect(page.getByText('Choose where the place is.')).toBeVisible();
  const find = page.getByRole('button', { name: 'Find where I am' });
  await find.click();
  await expect(page.getByText('Your browser did not say where you are.')).toBeVisible();
  await context.grantPermissions(['geolocation']);
  await context.setGeolocation({ latitude: 6.9, longitude: 79.9, accuracy: 5000 });
  await find.click();
  await expect(page.getByText('Your device knows only roughly')).toBeVisible();
  await context.setGeolocation({ latitude: 6.9, longitude: 79.9, accuracy: 20 });
  await find.click();
  await expect(page.getByText('Found. The exact spot is used once')).toBeVisible();
  await page.getByRole('radio', { name: 'The whole area' }).check();
  await save(page).click();
  await expect(page.locator('.place')).toHaveCount(1);
  expect(state.sent[0]?.body).toEqual({
    name: 'Home',
    latitude: 6.9,
    longitude: 79.9,
    reach: 'AREA',
  });
});

test('a refused place says why in the chosen language, keeps what was typed, and sends one request per double click', async ({
  page,
}) => {
  const state = await fake(page);
  await page.goto('/places');
  await add(page).click();
  await page.locator('#place').fill('Shop');
  await way(page, 'List of areas').check();
  await page.locator('#area').fill('matale');
  await page.locator('#area').press('Enter');
  state.delay = 200;
  for (const [status, reason, text] of [
    [409, 'NAME_TAKEN', 'You already have a place with this name.'],
    [409, 'PLACES_FULL', 'You cannot save more places. Delete one first.'],
    [400, 'OUTSIDE', 'This spot is not in Sri Lanka.'],
    [400, 'BAD_NAME', 'Give the place a name of 1 to 40 characters.'],
    [503, 'NONE', 'The server is not answering'],
  ] as const) {
    state.answer = refusal(status, reason);
    state.sent = [];
    await save(page).evaluate((b: HTMLElement) => {
      b.click();
      b.click();
    });
    await expect(page.locator('app-trouble').getByText(text)).toBeVisible();
    await expect(page.locator('#place')).toHaveValue('Shop');
    expect(state.sent.length, reason).toBe(1);
  }
  await page.getByRole('button', { name: 'සිංහල' }).click();
  await expect(page.locator('app-trouble').getByText('සේවාදායකය ප්‍රතිචාර නොදක්වයි')).toBeVisible();
  await expect(page.locator('#place')).toHaveValue('Shop');
  await expect(page.locator('#area')).toHaveValue('matale');
});

test('saving an area waits for its spot, and asks again when that did not arrive', async ({
  page,
}) => {
  const state = await fake(page);
  let arrive: (how: 'continue' | 'abort') => void = () => undefined;
  await page.route('**/spots.json', async (route) => {
    const how = await new Promise<'continue' | 'abort'>((done) => (arrive = done));
    await route[how]();
  });
  await page.goto('/places');
  await add(page).click();
  await page.locator('#place').fill('Shop');
  const asked = () => page.waitForRequest('**/spots.json');
  let request = asked();
  await way(page, 'List of areas').check();
  await request;
  await page.locator('#area').fill('matale');
  await page.locator('#area').press('Enter');
  const wait = page.getByRole('button', { name: 'Please wait' });
  await save(page).click();
  await expect(wait).toBeVisible();
  await expect(page.getByText('Choose where the place is.')).toHaveCount(0);
  arrive('abort');
  await expect(
    page.locator('app-trouble').filter({ hasText: 'The server is not answering' }),
  ).toBeVisible();
  request = asked();
  await save(page).click();
  await request;
  await wait.click({ force: true });
  expect(state.sent).toEqual([]);
  arrive('continue');
  await expect(page.locator('.place').filter({ hasText: 'Shop' })).toBeVisible();
  expect(state.sent).toMatchObject([{ body: { name: 'Shop', reach: 'AREA' } }]);
});

test('a place can be changed and deleted, and one deleted elsewhere disappears', async ({
  page,
}) => {
  const state = await fake(page);
  await page.goto('/places');
  await page.getByRole('button', { name: 'Change: Home' }).click();
  await expect(page.getByLabel('Name of the place')).toBeFocused();
  await page.getByLabel('Name of the place').fill('  Old home ');
  await page.getByRole('radio', { name: '10 km' }).check();
  await page.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Old home' })).toBeVisible();
  await expect(page.getByText('Within 10 km')).toBeVisible();
  // Only these: a rounded spot must never be sent back.
  expect(state.sent[0]?.body).toEqual({ name: 'Old home', reach: '10', off: [] });
  await page.getByRole('button', { name: 'Delete: Old home' }).click();
  await page.getByRole('button', { name: 'Cancel' }).click();
  await expect(page.locator('.place')).toHaveCount(2);
  await page.getByRole('button', { name: 'Delete: Old home' }).click();
  await page.getByRole('button', { name: 'Delete', exact: true }).click();
  await expect(page.locator('.place')).toHaveCount(1);
  await expect(page.locator('h1')).toBeFocused();
  state.places = [];
  state.answer = refusal(404, 'NO_PLACE');
  await page.getByRole('button', { name: /^Delete: / }).click();
  await page.getByRole('button', { name: 'Delete', exact: true }).click();
  await expect(page.locator('.place')).toHaveCount(0);
});

test('without internet, saving says so, keeps the text and works again later', async ({
  page,
  context,
}) => {
  await fake(page);
  await page.goto('/places');
  await page.getByRole('button', { name: 'Change: Home' }).click();
  await page.getByLabel('Name of the place').fill('Old home');
  // The fake answers would also work without internet.
  await page.unrouteAll();
  await context.setOffline(true);
  await page.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(page.locator('app-trouble').getByText('The server is not answering')).toBeVisible();
  await expect(page.getByLabel('Name of the place')).toHaveValue('Old home');
  await context.setOffline(false);
  await fake(page);
  await page.getByRole('button', { name: 'Save', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Old home' })).toBeVisible();
});

test('with five places there is no form for another', async ({ page }) => {
  await fake(
    page,
    [1, 2, 3, 4, 5].map((n) => ({ name: `Place ${n}` })),
  );
  await page.goto('/places');
  await expect(page.locator('.place')).toHaveCount(5);
  await expect(add(page)).toHaveCount(0);
  await expect(page.getByText('You cannot save more places.')).toBeVisible();
});

test('script text in a name is shown as text', async ({ page }) => {
  const name = '<img src=x onerror=alert(1)>';
  let alerts = 0;
  page.on('dialog', (d) => {
    alerts++;
    void d.dismiss();
  });
  await fake(page, [{ name }]);
  await page.goto('/places');
  await expect(page.getByRole('heading', { name })).toBeVisible();
  await page.getByRole('button', { name: /^Delete/ }).click();
  await expect(page.locator('main img')).toHaveCount(0);
  expect(alerts).toBe(0);
});

test('when the session has ended, the places are gone and the page asks to sign in', async ({
  page,
}) => {
  const state = await fake(page);
  await page.goto('/places');
  await page.getByRole('button', { name: 'Delete: Home' }).click();
  state.answer = refusal(401, 'SIGNED_OUT');
  await page.getByRole('button', { name: 'Delete', exact: true }).click();
  await expect(page.getByText('You are signed out. Sign in again.')).toBeVisible();
  await expect(page.locator('.place')).toHaveCount(0);
  // Another person signs in: only their own places may show.
  state.answer = undefined;
  state.places = [];
  await page.getByLabel('Email').fill('other@example.com');
  await page.getByLabel('Password', { exact: true }).fill('made up for this test');
  await page.getByRole('button', { name: 'Sign in' }).last().click();
  await expect(page.locator('app-place-form')).toBeVisible();
  await expect(page.getByText('Home', { exact: true }).and(page.locator('h2'))).toHaveCount(0);
});

test('the places page waits, says when the server is down, and can try again', async ({ page }) => {
  await fake(page);
  let down = true;
  await page.route('**/api/v1/me/places', async (route) => {
    await new Promise((done) => setTimeout(done, 300));
    return down ? route.fulfill({ status: 503 }) : route.fallback();
  });
  await page.goto('/places');
  // The card for alerts waits for an answer of its own.
  const waiting = page.locator('app-waiting:not(app-alerts-card *)');
  await expect(waiting.getByRole('status').getByText('Checking the server')).toBeVisible();
  await expect(waiting.getByText('The server is not answering')).toBeVisible();
  down = false;
  await page.getByRole('button', { name: 'Try again' }).click();
  await expect(page.locator('.place')).toHaveCount(2);
});

test('asking for a code waits, says when mail is down or the limit is reached, and never says who has an account', async ({
  page,
}) => {
  const state = await fake(page, []);
  state.email = undefined;
  state.delay = 200;
  for (const path of ['/sign-up', '/new-password']) {
    await page.goto(path);
    await page.getByLabel('Email').fill('  Someone@Example.com ');
    for (const [answer, text] of [
      [refusal(503, 'MAIL_DOWN'), 'The email service is not answering.'],
      [refusal(429, 'TOO_MANY', { 'Retry-After': '3000' }), 'Too many tries. Minutes to wait: 50'],
    ] as const) {
      state.answer = answer;
      await page.getByRole('button', { name: 'Send the code' }).click();
      await expect(page.getByRole('button', { name: 'Please wait' })).toBeVisible();
      await expect(page.getByText(text)).toBeVisible();
    }
    state.answer = undefined;
    await page.getByRole('button', { name: 'Send the code' }).click();
    await expect(page.getByLabel('Code from the email')).toBeFocused();
    // Leaving nothing of the address in the browser's history or storage.
    expect(page.url()).not.toContain('xample.com');
    expect(await page.evaluate(() => JSON.stringify([localStorage, sessionStorage]))).not.toContain(
      'xample',
    );
    await page.getByLabel('Code from the email').fill('123 456');
    await page
      .getByLabel(path === '/sign-up' ? 'Password' : 'New password', { exact: true })
      .fill('short');
    const finish = page.locator('.form > .button');
    state.sent = [];
    await finish.click();
    await expect(page.getByText('Use 10 characters or more')).toBeVisible();
    expect(state.sent).toEqual([]);
    await page.locator('#word').fill('long enough for this');
    state.answer = refusal(400, 'WRONG_CODE');
    await finish.click();
    await expect(page.getByText('The code is wrong or too old.')).toBeVisible();
    expect(state.sent[0]?.body['code']).toBe('123456');
    await expect(page.locator('#word')).toHaveValue('long enough for this');
    state.answer = undefined;
    await page.getByRole('button', { name: 'Send a new code' }).click();
    await expect(page.getByText('A new code was asked for.')).toBeVisible();
  }
});
