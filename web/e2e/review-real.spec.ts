import { expect } from './base';
import { signInAsAdmin, test } from './people';

// Nothing here is recorded, because it uses the password from .env.
test.use({ trace: 'off', screenshot: 'off', video: 'off' });

/** In the dry zone, away from the sample data and from together.spec.ts. Somewhere else each time. */
const latitude = 8.2 + Math.random() / 10;
const spot = { latitude, longitude: 80.9 };

test('a real warning is reported and hidden, and its person blocked and unblocked', async ({
  context,
  page,
  person,
  browser,
}) => {
  test.slow();
  const poster = await person(context, 'poster');
  const posted = await poster.send('POST', '/me/reports', { type: 'TREE', ...spot, different: [] });
  expect(posted.status()).toBe(201);
  const { id } = (await posted.json()) as { id: number };
  const other = await browser.newContext();
  const flagger = await person(other, 'flagger');
  expect((await flagger.send('PUT', `/me/flags/${id}`)).status()).toBe(204);

  // Only the admin, whatever the page shows: a guest and a normal user are refused by the server.
  const guest = await browser.newContext();
  for (const [who, status] of [
    [guest.request, 401],
    [other.request, 403],
  ] as const)
    for (const path of ['reports', 'reports?hidden=true', 'comments', 'blocked', 'log'])
      expect((await who.get(`/api/v1/admin/${path}`)).status(), path).toBe(status);
  for (const [method, path] of [
    ['PUT', `/admin/reports/${id}/hidden`],
    ['PUT', '/admin/blocked/1'],
    ['DELETE', '/admin/blocked/1'],
    ['DELETE', '/admin/comments/1'],
  ] as const)
    expect((await flagger.send(method, path)).status(), path).toBe(403);

  const office = await browser.newContext();
  const admin = await office.newPage();
  await admin.goto('/admin');
  await signInAsAdmin(admin);

  // Always by its number: other warnings can be in the list too.
  const card = admin.locator('.adm-card').filter({ has: admin.locator(`#card-${id}`) });
  await expect(card).toContainText('Reported');
  await expect(card.getByRole('link', { name: 'See the warning' })).toBeVisible();
  const agree = async () => {
    await expect(admin.locator('#sure')).toBeFocused();
    await card.locator('.sure .button').first().click();
  };
  const standing = async () => (await poster.send('GET', '/me/standing')).json();
  const another = () =>
    poster.send('POST', '/me/reports', {
      type: 'POWER',
      latitude: latitude + 0.05,
      longitude: 80.9,
      different: [],
    });
  expect(await standing()).toEqual({ blocked: false });

  // The two are apart: blocking leaves the warning, hiding leaves the person.
  await admin.locator(`#ask-${id}-BLOCK`).click();
  await agree();
  await expect(card.locator('.adm-blocked')).toHaveText('Blocked');
  expect(await standing()).toEqual({ blocked: true });
  const refused = await another();
  expect([refused.status(), await refused.json()]).toMatchObject([403, { reason: 'BLOCKED' }]);
  await page.goto(`/warnings/${id}`);
  await expect(page.locator('.vote app-blocked-note')).toBeVisible();
  await admin.locator(`#ask-${id}-HIDE`).click();
  await agree();
  await expect(card).toHaveCount(0);
  await page.reload();
  await expect(page.getByRole('heading', { level: 1 })).toContainText('ended or was deleted');

  await admin.getByRole('link', { name: 'Hidden' }).click();
  await expect(card.locator('.adm-blocked')).toBeVisible();
  await expect(card.getByRole('button')).toHaveCount(0);
  const account = (await card.locator('dl div').filter({ hasText: 'Account' }).innerText()).replace(
    /\D/g,
    '',
  );
  await admin.getByRole('link', { name: 'Blocked', exact: true }).click();
  await admin.locator(`#ask-${account}`).click();
  await expect(admin.locator('#sure')).toBeFocused();
  await admin.locator('.sure .button').first().click();
  await expect(admin.locator('.adm-note')).toContainText('can post, vote and comment again');
  expect(await standing()).toEqual({ blocked: false });
  // Not blocked any more: now only the limit of one post in ten minutes says no.
  expect((await another()).status()).toBe(429);

  await admin.getByRole('link', { name: 'Log' }).click();
  await expect(
    admin.locator('.adm-log strong').filter({ hasText: new RegExp(` (${id}|${account})$`) }),
  ).toHaveText([
    `Unblocked: account ${account}`,
    `Hidden: warning ${id}`,
    `Blocked: account ${account}`,
  ]);
  await admin.getByRole('button', { name: 'Sign out' }).click();
  await expect(admin.locator('.form')).toBeVisible();
  await office.close();
  await guest.close();
});
