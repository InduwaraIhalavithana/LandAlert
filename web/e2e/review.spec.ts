import AxeBuilder from '@axe-core/playwright';
import type { Page } from '@playwright/test';
import { LANGUAGES, THEMES, WCAG, WIDTHS, choose, expect, test, troubles, wide } from './base';
import { type Report, TYPES, fakeReports, report } from './reports';

/** The admin's five views with a made-up server. The same on the real one: review-real.spec.ts. */
const ADMIN = 'admin@landalert.example';
const HOUR = 3_600_000;
const ago = (hours: number) => new Date(Date.now() - hours * HOUR).toISOString();

interface Review extends Omit<Report, 'state' | 'lastConfirmedAt'> {
  notTrue: number;
  flags: number;
  flaggedAt: string | null;
  disputedAt: string | null;
  hiddenAt: string | null;
  hiddenReason: 'FAKE' | 'MISTAKE' | null;
  account: number | null;
}

function review(id: number, more: Partial<Review> = {}): Review {
  const { id: n, type, latitude, longitude, areas, postedAt, endsAt, sample } = report(id);
  return {
    ...{ id: n, type, latitude, longitude, areas, postedAt, endsAt, sample },
    ...{ confirmations: 1, notTrue: 0, flags: 2, flaggedAt: ago(0.1), disputedAt: null },
    ...{ hiddenAt: null, hiddenReason: null, account: 41, ...more },
  };
}

const failed = (id: number, more = {}) => ({
  ...{
    id,
    report: id + 200,
    type: 'FLOOD',
    kind: 'WARNING',
    doneAt: ago(1),
    tries: 1,
    answer: 403,
  },
  ...more,
});

/** Keeps strikes as the server does: one for each fake, and none after an unblocking. */
async function fake(page: Page, all: Review[] = []) {
  const state = {
    all,
    strikes: new Map<number, number[]>(),
    email: ADMIN as string | undefined,
    sent: [] as string[],
    read: [] as string[],
    /** The next change gets this instead. */
    refuse: undefined as { status: number; reason?: string } | undefined,
    slow: 0,
    down: false,
    sends: [] as object[],
    /** What the server says about the alert of every warning. */
    alert: 'NOT_POSSIBLE',
  };
  const count = (account: number | null) => state.strikes.get(account ?? 0)?.length ?? 0;
  const list = await fakeReports(page, []);
  await page.route('**/api/v1/session', (route) => {
    if (route.request().method() === 'DELETE') state.email = undefined;
    return route.fulfill({ json: { email: state.email, admin: state.email === ADMIN } });
  });
  // What the page of a warning asks about the person.
  await page.route('**/api/v1/me/*', (route) =>
    route.fulfill({ json: route.request().url().endsWith('strikes') ? { blocked: false } : [] }),
  );
  await page.route('**/api/v1/admin/**', async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.replace('/api/v1/admin/', '');
    const method = route.request().method();
    if (!state.email) return route.fulfill({ status: 401, json: { reason: 'SIGNED_OUT' } });
    if (method === 'GET') {
      state.read.push(path + url.search);
      if (state.down) return route.fulfill({ status: 503 });
      if (path === 'log') return route.fulfill({ json: { entries: [], more: false } });
      if (path.endsWith('/alert')) return route.fulfill({ json: { state: state.alert } });
      if (path === 'failed-sends') {
        const last = Number(url.searchParams.get('before') ?? Infinity);
        const found = (state.sends as { id: number }[]).filter((s) => s.id < last);
        return route.fulfill({ json: { sends: found.slice(0, 50), more: found.length > 50 } });
      }
      if (path === 'blocked') {
        const blocked = [...state.strikes].filter(([, s]) => s.length >= 3);
        return route.fulfill({
          json: blocked.map(([account, s]) => ({ account, strikes: s.length, since: ago(1) })),
        });
      }
      const hidden = url.searchParams.get('hidden') === 'true';
      const before = Number(url.searchParams.get('before') ?? Infinity);
      const found = state.all
        .filter((r) => !!r.hiddenAt === hidden && r.id < before)
        .sort((a, b) => b.id - a.id);
      return route.fulfill({
        json: {
          reports: found.slice(0, 50).map((r) => ({ ...r, strikes: count(r.account) })),
          more: found.length > 50,
        },
      });
    }
    state.sent.push(`${method} ${path} ${route.request().postData() ?? ''}`.trim());
    if (state.slow) await new Promise((done) => setTimeout(done, state.slow));
    const refused = state.refuse;
    state.refuse = undefined;
    if (refused) return route.fulfill({ status: refused.status, json: { reason: refused.reason } });
    const [kind, id] = [path.split('/')[0], Number(path.split('/')[1])];
    if (path.endsWith('/alert')) state.alert = 'SENT';
    else if (kind === 'blocked') state.strikes.delete(id);
    else {
      const r = state.all.find((one) => one.id === id);
      if (!r) return route.fulfill({ status: 404, json: { reason: 'NO_REPORT' } });
      const theirs = state.strikes.get(r.account ?? 0) ?? [];
      if (method === 'DELETE') {
        r.hiddenReason = 'MISTAKE';
        if (r.account)
          state.strikes.set(
            r.account,
            theirs.filter((s) => s !== id),
          );
      } else {
        const { reason } = route.request().postDataJSON() as { reason: 'FAKE' | 'MISTAKE' };
        Object.assign(r, { hiddenAt: ago(0), hiddenReason: reason });
        if (r.account && reason === 'FAKE') state.strikes.set(r.account, [...theirs, id]);
        list.reports = list.reports.filter((one) => one.id !== id);
      }
    }
    return route.fulfill({ status: 204 });
  });
  return Object.assign(state, { list });
}

const card = (page: Page, id: number) =>
  page.locator('.adm-card').filter({ has: page.locator(`#card-${id}`) });
const press = (page: Page, id: number, name: string) =>
  card(page, id).getByRole('button', { name }).click();
/** The button in the question. It has the name of the one before it, so wait for the question: on a slow computer the old one is pressed twice. */
const sureButton = async (page: Page, id: number) => {
  await expect(page.locator('#sure')).toBeFocused();
  return card(page, id).locator('.sure .button').first();
};
const agree = async (page: Page, id: number) => (await sureButton(page, id)).click();

/** Words that go on in the next line because their box is too narrow. The boxes are made 10 px narrower first: Linux draws letters a little wider. */
async function cutWords(page: Page) {
  return page.evaluate(() => {
    // Not a <style>: our own Content-Security-Policy refuses it.
    const narrower = new CSSStyleSheet();
    narrower.replaceSync(`.adm-card { padding-right: calc(1rem + 20px) !important; }
      .adm-views a { padding-right: calc(0.75rem + 10px) !important; }
      .adm-note .card, .adm-none { padding-right: calc(1.25rem + 10px) !important; }`);
    document.adoptedStyleSheets.push(narrower);
    const cut: string[] = [];
    const all = document.createTreeWalker(
      document.querySelector('main') ?? document,
      NodeFilter.SHOW_TEXT,
    );
    while (all.nextNode()) {
      const text = all.currentNode as Text;
      for (const word of text.data.matchAll(/[^\s\u00a0/-]+/g)) {
        const range = document.createRange();
        range.setStart(text, word.index);
        range.setEnd(text, word.index + word[0].length);
        const tops = [...range.getClientRects()].map((r) => r.top);
        if (Math.max(...tops) - Math.min(...tops) > 8) cut.push(`cut: ${word[0]}`);
      }
      // "3:55" with "AM" in the next line, or "Strikes:" with its number there.
      for (const pair of text.data.matchAll(/\d\s[AP]M|:\s\d+$/g)) {
        const range = document.createRange();
        range.setStart(text, pair.index);
        range.setEnd(text, pair.index + pair[0].length);
        const tops = [...range.getClientRects()].map((r) => r.top);
        if (Math.max(...tops) - Math.min(...tops) > 8) cut.push(`apart: ${pair[0]}`);
      }
    }
    document.adoptedStyleSheets.pop();
    return cut;
  });
}

for (const language of LANGUAGES)
  for (const theme of THEMES)
    test(`every state of the five views is accessible and fits, ${language} ${theme}`, async ({
      page,
    }) => {
      test.setTimeout(120_000);
      const problems = troubles(page);
      const server = await fake(page, [
        ...TYPES.map((type, i) =>
          review(20 + i, {
            type,
            account: [null, 41, 42, 43][i % 4] ?? null,
            sample: i % 2 === 0,
            flaggedAt: i % 3 ? ago(1) : null,
            disputedAt: i % 3 !== 1 ? ago(1) : null,
            endsAt: i % 2 ? ago(1) : ago(-2),
            areas: i ? ['LK-1109'] : ['LK-1109', 'LK-1103'],
          }),
        ),
        review(10, { hiddenAt: ago(30), hiddenReason: 'FAKE', account: 42, sample: true }),
        review(11, { hiddenAt: ago(1), hiddenReason: 'MISTAKE', account: null }),
        review(12, { hiddenAt: ago(1), hiddenReason: 'FAKE', account: null }),
      ]);
      server.strikes.set(42, [1, 10]).set(43, [2, 3, 4]).set(1_234_567, [5, 6, 7, 8]);
      server.list.reports = [report(20), report(22)];
      await choose(page, language, theme);
      const check = async (what: string) => {
        const { violations } = await new AxeBuilder({ page }).withTags(WCAG).analyze();
        expect(violations.map((v) => `${what} ${v.id}: ${v.nodes[0]?.html}`)).toEqual([]);
        // 960 too: other pages change their layout there.
        for (const width of theme === 'light' ? [...WIDTHS, 960] : [390]) {
          await page.setViewportSize({ width, height: 900 });
          // The map on a warning's page is cut off by its own box.
          const over = (await wide(page)).filter(
            (e) => !/^wide: (path|g|circle|rect|text)\./.test(e),
          );
          expect(over, `${what} at ${width}`).toEqual([]);
          if (width >= 360) expect(await cutWords(page), `${what} at ${width}`).toEqual([]);
        }
        await page.setViewportSize({ width: 1280, height: 900 });
      };
      const ask = async (id: number, step: string) => {
        await page.locator(`#ask-${id}-${step}`).click();
        await expect(page.locator('#sure')).toBeFocused();
      };
      const cancel = () => page.locator('.sure .second').click();

      await page.goto('/admin');
      await expect(page.locator('.adm-card')).toHaveCount(7);
      await expect(page.locator('.adm-card a')).toHaveCount(2);
      await check('to check');
      // Nobody, one strike more, the third, blocked already; and a mistake.
      for (const [id, step] of [
        [20, 'FAKE'],
        [21, 'FAKE'],
        [22, 'FAKE'],
        [23, 'FAKE'],
        [20, 'MISTAKE'],
      ] as const) {
        await ask(id, step);
        await check(`hide ${id} as ${step}`);
        await cancel();
      }
      await ask(20, 'MISTAKE');
      server.refuse = { status: 503 };
      await page.locator('.sure .button').first().click();
      await expect(card(page, 20).locator('.problem')).toBeVisible();
      await check('not sent');
      server.refuse = { status: 409, reason: 'REPORT_HIDDEN' };
      await page.locator('.sure .button').first().click();
      await expect(page.locator('.adm-note .problem')).toBeVisible();
      await check('refused');

      await page.goto('/admin?view=hidden');
      await expect(page.locator('.adm-card')).toHaveCount(3);
      await check('hidden');
      for (const id of [10, 12]) {
        await ask(id, 'CORRECT');
        await check(`correct ${id}`);
        await cancel();
      }
      await ask(10, 'CORRECT');
      await page.locator('.sure .button').first().click();
      await expect(page.locator('.adm-note .said')).toBeVisible();
      await check('corrected');

      await page.goto('/admin?view=blocked');
      await expect(page.locator('.adm-card')).toHaveCount(2);
      await check('blocked');
      await page.locator('#ask-43').click();
      await check('unblock');
      await page.locator('.sure .button').first().click();
      await expect(page.locator('.adm-note .said')).toBeVisible();
      await check('unblocked');

      server.sends = TYPES.map((type, i) => failed(30 - i, { type, answer: i % 2 ? null : 403 }));
      await page.goto('/admin?view=sends');
      await expect(page.locator('.adm-card')).toHaveCount(7);
      await check('failed alerts');

      server.alert = 'POSSIBLE';
      await page.goto('/warnings/20');
      await expect(page.locator('#push-ask')).toBeVisible();
      await check('alert possible');
      await page.locator('#push-ask').click();
      await expect(page.locator('#push-sure')).toBeFocused();
      await check('alert, sure');
      server.refuse = { status: 409, reason: 'NO_ALERT' };
      await page.locator('app-warning-push .sure .button').first().click();
      await expect(page.locator('app-warning-push .problem')).toBeVisible();
      await check('alert refused');
      await page.locator('#push-ask').click();
      await page.locator('app-warning-push .sure .button').first().click();
      await expect(page.locator('app-warning-push .vote-said')).toBeVisible();
      await check('alert sent');

      server.sends = [];
      server.all = [];
      server.strikes.clear();
      for (const view of ['check', 'hidden', 'blocked', 'sends']) {
        await page.goto(`/admin?view=${view}`);
        await expect(page.locator('.adm-none')).toBeVisible();
        await check(`${view}, nothing there`);
      }
      expect(problems.filter((p) => !/503|409/.test(p))).toEqual([]);
    });

test('the failed alerts say what, when and why, page by page', async ({ page }) => {
  const server = await fake(page);
  server.sends = Array.from({ length: 51 }, (_, i) => failed(100 - i, { report: 7 }));
  server.sends[1] = failed(99, {
    report: 8,
    type: 'POWER',
    kind: 'HIDDEN',
    answer: null,
    tries: 20,
  });
  await page.goto('/admin');
  await page.getByRole('link', { name: 'Not sent' }).click();
  await expect(page.locator('#view')).toHaveText('Failed alerts');
  await expect(page.locator('.adm-card')).toHaveCount(50);
  await expect(card(page, 100).locator('dd')).toHaveText(['The warning', /:/, '1', '403']);
  await expect(card(page, 99)).toContainText('Power cut 8');
  await expect(card(page, 99).locator('dd')).toHaveText(['A correction', /:/, '20', 'None']);
  await page.getByRole('button', { name: 'Show older' }).click();
  await expect(page.locator('#card-50')).toBeFocused();
  expect(server.read.filter((r) => r.startsWith('failed'))).toEqual([
    'failed-sends',
    'failed-sends?before=51',
  ]);
});

test('the admin sends an alert before it is confirmed: asked first, sent once, and nobody else sees the button', async ({
  page,
}) => {
  const server = await fake(page);
  server.list.reports = [report(7)];
  server.alert = 'POSSIBLE';
  server.slow = 300;
  await page.goto('/warnings/7');
  await page.getByRole('button', { name: 'Send the alert now' }).click();
  await expect(page.locator('#push-sure')).toBeFocused();
  await expect(page.locator('#push-sure')).toContainText('Send this alert?');
  await page.locator('app-warning-push').getByRole('button', { name: 'Cancel' }).click();
  await expect(page.locator('#push-ask')).toBeFocused();
  expect(server.sent).toEqual([]);
  await page.locator('#push-ask').click();
  await page
    .locator('app-warning-push .sure .button')
    .first()
    .evaluate((b: HTMLElement) => {
      b.click();
      b.click();
    });
  await expect(page.getByText('The alert for this warning was sent.')).toBeVisible();
  await expect(page.locator('#push')).toBeFocused();
  await expect(page.locator('#push-ask')).toHaveCount(0);
  expect(server.sent).toEqual(['PUT reports/7/alert']);
  // On the page it still counts as not confirmed.
  await expect(page.locator('.one-state .state')).toHaveText('Not confirmed yet');

  server.email = 'person@example.com';
  server.alert = 'POSSIBLE';
  const asked = server.read.length;
  await page.reload();
  await expect(page.locator('h1')).toHaveText('Flood');
  await expect(page.locator('app-warning-vote')).toBeVisible();
  await expect(page.locator('app-warning-push')).toHaveCount(0);
  expect(server.read.length).toBe(asked);
});

test('a card says who, what, when and how often, and never an email address', async ({ page }) => {
  const server = await fake(page, [
    review(7, { flaggedAt: ago(1), disputedAt: ago(1), notTrue: 4, flags: 3, account: 58 }),
    review(6, { endsAt: ago(2), account: null, sample: true, flaggedAt: null, disputedAt: ago(1) }),
  ]);
  server.strikes.set(58, [1, 2]);
  server.list.reports = [report(7)];
  await page.goto('/admin');
  const first = card(page, 7);
  await expect(first).toContainText('Flood 7');
  await expect(first).toContainText('Kaduwela');
  await expect(first.locator('.state')).toHaveText(['Reported', 'Disputed']);
  for (const [name, value] of [
    ['Confirmed by', '1'],
    ['Not true', '4'],
    ['Reports', '3'],
    ['Account', '58 Strikes: 2'],
  ] as const)
    await expect(first.locator('dl div').filter({ hasText: name }).locator('dd')).toHaveText(value);
  await expect(first.getByRole('link', { name: 'See the warning' })).toHaveAttribute(
    'href',
    '/warnings/7',
  );
  const second = card(page, 6);
  await expect(second.locator('.state')).toHaveText(['Disputed', 'Ended']);
  await expect(second.locator('.sample')).toBeVisible();
  await expect(second).toContainText('Deleted');
  // Its own page would only say that it is gone.
  await expect(second.getByRole('link')).toHaveCount(0);
  expect(await page.locator('.adm-cards').innerText()).not.toContain('@');
});

test('without the names of the areas their codes are shown', async ({ page }) => {
  await fake(page, [review(7)]);
  await page.route('**/api/v1/divisions', (route) => route.fulfill({ status: 503 }));
  await page.goto('/admin');
  await expect(card(page, 7)).toContainText('LK-1109');
});

test('hiding as fake asks first, is sent once and counts the strike on the other cards', async ({
  page,
}) => {
  const server = await fake(page, [review(9), review(8), review(7, { account: 50 }), review(6)]);
  server.strikes.set(41, [1]);
  server.list.reports = [report(8)];
  server.slow = 300;
  await page.goto('/admin');
  await expect(card(page, 8).getByRole('link')).toBeVisible();
  await press(page, 8, 'Hide as fake');
  const sure = page.locator('#sure');
  await expect(sure).toBeFocused();
  await expect(sure).toContainText('cannot be shown again');
  await expect(sure).toContainText('gets a strike');
  expect(server.sent).toEqual([]);
  await card(page, 8).getByRole('button', { name: 'Cancel' }).click();
  await expect(page.locator('#ask-8-FAKE')).toBeFocused();
  await press(page, 8, 'Hide as fake');
  const asked = server.list.asked;
  // Pressed twice from script, faster than a person can.
  await (
    await sureButton(page, 8)
  ).evaluate((b: HTMLElement) => {
    b.click();
    b.click();
  });
  await expect(page.locator('.adm-note')).toContainText('Hidden as fake.');
  await expect(card(page, 8)).toHaveCount(0);
  await expect(page.locator('#card-7')).toBeFocused();
  expect(server.sent).toEqual(['PUT reports/8/hidden {"reason":"FAKE"}']);
  await expect(card(page, 9)).toContainText('Strikes: 2');
  await expect(card(page, 6)).toContainText('Strikes: 2');
  await expect(card(page, 7)).toContainText('Strikes: 0');
  // The public list is read again at once, not half a minute later.
  await expect.poll(() => server.list.asked).toBeGreaterThan(asked);
  await press(page, 9, 'Hide as fake');
  await expect(sure).toContainText('third strike');
});

for (const [who, more, strikes, text] of [
  ['an account with three strikes', {}, 3, 'blocked already'],
  ['a deleted account', { account: null }, 0, 'nobody gets a strike'],
] as const)
  test(`the question about a fake of ${who} says what happens`, async ({ page }) => {
    const server = await fake(page, [review(9, more)]);
    if (strikes) server.strikes.set(41, [1, 2, 3]);
    await page.goto('/admin');
    await press(page, 9, 'Hide as fake');
    await expect(page.locator('#sure')).toContainText(text);
  });

test('hiding as a mistake gives no strike, and the last card leaves an empty list', async ({
  page,
}) => {
  const server = await fake(page, [review(9)]);
  await page.goto('/admin');
  await press(page, 9, 'Hide as a mistake');
  await expect(page.locator('#sure')).toContainText('Nobody gets a strike.');
  await agree(page, 9);
  await expect(page.locator('.adm-none')).toHaveText('Nothing to check');
  await expect(page.locator('.adm-none')).toBeFocused();
  expect(server.sent).toEqual(['PUT reports/9/hidden {"reason":"MISTAKE"}']);
});

test('a fake can be changed to a mistake once, never back', async ({ page }) => {
  const hidden = { hiddenAt: ago(1), hiddenReason: 'FAKE' } as const;
  const server = await fake(page, [
    review(9, hidden),
    review(8, { ...hidden, hiddenReason: 'MISTAKE' }),
    review(7, hidden),
  ]);
  // The person was unblocked after 9 was hidden, so its strike is gone already.
  server.strikes.set(41, [7]);
  await page.goto('/admin?view=hidden');
  await expect(card(page, 9)).toContainText('Strikes: 1');
  await expect(card(page, 8).getByRole('button')).toHaveCount(0);
  await press(page, 9, 'It was a mistake');
  await expect(page.locator('#sure')).toContainText('It stays hidden');
  await expect(page.locator('#sure')).toContainText('If its strike still counts');
  await agree(page, 9);
  await expect(page.locator('.adm-note')).toContainText('Changed to a mistake.');
  await expect(page.locator('#card-9')).toBeFocused();
  await expect(card(page, 9).locator('.state').first()).toHaveText('A mistake');
  await expect(card(page, 9).getByRole('button')).toHaveCount(0);
  expect(server.sent).toEqual(['DELETE reports/9/strike']);
  // Asked for again, not worked out: none was taken away.
  await expect.poll(() => server.read).toContain('reports?hidden=true&before=10');
  await expect(card(page, 7)).toContainText('Strikes: 1');
  await press(page, 7, 'It was a mistake');
  await agree(page, 7);
  await expect(card(page, 9)).toContainText('Strikes: 0');
});

test('a blocked person is a number, and is unblocked after a question', async ({ page }) => {
  const server = await fake(page);
  server.strikes.set(41, [1, 2, 3]).set(42, [4, 5, 6, 7]).set(43, [8]);
  await page.goto('/admin?view=blocked');
  await expect(page.locator('.adm-card h3')).toHaveText(['Account 41', 'Account 42']);
  expect(await page.locator('.adm-cards').innerText()).not.toContain('@');
  await press(page, 41, 'Unblock');
  await expect(page.locator('#sure')).toBeFocused();
  await expect(page.locator('#sure')).toContainText('All their strikes are taken away');
  await card(page, 41).getByRole('button', { name: 'Cancel' }).click();
  await expect(page.locator('#ask-41')).toBeFocused();
  await press(page, 41, 'Unblock');
  await (await sureButton(page, 41)).dblclick();
  await expect(page.locator('.adm-note')).toContainText('can post and vote again');
  await expect(page.locator('#card-42')).toBeFocused();
  server.refuse = { status: 404, reason: 'NOT_BLOCKED' };
  await press(page, 42, 'Unblock');
  await agree(page, 42);
  await expect(page.locator('.adm-note')).toContainText('This person is not blocked.');
  await expect(page.locator('.adm-none')).toHaveText('Nobody is blocked');
  expect(server.sent).toEqual(['DELETE blocked/41', 'DELETE blocked/42']);
});

test('older ones come page by page, also when the last card shown is gone', async ({ page }) => {
  const server = await fake(
    page,
    Array.from({ length: 120 }, (_, i) => review(i + 1, { account: i + 1 })),
  );
  await page.goto('/admin');
  await expect(page.locator('.adm-card')).toHaveCount(50);
  // 71 is the last one shown. Asking after 72 would bring 71 back.
  await press(page, 71, 'Hide as a mistake');
  await agree(page, 71);
  await expect(page.locator('#card-72')).toBeFocused();
  const older = page.getByRole('button', { name: 'Show older ones' });
  server.down = true;
  await older.click();
  await expect(page.locator('app-list-end .problem')).toHaveText('The server is not answering');
  await expect(page.locator('.adm-card')).toHaveCount(49);
  server.down = false;
  await older.click();
  await expect(page.locator('.adm-card')).toHaveCount(99);
  await older.click();
  await expect(page.locator('.adm-card')).toHaveCount(119);
  expect(server.read.filter((r) => r.startsWith('reports?hidden=false'))).toEqual([
    'reports?hidden=false',
    'reports?hidden=false&before=71',
    'reports?hidden=false&before=71',
    'reports?hidden=false&before=21',
  ]);
  await expect(older).toHaveCount(0);
  await expect(page.locator('#card-20')).toBeFocused();
});

test('when the shown cards are all done, the older ones come by themselves', async ({ page }) => {
  const server = await fake(page, [review(60), review(3), review(2)]);
  // A first page with one card, as after hiding the other 49.
  await page.route(
    '**/api/v1/admin/reports?hidden=false',
    (route) => route.fulfill({ json: { reports: [{ ...review(60), strikes: 0 }], more: true } }),
    { times: 1 },
  );
  await page.goto('/admin');
  await press(page, 60, 'Hide as a mistake');
  await agree(page, 60);
  await expect(page.locator('.adm-card')).toHaveCount(2);
  await expect(page.locator('.adm-none')).toHaveCount(0);
  await expect(page.locator('#card-3')).toBeFocused();
  expect(server.read).toContain('reports?hidden=false&before=60');
});

test('a refused hiding says why and takes the old card away', async ({ page }) => {
  const server = await fake(page, [review(9), review(8), review(7)]);
  await page.goto('/admin');
  for (const [id, status, reason, text] of [
    [9, 409, 'REPORT_HIDDEN', 'already hidden for the other reason'],
    [8, 404, 'NO_REPORT', 'has ended or was deleted'],
  ] as const) {
    server.refuse = { status, reason };
    await press(page, id, 'Hide as fake');
    await agree(page, id);
    await expect(page.locator('.adm-note .problem')).toContainText(text);
    await expect(card(page, id)).toHaveCount(0);
  }
  await expect(page.locator('#card-7')).toBeFocused();
});

test('a hiding whose answer is lost keeps the question and can be sent again', async ({ page }) => {
  const server = await fake(page, [review(9)]);
  await page.goto('/admin');
  await press(page, 9, 'Hide as fake');
  server.refuse = { status: 504 };
  await agree(page, 9);
  await expect(card(page, 9).locator('.problem')).toHaveText('The server is not answering');
  await press(page, 9, 'Hide as fake');
  await expect(page.locator('.adm-none')).toBeVisible();
  expect(server.sent).toHaveLength(2);
});

test('when the session has ended, nothing of the admin stays on the page', async ({ page }) => {
  const server = await fake(page, [review(9)]);
  await page.goto('/admin');
  await press(page, 9, 'Hide as fake');
  server.email = undefined;
  await agree(page, 9);
  await expect(page.locator('.form')).toBeVisible();
  await expect(page.getByText('You are signed out. Sign in again.')).toBeVisible();
  await expect(page.locator('.adm-card, .adm-views')).toHaveCount(0);
});

test('signing out works while a list is still loading', async ({ page }) => {
  await fake(page);
  await page.route('**/api/v1/admin/reports*', () => undefined);
  await page.goto('/admin');
  await expect(page.getByRole('status').getByText('Checking the server')).toBeVisible();
  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(page.locator('.form')).toBeVisible();
});

test('a guest and a normal user see nothing and ask for nothing', async ({ page }) => {
  const server = await fake(page, [review(9)]);
  for (const email of [undefined, 'person@example.com']) {
    server.email = email;
    for (const view of ['check', 'hidden', 'blocked', 'log']) {
      await page.goto(`/admin?view=${view}`);
      await expect(
        email ? page.getByText('This page is only for the admin') : page.locator('.form'),
      ).toBeVisible();
      await expect(page.locator('.adm-views, .adm-card')).toHaveCount(0);
    }
  }
  expect(server.read).toEqual([]);
});

test('reload, the back button and another language keep the view', async ({ page }) => {
  await fake(page, [review(9), review(8, { hiddenAt: ago(1), hiddenReason: 'FAKE' })]);
  await page.goto('/admin?view=nothing');
  const here = page.locator('.adm-views [aria-current="page"]');
  await expect(here).toHaveText('To check');
  await page.getByRole('link', { name: 'Hidden' }).click();
  await expect(here).toHaveText('Hidden');
  await expect(card(page, 8)).toBeVisible();
  await expect(card(page, 9)).toHaveCount(0);
  await page.reload();
  await expect(card(page, 8)).toBeVisible();
  await page.getByRole('button', { name: 'தமிழ்' }).click();
  await expect(here).toHaveText('மறைத்தவை');
  await page.getByRole('button', { name: 'English' }).click();
  await page.goBack();
  await expect(card(page, 9)).toBeVisible();
  await expect(here).toHaveText('To check');
});

test('with the keyboard only: a view, a question, hiding', async ({ page }) => {
  const server = await fake(page, [review(9), review(8, { account: 50 })]);
  await page.goto('/admin?view=blocked');
  await expect(page.locator('.adm-none')).toBeVisible();
  const tabTo = async (selector: string, key = 'Tab') => {
    for (let i = 0; i < 30; i++) {
      await page.keyboard.press(key);
      if (
        await page
          .locator(selector)
          .evaluateAll((all) => all.some((e) => e === document.activeElement))
      )
        return;
    }
    throw new Error(`${key} does not reach ${selector}`);
  };
  await tabTo('.adm-views a');
  await page.keyboard.press('Enter');
  await expect(card(page, 9)).toBeVisible();
  await tabTo('#ask-9-FAKE');
  await page.keyboard.press('Enter');
  await expect(page.locator('#sure')).toBeFocused();
  await tabTo('.sure .button');
  await page.keyboard.press('Enter');
  await expect(page.locator('#card-8')).toBeFocused();
  await tabTo('#ask-8-FAKE');
  expect(server.sent).toEqual(['PUT reports/9/hidden {"reason":"FAKE"}']);
});
