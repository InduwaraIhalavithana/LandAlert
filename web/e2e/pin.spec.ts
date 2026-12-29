import { readFileSync } from 'node:fs';
import type { Page } from '@playwright/test';
import { expect, test } from './base';
import { fakeTiles, zoomOf, zoomTo } from './map';
import { fakeReports, report } from './reports';

/** Where the street map opens, what happens without its pictures, and that nothing asks where the visitor is. */
const PICTURES = 'https://tile.openstreetmap.org/**';

/** Someone signed in. Gives the bodies of what is posted and voted. */
async function signedIn(page: Page) {
  await fakeReports(page, [report(1)]);
  const sent: Record<string, unknown>[] = [];
  await page.route('**/api/v1/{session,me/**}', (route) => {
    const path = new URL(route.request().url()).pathname;
    if (route.request().method() !== 'GET') {
      sent.push(route.request().postDataJSON() as Record<string, unknown>);
      return route.fulfill(
        path.endsWith('/reports')
          ? { status: 201, json: { id: 1 } }
          : { json: { report: 1, vote: 'SEEN' } },
      );
    }
    if (path.endsWith('/session'))
      return route.fulfill({ json: { email: 'person@example.com', admin: false } });
    return route.fulfill({ json: path.endsWith('/standing') ? { blocked: false } : [] });
  });
  return sent;
}

async function openMap(page: Page) {
  await page.goto('/warnings/new');
  await page.getByRole('radio', { name: 'Flood' }).check({ force: true });
  await page.getByRole('button', { name: 'Show the streets' }).click();
}
const post = (page: Page) => page.getByRole('button', { name: 'Post the warning' });
const state = (page: Page) => page.locator('.found-me');
const broken = (page: Page) => page.getByText('nothing can be posted without the map');

// Far apart: a wrong scale can be right in one corner of the island only.
for (const code of ['LK-1109', 'LK-4136', 'LK-9103', 'LK-5221'])
  test(`the map opens on the true middle of the area chosen before, ${code}`, async ({
    page,
    tiles,
  }) => {
    // From the data the shapes were made of, not from our own small map.
    const { features } = JSON.parse(readFileSync('../fixtures/divisions/dsds.geojson', 'utf8')) as {
      features: { properties: { id: string }; geometry: { coordinates: unknown } }[];
    };
    const shape = features.find((f) => f.properties.id === code)?.geometry.coordinates;
    if (!shape) throw new Error(`${code} is not in the data`);
    const numbers = (shape as number[][][]).flat(Infinity) as number[];
    const middle = (part: number[]) => (Math.min(...part) + Math.max(...part)) / 2;
    const longitude = middle(numbers.filter((_, i) => i % 2 === 0));
    const latitude = middle(numbers.filter((_, i) => i % 2 === 1));
    const sent = await signedIn(page);
    await page.addInitScript((c) => localStorage.setItem('area', c), code);
    await openMap(page);
    await expect.poll(() => zoomOf(page)).toBe('12');
    await expect.poll(() => tiles.length).toBeGreaterThan(0);
    await zoomTo(page, 14);
    await expect(state(page)).toHaveText('The pin is set.');
    await post(page).click();
    await expect.poll(() => sent.length).toBe(1);
    // The small map is drawn in steps of 0.006 degrees, about 650 m.
    expect(Math.abs(Number(sent[0]?.['latitude']) - latitude)).toBeLessThan(0.007);
    expect(Math.abs(Number(sent[0]?.['longitude']) - longitude)).toBeLessThan(0.007);
  });

for (const how of ['no area was chosen', 'the middles cannot be read'] as const)
  test(`when ${how}, the map opens on the whole island`, async ({ page, tiles }) => {
    await signedIn(page);
    if (how !== 'no area was chosen') {
      await page.addInitScript(() => localStorage.setItem('area', 'LK-1109'));
      await page.route('**/map.json', (route) => route.fulfill({ status: 503 }));
    }
    await openMap(page);
    await expect.poll(() => zoomOf(page)).toMatch(/^[67]$/);
    await expect.poll(() => tiles.length).toBeGreaterThan(0);
    await expect(state(page)).toHaveText('Zoom in until you see the streets.');
    // Taps lead to the streets.
    for (const level of ['10', '12', '14']) {
      await page.locator('.street-map').click({ position: { x: 120, y: 90 } });
      await expect.poll(() => zoomOf(page)).toBe(level);
    }
    await expect(state(page)).toHaveText('The pin is set.');
  });

test('without its pictures the map gives no spot and nothing is posted, until "Try again" works', async ({
  page,
}) => {
  const sent = await signedIn(page);
  await page.route(PICTURES, (route) => route.fulfill({ status: 404 }));
  await openMap(page);
  await expect(broken(page)).toBeVisible();
  await expect.poll(() => zoomOf(page)).toMatch(/^[67]$/);
  await zoomTo(page, 15);
  await expect(broken(page)).toBeVisible();
  await expect(state(page)).toHaveText('Zoom in until you see the streets.');
  await post(page).click();
  await expect(page.locator('app-trouble .problem')).toContainText('Zoom in');
  // Still broken: the button says so again.
  const again = page.getByRole('button', { name: 'Try again' });
  await again.click();
  await expect(broken(page)).toBeVisible();
  // The button was gone for a moment, so the keyboard goes on from the map, not from the top of the page.
  await expect(page.locator('.street-map')).toBeFocused();
  expect(sent).toEqual([]);

  await page.unroute(PICTURES);
  await fakeTiles(page);
  await again.click();
  await expect(state(page)).toHaveText('The pin is set.');
  await expect(broken(page)).toHaveCount(0);
  await expect(again).toHaveCount(0);
  await post(page).click();
  await expect.poll(() => sent.length).toBe(1);
});

test('when the map itself does not load, "Try again" brings it', async ({ page, tiles }) => {
  await signedIn(page);
  await page.route('**/street-map.css', (route) => route.abort(), { times: 1 });
  await openMap(page);
  await expect(broken(page)).toBeVisible();
  expect(tiles).toEqual([]);
  await page.getByRole('button', { name: 'Try again' }).click();
  await expect(page.locator('.street-map')).toBeFocused();
  await expect(broken(page)).toHaveCount(0);
  await expect.poll(() => tiles.length).toBeGreaterThan(0);
  await zoomTo(page, 14);
  await expect(state(page)).toHaveText('The pin is set.');
});

test('the site never asks where the visitor is', async ({ page, context, tiles }) => {
  void tiles;
  // Allowed, so that a question would not fail quietly.
  await context.grantPermissions(['geolocation']);
  await page.addInitScript(() => {
    const asked = () => sessionStorage.setItem('asked', location.pathname);
    navigator.geolocation.getCurrentPosition = asked;
    navigator.geolocation.watchPosition = () => {
      asked();
      return 0;
    };
  });
  const asked = () => page.evaluate(() => sessionStorage.getItem('asked'));
  const sent = await signedIn(page);
  const answer = await page.goto('/');
  expect(answer?.headers()['permissions-policy']).toContain('geolocation=()');
  await page.goto('/warnings');
  await expect(page.locator('#area')).toBeVisible();
  // Every button of the page, one after the other.
  for (const button of await page.getByRole('main').getByRole('button').all())
    if (await button.isVisible()) await button.click();
  expect(await asked()).toBeNull();
  await page.goto('/warnings/1');
  await page.getByRole('button', { name: 'I see it too' }).click();
  await expect(page.locator('.vote-said')).toContainText('Your vote is saved.');
  await openMap(page);
  await zoomTo(page, 14);
  await post(page).click();
  await expect.poll(() => sent.length).toBe(2);
  expect(await asked()).toBeNull();
  // And nothing about it is sent.
  expect(sent.map((body) => Object.keys(body).sort())).toEqual([
    ['vote'],
    ['different', 'latitude', 'longitude', 'type'],
  ]);
  // The check itself works.
  await page.evaluate(() => navigator.geolocation.getCurrentPosition(() => undefined));
  expect(await asked()).not.toBeNull();
});
