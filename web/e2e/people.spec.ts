import { choose, expect, wide } from './base';
import { test } from './people';

// Uses the real server. Nothing is recorded, because passwords are sent.
test.use({ trace: 'off', screenshot: 'off', video: 'off' });

test('a second person cannot see or delete the warning of the first as their own', async ({
  context,
  browser,
  person,
}) => {
  const other = await browser.newContext();
  const [owner, stranger] = [await person(context, 'owner'), await person(other, 'stranger')];
  // In the dry zone, away from every town of the sample data. Somewhere else each time.
  const spot = { latitude: 8.75 + Math.random() / 20, longitude: 80.9 };
  const posted = await owner.send('POST', '/me/reports', {
    type: 'TREE',
    ...spot,
    myLatitude: spot.latitude,
    myLongitude: spot.longitude,
  });
  expect(posted.status()).toBe(201);
  const before = await owner.reports();
  expect(before).toHaveLength(1);
  const mine = `/me/reports/${before[0]?.id}`;

  expect(await stranger.reports()).toEqual([]);
  const answer = await stranger.send('DELETE', mine);
  // Not 403: that could be the missing token, and would say whose it is.
  expect(answer.status()).toBe(404);
  expect(await answer.json()).toMatchObject({ reason: 'NO_REPORT' });
  expect(await owner.reports()).toEqual(before);

  // The same request is fine when the owner sends it, so it was refused for who sent it.
  expect((await owner.send('DELETE', mine)).status()).toBe(204);
  expect(await owner.reports()).toEqual([]);
});

for (const [what, spot, areas] of [
  // In Ratmalana, 350 m from the border with Moratuwa.
  ['near a border gets its own area', { latitude: 6.81472, longitude: 79.88535 }, ['LK-1131']],
  // Where the shapes of Kalmunai North and Kalmunai overlap.
  ['in an overlap gets both', { latitude: 7.42044, longitude: 81.81017 }, ['LK-5221', 'LK-5224']],
] as const)
  test(`a warning ${what}, on a phone in Tamil`, async ({ page, context, person }) => {
    await person(context, 'border');
    await context.grantPermissions(['geolocation']);
    await context.setGeolocation({ ...spot, accuracy: 10 });
    await choose(page, 'ta', 'light');
    await page.setViewportSize({ width: 390, height: 800 });
    const divisions = (await (await context.request.get('/api/v1/divisions')).json()) as {
      code: string;
      nameTa: string;
    }[];
    const names = areas.map((area) => divisions.find((d) => d.code === area)?.nameTa ?? area);
    await page.goto('/warnings/new');
    // A landslide: the sample data has those only in the hills, so none is close by.
    await page.locator('.kinds input').nth(1).check({ force: true });
    await page.locator('#next button').click();
    await page.locator('.big-button').click();
    await page.waitForURL(/warnings\/\d+$/);
    await expect(page.locator('.one-area')).toHaveText(names.join(', '));
    for (const width of [320, 390]) {
      await page.setViewportSize({ width, height: 800 });
      expect(await wide(page), `at ${width}`).toEqual([]);
    }
  });
