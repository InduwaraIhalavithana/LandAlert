import { choose, expect, wide } from './base';
import { test } from './people';

// Uses the real server. Nothing is recorded, because passwords are sent.
test.use({ trace: 'off', screenshot: 'off', video: 'off' });

test('a second person cannot see, change or delete the place of the first', async ({
  context,
  browser,
  person,
}) => {
  const other = await browser.newContext();
  const [owner, stranger] = [await person(context, 'owner'), await person(other, 'stranger')];
  const saved = await owner.send('POST', '/me/places', {
    name: 'Home',
    latitude: 6.9344,
    longitude: 79.8428,
    reach: '3',
  });
  expect(saved.status()).toBe(201);
  const before = await owner.places();
  const mine = `/me/places/${before[0]?.id}`;
  const change = { name: 'Taken over', reach: 'AREA' };

  expect(await stranger.places()).toEqual([]);
  for (const answer of [
    await stranger.send('PUT', mine, change),
    await stranger.send('DELETE', mine),
  ]) {
    // Not 403: that could be the missing token, and would say that the place exists.
    expect(answer.status()).toBe(404);
    expect(await answer.json()).toMatchObject({ reason: 'NO_PLACE' });
  }
  expect(await owner.places()).toEqual(before);

  // The same requests are fine when the owner sends them, so they were refused for who sent them.
  expect((await owner.send('PUT', mine, change)).status()).toBe(200);
  expect((await owner.send('DELETE', mine)).status()).toBe(204);
});

test('a spot near a border gets its own area and an overlap gets both, on a phone in Tamil', async ({
  page,
  context,
  person,
}) => {
  const someone = await person(context, 'border');
  await context.grantPermissions(['geolocation']);
  await choose(page, 'ta', 'light');
  await page.setViewportSize({ width: 390, height: 800 });
  const divisions = (await (await context.request.get('/api/v1/divisions')).json()) as {
    code: string;
    nameTa: string;
  }[];
  const name = (area: string) => divisions.find((d) => d.code === area)?.nameTa ?? area;
  await page.goto('/places');

  for (const [i, { spot, areas }] of [
    // In Ratmalana, 350 m from the border. Rounded to 6.81, 79.89 it would be in Moratuwa.
    { spot: { latitude: 6.81472, longitude: 79.88535 }, areas: ['LK-1131'] },
    // Where the shapes of Kalmunai North and Kalmunai overlap.
    { spot: { latitude: 7.42044, longitude: 81.81017 }, areas: ['LK-5221', 'LK-5224'] },
  ].entries()) {
    await context.setGeolocation({ ...spot, accuracy: 10 });
    if (i) await page.locator('.button:has(use[href$="#plus"])').click();
    await page.locator('#place').fill(`வீடு ${i}`);
    await page.locator('.ways input').nth(1).check();
    await page.locator('.where .button').click();
    await expect(page.locator('.map-state.ready')).toBeVisible();
    await page.locator('.place-form > .buttons .button').first().click();
    await expect(page.locator('.place')).toHaveCount(i + 1);
    await expect(page.locator('.place').nth(i).locator('p').first()).toHaveText(
      areas.map(name).join(', '),
    );
    expect((await someone.places())[i]).toMatchObject({
      areas,
      latitude: Number(spot.latitude.toFixed(2)),
      longitude: Number(spot.longitude.toFixed(2)),
    });
  }
  for (const width of [320, 390]) {
    await page.setViewportSize({ width, height: 800 });
    expect(await wide(page), `at ${width}`).toEqual([]);
  }
});
