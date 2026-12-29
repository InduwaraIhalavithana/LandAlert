import type { Page } from '@playwright/test';
import { expect, troubles } from './base';
import { fakeTiles, openAt, setPin, zoomOf } from './map';
import { test } from './people';
import { loadedForOffline } from './reports';

/** In the dry zone, away from every town of the sample data. Somewhere else each time, so that no run sees the warnings of another. */
const start = 8.55 + Math.random() / 10;
const longitude = 80.83 + Math.random() / 10;
const at = (n: number) => ({ latitude: start + n, longitude });

test('two real people: one posts with the keyboard, the other joins, votes and reports', async ({
  context,
  page,
  person,
  browser,
  tiles,
}) => {
  void tiles;
  test.slow();
  const problems = troubles(page);
  await openAt(page, at(0));
  await person(context, 'poster');
  await page.goto('/warnings/new');
  await page.getByRole('radio', { name: 'Flood' }).focus();
  await page.keyboard.press('Space');
  for (let i = 0; i < 3; i++) await page.keyboard.press('ArrowRight');
  await expect(page.getByRole('radio', { name: 'Vehicle accident' })).toBeChecked();
  const tabTo = async (name: string, role: 'button' | 'application' = 'button') => {
    const wanted = page.getByRole('main').getByRole(role, { name });
    await expect(wanted).toBeVisible();
    for (let i = 0; i < 8; i++) {
      await page.keyboard.press('Tab');
      if (await wanted.evaluate((e) => e === document.activeElement)) return;
    }
    throw new Error(`Tab does not reach ${name}`);
  };
  for (const name of ['Nobody is hurt', 'Show the streets']) {
    await tabTo(name);
    await page.keyboard.press('Enter');
  }
  await expect.poll(() => zoomOf(page)).toBe('12');
  await tabTo('Street map', 'application');
  for (const level of ['13', '14']) {
    await page.keyboard.press('Equal');
    await expect.poll(() => zoomOf(page)).toBe(level);
  }
  await expect(page.getByText('The pin is set.')).toBeVisible();
  await tabTo('Post the warning');
  await page.keyboard.press('Enter');
  await page.waitForURL(/warnings\/\d+$/);
  const id = Number(page.url().split('/').pop());
  await expect(page.locator('#said')).toContainText('Your warning is on the map');
  await expect(page.getByText('You posted this')).toBeVisible();

  const other = await browser.newContext();
  const joiner = await person(other, 'second');
  const second = await other.newPage();
  await fakeTiles(second);
  await openAt(second, at(0.001));
  const press = (name: string) =>
    second.getByRole('main').getByRole('button', { name, exact: true }).click();
  await second.goto('/warnings/new');
  await second.getByRole('radio', { name: 'Vehicle accident' }).check({ force: true });
  await press('Nobody is hurt, or help is on the way');
  await setPin(second);
  await press('Post the warning');
  await press('Yes, it is this one');
  await second.waitForURL(`**/warnings/${id}`);
  // Signed up just now, and the vote counts at once.
  await expect(second.locator('.vote-said')).toContainText('Your vote is saved.');
  await expect(second.locator('.one-state .big')).toHaveText('1');
  await press('Not true');
  await expect(second.getByRole('button', { name: 'Not true' })).toHaveAttribute(
    'aria-pressed',
    'true',
  );
  await expect(second.locator('.one-state .big')).toHaveText('0');
  await press('Report a bad warning');
  await press('Report it');
  await expect(second.locator('#flagged')).toBeVisible();

  // Both write. The page of the other one finds it by itself, and nobody sees who wrote it.
  const say = async (who: Page, text: string) => {
    await who.getByLabel('Your comment').fill(text);
    await who.getByRole('button', { name: 'Send the comment' }).click();
    await expect(who.locator('.comments .vote-said')).toContainText('Your comment is saved.');
  };
  await say(second, 'One lane is open');
  await say(page, 'The police are here');
  await expect(second.locator('.comments li')).toHaveCount(2, { timeout: 45_000 });
  await expect(second.locator('.comments li strong')).toHaveText([
    'Posted this warning',
    'Member 1',
  ]);
  const { comments } = (await (
    await second.request.get(`/api/v1/reports/${id}/comments`)
  ).json()) as { comments: object[] };
  expect(comments.map((c) => Object.keys(c).sort())).toEqual([
    ['id', 'postedAt', 'text'],
    ['id', 'member', 'postedAt', 'text'],
  ]);

  // It was confirmed once, so the poster cannot take it back, although that vote was changed.
  await page.reload();
  await expect(page.getByText('You posted this')).toBeVisible();
  await expect(page.locator('.vote')).toContainText('Someone confirmed this warning, so it stays.');
  await expect(page.getByRole('button', { name: 'Delete my warning' })).toHaveCount(0);

  // The second one posts too, and deletes it: nobody confirmed that one.
  const posted = await joiner.send('POST', '/me/reports', {
    type: 'TREE',
    ...at(0.05),
    different: [],
  });
  expect(posted.status()).toBe(201);
  const { id: own } = (await posted.json()) as { id: number };
  await second.goto(`/warnings/${own}`);
  await press('Delete my warning');
  await press('Delete');
  await expect(second.getByText('Your warning is deleted.')).toBeVisible();
  await page.goto(`/warnings/${own}`);
  await expect(page.getByRole('heading', { level: 1 })).toContainText('ended or was deleted');
  // Deleting it does not give a second try at once.
  await second.goto('/warnings/new');
  await second.getByRole('radio', { name: 'Power cut' }).check({ force: true });
  await setPin(second);
  await press('Post the warning');
  await expect(second.getByText(/Minutes to wait: \d+/)).toBeVisible();
  expect(problems).toEqual([]);
});

test('a real post is kept when the internet stops after the pin was set, and one whose answer was lost is on the map once', async ({
  context,
  page,
  person,
  tiles,
}) => {
  void tiles;
  test.slow();
  await openAt(page, at(0.3));
  await person(context, 'offline');
  await page.goto('/');
  await page.getByRole('link', { name: 'Post a warning' }).click();
  await page.getByRole('radio', { name: 'Flood' }).check({ force: true });
  await setPin(page);
  await context.setOffline(true);
  await page.getByRole('button', { name: 'Post the warning' }).click();
  await expect(page.getByText('It did not reach the server')).toBeVisible();
  await page.getByRole('link', { name: 'Home' }).click();
  await expect(page.locator('.kept-bar')).toContainText('There is no internet now');
  await context.setOffline(false);
  await page.reload();
  await page.getByRole('link', { name: 'Look at it' }).click();
  // Only the first post: the page also reads this address, at any moment.
  let lost = false;
  await page.route('**/api/v1/me/reports', async (route) => {
    if (lost || route.request().method() !== 'POST') return route.fallback();
    lost = true;
    await route.fetch();
    await route.abort();
  });
  await page.getByRole('button', { name: 'Yes, send it now' }).click();
  await expect(page.getByText('It did not reach the server')).toBeVisible();
  await page.getByRole('button', { name: 'Yes, send it now' }).click();
  await expect(page.getByText('already arrived the first time')).toBeVisible();
  await expect(page.locator('.kept-bar p')).toHaveCount(0);
  const mine = await page.request.get('/api/v1/me/reports');
  expect(await mine.json()).toHaveLength(1);
});

test('without internet from the start the page opens, but nothing can be posted, and it says why', async ({
  context,
  page,
  person,
}) => {
  await person(context, 'nomap');
  await page.goto('/');
  // The page for posting is loaded early, so it opens without internet.
  await loadedForOffline(page);
  await context.setOffline(true);
  await page.getByRole('link', { name: 'Post a warning' }).click();
  await page.getByRole('radio', { name: 'Flood' }).check({ force: true });
  await page.getByRole('button', { name: 'Show the streets' }).click();
  await expect(page.getByText('nothing can be posted without the map')).toBeVisible();
  await page.getByRole('button', { name: 'Post the warning' }).click();
  await expect(page.locator('app-trouble .problem')).toContainText('Zoom in');
  await expect(page.locator('.kept-bar p')).toHaveCount(0);
  expect(await page.evaluate(() => localStorage.getItem('not-sent'))).toBeNull();
});
