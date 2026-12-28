import AxeBuilder from '@axe-core/playwright';
import type { Page } from '@playwright/test';
import { LANGUAGES, THEMES, WCAG, WIDTHS, choose, expect, test, troubles, wide } from './base';
import { HOME, everyKind, fakeReports, report } from './reports';

const cards = (page: Page) => page.locator('.warning');
const down = (page: Page) => page.locator('main').getByText('The server is not answering');
const none = (page: Page) => page.getByText('No community warnings.');

/** Someone signed in, with these places. */
async function fakePlaces(page: Page, reaches: string[]) {
  await page.route('**/api/v1/session', (route) =>
    route.fulfill({ json: { email: 'person@example.com', admin: false } }),
  );
  await page.route('**/api/v1/me/{reports,votes,flags}', (route) => route.fulfill({ json: [] }));
  await page.route('**/api/v1/me/device', (route) => route.fulfill({ json: { key: 'none' } }));
  await page.route('**/api/v1/me/strikes', (route) =>
    route.fulfill({ json: { blocked: false, strikes: [] } }),
  );
  await page.route('**/api/v1/me/places', (route) =>
    route.fulfill({
      json: reaches.map((reach, i) => ({
        id: i + 1,
        name: `Place ${i + 1}`,
        ...HOME,
        reach,
        areas: ['LK-1109'],
        off: [],
      })),
    }),
  );
}

/** Checks a page in one language and theme, at every width, with the made-up warnings and three places behind it. */
async function pages(page: Page, language: string, theme: string) {
  // Several checks of a whole page, each at up to ten widths.
  test.setTimeout(90_000);
  const problems = troubles(page);
  const server = await fakeReports(page, everyKind());
  await fakePlaces(page, ['3', 'AREA', '10']);
  await choose(page, language, theme);
  const check = async (what: string) => {
    const result = await new AxeBuilder({ page }).withTags(WCAG).analyze();
    expect(result.violations.map((v) => `${what} ${v.id}: ${v.nodes[0]?.html}`)).toEqual([]);
    for (const width of theme === 'light' ? WIDTHS : [390]) {
      await page.setViewportSize({ width, height: 900 });
      // The pieces of a map that is zoomed in are cut off by its box. That box itself is still checked.
      const over = (await wide(page)).filter((e) => !/^wide: (path|g|circle|rect|text)\./.test(e));
      expect(over, `${what} at ${width}`).toEqual([]);
      const out = await page.evaluate(() =>
        [...document.querySelectorAll('.card *')]
          .filter((e) => {
            const card = e.closest('.card')?.getBoundingClientRect();
            return card && e.getBoundingClientRect().right > card.right + 1;
          })
          .map((e) => e.textContent?.trim()),
      );
      expect(out, `${what}, outside its card at ${width}`).toEqual([]);
    }
    await page.setViewportSize({ width: 1280, height: 900 });
  };
  return { problems, server, check };
}

/** Opens Warnings and chooses one area, which the device then remembers. */
async function oneArea(page: Page) {
  await page.goto('/warnings');
  await expect(cards(page)).toHaveCount(28);
  await page.locator('#area').fill('kaduwela');
  await page.locator('.choices button').first().click();
  await expect(page.locator('.area.lit')).toHaveCount(1);
}

// Four short tests and not one long one: a browser that hangs then costs less time and says where.
for (const language of LANGUAGES) {
  for (const theme of THEMES) {
    const name = (what: string) => `${what}: accessible and fits, ${language} ${theme}`;

    test(name('the list of warnings'), async ({ page }) => {
      const { problems, check } = await pages(page, language, theme);
      await page.goto('/warnings');
      await expect(cards(page)).toHaveCount(28);
      await expect(page.locator('.mark')).toHaveCount(1);
      await check('the whole country');
      await oneArea(page);
      await check('one area');
      expect(problems).toEqual([]);
    });

    test(name('one warning in every state'), async ({ page }) => {
      const { problems, check } = await pages(page, language, theme);
      // 100 to 103: the four states of one type. The page of one warning is the longest for a cleared one.
      for (const id of [100, 101, 102, 103]) {
        await page.goto(`/warnings/${id}`);
        await expect(page.locator('.one-state')).toBeVisible();
        await check(`warning ${id}`);
      }
      await page.goto('/warnings/1');
      await expect(page.locator('h1')).toBeVisible();
      await check('a warning that has ended');
      expect(problems).toEqual([]);
    });

    test(name('my places with warnings and with none'), async ({ page }) => {
      const { problems, server, check } = await pages(page, language, theme);
      await page.goto('/places');
      await expect(page.locator('.place')).toHaveCount(3);
      await expect(page.locator('.place').first().locator('.warning')).toHaveCount(3);
      await check('my places');
      server.reports = [];
      await page.goto('/places');
      await expect(page.locator('.place .none')).toHaveCount(3);
      await check('my places with none');
      expect(problems).toEqual([]);
    });

    test(name('an old list, an empty one and none at all'), async ({ page }) => {
      const { problems, server, check } = await pages(page, language, theme);
      await oneArea(page);
      server.live = false;
      await page.goto('/warnings');
      await expect(page.locator('.old')).toBeVisible();
      await check('an old list');
      server.live = true;
      server.reports = [];
      await page.goto('/warnings');
      await expect(page.locator('.found .card')).toHaveCount(1);
      await check('none');
      expect(problems).toEqual([]);
      server.down = true;
      await page.goto('/warnings');
      await expect(page.locator('.found [role="alert"]')).toBeVisible();
      await check('the server is down');
    });
  }
}

for (const [type, name, advice, calls] of [
  ['FLOOD', 'Flood', 'Go to higher ground.', ['117']],
  ['LANDSLIDE', 'Landslide', 'Move away from the slope.', ['117']],
  ['ROAD', 'Blocked road', 'Take another road.', ['119']],
  ['ACCIDENT', 'Vehicle accident', 'Someone hurt?', ['1990', '119']],
  ['TREE', 'Fallen tree or power line', 'Do not touch the tree or any wire.', ['117']],
  ['BUILDING', 'Building damage', 'Stay away from the damaged walls.', ['117', '110']],
  ['POWER', 'Power cut', 'Do not touch loose wires.', ['117']],
] as const) {
  test(`${type}: the list and its own page say what it is, how sure it is and what to do`, async ({
    page,
  }) => {
    const cleared =
      type === 'POWER'
        ? 'Power is back'
        : type === 'ROAD' || type === 'ACCIDENT'
          ? 'Road is clear'
          : 'Cleared';
    const states = [
      ['NEW', 'Not confirmed yet'],
      ['CONFIRMED', 'Confirmed'],
      ['DISPUTED', 'Disputed'],
      ['CLEARED', cleared],
    ] as const;
    await fakeReports(
      page,
      states.map(([state], i) => report(i + 1, { type, state })),
    );
    await page.goto('/warnings');
    for (const [i, [, words]] of states.entries()) {
      const card = cards(page).nth(i);
      await expect(card.getByRole('link', { name, exact: true })).toBeVisible();
      await expect(card.locator('.state')).toHaveText(words);
      await expect(card).toContainText('Kaduwela');
      await expect(card).toContainText('10 min ago');
    }
    for (const [i, [, words]] of states.entries()) {
      await cards(page).nth(i).getByRole('link').click();
      await expect(page).toHaveURL(`/warnings/${i + 1}`);
      await expect(page.getByRole('heading', { level: 1 })).toHaveText(name);
      await expect(page.locator('.one-state .state')).toHaveText(words);
      await expect(page.getByText('Community warning, not official')).toBeVisible();
      await expect(page.locator('.todo')).toContainText(advice);
      expect(
        await page.locator('.todo a').evaluateAll((all) => all.map((a) => a.getAttribute('href'))),
      ).toEqual(calls.map((n) => `tel:${n}`));
      await page.getByRole('link', { name: 'All warnings' }).click();
    }
  });
}

test('only a made-up warning is marked as a sample, on every page', async ({ page }) => {
  await fakeReports(page, [report(1, { sample: true }), report(2)]);
  await fakePlaces(page, ['3']);
  for (const path of ['/warnings', '/places']) {
    await page.goto(path);
    await expect(cards(page)).toHaveCount(2);
    await expect(cards(page).nth(0).getByText('Sample', { exact: true })).toBeVisible();
    await expect(cards(page).nth(1).locator('.sample')).toHaveCount(0);
  }
  await page.goto('/warnings');
  await expect(page.getByText('Samples, not real: 1')).toBeVisible();
  await expect(page.locator('.mark-sample')).toHaveCount(1);
  await page.goto('/warnings/1');
  await expect(page.getByText('This did not happen.')).toBeVisible();
  await page.goto('/warnings/2');
  await expect(page.locator('.one-state')).toBeVisible();
  await expect(page.locator('.sample')).toHaveCount(0);
});

test('my places shows what is within the distance chosen, or in the area', async ({ page }) => {
  await fakeReports(page, [
    report(1, { type: 'TREE' }, 2950),
    report(2, { type: 'ROAD' }, 3050),
    report(3, { type: 'POWER', areas: ['LK-1103'] }, 400),
    report(4, { type: 'BUILDING', areas: ['LK-1109'] }, 20_000),
  ]);
  await fakePlaces(page, ['3', '5', 'AREA']);
  await page.goto('/places');
  const at = (n: number) => page.locator('.place').nth(n);
  await expect(at(0).locator('h3')).toHaveText(['Fallen tree or power line', 'Power cut']);
  await expect(at(0).locator('.warning').nth(0)).toContainText('About 3 km away');
  await expect(at(0).locator('.warning').nth(1)).toContainText('Less than 1 km away');
  await expect(at(1).locator('h3')).toHaveText([
    'Fallen tree or power line',
    'Blocked road',
    'Power cut',
  ]);
  await expect(at(2).locator('h3')).toHaveText([
    'Fallen tree or power line',
    'Blocked road',
    'Building damage',
  ]);
  await expect(at(2)).not.toContainText('away');
});

test('my places never says "none" before the list is there or while it is missing', async ({
  page,
}) => {
  const server = await fakeReports(page);
  server.down = true;
  await fakePlaces(page, ['3']);
  await page.goto('/places');
  await expect(page.locator('.place')).toHaveCount(1);
  await expect(down(page)).toBeVisible();
  await expect(none(page)).toHaveCount(0);
  server.down = false;
  await page.getByRole('button', { name: 'Try again' }).click();
  await expect(none(page)).toBeVisible();
  await expect(page.getByText('This does not mean there is no danger.')).toBeVisible();
  await expect(down(page)).toHaveCount(0);
});

test('when the server stops, the list stays, says how old it is, and is live again by itself', async ({
  page,
}) => {
  await page.clock.install();
  const server = await fakeReports(page, [report(1)]);
  await page.goto('/warnings');
  await expect(cards(page)).toHaveCount(1);
  await expect(page.getByText('Last updated')).toHaveCount(0);
  server.down = true;
  await page.clock.runFor(35_000);
  await expect(page.getByText('Last updated')).toBeVisible();
  await expect(cards(page)).toHaveCount(1);
  server.down = false;
  server.reports = [report(1), report(2)];
  await page.clock.runFor(35_000);
  await expect(cards(page)).toHaveCount(2);
  await expect(page.getByText('Last updated')).toHaveCount(0);
});

test('without a first list the page says the server is not answering, never "none"', async ({
  page,
}) => {
  const server = await fakeReports(page, [report(1)]);
  server.down = true;
  await page.goto('/warnings');
  await expect(down(page)).toBeVisible();
  await expect(none(page)).toHaveCount(0);
  await page.goto('/warnings/1');
  await expect(down(page)).toBeVisible();
  await expect(page.getByText('This warning has ended or was deleted')).toHaveCount(0);
  server.down = false;
  await page.getByRole('button', { name: 'Try again' }).click();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Flood');
});

test('without the names of the areas the warnings still show', async ({ page }) => {
  await fakeReports(page, [report(1)]);
  await fakePlaces(page, ['3']);
  await page.route('**/api/v1/divisions', (route) => route.fulfill({ status: 503 }));
  const problems = troubles(page);
  for (const path of ['/warnings', '/places', '/warnings/1']) {
    const refused = page.waitForResponse('**/api/v1/divisions');
    await page.goto(path);
    await refused;
    if (path === '/warnings') await expect(down(page)).toBeVisible();
    if (path === '/warnings/1') await expect(page.locator('.one-state')).toBeVisible();
    else await expect(cards(page).locator('p').first()).toHaveText(/^\s*10 min ago/);
  }
  // Angular says in the console when a page broke, and leaves what was drawn before.
  expect(problems.filter((p) => !p.startsWith('Failed to load resource'))).toEqual([]);
});

for (const language of LANGUAGES) {
  test(`the list does not move when the names of the areas arrive, ${language}`, async ({
    page,
  }) => {
    let names: () => void = () => undefined;
    await page.route('**/api/v1/divisions', async (route) => {
      await new Promise<void>((done) => (names = done));
      await route.continue();
    });
    await fakeReports(page, [report(1)]);
    await choose(page, language, 'light');
    for (const width of [390, 1280]) {
      await page.setViewportSize({ width, height: 900 });
      await page.goto('/warnings');
      await expect(cards(page)).toHaveCount(1);
      await page.evaluate(() => document.fonts.ready);
      const top = () =>
        page
          .locator('#found')
          .evaluate((e) => Math.round(e.getBoundingClientRect().top + window.scrollY));
      const before = await top();
      names();
      await expect(page.locator('#area')).toBeVisible();
      expect(Math.abs((await top()) - before), `at ${width}`).toBeLessThan(2);
    }
  });
}

test('a warning leaves at its end by the clock of the server, not of the device', async ({
  page,
}) => {
  const hours = 5 * 3_600_000;
  const at = (ms: number) => new Date(Date.now() + hours + ms).toISOString();
  await page.clock.install();
  const server = await fakeReports(page, [
    report(1, { postedAt: at(-630_000), endsAt: at(20_000) }),
    report(2, { type: 'ROAD', postedAt: at(-630_000), endsAt: at(3_600_000) }),
    // Over for the server, though not for this device.
    report(3, { type: 'POWER', postedAt: at(-3_600_000), endsAt: at(-60_000) }),
  ]);
  server.ahead = hours;
  await page.goto('/warnings/1');
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Flood');
  await page.getByRole('link', { name: 'All warnings' }).click();
  await expect(page.locator('.warning h3')).toHaveText(['Flood', 'Blocked road']);
  await expect(cards(page).first()).toContainText('10 min ago');
  await page.clock.runFor(25_000);
  await expect(page.locator('.warning h3')).toHaveText(['Blocked road']);
  await page.goto('/warnings/3');
  await expect(page.getByText('This warning has ended or was deleted')).toBeVisible();
  await expect(page.getByText('This does not mean the danger is over.')).toBeVisible();
});

test('one area can be chosen from the search and the map, and is remembered', async ({ page }) => {
  await fakeReports(page, [
    report(1),
    report(2, { type: 'ROAD', areas: ['LK-7112'], latitude: 8.3, longitude: 80.4 }),
  ]);
  await page.goto('/warnings');
  await expect(cards(page)).toHaveCount(2);
  await page.getByLabel('Search for an area').fill('කඩුවෙල');
  await page.getByRole('button', { name: 'Kaduwela' }).click();
  await expect(page.locator('#found')).toHaveText('Kaduwela');
  await expect(page.locator('#found')).toBeFocused();
  await expect(page.locator('.warning h3')).toHaveText(['Flood']);
  await page.reload();
  await expect(page.locator('#found')).toHaveText('Kaduwela');
  await expect(cards(page)).toHaveCount(1);
  await page.getByRole('button', { name: 'Whole country' }).click();
  await expect(cards(page)).toHaveCount(2);
  await page.locator('.mark[data-mark="LK-7112"]').click();
  await expect(page.locator('.warning h3')).toHaveText(['Blocked road']);
  await page.getByRole('button', { name: 'Whole country' }).click();
  await page.reload();
  await expect(cards(page)).toHaveCount(2);
  await page.getByLabel('Search for an area').fill('<b>Atlantis</b>');
  await expect(page.getByText('No area has that name')).toBeVisible();
});

test('the home page leads to the warnings of the area chosen there', async ({ page }) => {
  await fakeReports(page, [report(1), report(2, { areas: ['LK-7112'] })]);
  await page.goto('/');
  await page.getByLabel('Search for an area').fill('Kaduwela');
  await page.getByRole('button', { name: 'Kaduwela' }).click();
  await page.getByRole('link', { name: 'See the warnings here' }).click();
  await expect(page.locator('#found')).toHaveText('Kaduwela');
  await expect(cards(page)).toHaveCount(1);
});

test('where I am is sent once, not in the address, and a refusal leads to the search', async ({
  page,
  context,
}) => {
  await fakeReports(page, [report(1), report(2, { areas: ['LK-7112'] })]);
  const asked: string[] = [];
  page.on('request', (r) => {
    if (r.url().includes('divisions/here')) asked.push(`${r.method()} ${new URL(r.url()).search}`);
  });
  await page.goto('/warnings');
  const find = page.getByRole('button', { name: 'Where I am now' });
  await find.click();
  await expect(page.locator('main').getByRole('alert')).toHaveText(
    'Your browser did not say where you are. Search for your area instead.',
  );
  await expect(page.getByLabel('Search for an area')).toBeFocused();
  expect(asked).toEqual([]);
  await context.grantPermissions(['geolocation']);
  await context.setGeolocation({ latitude: 13.08, longitude: 80.27 });
  await find.click();
  await expect(page.getByText('You are not in Sri Lanka now.')).toBeVisible();
  // The real server finds the area.
  await context.setGeolocation({ latitude: 6.9036, longitude: 79.9547 });
  await find.click();
  await expect(page.locator('#found')).toHaveText('Kaduwela');
  await expect(cards(page)).toHaveCount(1);
  expect(asked).toEqual(['POST ', 'POST ']);
});

test('the street map of a warning is loaded only when it is asked for', async ({ page, tiles }) => {
  await fakeReports(page, [report(1)]);
  await page.goto('/warnings/1');
  await expect(page.locator('.one-map svg.map')).toBeVisible();
  await page.waitForLoadState('networkidle');
  expect(tiles).toEqual([]);
  await page.getByRole('button', { name: 'Show the streets' }).click();
  await expect(page.locator('.leaflet-tile-loaded').first()).toBeVisible();
  expect(tiles.length).toBeGreaterThan(0);
  // The site only, never which warning.
  for (const tile of tiles) expect(new URL(tile.referer ?? '').pathname).toBe('/');
});

test('ten thousand warnings open quickly, a few at a time', async ({ page }) => {
  await fakeReports(
    page,
    Array.from({ length: 10_000 }, (_, i) => report(i + 1, {}, i % 2900)),
  );
  await fakePlaces(page, ['3']);
  await page.goto('/warnings');
  await expect(page.getByText('Warnings: 10,000')).toBeVisible();
  await expect(cards(page)).toHaveCount(30);
  const more = page.getByRole('button', { name: 'Show more' });
  const took = await page.evaluate(async () => {
    const button = [...document.querySelectorAll('button')].find((b) =>
      b.textContent.includes('Show more'),
    );
    const start = performance.now();
    button?.click();
    await new Promise((done) => requestAnimationFrame(() => setTimeout(done)));
    return performance.now() - start;
  });
  await expect(cards(page)).toHaveCount(60);
  expect(took).toBeLessThan(500);
  await expect(more).toBeVisible();
  // Coming back from a warning finds the list as far open as it was.
  await cards(page).nth(50).getByRole('link').click();
  await expect(page.locator('.one-state')).toBeVisible();
  await page.goBack();
  await expect(cards(page)).toHaveCount(60);
  await page.goto('/places');
  await expect(cards(page)).toHaveCount(3);
  await page.getByRole('button', { name: 'Show more: Place 1' }).click();
  await expect(cards(page)).toHaveCount(30);
});

test('the old address of the areas page leads to the warnings', async ({ page }) => {
  await page.goto('/areas');
  await expect(page).toHaveURL('/warnings');
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Warnings');
});
