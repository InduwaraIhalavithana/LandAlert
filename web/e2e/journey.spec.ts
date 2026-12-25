import type { Page } from '@playwright/test';
import { expect, test } from './base';

// Uses the real server and its test inbox. Nothing is recorded, because passwords are typed.
test.use({ trace: 'off', screenshot: 'off', video: 'off' });

const INBOX = process.env['MAIL_URL'] ?? 'http://127.0.0.1:8303';

/** The newest code sent to this address, once there are this many mails. */
async function code(page: Page, email: string, mails: number): Promise<string> {
  let found = '';
  await expect
    .poll(async () => {
      const answer = await page.request.get(`${INBOX}/api/v1/search?query=to:${email}`);
      const { messages } = (await answer.json()) as { messages: { Snippet: string }[] };
      found = /\d{6}/.exec(messages[0]?.Snippet ?? '')?.[0] ?? '';
      return messages.length;
    })
    .toBe(mails);
  return found;
}

test('a person signs up, saves places, changes the password and deletes the account, with the keyboard only', async ({
  page,
  browser,
}) => {
  test.slow();
  const id = `${Date.now()}${Math.floor(Math.random() * 1000)}`;
  const email = `journey${id}@example.com`;
  const [first, second] = [`first ${id}`, `second ${id}`];
  const enter = (name: string) => page.getByRole('button', { name, exact: true }).press('Enter');
  const button = (name: string) =>
    page.getByRole('main').getByRole('button', { name, exact: true });

  await page.goto('/places');
  await page.getByRole('link', { name: 'Make an account' }).press('Enter');
  // The page before also has a box for the email.
  await expect(page.getByRole('heading', { name: 'Make an account' })).toBeVisible();
  await page.getByLabel('Email').fill(email);
  await page.getByLabel('Email').press('Enter');
  const sent = await code(page, email, 1);
  // A reload in the middle forgets the first step, but the code still works.
  await page.reload();
  await page.getByLabel('Email').fill(email);
  await enter('I already have a code');
  await page.getByLabel('Code from the email').fill(sent);
  await page.getByLabel('Password', { exact: true }).fill(first);
  await page.getByLabel('Password', { exact: true }).press('Enter');
  await expect(page).toHaveURL(/\/places$/);

  // Without the map. The server finds the area that was chosen.
  await page.getByLabel('Name of the place').fill('<b>අම්මාගේ</b> 🏡');
  await page.getByRole('radio', { name: 'Street map' }).focus();
  await page.keyboard.press('ArrowLeft');
  await expect(page.getByRole('radio', { name: 'List of areas' })).toBeChecked();
  await page.getByLabel('Search for an area').fill('Kalmunai North');
  await page.keyboard.press('Enter');
  await enter('Save the place');
  const place = page.locator('.place');
  await expect(place).toContainText('<b>අම්මාගේ</b> 🏡');
  await expect(place).toContainText('Kalmunai North');
  await expect(place).toContainText('The whole area');
  await expect(page.locator('h1')).toBeFocused();
  await enter('Change: <b>අම්මාගේ</b> 🏡');
  await page.getByLabel('Name of the place').fill('Home');
  await page.getByLabel('Name of the place').press('Enter');
  await expect(place.getByRole('heading')).toHaveText('Home');
  await page.reload();
  await expect(place.getByRole('heading')).toHaveText('Home');

  // The same person on a second device.
  const other = await (await browser.newContext()).newPage();
  await other.goto('/account');
  await other.getByLabel('Email').fill(email.toUpperCase());
  await other.getByLabel('Password', { exact: true }).fill(first);
  await other.getByLabel('Password', { exact: true }).press('Enter');
  await expect(other.locator('.place')).toHaveCount(1);

  // A new password signs out both, and the old one no longer works.
  await page.goto('/new-password');
  await page.getByLabel('Email').fill(email);
  await page.getByLabel('Email').press('Enter');
  const reset = await code(page, email, 2);
  await page.getByLabel('Code from the email').fill(reset);
  await page.getByLabel('New password', { exact: true }).fill(second);
  await page.getByLabel('New password', { exact: true }).press('Enter');
  await expect(page.getByText('Your new password is saved.')).toBeVisible();
  await other.reload();
  await expect(other.getByLabel('Email')).toBeVisible();
  await expect(other.locator('.place')).toHaveCount(0);
  await other.context().close();
  await page.getByLabel('Email').fill(email);
  await page.getByLabel('Password', { exact: true }).fill(first);
  await button('Sign in').press('Enter');
  await expect(page.getByText('The email or password is wrong.')).toBeVisible();

  // The cookie that protects the forms is lost: the page fetches a new one by itself.
  await page.context().clearCookies();
  await page.getByLabel('Password', { exact: true }).fill(second);
  await button('Sign in').press('Enter');
  await expect(place).toHaveCount(1);

  // Sign out: the back button shows no places.
  await page.goto('/account');
  await enter('Sign out');
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeFocused();
  await page.goBack();
  await expect(page.getByLabel('Email')).toBeVisible();
  await expect(place).toHaveCount(0);

  await page.goto('/account');
  await page.getByLabel('Email').fill(email);
  await page.getByLabel('Password', { exact: true }).fill(second);
  await button('Sign in').press('Enter');
  await expect(place).toHaveCount(1);
  await page.goto('/account');
  await enter('Delete my account');
  await expect(page.getByLabel('Password', { exact: true })).toBeFocused();
  await page.keyboard.type(first);
  await page.keyboard.press('Enter');
  await expect(page.getByText('The password is wrong.')).toBeVisible();
  await page.getByLabel('Password', { exact: true }).fill(second);
  await page.keyboard.press('Enter');
  await expect(page.getByText('Your account and your places are deleted.')).toBeVisible();
  expect((await page.request.get('/api/v1/me/places')).status()).toBe(401);
  await page.getByLabel('Email').fill(email);
  await page.getByLabel('Password', { exact: true }).fill(second);
  await button('Sign in').press('Enter');
  await expect(page.getByText('The email or password is wrong.')).toBeVisible();
});
