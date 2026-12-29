import AxeBuilder from '@axe-core/playwright';
import type { BrowserContext, Page, Route } from '@playwright/test';
import { LANGUAGES, THEMES, WCAG, WIDTHS, choose, expect, test, troubles, wide } from './base';
import { HOME, type Report, fakeReports, loadedForOffline, report } from './reports';

type Answer = Parameters<Route['fulfill']>[0];
type Body = Record<string, unknown>;
const refusal = (status: number, reason: string, more: object = {}, headers = {}): Answer => ({
  status,
  json: { reason, detail: 'English text of the server', ...more },
  headers,
});
const strike = (type: string, day: number) => ({
  type,
  postedAt: `2026-12-${day}T03:00:00Z`,
  givenAt: `2026-12-${day}T05:00:00Z`,
});
const BLOCKED = {
  blocked: true,
  strikes: [strike('FLOOD', 20), strike('TREE', 17), strike('ROAD', 14)],
};

/** What a signed-in person can do with warnings, in memory and in the shape of the real server. */
async function fake(page: Page, start: Report[] = []) {
  const list = await fakeReports(page, start);
  const state = {
    list,
    email: 'person@example.com' as string | undefined,
    mine: [] as number[],
    votes: [] as { report: number; vote: string; counts: boolean }[],
    flags: [] as number[],
    standing: { blocked: false, strikes: [] as object[] },
    /** Answers for the next writes, first come first served. 'lost' never reaches the server, 'silent' does but its answer is lost. */
    next: [] as (Answer | 'lost' | 'silent')[],
    counts: true,
    delay: 0,
    sent: [] as { method: string; path: string; body: Body }[],
  };
  await page.route('**/api/v1/{session,me/**}', async (route) => {
    const request = route.request();
    const method = request.method();
    const path = new URL(request.url()).pathname.replace('/api/v1', '');
    if (path === '/session') {
      if (method === 'POST') state.email = 'person@example.com';
      if (method === 'DELETE') state.email = undefined;
      return route.fulfill({ json: { email: state.email, admin: false } });
    }
    if (!state.email) return route.fulfill(refusal(401, 'SIGNED_OUT'));
    if (method === 'GET')
      return route.fulfill({
        json: {
          '/me/reports': state.mine.map((id) => ({ id })),
          '/me/votes': state.votes,
          '/me/flags': state.flags,
          '/me/strikes': state.standing,
        }[path],
      });
    const body = (request.postDataJSON() ?? {}) as Body;
    state.sent.push({ method, path, body });
    const next = state.next.shift();
    if (state.delay) await new Promise((done) => setTimeout(done, state.delay));
    if (next === 'lost') return route.abort();
    if (next && next !== 'silent') return route.fulfill(next).catch(() => undefined);
    const id = Number(path.split('/')[3]);
    let answer: Answer = { status: 204 };
    if (method === 'POST') {
      const made = report(900 + state.mine.length, {
        ...(body as Pick<Report, 'type' | 'latitude' | 'longitude'>),
        postedAt: new Date().toISOString(),
      });
      state.mine.push(made.id);
      list.reports = [...list.reports, made];
      answer = { status: 201, json: { id: made.id } };
    } else if (method === 'DELETE') {
      state.mine = state.mine.filter((m) => m !== id);
      list.reports = list.reports.filter((r) => r.id !== id);
    } else if (path.startsWith('/me/votes')) {
      const vote = { report: id, vote: String(body['vote']), counts: state.counts };
      state.votes = [...state.votes.filter((v) => v.report !== id), vote];
      if (vote.vote === 'CLEARED' && state.mine.includes(id))
        list.reports = list.reports.map((r) => (r.id === id ? { ...r, state: 'CLEARED' } : r));
      answer = { json: vote };
    } else state.flags.push(id);
    // The page may have been left meanwhile, and then nobody waits for this.
    return next === 'silent' ? route.abort() : route.fulfill(answer).catch(() => undefined);
  });
  return state;
}

const DEGREE = 111_195;
/** So many metres north of HOME. */
const stand = (context: BrowserContext, metres = 0) =>
  context.setGeolocation({ ...HOME, latitude: HOME.latitude + metres / DEGREE });
const button = (page: Page, name: string | RegExp) =>
  page.getByRole('main').getByRole('button', { name, exact: true });
const kept = (page: Page) => page.evaluate(() => localStorage.getItem('not-sent'));
const bar = (page: Page) => page.locator('.kept-bar p');

async function find(page: Page, type = 'Flood') {
  await page.getByRole('radio', { name: type, exact: true }).check({ force: true });
  await button(page, 'Find where I am').click();
  await expect(page.locator('#found')).toBeFocused();
}
const post = (page: Page) => button(page, 'Post the warning').click();

/** Words that go on in the next line, as long Tamil words do when their box is too narrow. */
const cutWords = (page: Page) =>
  page.evaluate(() => {
    const cut: string[] = [];
    const all = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
    while (all.nextNode()) {
      const text = all.currentNode as Text;
      if (text.parentElement?.closest('.hidden, .leaflet-container, script, style')) continue;
      for (const word of text.data.matchAll(/[^\s\u00a0/-]+/g)) {
        const range = document.createRange();
        range.setStart(text, word.index);
        range.setEnd(text, word.index + word[0].length);
        const tops = [...range.getClientRects()].map((r) => r.top);
        if (Math.max(...tops) - Math.min(...tops) > 8) cut.push(`cut: ${word[0]}`);
      }
    }
    return cut;
  });

test.beforeEach(async ({ context }) => {
  await context.grantPermissions(['geolocation']);
  await stand(context);
});

for (const language of LANGUAGES)
  for (const theme of THEMES) {
    const checker = (page: Page) => async (what: string) => {
      const result = await new AxeBuilder({ page }).withTags(WCAG).analyze();
      expect(result.violations.map((v) => `${what} ${v.id}: ${v.nodes[0]?.html}`)).toEqual([]);
      // 960 is where the panel comes beside the form, so the form is at its narrowest.
      for (const width of theme === 'light' ? [...WIDTHS, 960] : [390]) {
        await page.setViewportSize({ width, height: 900 });
        const over = (await wide(page)).filter(
          (e) => !/^wide: (path|g|circle|rect|text)\./.test(e),
        );
        expect(over, `${what} at ${width}`).toEqual([]);
        const out = await page.evaluate(() =>
          [...document.querySelectorAll('.card *, .panel *, .todo *, .votes *, .kinds *')]
            .filter((e) => {
              const box = e.parentElement?.closest('.card, .panel, .todo, button, label');
              return box && e.getBoundingClientRect().right > box.getBoundingClientRect().right + 1;
            })
            .map((e) => e.textContent.trim()),
        );
        expect(out, `${what}, outside its box at ${width}`).toEqual([]);
        if (width >= 360) expect(await cutWords(page), `${what}, at ${width}`).toEqual([]);
      }
      await page.setViewportSize({ width: 1280, height: 900 });
    };

    test(`every state of posting is accessible and fits, ${language} ${theme}`, async ({
      page,
      context,
      tiles,
    }) => {
      void tiles;
      test.setTimeout(150_000);
      const problems = troubles(page);
      const server = await fake(page, [
        report(1, { confirmations: 1, sample: true }, 100),
        report(2, { state: 'CONFIRMED' }, 200),
        report(3, {}, 2300),
      ]);
      server.mine = [2];
      await choose(page, language, theme);
      const check = checker(page);
      const kind = (n: number) => page.locator('.kinds input').nth(n).check({ force: true });
      const next = page.locator('#next');

      server.email = undefined;
      await page.goto('/warnings/new');
      await check('nothing chosen');
      await kind(3);
      await check('an accident');
      await page.locator('.help-first button').click();
      await expect(next.locator('form')).toBeVisible();
      await check('a guest');

      server.email = 'person@example.com';
      await page.reload();
      await kind(0);
      await expect(next.locator('button')).toBeVisible();
      await check('before the location');
      await next.locator('button').click();
      await expect(page.locator('#found')).toBeVisible();
      await check('here');
      await page.locator('input[name=spot]').nth(1).check({ force: true });
      await expect(page.locator('.found-me.ready')).toHaveCount(2);
      await check('the street map');
      server.next = [refusal(409, 'SAME_NEARBY', { near: [1, 2, 3] })];
      await page.locator('.big-button').click();
      await expect(page.locator('.near-list .warning')).toHaveCount(3);
      await check('is it this one');
      server.next = [refusal(429, 'TOO_MANY', {}, { 'Retry-After': '40000' })];
      await page.locator('.near-list .button.second').click();
      await expect(next.locator('.problem')).toBeVisible();
      await check('the limit');
      expect(problems.filter((p) => !/409|429/.test(p))).toEqual([]);

      server.next = ['lost'];
      await page.locator('.near-list .button.second').click();
      await expect(page.locator('#kept')).toBeFocused();
      await check('kept');
      await context.setOffline(true);
      await check('kept, without internet');
      await context.setOffline(false);
      await page.goto('/help');
      await expect(bar(page)).toBeVisible();
      await check('the bar on another page');
      server.standing = BLOCKED;
      await page.goto('/warnings/new');
      await expect(next.locator('.panel li')).toHaveCount(3);
      await check('blocked');
    });

    test(`every state of voting is accessible and fits, ${language} ${theme}`, async ({ page }) => {
      test.setTimeout(150_000);
      const problems = troubles(page);
      const server = await fake(page, [
        report(1),
        report(2, { state: 'CONFIRMED', confirmations: 2 }),
        report(3, { type: 'POWER' }),
        report(4, { state: 'CONFIRMED' }),
        report(5, { state: 'CLEARED' }),
        report(6, { type: 'ROAD' }),
      ]);
      server.mine = [3, 4];
      server.votes = [{ report: 2, vote: 'SEEN', counts: false }];
      server.flags = [2];
      await choose(page, language, theme);
      const check = checker(page);
      const card = page.locator('.vote');
      const open = async (id: number, inside: string) => {
        await page.goto(`/warnings/${id}`);
        await expect(card.locator(inside).first()).toBeVisible();
      };

      server.email = undefined;
      await open(1, 'button');
      await check('a guest');
      await card.locator('button').click();
      await expect(card.locator('form')).toBeVisible();
      await check('signing in');
      server.email = 'person@example.com';
      await open(1, '.votes');
      await check('not voted');
      await card.locator('.votes button').first().click();
      await expect(card.locator('.vote-said')).not.toBeEmpty();
      await expect(card.locator('[aria-pressed=true]')).toHaveCount(1);
      await check('voted');
      await card.locator('#ask').click();
      await check('report it?');
      await open(2, '#flagged');
      await check('reported, and a vote that does not count');
      await open(6, '.votes');
      await check('a road');
      await open(3, '.one-only');
      await check('my own');
      await card.locator('#ask').click();
      await check('delete it?');
      await open(4, '.one-only');
      await check('my own, confirmed');
      await open(5, 'p');
      await check('cleared');
      server.standing = BLOCKED;
      await open(1, '.panel');
      await check('blocked');
      server.list.live = false;
      await page.goto('/warnings/1');
      await expect(page.locator('.old')).toBeVisible();
      await check('the server is down');
      expect(problems).toEqual([]);
    });
  }

for (const [name, type] of [
  ['Flood', 'FLOOD'],
  ['Landslide', 'LANDSLIDE'],
  ['Blocked road', 'ROAD'],
  ['Vehicle accident', 'ACCIDENT'],
  ['Fallen tree or power line', 'TREE'],
  ['Building damage', 'BUILDING'],
  ['Power cut', 'POWER'],
] as const)
  test(`${type} is posted with what the server needs, once for a double click`, async ({
    page,
  }) => {
    const server = await fake(page);
    await page.goto('/warnings/new');
    await page.getByRole('radio', { name, exact: true }).check({ force: true });
    const help = page.getByText('Someone hurt? Call 1990 or 119 first');
    await expect(help).toHaveCount(type === 'ACCIDENT' ? 1 : 0);
    if (type === 'ACCIDENT') {
      // First the numbers, before anything else can be done.
      await expect(page.locator('.help-first a')).toHaveText([/1990/, /119/]);
      await expect(button(page, 'Find where I am')).toHaveCount(0);
      await button(page, /Nobody is hurt/).click();
    }
    await button(page, 'Find where I am').click();
    await button(page, 'Post the warning').dblclick();
    await expect(page).toHaveURL(/\/warnings\/900$/);
    await expect(page.locator('#said')).toContainText('Your warning is on the map');
    await expect(page.locator('#said')).toBeFocused();
    await expect(page.locator('h1')).toHaveText(name);
    expect(server.sent).toEqual([
      {
        method: 'POST',
        path: '/me/reports',
        body: {
          type,
          ...HOME,
          myLatitude: HOME.latitude,
          myLongitude: HOME.longitude,
          different: [],
        },
      },
    ]);
    expect(await kept(page)).toBeNull();
  });

test('a pin on the map may be up to 2 km away, and one further is not sent', async ({
  page,
  tiles,
}) => {
  const server = await fake(page);
  await page.goto('/warnings/new');
  await find(page);
  expect(tiles).toEqual([]);
  await page.getByRole('radio', { name: 'Another spot near me' }).check({ force: true });
  await expect(page.getByText('The pin is set, 0 m from you.')).toBeVisible();
  const map = page.locator('.street-map');
  await map.focus();
  for (let i = 0; i < 3; i++) {
    await page.keyboard.press('Minus');
    await page.waitForTimeout(400);
  }
  for (let i = 0; i < 6; i++) {
    await page.keyboard.press('ArrowUp');
    await page.waitForTimeout(400);
  }
  await expect(page.getByText('This spot is more than 2 km from you.')).toBeVisible();
  await post(page);
  await expect(page.locator('app-trouble .problem')).toContainText('more than 2 km');
  expect(server.sent).toEqual([]);
});

const zoom = (page: Page) => page.locator('.street-map').getAttribute('data-zoom');

test('nothing of the street map is loaded before it is chosen, and then OpenStreetMap learns the site only', async ({
  page,
  tiles,
}) => {
  await fake(page);
  const scripts: string[] = [];
  page.on('response', async (r) => {
    if (r.url().endsWith('.js') && (await r.text()).includes('leaflet-container'))
      scripts.push(r.url());
  });
  await page.goto('/warnings/new');
  await find(page);
  await page.waitForLoadState('networkidle');
  expect(tiles).toEqual([]);
  expect(scripts).toEqual([]);
  await expect(page.locator('link[href="/street-map.css"]')).toHaveCount(0);
  await page.getByRole('radio', { name: 'Another spot near me' }).check({ force: true });
  await expect.poll(() => tiles.length).toBeGreaterThan(0);
  await expect.poll(() => scripts.length).toBe(1);
  for (const tile of tiles) expect(tile.referer).toBe(new URL('/', page.url()).href);
  await expect(page.getByRole('link', { name: '© OpenStreetMap contributors' })).toBeVisible();
});

test('the spot under the tip of the pin is sent, after a tap, a drag and the arrow keys', async ({
  page,
  tiles,
}) => {
  const server = await fake(page);
  await page.goto('/warnings/new');
  await find(page);
  expect(tiles).toEqual([]);
  await page.getByRole('radio', { name: 'Another spot near me' }).check({ force: true });
  await expect.poll(() => zoom(page)).toBe('17');
  const street = page.locator('.street-map');
  await street.scrollIntoViewIfNeeded();
  const map = await street.boundingBox();
  const pin = await page.locator('.street-pin svg').boundingBox();
  if (!map || !pin) throw new Error('No map');
  const [x, y] = [map.x + map.width / 2, map.y + map.height / 2];
  // The tip is drawn at 21 of 24.
  expect(Math.abs(pin.x + pin.width / 2 - x)).toBeLessThan(1.5);
  expect(Math.abs(pin.y + (pin.height * 21) / 24 - y)).toBeLessThan(1.5);

  // From far away the pin is not exact, so nothing is sent.
  const out = page.getByRole('button', { name: 'Zoom out' });
  for (const level of ['16', '15', '14', '13']) {
    await out.click();
    await expect.poll(() => zoom(page)).toBe(level);
  }
  await expect(page.locator('.found-me').last()).toContainText('Zoom in until you see the streets');
  await post(page);
  await expect(page.locator('app-trouble .problem')).toBeVisible();
  expect(server.sent).toEqual([]);
  for (const level of ['14', '15', '16', '17']) {
    await page.getByRole('button', { name: 'Zoom in' }).click();
    await expect.poll(() => zoom(page)).toBe(level);
  }

  await street.scrollIntoViewIfNeeded();
  const now = await street.boundingBox();
  if (!now) throw new Error('No map');
  const [cx, cy] = [now.x + now.width / 2, now.y + now.height / 2];
  // A tap 100 to the right and 50 down: the map comes to that spot.
  await page.mouse.click(cx + 100, cy + 50);
  await page.waitForTimeout(500);
  // A drag 60 to the right: the spot goes 60 to the left, and does not glide on.
  await page.mouse.move(cx - 100, cy);
  await page.mouse.down();
  await page.mouse.move(cx - 40, cy, { steps: 4 });
  await page.mouse.up();
  await page.waitForTimeout(500);
  await street.focus();
  await page.keyboard.press('ArrowDown');
  await page.waitForTimeout(500);
  await post(page);
  await expect(page).toHaveURL(/\/warnings\/900$/);
  const degrees = 360 / (256 * 2 ** 17);
  const cos = Math.cos((HOME.latitude * Math.PI) / 180);
  const body = server.sent[0]?.body as { latitude: number; longitude: number };
  // What is sent is rounded to four decimals, so up to half of the last one more.
  const near = 3 * degrees + 0.00005;
  expect(Math.abs(body.longitude - (HOME.longitude + 40 * degrees))).toBeLessThan(near);
  expect(Math.abs(body.latitude - (HOME.latitude - 130 * degrees * cos))).toBeLessThan(near);
});

test('a small map on a phone works with a finger, also without its pictures', async ({
  browser,
  baseURL,
}) => {
  const context = await browser.newContext({
    baseURL,
    viewport: { width: 390, height: 844 },
    hasTouch: true,
    reducedMotion: 'reduce',
    permissions: ['geolocation'],
    geolocation: HOME,
  });
  const page = await context.newPage();
  await page.route('https://tile.openstreetmap.org/**', (r) => r.fulfill({ status: 404 }));
  const server = await fake(page);
  await page.goto('/warnings/new');
  // The real radio button lies over the words, so this is where a finger lands.
  await page.getByRole('radio', { name: 'Flood' }).tap();
  await button(page, 'Find where I am').tap();
  await page.getByRole('radio', { name: 'Another spot near me' }).tap();
  await expect.poll(() => zoom(page)).toBe('17');
  await page.locator('.street-map').tap({ position: { x: 100, y: 60 } });
  await expect(page.locator('.found-me').last()).toHaveText(/The pin is set, [1-9]\d+ m from you/);
  await expect(page.getByText('You can choose “Where I am now” instead.')).toBeVisible();
  await button(page, 'Post the warning').tap();
  await expect(page).toHaveURL(/\/warnings\/900$/);
  const body = server.sent[0]?.body as { latitude: number; longitude: number };
  expect(body.latitude).toBeGreaterThan(HOME.latitude);
  expect(body.longitude).toBeLessThan(HOME.longitude);
  await context.close();
});

for (const how of ['refused', 'rough'] as const)
  test(`with the location ${how}, nothing is posted or voted and the page says why`, async ({
    page,
    context,
  }) => {
    const server = await fake(page, [report(1)]);
    if (how === 'refused') await context.clearPermissions();
    else await context.setGeolocation({ ...HOME, accuracy: 4000 });
    const words = how === 'refused' ? /did not say where you are/ : /only roughly/;
    await page.goto('/warnings/new');
    await page.getByRole('radio', { name: 'Flood' }).check({ force: true });
    await button(page, 'Find where I am').click();
    await expect(page.locator('.problem')).toContainText(words);
    await page.goto('/warnings/1');
    await button(page, 'I see it too').click();
    await expect(page.locator('.vote .problem')).toContainText(words);
    expect(server.sent).toEqual([]);
  });

test('someone who walked on is looked for again before posting', async ({ page, context }) => {
  await page.clock.install();
  const server = await fake(page);
  await page.goto('/warnings/new');
  await find(page);
  await stand(context, 1000);
  await page.clock.fastForward('04:00');
  await post(page);
  await expect(page).toHaveURL(/\/warnings\/900$/);
  expect(server.sent[0]?.body['myLatitude']).toBeCloseTo(HOME.latitude + 1000 / DEGREE, 4);
  expect(server.sent[0]?.body['latitude']).toBeCloseTo(HOME.latitude + 1000 / DEGREE, 3);
});

test('"Is it this one?": yes is a vote, no posts a new one, cancel goes back', async ({ page }) => {
  const server = await fake(page, [report(1, {}, 100), report(2, {}, 200), report(3, {}, 2300)]);
  server.mine = [2];
  const near = refusal(409, 'SAME_NEARBY', { near: [1, 2, 3] });
  await page.goto('/warnings/new');
  await find(page);
  server.next = [near];
  await post(page);
  await expect(page.locator('#near')).toBeFocused();
  const cards = page.locator('.near-list .warning');
  await expect(cards.nth(1)).toContainText('You posted this one.');
  await expect(cards.nth(2)).toContainText('more than 2 km from you');
  await expect(page.getByRole('button', { name: 'Yes, it is this one' })).toHaveCount(1);
  await button(page, 'Cancel').click();
  await expect(page.locator('#next')).toBeFocused();

  server.next = [near];
  await post(page);
  await button(page, 'No, it is something else').click();
  await expect(page).toHaveURL(/\/warnings\/901$/);
  expect(server.sent.at(-1)?.body['different']).toEqual([1, 2, 3]);

  await page.goto('/warnings/new');
  await find(page);
  server.next = [near];
  await post(page);
  await button(page, 'Yes, it is this one').click();
  await expect(page).toHaveURL(/\/warnings\/1$/);
  await expect(page.locator('#said')).toContainText('saved as a vote');
  expect(server.sent.at(-1)).toMatchObject({ path: '/me/votes/1', body: { vote: 'SEEN' } });
});

test('each refusal of a post is said in words, and nothing is kept', async ({ page }) => {
  const server = await fake(page);
  await page.goto('/warnings/new');
  await find(page);
  for (const [answer, words] of [
    [refusal(429, 'TOO_MANY', {}, { 'Retry-After': '61' }), 'Minutes to wait: 2'],
    [refusal(429, 'TOO_MANY', {}, { 'Retry-After': '7201' }), 'Hours to wait: 3'],
    [refusal(403, 'BLOCKED'), 'three of your warnings were hidden as fake'],
    [refusal(400, 'OUTSIDE'), 'not in Sri Lanka'],
    [refusal(400, 'TOO_FAR'), 'something near you'],
  ] as const) {
    server.next = [answer];
    await post(page);
    await expect(page.locator('app-trouble .problem')).toContainText(words);
    expect(await kept(page)).toBeNull();
  }
});

test('a post that did not arrive is kept, asked about, and never sent by itself', async ({
  page,
  context,
}) => {
  const server = await fake(page);
  await page.goto('/warnings/new');
  await find(page);
  server.next = ['lost'];
  await post(page);
  await expect(page.locator('#kept')).toBeFocused();
  await expect(page.getByText('It did not reach the server.')).toBeVisible();
  const saved = (await kept(page)) ?? '';
  expect(Object.keys(JSON.parse(saved) as object).sort()).toEqual(
    ['at', 'before', 'different', 'latitude', 'longitude', 'type'].sort(),
  );
  await context.setOffline(true);
  await expect(bar(page)).toContainText('There is no internet now.');
  await context.setOffline(false);
  await page.goto('/privacy');
  await expect(bar(page)).toContainText('Is it still there now?');
  expect(server.sent).toHaveLength(1);

  // It needs a new look at where the person is.
  await stand(context, 5000);
  await bar(page).getByRole('link').click();
  await button(page, 'Yes, send it now').click();
  await expect(page.locator('.problem')).toContainText('You are now more than 2 km from it');
  expect(server.sent).toHaveLength(1);
  // Refused for another reason: it stays.
  await stand(context, 10);
  server.next = [refusal(429, 'TOO_MANY', {}, { 'Retry-After': '61' })];
  await button(page, 'Yes, send it now').click();
  await expect(page.locator('.problem')).toContainText('Minutes to wait: 2');
  expect(await kept(page)).toBe(saved);
  await button(page, 'Yes, send it now').click();
  await expect(page).toHaveURL(/\/warnings\/900$/);
  await expect(bar(page)).toHaveCount(0);
  expect(await kept(page)).toBeNull();
});

test('a kept post can be thrown away, and goes when the person signs out', async ({ page }) => {
  const server = await fake(page);
  for (const how of ['delete', 'sign out']) {
    server.email = 'person@example.com';
    await page.goto('/warnings/new');
    await find(page);
    server.next = ['lost'];
    await post(page);
    await expect(page.locator('#kept')).toBeFocused();
    if (how === 'delete') {
      await button(page, 'No, delete it').click();
      await expect(page.locator('#title')).toBeFocused();
    } else {
      await page.goto('/account');
      await button(page, 'Sign out').click();
    }
    await expect(bar(page)).toHaveCount(0);
    expect(await kept(page)).toBeNull();
  }
});

for (const how of ['another page', 'a reload'] as const)
  for (const arrives of [true, false])
    test(`leaving by ${how} while it is being sent does not lose it, ${arrives ? 'arrived' : 'not arrived'}`, async ({
      page,
    }) => {
      const server = await fake(page);
      await page.goto('/warnings/new');
      await find(page);
      server.delay = 1500;
      server.next = [arrives ? 'silent' : 'lost'];
      await post(page);
      await expect(button(page, 'Please wait')).toBeVisible();
      // Stored already, for a phone that ends the page without a word.
      expect(await kept(page)).not.toBeNull();
      // Not shown as "not sent" while it is still on its way.
      await expect(bar(page)).toHaveCount(0);
      await expect.poll(() => server.sent.length).toBe(1);
      if (how === 'a reload') await page.reload();
      else await page.getByRole('link', { name: 'Home' }).click();
      await expect(bar(page)).toContainText('Not sent: Flood');
      await expect.poll(() => server.mine.length).toBe(arrives ? 1 : 0);
      if (!arrives) await page.waitForTimeout(1500);
      server.delay = 0;
      if (arrives) server.next = [refusal(409, 'SAME_NEARBY', { near: [900] })];
      if (how === 'another page') await bar(page).getByRole('link').click();
      await button(page, 'Yes, send it now').click();
      await expect(page).toHaveURL(/\/warnings\/900$/);
      await expect(page.locator('#said')).toContainText(
        arrives ? 'already arrived the first time' : 'Your warning is on the map',
      );
      expect(server.mine).toEqual([900]);
    });

for (const known of [true, false])
  test(`an older warning of one's own is not taken for the kept one, earlier ones ${known ? 'known' : 'not known'}`, async ({
    page,
  }) => {
    const server = await fake(page, [report(7, {}, 50)]);
    server.mine = [7];
    if (!known) await page.route('**/api/v1/me/reports', (route) => route.abort(), { times: 1 });
    await page.goto('/warnings/new');
    await find(page);
    server.next = ['lost', refusal(409, 'SAME_NEARBY', { near: [7] })];
    await post(page);
    await expect(page.locator('#kept')).toBeFocused();
    expect(Object.hasOwn(JSON.parse((await kept(page)) ?? '') as object, 'before')).toBe(known);
    await button(page, 'Yes, send it now').click();
    await expect(page.locator('.near-list')).toContainText('You posted this one.');
    await expect(page.locator('#said')).toHaveCount(0);
    await button(page, 'No, it is something else').click();
    await expect(page).toHaveURL(/\/warnings\/901$/);
  });

test('after posting, a slow list neither allows a second post nor pulls the person back', async ({
  page,
}) => {
  const server = await fake(page);
  await page.goto('/warnings/new');
  await find(page);
  let go = () => {};
  const held = new Promise<void>((done) => (go = done));
  await page.route('**/api/v1/reports', async (route) => {
    await held;
    await route.fallback();
  });
  await post(page);
  await expect.poll(() => server.mine.length).toBe(1);
  await button(page, 'Please wait').click({ force: true });
  await page.getByRole('link', { name: 'Help' }).first().click();
  await expect(page).toHaveURL(/\/help$/);
  go();
  await page.waitForTimeout(800);
  await expect(page).toHaveURL(/\/help$/);
  expect(server.sent).toHaveLength(1);
});

test('a vote is saved, can be changed, and says when it does not count', async ({ page }) => {
  const server = await fake(page, [report(1), report(2)]);
  await page.goto('/warnings/1');
  await button(page, 'I see it too').dblclick();
  await expect(page.locator('.vote-said')).toContainText('You can change it');
  await button(page, 'Not true').click();
  await expect(button(page, 'Not true')).toHaveAttribute('aria-pressed', 'true');
  await expect(button(page, 'I see it too')).toHaveAttribute('aria-pressed', 'false');
  expect(server.sent.map((s) => s.body)).toEqual(
    ['SEEN', 'NOT_TRUE'].map((vote) => ({
      vote,
      myLatitude: HOME.latitude,
      myLongitude: HOME.longitude,
    })),
  );
  server.counts = false;
  await page.goto('/warnings/2');
  await button(page, 'It’s cleared').click();
  await expect(page.locator('.vote-said')).toContainText('does not count');
});

test('a vote from too far or without internet is not sent, and the page says so', async ({
  page,
  context,
}) => {
  const server = await fake(page, [report(1)]);
  await stand(context, 5000);
  await page.goto('/warnings/1');
  await button(page, 'I see it too').click();
  await expect(page.locator('.vote .problem')).toContainText('You are more than 2 km from it');
  expect(server.sent).toEqual([]);
  await stand(context);
  server.next = ['lost'];
  await button(page, 'I see it too').click();
  await expect(page.locator('.vote .problem')).toContainText('Not sent.');
  await expect(page.locator('.vote [aria-pressed=true]')).toHaveCount(0);
  expect(await kept(page)).toBeNull();
});

test('one that was cleared or hidden meanwhile is shown as it is now', async ({ page }) => {
  const server = await fake(page, [report(1)]);
  await page.goto('/warnings/1');
  await expect(button(page, 'I see it too')).toBeVisible();
  server.next = [refusal(409, 'REPORT_CLEARED')];
  server.list.reports = [report(1, { state: 'CLEARED' })];
  await button(page, 'I see it too').click();
  await expect(page.locator('.votes')).toHaveCount(0);
  await expect(page.locator('.one-state')).toContainText('Cleared');
});

test('one’s own warning can be cleared or deleted but not confirmed, with the keyboard', async ({
  page,
}) => {
  const server = await fake(page, [report(1), report(2), report(3, { state: 'CONFIRMED' })]);
  server.mine = [1, 2, 3];
  await page.goto('/warnings/1');
  await expect(page.locator('.votes button')).toHaveText(['It’s cleared']);
  await button(page, 'It’s cleared').press('Enter');
  await expect(page.locator('.one-state')).toContainText('Cleared');
  await expect(page.locator('#vote')).toBeFocused();

  await page.goto('/warnings/2');
  await button(page, 'Delete my warning').press('Enter');
  await expect(page.locator('#sure')).toBeFocused();
  await button(page, 'Cancel').press('Enter');
  await expect(button(page, 'Delete my warning')).toBeFocused();
  await page.keyboard.press('Enter');
  await button(page, 'Delete').press('Enter');
  await expect(page).toHaveURL(/\/warnings$/);
  await expect(page.locator('#said')).toHaveText('Your warning is deleted.');
  await expect(page.locator('#said')).toBeFocused();
  expect(server.sent.at(-1)).toMatchObject({ method: 'DELETE', path: '/me/reports/2' });

  await page.goto('/warnings/3');
  await expect(page.locator('.vote')).toBeVisible();
  await expect(button(page, 'It’s cleared')).toBeVisible();
  await expect(button(page, 'Delete my warning')).toHaveCount(0);
});

test('a bad warning is reported once, after a question', async ({ page }) => {
  const server = await fake(page, [report(1)]);
  await page.goto('/warnings/1');
  await button(page, 'Report a bad warning').press('Enter');
  await button(page, 'Cancel').press('Enter');
  await expect(button(page, 'Report a bad warning')).toBeFocused();
  expect(server.sent).toEqual([]);
  await page.keyboard.press('Enter');
  await button(page, 'Report it').dblclick();
  await expect(page.locator('#flagged')).toBeFocused();
  expect(server.sent).toEqual([{ method: 'PUT', path: '/me/flags/1', body: {} }]);
  await page.reload();
  await expect(page.locator('#flagged')).toBeVisible();
});

test('a blocked person is told why, can report, and gets no buttons to post or vote', async ({
  page,
}) => {
  const server = await fake(page, [report(1)]);
  server.standing = BLOCKED;
  await page.goto('/warnings/new');
  await page.getByRole('radio', { name: 'Flood' }).check({ force: true });
  await expect(page.locator('.panel li')).toHaveText([/Flood/, /Fallen tree/, /Blocked road/]);
  await expect(button(page, 'Find where I am')).toHaveCount(0);
  await page.goto('/warnings/1');
  await expect(page.locator('.vote .panel')).toBeVisible();
  await expect(page.locator('.votes')).toHaveCount(0);
  await button(page, 'Report a bad warning').click();
  await button(page, 'Report it').click();
  await expect(page.locator('#flagged')).toBeVisible();
});

test('a guest signs in on the page itself and goes on there', async ({ page }) => {
  const server = await fake(page, [report(1)]);
  server.email = undefined;
  const enter = async () => {
    await page.getByLabel('Email').fill('person@example.com');
    await page.getByLabel('Password', { exact: true }).fill('made up');
    await page.getByLabel('Password', { exact: true }).press('Enter');
  };
  await page.goto('/warnings/1');
  await expect(page.locator('.votes')).toHaveCount(0);
  await button(page, 'Sign in').press('Enter');
  await expect(page.getByLabel('Email')).toBeFocused();
  await enter();
  await expect(button(page, 'I see it too')).toBeVisible();
  await expect(page.locator('#vote')).toBeFocused();
  server.email = undefined;
  await page.goto('/warnings/new');
  await page.getByRole('radio', { name: 'Landslide' }).check({ force: true });
  await enter();
  await expect(button(page, 'Find where I am')).toBeVisible();
  await expect(page.locator('#next')).toBeFocused();
  await expect(page.getByRole('radio', { name: 'Landslide' })).toBeChecked();
});

test('when the session has ended, the page asks to sign in and keeps the choice', async ({
  page,
}) => {
  const server = await fake(page);
  await page.goto('/warnings/new');
  await find(page);
  server.email = undefined;
  await post(page);
  await expect(page.getByText('Sign in to post it')).toBeVisible();
  await expect(page.getByRole('radio', { name: 'Flood' })).toBeChecked();
});

test('a confirmed warning whose people changed their vote does not say "at least 3"', async ({
  page,
}) => {
  await fake(page, [
    report(1, { state: 'CONFIRMED', confirmations: 2 }),
    report(2, { state: 'CONFIRMED' }),
  ]);
  await page.goto('/warnings/1');
  await expect(page.locator('.one-state')).toContainText('Some have changed their answer');
  await expect(page.locator('.one-state')).not.toContainText('At least 3');
  await page.goto('/warnings/2');
  await expect(page.locator('.one-state')).toContainText('At least 3');
});

test('a page that cannot be loaded without internet is said, and works again later', async ({
  page,
}) => {
  await fake(page, [report(1)]);
  await page.goto('/warnings/1');
  await expect(page.locator('.votes')).toBeVisible();
  await loadedForOffline(page);
  let down = true;
  await page.route('**/*.js', (route) => (down ? route.abort() : route.fallback()));
  const said = page.locator('header').getByText('Check your internet connection');
  await page.getByRole('link', { name: 'All warnings' }).click();
  await expect(said).toBeVisible();
  await page.getByRole('link', { name: 'Home' }).click();
  await expect(page).toHaveURL(/\/$/);
  await expect(said).toHaveCount(0);
  down = false;
});
