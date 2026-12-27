import type { BrowserContext, Page } from '@playwright/test';
import { expect, troubles } from '../base';
import { sender, setting, signInAsAdmin, test } from '../people';

// Nothing here is recorded, because it uses the passwords from .env.
test.use({ trace: 'off', screenshot: 'off', video: 'off' });

/** In the dry zone, away from the sample warnings. Somewhere else each time. */
const start = 8.35 + Math.random() / 10;
const at = (n: number) => ({ latitude: start + n, longitude: 80.9 });
const me = (n: number) => ({ myLatitude: at(n).latitude, myLongitude: at(n).longitude });

const press = (page: Page, name: string) =>
  page.getByRole('main').getByRole('button', { name, exact: true }).click();

/** One of the sample people. The message never holds the password. */
async function sample(context: BrowserContext, name: string) {
  const send = await sender(context);
  const body = { email: `${name}@example.com`, password: setting('SAMPLE_PASSWORD') ?? '' };
  const status = (await send('POST', '/session', body)).status();
  if (status !== 200) throw new Error(`${name} cannot sign in (${status}): load the sample data`);
  return send;
}

test('everyone together: posted, confirmed, reported, hidden, corrected, cleared and disputed', async ({
  context,
  page,
  person,
  browser,
}) => {
  const problems = troubles(page);
  const someone = (n: number) =>
    browser.newContext({ geolocation: at(n), permissions: ['geolocation'] });
  const seen = (n: number) => ({ vote: 'SEEN', ...me(n) });

  // A new person posts.
  await context.grantPermissions(['geolocation']);
  await context.setGeolocation(at(0));
  const poster = await person(context, 'poster');
  await page.goto('/warnings/new');
  for (const rule of ['Not a rescue service', 'In danger, call 117. Do not go closer to check.'])
    await expect(page.getByRole('main').getByText(rule)).toBeVisible();
  await page.getByRole('radio', { name: 'Flood' }).check({ force: true });
  await press(page, 'Find where I am');
  await press(page, 'Post the warning');
  await page.waitForURL(/warnings\/\d+$/);
  const id = Number(page.url().split('/').pop());
  await expect(page.getByRole('button', { name: 'I see it too' })).toHaveCount(0);
  const own = await poster.send('PUT', `/me/votes/${id}`, seen(0));
  expect([own.status(), await own.json()]).toMatchObject([403, { reason: 'OWN_REPORT' }]);

  // A guest reads it, and can neither post nor vote.
  const street = await browser.newContext();
  const guest = await street.newPage();
  await guest.goto(`/warnings/${id}`);
  const state = guest.locator('.one-state .state');
  const count = guest.locator('.one-state .big');
  await expect(state).toHaveText('Not confirmed yet');
  await expect(guest.getByText('Sign in to confirm it')).toBeVisible();
  await expect(guest.locator('.one-state')).toContainText('by a community member');
  const asGuest = await sender(street);
  const flood = { type: 'FLOOD', ...at(0), ...me(0), different: [] };
  expect((await asGuest('POST', '/me/reports', flood)).status()).toBe(401);
  expect((await asGuest('PUT', `/me/votes/${id}`, seen(0))).status()).toBe(401);

  // A neighbour with a saved place: too far away first, then nearby, but the account is new.
  const neighbours = await someone(0.1);
  const neighbour = await person(neighbours, 'neighbour');
  const home = { name: 'Home', ...at(0.01), reach: '3' };
  expect((await neighbour.send('POST', '/me/places', home)).status()).toBe(201);
  const next = await neighbours.newPage();
  await next.goto(`/warnings/${id}`);
  await press(next, 'I see it too');
  await expect(next.getByText('You are more than 2 km from it')).toBeVisible();
  const far = await neighbour.send('PUT', `/me/votes/${id}`, seen(0.1));
  expect([far.status(), await far.json()]).toMatchObject([403, { reason: 'TOO_FAR' }]);
  await neighbours.setGeolocation(at(0.001));
  await press(next, 'I see it too');
  await expect(next.locator('.vote-said')).toContainText('does not count');
  await expect(next.locator('.one-state .big')).toHaveText('0');

  // Three people whose votes count. The first one votes twice, the other two at the same moment.
  const firsts = await someone(0.001);
  const first = await sample(firsts, 'sanduni3');
  const second = await sample(await someone(0), 'chamara4');
  const third = await sample(await someone(0), 'dilini5');
  const voter = await firsts.newPage();
  await voter.goto(`/warnings/${id}`);
  await press(voter, 'I see it too');
  await expect(voter.locator('.vote-said')).toContainText('Your vote is saved.');
  expect((await first('PUT', `/me/votes/${id}`, seen(0))).status()).toBe(200);
  await guest.reload();
  await expect(count).toHaveText('1');
  await expect(state).toHaveText('Not confirmed yet');
  const both = await Promise.all([second, third].map((s) => s('PUT', `/me/votes/${id}`, seen(0))));
  for (const vote of both) expect(await vote.json()).toMatchObject({ counts: true });
  await guest.reload();
  await expect(count).toHaveText('3');
  await expect(state).toHaveText('Confirmed');
  await next.goto('/places');
  const atHome = next.locator('.place .warning').filter({ has: next.locator(`[href$="/${id}"]`) });
  await expect(atHome).toContainText('Confirmed');
  await expect(atHome).toContainText('km away');
  // Now the poster cannot take it back.
  await page.reload();
  await expect(page.getByText('You posted this')).toBeVisible();
  await expect(page.locator('#ask')).toHaveCount(0);
  const back = await poster.send('DELETE', `/me/reports/${id}`);
  expect([back.status(), await back.json()]).toMatchObject([409, { reason: 'REPORT_STAYS' }]);

  // Someone with three strikes is refused, until the admin unblocks them.
  const refused = await someone(0);
  const blocked = await sample(refused, 'blocked');
  const locked = await refused.newPage();
  await locked.goto(`/warnings/${id}`);
  await expect(locked.locator('app-blocked-note')).toBeVisible();
  await expect(locked.getByRole('button', { name: 'I see it too' })).toHaveCount(0);
  const no = await blocked('PUT', `/me/votes/${id}`, seen(0));
  expect([no.status(), await no.json()]).toMatchObject([403, { reason: 'BLOCKED' }]);
  const office = await browser.newContext();
  const admin = await office.newPage();
  await admin.goto('/admin?view=blocked');
  await signInAsAdmin(admin);
  const agree = async () => {
    await expect(admin.locator('#sure')).toBeFocused();
    await admin.locator('.sure .button').first().click();
  };
  await expect(admin.locator('.adm-card')).toHaveCount(1);
  await admin.locator('.adm-card').getByRole('button', { name: 'Unblock' }).click();
  await agree();
  await expect(admin.locator('.adm-card')).toHaveCount(0);
  await locked.reload();
  await press(locked, 'I see it too');
  await expect(locked.locator('.vote-said')).toContainText('Your vote is saved.');
  await guest.reload();
  await expect(count).toHaveText('4');

  // The neighbour reports it. The admin hides it as fake, then says that this was a mistake.
  await next.goto(`/warnings/${id}`);
  await press(next, 'Report a bad warning');
  await press(next, 'Report it');
  await expect(next.locator('#flagged')).toBeVisible();
  await admin.getByRole('link', { name: 'To check' }).click();
  const card = admin.locator('.adm-card').filter({ has: admin.locator(`#card-${id}`) });
  await expect(card).toContainText('Reported');
  await card.getByRole('button', { name: 'Hide as fake' }).click();
  await agree();
  await expect(card).toHaveCount(0);
  await guest.reload();
  await expect(guest.getByRole('heading', { level: 1 })).toContainText('ended or was deleted');
  await next.goto('/places');
  await expect(next.getByRole('heading', { name: 'Home', exact: true })).toBeVisible();
  await expect(next.locator('.place :is(.none, .found-count)')).toBeVisible();
  await expect(atHome).toHaveCount(0);
  const strikes = async () => (await poster.send('GET', '/me/strikes')).json();
  expect(await strikes()).toMatchObject({ blocked: false, strikes: [{ type: 'FLOOD' }] });
  await admin.getByRole('link', { name: 'Hidden' }).click();
  await card.getByRole('button', { name: 'It was a mistake' }).click();
  await agree();
  await expect(card).toContainText('A mistake');
  expect(await strikes()).toEqual({ blocked: false, strikes: [] });

  // A second one is over: three people say so, and it is final.
  const post = async (send: typeof blocked, type: string, n: number) => {
    const answer = await send('POST', '/me/reports', { type, ...at(n), ...me(n), different: [] });
    expect(answer.status()).toBe(201);
    return ((await answer.json()) as { id: number }).id;
  };
  const all = (report: number, vote: string, n: number) =>
    Promise.all(
      [first, second, third].map(async (send) => {
        const answer = await send('PUT', `/me/votes/${report}`, { vote, ...me(n) });
        expect(answer.status()).toBe(200);
      }),
    );
  const power = await post(neighbour.send, 'POWER', 0);
  await all(power, 'CLEARED', 0);
  await guest.goto(`/warnings/${power}`);
  await expect(state).toHaveText('Power is back');
  expect((await second('PUT', `/me/votes/${power}`, seen(0))).status()).toBe(409);

  // The one who was unblocked can post again. Three people say it is not true, so the admin sees it without a report.
  const tree = await post(blocked, 'TREE', 0);
  await all(tree, 'NOT_TRUE', 0);
  await guest.goto(`/warnings/${tree}`);
  await expect(state).toHaveText('Disputed');
  await admin.getByRole('link', { name: 'To check' }).click();
  const doubted = admin.locator('.adm-card').filter({ has: admin.locator(`#card-${tree}`) });
  await expect(doubted).toContainText('Disputed');
  await expect(doubted).not.toContainText('Reported');

  // All of it is in the log, and nobody else can read that.
  await admin.getByRole('link', { name: 'Log' }).click();
  await expect(admin.locator('.adm-log strong').filter({ hasText: String(id) })).toHaveText([
    `Fake changed to a mistake: warning ${id}`,
    `Hidden as fake: warning ${id}`,
  ]);
  for (const [send, status] of [
    [asGuest, 401],
    [poster.send, 403],
    [first, 403],
  ] as const)
    expect((await send('GET', '/admin/log')).status()).toBe(status);
  await admin.getByRole('button', { name: 'Sign out' }).click();
  await expect(admin.locator('.form')).toBeVisible();
  expect(problems).toEqual([]);
});
