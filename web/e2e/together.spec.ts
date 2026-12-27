import { expect, troubles } from './base';
import { test } from './people';
import { loadedForOffline } from './reports';

/** In the dry zone, away from every town of the sample data. Somewhere else each time, so that no run sees the warnings of another. */
const start = 8.55 + Math.random() / 10;
const at = (n: number) => ({ latitude: start + n, longitude: 80.9 });

test('two real people: one posts with the keyboard, the other joins, votes and reports', async ({
  context,
  page,
  person,
  browser,
}) => {
  test.slow();
  const problems = troubles(page);
  await context.grantPermissions(['geolocation']);
  await context.setGeolocation(at(0));
  await person(context, 'poster');
  await page.goto('/warnings/new');
  await page.getByRole('radio', { name: 'Flood' }).focus();
  await page.keyboard.press('Space');
  for (let i = 0; i < 3; i++) await page.keyboard.press('ArrowRight');
  await expect(page.getByRole('radio', { name: 'Vehicle accident' })).toBeChecked();
  const tabTo = async (name: string) => {
    const wanted = page.getByRole('main').getByRole('button', { name });
    await expect(wanted).toBeVisible();
    for (let i = 0; i < 8; i++) {
      await page.keyboard.press('Tab');
      if (await wanted.evaluate((e) => e === document.activeElement)) return;
    }
    throw new Error(`Tab does not reach ${name}`);
  };
  for (const name of ['Nobody is hurt', 'Find where I am', 'Post the warning']) {
    await tabTo(name);
    await page.keyboard.press('Enter');
    if (name === 'Find where I am') await expect(page.locator('#found')).toBeFocused();
  }
  await page.waitForURL(/warnings\/\d+$/);
  const id = Number(page.url().split('/').pop());
  await expect(page.locator('#said')).toContainText('Your warning is on the map');
  await expect(page.getByText('You posted this')).toBeVisible();

  const other = await browser.newContext({
    geolocation: at(0.001),
    permissions: ['geolocation'],
  });
  await person(other, 'second');
  const second = await other.newPage();
  const press = (name: string) =>
    second.getByRole('main').getByRole('button', { name, exact: true }).click();
  await second.goto('/warnings/new');
  await second.getByRole('radio', { name: 'Vehicle accident' }).check({ force: true });
  await press('Nobody is hurt, or help is on the way');
  await press('Find where I am');
  await press('Post the warning');
  await press('Yes, it is this one');
  await second.waitForURL(`**/warnings/${id}`);
  // Signed up just now, so the vote is kept but not counted.
  await expect(second.locator('.vote-said')).toContainText('does not count');
  await expect(second.locator('.one-state .big')).toHaveText('0');
  await press('Not true');
  await expect(second.getByRole('button', { name: 'Not true' })).toHaveAttribute(
    'aria-pressed',
    'true',
  );
  await press('Report a bad warning');
  await press('Report it');
  await expect(second.locator('#flagged')).toBeVisible();
  await other.setGeolocation(at(0.1));
  await press('Road is clear');
  await expect(second.getByText('You are more than 2 km from it')).toBeVisible();

  await page.getByRole('button', { name: 'Delete my warning' }).click();
  await page.getByRole('button', { name: 'Delete', exact: true }).click();
  await expect(page.getByText('Your warning is deleted.')).toBeVisible();
  await second.reload();
  await expect(second.getByRole('heading', { level: 1 })).toContainText('ended or was deleted');
  // Deleting it does not give a second try at once.
  await page.goto('/warnings/new');
  await page.getByRole('radio', { name: 'Power cut' }).check({ force: true });
  await page.getByRole('button', { name: 'Find where I am' }).click();
  await page.getByRole('button', { name: 'Post the warning' }).click();
  await expect(page.getByText(/Minutes to wait: \d+/)).toBeVisible();
  expect(problems.filter((p) => !p.includes('429'))).toEqual([]);
});

test('without internet a real post is kept, and one whose answer was lost is on the map once', async ({
  context,
  page,
  person,
}) => {
  test.slow();
  await context.grantPermissions(['geolocation']);
  await context.setGeolocation(at(0.3));
  await person(context, 'offline');
  await page.goto('/');
  // The page for posting is loaded early, so it opens without internet.
  await loadedForOffline(page);
  await context.setOffline(true);
  await page.getByRole('link', { name: 'Post a warning' }).click();
  await page.getByRole('radio', { name: 'Flood' }).check({ force: true });
  await page.getByRole('button', { name: 'Find where I am' }).click();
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
