import { execFileSync } from 'node:child_process';
import { expect } from '../base';
import { code, test } from '../people';

/** Really stops the site's own containers, one at a time, so it must run alone: `npm run e2e:stop`. */
test.use({ trace: 'off', screenshot: 'off', video: 'off' });

const HEALTH = 'http://127.0.0.1:8301/actuator/health';
const docker = (...what: string[]) =>
  execFileSync('docker', ['compose', ...what], { cwd: '..', stdio: 'pipe' });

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
      await page.goto('/places');
      await expect(page.getByLabel('Name of the place')).toBeVisible();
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
  person,
}) => {
  const someone = await person(context, 'database');
  await someone.send('POST', '/me/places', {
    name: 'Home',
    latitude: 6.9344,
    longitude: 79.8428,
    reach: '3',
  });
  await page.goto('/places');
  await page.getByRole('button', { name: 'Change: Home' }).click();
  await page.getByLabel('Name of the place').fill('Old home');
  const save = page.getByRole('button', { name: 'Save', exact: true });
  docker('stop', '-t', '60', 'oracle');
  try {
    await save.click();
    await expect(page.getByRole('button', { name: 'Please wait' })).toBeVisible();
    await expect(page.getByText('The server is not answering')).toBeVisible({ timeout: 12_000 });
    await expect(page.getByLabel('Name of the place')).toHaveValue('Old home');
    expect((await page.request.get(HEALTH)).status()).toBe(503);
    // The areas are kept in memory. Only for guests: a session is read from the database.
    expect((await request.get('/api/v1/divisions')).status()).toBe(200);
  } finally {
    docker('start', 'oracle');
    await expect
      .poll(async () => (await request.get(HEALTH)).status(), { timeout: 150_000 })
      .toBe(200);
  }
  // Still signed in, with the text still there: pressing the button again is enough.
  await save.click();
  await expect(page.getByRole('heading', { name: 'Old home' })).toBeVisible();
});
