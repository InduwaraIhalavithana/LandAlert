import type { BrowserContext, Page } from '@playwright/test';
import { expect, troubles } from '../base';
import { openAt, setPin } from '../map';
import { linkIn, mailText, sender, setting, signInAsAdmin, subjects, test } from '../people';

// Nothing here is recorded, because it uses the passwords from .env.
test.use({ trace: 'off', screenshot: 'off', video: 'off' });

/** In the dry zone, away from the sample warnings. Somewhere else each time. */
const start = 8.35 + Math.random() / 10;
const longitude = 80.83 + Math.random() / 10;
const at = (n: number) => ({ latitude: start + n, longitude });
const seen = { vote: 'SEEN' };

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

test('everyone together: posted, confirmed, reported, blocked, unblocked, hidden, cleared and disputed', async ({
  context,
  page,
  person,
  browser,
  tiles,
}) => {
  void tiles;
  const problems = troubles(page);
  const someone = () => browser.newContext();

  // A new person posts.
  await openAt(page, at(0));
  const poster = await person(context, 'poster');
  await page.goto('/warnings/new');
  for (const rule of ['Not a rescue service', 'In danger, call 117. Do not go closer to check.'])
    await expect(page.getByRole('main').getByText(rule)).toBeVisible();
  await page.getByRole('radio', { name: 'Flood' }).check({ force: true });
  await setPin(page);
  await press(page, 'Post the warning');
  await page.waitForURL(/warnings\/\d+$/);
  const id = Number(page.url().split('/').pop());
  await expect(page.getByRole('button', { name: 'I see it too' })).toHaveCount(0);
  const own = await poster.send('PUT', `/me/votes/${id}`, seen);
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
  const flood = { type: 'FLOOD', ...at(0), different: [] };
  expect((await asGuest('POST', '/me/reports', flood)).status()).toBe(401);
  expect((await asGuest('PUT', `/me/votes/${id}`, seen)).status()).toBe(401);

  // A neighbour whose account is a minute old: the vote counts at once.
  const neighbours = await someone();
  const neighbour = await person(neighbours, 'neighbour');
  const next = await neighbours.newPage();
  await next.goto(`/warnings/${id}`);
  await press(next, 'I see it too');
  await expect(next.locator('.vote-said')).toContainText('Your vote is saved.');
  await expect(next.locator('.one-state .big')).toHaveText('1');
  // And wants an email when something changes, here and later about two more warnings.
  const notify = async (report: number) => {
    await next.goto(`/warnings/${report}`);
    await press(next, 'Notify me');
    await expect(next.locator('.notify-said')).toContainText('On.');
  };
  await notify(id);
  const places = await next.locator('.one-area').innerText();
  const { email } = (await (await neighbours.request.get('/api/v1/session')).json()) as {
    email: string;
  };

  // Three more. The first one votes twice, the other two at the same moment.
  const firsts = await someone();
  const first = await sample(firsts, 'sanduni3');
  const second = await sample(await someone(), 'chamara4');
  const third = await sample(await someone(), 'dilini5');
  const voter = await firsts.newPage();
  await voter.goto(`/warnings/${id}`);
  await press(voter, 'I see it too');
  await expect(voter.locator('.vote-said')).toContainText('Your vote is saved.');
  expect((await first('PUT', `/me/votes/${id}`, seen)).status()).toBe(200);
  await guest.reload();
  await expect(count).toHaveText('2');
  await expect(state).toHaveText('Not confirmed yet');
  const both = await Promise.all([second, third].map((s) => s('PUT', `/me/votes/${id}`, seen)));
  for (const vote of both) expect(vote.status()).toBe(200);
  await guest.reload();
  await expect(count).toHaveText('4');
  await expect(state).toHaveText('Confirmed');
  // They talk about it. A guest reads it, and sees numbers and no names.
  const say = async (who: Page, text: string) => {
    await who.getByLabel('Your comment').fill(text);
    await press(who, 'Send the comment');
    await expect(who.locator('.comments .vote-said')).toContainText('Your comment is saved.');
  };
  await say(next, 'The water is up to the gate');
  await say(voter, 'பாலம் மூடப்பட்டுள்ளது');
  await say(next, 'It is going down now');
  await page.reload();
  await say(page, 'පාර තවම වැහිලා');
  await guest.reload();
  const comments = guest.locator('.comments li');
  await expect(comments.locator('strong')).toHaveText([
    'Posted this warning',
    'Member 1',
    'Member 2',
    'Member 1',
  ]);
  await expect(comments.first().locator('.comment-text')).toHaveText('පාර තවම වැහිලා');
  expect((await asGuest('POST', `/me/reports/${id}/comments`, { text: 'Hi' })).status()).toBe(401);
  // The voter reports the neighbour's newest one.
  await voter.reload();
  const bad = voter.locator('.comments li').filter({ hasText: 'It is going down now' });
  await bad.getByRole('button', { name: 'Report this comment' }).click();
  await bad.getByRole('button', { name: 'Report it' }).click();
  await expect(bad).toContainText('You reported this comment.');
  const talk = Number((await bad.getAttribute('id'))?.replace('comment-', ''));
  // The neighbour finds it in the list of the area.
  const area = (await next.locator('.one-area').innerText()).split(', ')[0] ?? '';
  await next.goto('/warnings');
  await next.getByLabel('Search for an area').fill(area);
  await next.locator('.choices button').first().click();
  await expect(next.locator('.area.lit').first()).toBeVisible();
  const listed = next.locator('.warning').filter({ has: next.locator(`[href$="/${id}"]`) });
  await expect(listed).toContainText('Confirmed');
  // Now the poster cannot take it back.
  await page.reload();
  await expect(page.getByText('You posted this')).toBeVisible();
  await expect(page.locator('#ask')).toHaveCount(0);
  const back = await poster.send('DELETE', `/me/reports/${id}`);
  expect([back.status(), await back.json()]).toMatchObject([409, { reason: 'REPORT_STAYS' }]);

  // Someone the admin blocked is refused, until the admin unblocks them.
  const refused = await someone();
  const blocked = await sample(refused, 'blocked');
  const locked = await refused.newPage();
  await locked.goto(`/warnings/${id}`);
  await expect(locked.locator('app-blocked-note')).toBeVisible();
  await expect(locked.getByRole('button', { name: 'I see it too' })).toHaveCount(0);
  await expect(locked.getByLabel('Your comment')).toHaveCount(0);
  const mute = await blocked('POST', `/me/reports/${id}/comments`, { text: 'Hello' });
  expect([mute.status(), await mute.json()]).toMatchObject([403, { reason: 'BLOCKED' }]);
  const no = await blocked('PUT', `/me/votes/${id}`, seen);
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
  await expect(count).toHaveText('5');

  // The neighbour reports it. The admin blocks the poster, and then hides the warning.
  await next.goto(`/warnings/${id}`);
  await press(next, 'Report a bad warning');
  await press(next, 'Report it');
  await expect(next.locator('#flagged')).toBeVisible();
  await admin.getByRole('link', { name: 'To check' }).click();
  const card = admin.locator('.adm-card').filter({ has: admin.locator(`#card-${id}`) });
  await expect(card).toContainText('Reported');
  // First the reported comment: everyone reads it until the admin deletes it.
  await expect(guest.locator(`#comment-${talk}`)).toBeVisible();
  await admin.getByRole('link', { name: /^Comments \(\d+\)/ }).click();
  await expect(
    admin.locator('.adm-card').filter({ hasText: 'It is going down now' }),
  ).toBeVisible();
  await admin.locator(`#ask-${talk}-DELETE`).click();
  await agree();
  await expect(admin.locator(`#card-${talk}`)).toHaveCount(0);
  await guest.reload();
  await expect(guest.locator('.comments li')).toHaveCount(3);
  await admin.getByRole('link', { name: 'Warnings', exact: true }).last().click();
  const standing = async () => (await poster.send('GET', '/me/standing')).json();
  await admin.locator(`#ask-${id}-BLOCK`).click();
  await agree();
  await expect(card.locator('.adm-blocked')).toBeVisible();
  expect(await standing()).toEqual({ blocked: true });
  // Before it is hidden: only the newest state is sent, and the next email about this warning comes 10 minutes later.
  const confirmed = await mailText(neighbours, email, `Flood in ${places}: confirmed`);
  expect(linkIn(confirmed)).toBe(`/warnings/${id}`);
  await admin.locator(`#ask-${id}-HIDE`).click();
  await agree();
  await expect(card).toHaveCount(0);
  await guest.reload();
  await expect(guest.getByRole('heading', { level: 1 })).toContainText('ended or was deleted');
  // The device remembers the area.
  await next.goto('/warnings');
  await expect(next.locator('.area.lit').first()).toBeVisible();
  await expect(next.locator('.found .card:not([role])').first()).toBeVisible();
  await expect(listed).toHaveCount(0);
  await admin.getByRole('link', { name: 'Blocked', exact: true }).click();
  await admin.locator('.adm-card').getByRole('button', { name: 'Unblock' }).click();
  await agree();
  await expect(admin.locator('.adm-card')).toHaveCount(0);
  expect(await standing()).toEqual({ blocked: false });

  // A second one is over: three people say so, and it is final.
  const post = async (send: typeof blocked, type: string, n: number) => {
    const answer = await send('POST', '/me/reports', { type, ...at(n), different: [] });
    expect(answer.status()).toBe(201);
    return ((await answer.json()) as { id: number }).id;
  };
  const all = (report: number, vote: string) =>
    Promise.all(
      [first, second, third].map(async (send) => {
        const answer = await send('PUT', `/me/votes/${report}`, { vote });
        expect(answer.status()).toBe(200);
      }),
    );
  const power = await post(neighbour.send, 'POWER', 0);
  await notify(power);
  await all(power, 'CLEARED');
  await guest.goto(`/warnings/${power}`);
  await expect(state).toHaveText('Power is back');
  expect((await second('PUT', `/me/votes/${power}`, seen)).status()).toBe(409);

  // The one who was unblocked can post again. Three people say it is not true, so the admin sees it without a report.
  const tree = await post(blocked, 'TREE', 0);
  await notify(tree);
  await all(tree, 'NOT_TRUE');
  await guest.goto(`/warnings/${tree}`);
  await expect(state).toHaveText('Disputed');
  await admin.getByRole('link', { name: 'To check' }).click();
  const doubted = admin.locator('.adm-card').filter({ has: admin.locator(`#card-${tree}`) });
  await expect(doubted).toContainText('Disputed');
  await expect(doubted).not.toContainText('Reported');

  // The neighbour was told both, each once.
  const restored = `Power cut in ${places}: power is back`;
  const doubt = `Fallen tree or power line in ${places}: disputed`;
  expect(linkIn(await mailText(neighbours, email, restored))).toBe(`/warnings/${power}`);
  const careful = await mailText(neighbours, email, doubt);
  expect(careful).toContain('Be careful all the same.');
  expect(linkIn(careful)).toBe(`/warnings/${tree}`);
  // With the code for signing up.
  expect(await subjects(neighbours, email)).toHaveLength(4);

  // All of it is in the log, and nobody else can read that.
  await admin.getByRole('link', { name: 'Log' }).click();
  const lines = admin.locator('.adm-log strong');
  await expect(lines.filter({ hasText: `Hidden: warning ${id}` })).toHaveCount(1);
  await expect(lines.filter({ hasText: `Deleted: comment ${talk}` })).toHaveCount(1);
  // The newest first: the poster was unblocked and before that blocked, and first of all the sample person was unblocked.
  await expect(lines.filter({ hasText: /account/ }).nth(0)).toContainText('Unblocked');
  await expect(lines.filter({ hasText: /account/ }).nth(1)).toContainText('Blocked');
  await expect(lines.filter({ hasText: /account/ }).nth(2)).toContainText('Unblocked');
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
