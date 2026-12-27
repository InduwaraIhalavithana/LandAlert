import { expect, test } from './base';
import { readFileSync } from 'node:fs';

// Nothing here is recorded, because it uses the password from .env.
test.use({ trace: 'off', screenshot: 'off', video: 'off' });

/** On the real server, so each run adds two lines to the admin log. The other admin tests, in site.spec.ts, use fake answers. */
test('the admin signs in with the keyboard, sees that in the log and signs out', async ({
  page,
}) => {
  const settings = readFileSync('../.env', 'utf8');
  const setting = (key: string) => new RegExp(`^${key}=(.+?)\\r?$`, 'm').exec(settings)?.[1];
  const secret = setting('ADMIN_PASSWORD');
  if (!secret) throw new Error('No ADMIN_PASSWORD in .env: run start-services.bat');
  const email = setting('ADMIN_EMAIL') ?? 'admin@landalert.example';
  await page.goto('/admin?view=log');
  await page.getByLabel('Email').fill(email);
  // Not fill(): its error message would repeat the text.
  const box = page.getByLabel('Password', { exact: true });
  await box.evaluate((e, v) => {
    (e as HTMLInputElement).value = v;
    e.dispatchEvent(new Event('input'));
  }, secret);
  await box.press('Enter');
  const first = page.locator('.adm-log li').first();
  await expect(first).toContainText('Signed in');
  await expect(first).toContainText(email);
  await expect(page.locator('h1')).toBeFocused();
  await page.reload();
  await expect(first).toContainText('Signed in');
  await page.getByRole('button', { name: 'Sign out' }).press('Enter');
  await expect(page.locator('.form')).toBeVisible();
  await page.reload();
  await expect(page.locator('.form')).toBeVisible();
  expect((await page.request.get('/api/v1/admin/log')).status()).toBe(401);
});
