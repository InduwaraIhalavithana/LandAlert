import { expect, test } from './base';
import { signInAsAdmin } from './people';

// Nothing here is recorded, because it uses the password from .env.
test.use({ trace: 'off', screenshot: 'off', video: 'off' });

/** On the real server, so each run adds two lines to the admin log. The other admin tests, in site.spec.ts, use fake answers. */
test('the admin signs in with the keyboard, sees that in the log and signs out', async ({
  page,
}) => {
  await page.goto('/admin?view=log');
  const email = await signInAsAdmin(page);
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
