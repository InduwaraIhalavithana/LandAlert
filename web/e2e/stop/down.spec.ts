import { execFileSync } from 'node:child_process';
import type { APIRequestContext } from '@playwright/test';
import { expect } from '../base';
import { code, test } from '../people';

/** Really stops the site's own containers, one at a time, so it must run alone: `npm run e2e:stop`. */
test.use({ trace: 'off', screenshot: 'off', video: 'off' });

const HEALTH = 'http://127.0.0.1:8301/actuator/health';
const docker = (...what: string[]) =>
  execFileSync('docker', ['compose', ...what], { cwd: '..', stdio: 'pipe' });

/** In the dry zone, away from every town of the sample data, and somewhere else each time. */
const lonely = () => ({ latitude: 8.2 + Math.random() / 5, longitude: 80.9 });

const reports = async (who: APIRequestContext) => {
  const answer = await who.get('/api/v1/reports');
  expect(answer.status()).toBe(200);
  return (await answer.json()) as { live: boolean; reports: { id: number }[] };
};

for (const [how, stop, start] of [
  ['stopped', 'stop', 'start'],
  ['stuck', 'pause', 'unpause'],
] as const) {
  test(`with the mail server ${how} the page says so, the rest works, and it recovers`, async ({
    page,
    context,
    browser,
    person,
  }) => {
    await person(context, 'mail');
    const guest = await browser.newContext();
    const signUp = await guest.newPage();
    const email = `later${Date.now()}@example.com`;
    await signUp.goto('/sign-up');
    await signUp.getByLabel('Email').fill(email);
    const ask = signUp.getByRole('button', { name: 'Send the code' });
    docker(stop, 'mail');
    try {
      await ask.click();
      await expect(signUp.getByRole('button', { name: 'Please wait' })).toBeVisible();
      await expect(signUp.getByText('The email service is not answering.')).toBeVisible({
        timeout: 12_000,
      });
      await expect(signUp.getByLabel('Email')).toHaveValue(email);
      // Only mail is missing: the health check stays green, or the whole site would be restarted for it.
      expect((await page.request.get(HEALTH)).status()).toBe(200);
      await page.goto('/warnings/new');
      await page.getByRole('radio', { name: 'Flood' }).check({ force: true });
      await expect(page.getByRole('button', { name: 'Find where I am' })).toBeVisible();
    } finally {
      docker(start, 'mail');
    }
    await expect(async () => {
      await ask.click({ timeout: 1000 });
      await expect(signUp.getByLabel('Code from the email')).toBeVisible({ timeout: 5000 });
    }).toPass({ timeout: 60_000 });
    expect(await code(guest, email, 1)).toMatch(/^\d{6}$/);
    await guest.close();
  });
}

test('with the database stopped the page says so and keeps the text, and it recovers', async ({
  page,
  context,
  request,
  browser,
  person,
}) => {
  const someone = await person(context, 'database');
  const spot = lonely();
  const posted = await someone.send('POST', '/me/reports', {
    type: 'FLOOD',
    ...spot,
    myLatitude: spot.latitude,
    myLongitude: spot.longitude,
  });
  expect(posted.status()).toBe(201);
  const { id } = (await posted.json()) as { id: number };
  await page.goto('/warnings');
  await expect(page.locator('.warning').first()).toBeVisible();
  const outside = await browser.newContext();
  const signUp = await outside.newPage();
  const email = `later${Date.now()}@example.com`;
  await signUp.goto('/sign-up');
  await signUp.getByLabel('Email').fill(email);
  const ask = signUp.getByRole('button', { name: 'Send the code' });
  docker('stop', '-t', '60', 'oracle');
  try {
    await ask.click();
    await expect(signUp.getByRole('button', { name: 'Please wait' })).toBeVisible();
    await expect(
      signUp.locator('app-trouble').getByText('The server is not answering'),
    ).toBeVisible({ timeout: 12_000 });
    await expect(signUp.getByLabel('Email')).toHaveValue(email);
    expect((await page.request.get(HEALTH)).status()).toBe(503);
    // Voting is off, and says so without a long wait.
    const vote = { vote: 'CLEARED', myLatitude: spot.latitude, myLongitude: spot.longitude };
    expect((await someone.send('PUT', `/me/votes/${id}`, vote)).status()).toBe(503);
    // The areas and the warnings are kept in memory, for a guest and for someone who is signed in.
    // After a while the answer says that it is old.
    for (const who of [request, page.request]) {
      expect((await who.get('/api/v1/divisions')).status()).toBe(200);
      await expect.poll(() => reports(who), { timeout: 40_000 }).toMatchObject({ live: false });
      expect((await reports(who)).reports.map((r) => r.id)).toContain(id);
    }
    // The pages say it too, to someone signed in who had the page open and to a guest who comes now.
    const old = 'The server is not answering. Last updated';
    await expect(page.getByText(old)).toBeVisible({ timeout: 60_000 });
    const guest = await browser.newContext();
    const visitor = await guest.newPage();
    await visitor.goto('/warnings');
    await expect(visitor.getByText(old)).toBeVisible();
    await expect(visitor.locator('.warning').first()).toBeVisible();
    // Its own page, because sample data can push it out of the first cards of the list.
    await visitor.goto(`/warnings/${id}`);
    await expect(visitor.getByText(old)).toBeVisible();
    await expect(visitor.getByRole('heading', { level: 1 })).toHaveText('Flood');
    await guest.close();
  } finally {
    docker('start', 'oracle');
    await expect
      .poll(async () => (await request.get(HEALTH)).status(), { timeout: 150_000 })
      .toBe(200);
  }
  // With the text still there, pressing the button again is enough.
  await ask.click();
  await expect(signUp.getByLabel('Code from the email')).toBeFocused();
  await outside.close();
  // Still signed in, and the own warning is still there.
  await page.goto('/account');
  await expect(page.locator('.me')).toBeVisible();
  expect((await someone.reports()).map((r) => r.id)).toEqual([id]);
});

test('a post while the database is stopped is kept, also after a reload, and is on the map once', async ({
  page,
  context,
  request,
  person,
}) => {
  await context.grantPermissions(['geolocation']);
  await context.setGeolocation(lonely());
  const poster = await person(context, 'poster');
  const mine = async () =>
    (await (await poster.send('GET', '/me/reports')).json()) as { id: number }[];
  await page.goto('/warnings/new');
  await page.getByRole('radio', { name: 'Flood' }).check({ force: true });
  await page.getByRole('button', { name: 'Find where I am' }).click();
  await expect(page.locator('#found')).toBeFocused();
  const send = page.getByRole('button', { name: 'Yes, send it now' });
  const lost = page.getByText('It did not reach the server');
  const stored = () => page.evaluate(() => localStorage.getItem('not-sent'));
  docker('stop', '-t', '60', 'oracle');
  try {
    await page.getByRole('button', { name: 'Post the warning' }).click();
    await expect(page.getByRole('button', { name: 'Please wait' })).toBeVisible();
    await expect(lost).toBeVisible({ timeout: 25_000 });
    // Nobody can say who is signed in now. That must not throw it away.
    const session = page.waitForResponse('**/api/v1/session', { timeout: 30_000 });
    await page.reload();
    expect((await session).status()).toBeGreaterThanOrEqual(500);
    await expect(page.locator('#kept')).toContainText('Not sent: Flood');
    expect(await stored()).not.toBeNull();
  } finally {
    docker('start', 'oracle');
    await expect
      .poll(async () => (await request.get(HEALTH)).status(), { timeout: 150_000 })
      .toBe(200);
  }
  expect(await mine()).toEqual([]);
  await page.reload();
  await send.click();
  await page.waitForURL(/warnings\/\d+$/);
  await expect(page.locator('#said')).toContainText('Your warning is on the map');
  expect(await mine()).toHaveLength(1);
  expect(await stored()).toBeNull();
});

test('with the database stuck a reading gives up, and the warnings are live again by themselves', async ({
  request,
}) => {
  const since = new Date().toISOString();
  const log = () => docker('logs', '--since', since, 'api').toString();
  await expect.poll(() => reports(request), { timeout: 30_000 }).toMatchObject({ live: true });
  docker('pause', 'oracle');
  try {
    // Said while it is still stuck: the reading did not wait for an answer that may never come.
    await expect.poll(log, { timeout: 45_000 }).toContain('The reports cannot be read');
    await expect.poll(() => reports(request), { timeout: 30_000 }).toMatchObject({ live: false });
  } finally {
    docker('unpause', 'oracle');
  }
  await expect.poll(() => reports(request), { timeout: 60_000 }).toMatchObject({ live: true });
});
