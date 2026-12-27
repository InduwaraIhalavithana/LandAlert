import { readFileSync } from 'node:fs';
import { expect } from './base';
import { test } from './people';

// Nothing here is recorded, because it uses the password from .env.
test.use({ trace: 'off', screenshot: 'off', video: 'off' });

/** In the dry zone, away from the sample data and from together.spec.ts. Somewhere else each time. */
const latitude = 8.2 + Math.random() / 10;
const spot = { latitude, longitude: 80.9, myLatitude: latitude, myLongitude: 80.9 };

test('a real warning is reported, hidden as fake, and changed to a mistake', async ({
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
    for (const path of ['reports', 'reports?hidden=true', 'blocked', 'log'])
      expect((await who.get(`/api/v1/admin/${path}`)).status(), path).toBe(status);
  for (const [method, path, body] of [
    ['PUT', `/admin/reports/${id}/hidden`, { reason: 'FAKE' }],
    ['DELETE', `/admin/reports/${id}/strike`, undefined],
    ['DELETE', '/admin/blocked/1', undefined],
  ] as const)
    expect((await flagger.send(method, path, body)).status(), path).toBe(403);

  const settings = readFileSync('../.env', 'utf8');
  const setting = (key: string) => new RegExp(`^${key}=(.+?)\\r?$`, 'm').exec(settings)?.[1];
  const secret = setting('ADMIN_PASSWORD');
  if (!secret) throw new Error('No ADMIN_PASSWORD in .env: run start-services.bat');
  const office = await browser.newContext();
  const admin = await office.newPage();
  await admin.goto('/admin');
  await admin.getByLabel('Email').fill(setting('ADMIN_EMAIL') ?? 'admin@landalert.example');
  // Not fill(): its error message would repeat the text.
  const box = admin.getByLabel('Password', { exact: true });
  await box.evaluate((e, v) => {
    (e as HTMLInputElement).value = v;
    e.dispatchEvent(new Event('input'));
  }, secret);
  await box.press('Enter');

  // Always by its number: other warnings can be in the list too.
  const card = admin.locator('.adm-card').filter({ has: admin.locator(`#card-${id}`) });
  await expect(card).toContainText('Reported');
  await expect(card).toContainText('Strikes: 0');
  await expect(card.getByRole('link', { name: 'See the warning' })).toBeVisible();
  await card.getByRole('button', { name: 'Hide as fake' }).click();
  await card.locator('.sure .button').first().click();
  await expect(card).toHaveCount(0);
  await page.goto(`/warnings/${id}`);
  await expect(page.getByRole('heading', { level: 1 })).toContainText('ended or was deleted');
  const standing = async () => (await poster.send('GET', '/me/strikes')).json();
  expect(((await standing()) as { strikes: unknown[] }).strikes).toHaveLength(1);

  await admin.getByRole('link', { name: 'Hidden' }).click();
  await expect(card).toContainText('Strikes: 1');
  await card.getByRole('button', { name: 'It was a mistake' }).click();
  await card.locator('.sure .button').first().click();
  await expect(card).toContainText('A mistake');
  await expect(card).toContainText('Strikes: 0');
  expect(await standing()).toEqual({ blocked: false, strikes: [] });

  await admin.getByRole('link', { name: 'Log' }).click();
  await expect(admin.locator('.adm-log strong').filter({ hasText: String(id) })).toHaveText([
    `Fake changed to a mistake: warning ${id}`,
    `Hidden as fake: warning ${id}`,
  ]);
  await admin.getByRole('button', { name: 'Sign out' }).click();
  await expect(admin.locator('.form')).toBeVisible();
  await office.close();
  await guest.close();
});
