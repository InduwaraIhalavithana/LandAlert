import AxeBuilder from '@axe-core/playwright';
import type { Page } from '@playwright/test';
import { LANGUAGES, THEMES, WCAG, WIDTHS, choose, expect, test, troubles, wide } from './base';
import { type Comment, type Report, TYPES, fakeReports, report } from './reports';

/** The admin's four views with a made-up server. The same on the real one: review-real.spec.ts. */
const ADMIN = 'admin@landalert.example';
/** The admin's own account, as the list says it. */
const ME = 1;
const HOUR = 3_600_000;
const ago = (hours: number) => new Date(Date.now() - hours * HOUR).toISOString();

interface Review extends Omit<Report, 'state' | 'lastConfirmedAt'> {
  notTrue: number;
  flags: number;
  flaggedAt: string | null;
  disputedAt: string | null;
  hiddenAt: string | null;
  account: number | null;
}

function review(id: number, more: Partial<Review> = {}): Review {
  const { id: n, type, latitude, longitude, areas, postedAt, endsAt, sample } = report(id);
  return {
    ...{ id: n, type, latitude, longitude, areas, postedAt, endsAt, sample },
    ...{ confirmations: 1, notTrue: 0, flags: 2, flaggedAt: ago(0.1), disputedAt: null },
    ...{ hiddenAt: null, account: 41, ...more },
  };
}

interface Flagged extends Omit<Comment, 'member'> {
  report: number;
  type: Report['type'];
  flags: number;
  account: number;
}

const comment = (id: number, more: Partial<Flagged> = {}): Flagged => ({
  ...{ id, report: 20, type: 'FLOOD', text: `Rude words ${id}`, postedAt: ago(0.2) },
  ...{ flags: 2, account: 41, ...more },
});

/** Keeps in memory who is blocked, as the server does. */
async function fake(page: Page, all: Review[] = [], comments: Flagged[] = []) {
  const state = {
    all,
    comments,
    /** Since when each account is blocked. */
    blocked: new Map<number, string>(),
    email: ADMIN as string | undefined,
    sent: [] as string[],
    read: [] as string[],
    /** The next change gets this instead. */
    refuse: undefined as { status: number; reason?: string } | undefined,
    slow: 0,
    down: false,
  };
  const list = await fakeReports(page, []);
  await page.route('**/api/v1/session', (route) => {
    if (route.request().method() === 'DELETE') state.email = undefined;
    return route.fulfill({ json: { email: state.email, admin: state.email === ADMIN } });
  });
  // What the page of a warning asks about the person.
  await page.route('**/api/v1/me/*', (route) =>
    route.fulfill({ json: route.request().url().endsWith('standing') ? { blocked: false } : [] }),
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
      if (path === 'blocked') {
        return route.fulfill({
          json: [...state.blocked].map(([account, since]) => ({ account, since })),
        });
      }
      const before = Number(url.searchParams.get('before') ?? Infinity);
      const mark = <T extends { account: number | null }>(all: T[]) =>
        all.slice(0, 50).map((r) => ({ ...r, blocked: state.blocked.has(r.account ?? 0) }));
      if (path === 'comments') {
        const found = state.comments.filter((c) => c.id < before);
        return route.fulfill({
          json: { comments: mark(found), more: found.length > 50, me: ME },
        });
      }
      const hidden = url.searchParams.get('hidden') === 'true';
      const found = state.all
        .filter((r) => !!r.hiddenAt === hidden && r.id < before)
        .sort((a, b) => b.id - a.id);
      return route.fulfill({
        json: {
          reports: mark(found),
          more: found.length > 50,
          me: ME,
          comments: state.comments.length,
        },
      });
    }
    state.sent.push(`${method} ${path} ${route.request().postData() ?? ''}`.trim());
    if (state.slow) await new Promise((done) => setTimeout(done, state.slow));
    const refused = state.refuse;
    state.refuse = undefined;
    if (refused) return route.fulfill({ status: refused.status, json: { reason: refused.reason } });
    const [kind, id] = [path.split('/')[0], Number(path.split('/')[1])];
    if (kind === 'blocked') {
      if (method === 'DELETE') state.blocked.delete(id);
      else state.blocked.set(id, ago(0));
    } else if (kind === 'comments') {
      state.comments = state.comments.filter((c) => c.id !== id);
    } else {
      const r = state.all.find((one) => one.id === id);
      if (!r) return route.fulfill({ status: 404, json: { reason: 'NO_REPORT' } });
      r.hiddenAt = ago(0);
      list.reports = list.reports.filter((one) => one.id !== id);
    }
    return route.fulfill({ status: 204 });
  });
  return Object.assign(state, { list });
}

const card = (page: Page, id: number) =>
  page.locator('.adm-card').filter({ has: page.locator(`#card-${id}`) });
const step = (page: Page, id: number, what: 'HIDE' | 'BLOCK' | 'DELETE') =>
  page.locator(`#ask-${id}-${what}`);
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
      // Written by anyone: a very long word there must go on in the next line, but stay in its box.
      const written = text.parentElement?.closest('.comment-text');
      if (written) {
        if (written.scrollWidth > written.clientWidth + 1) cut.push('a comment sticks out');
        continue;
      }
      for (const word of text.data.matchAll(/[^\s\u00a0/-]+/g)) {
        const range = document.createRange();
        range.setStart(text, word.index);
        range.setEnd(text, word.index + word[0].length);
        const tops = [...range.getClientRects()].map((r) => r.top);
        if (Math.max(...tops) - Math.min(...tops) > 8) cut.push(`cut: ${word[0]}`);
      }
      // "3:55" with "AM" in the next line, or "Reports:" with its number there.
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
        review(10, { hiddenAt: ago(30), account: 42, sample: true }),
        review(11, { hiddenAt: ago(1), account: null }),
        review(12, { hiddenAt: ago(1), account: 43 }),
      ]);
      server.comments = [
        comment(9, { account: 44, text: 'w'.repeat(300) }),
        comment(8, { account: 43, text: 'පාර වැහිලා\n\nவீதி மூடப்பட்டுள்ளது' }),
        comment(7, { account: ME, report: 99, type: 'TREE' }),
      ];
      server.blocked.set(43, ago(3)).set(1_234_567, ago(300));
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
      const ask = async (id: number, what: 'HIDE' | 'BLOCK' | 'DELETE') => {
        await step(page, id, what).click();
        await expect(page.locator('#sure')).toBeFocused();
      };
      const cancel = () => page.locator('.sure .second').click();

      await page.goto('/admin');
      await expect(page.locator('.adm-card')).toHaveCount(7);
      await expect(page.locator('.adm-card a')).toHaveCount(2);
      // A deleted account, one that can be blocked, and one that is blocked already.
      const mark = card(page, 23).locator('.adm-blocked');
      await expect(mark).toBeVisible();
      // The lock stands beside the word, not above it.
      expect((await mark.boundingBox())?.height).toBeLessThan(32);
      await check('to check');
      for (const what of ['HIDE', 'BLOCK'] as const) {
        await ask(21, what);
        await check(`${what}?`);
        await cancel();
      }
      await ask(20, 'HIDE');
      server.refuse = { status: 503 };
      await page.locator('.sure .button').first().click();
      await expect(card(page, 20).locator('.problem')).toBeVisible();
      await check('not sent');
      server.refuse = { status: 404, reason: 'NO_REPORT' };
      await page.locator('.sure .button').first().click();
      await expect(page.locator('.adm-note .problem')).toBeVisible();
      await check('refused');
      await ask(21, 'BLOCK');
      await page.locator('.sure .button').first().click();
      await expect(page.locator('.adm-note .said')).toBeVisible();
      await expect(card(page, 21).locator('.adm-blocked')).toBeVisible();
      await check('a person is blocked');

      await page.goto('/admin?view=comments');
      await expect(page.locator('.adm-card')).toHaveCount(3);
      await check('comments');
      for (const what of ['BLOCK', 'DELETE'] as const) {
        await ask(9, what);
        await check(`comment, ${what}?`);
        await cancel();
      }

      await page.goto('/admin?view=hidden');
      await expect(page.locator('.adm-card')).toHaveCount(3);
      await check('hidden');

      await page.goto('/admin?view=blocked');
      await expect(page.locator('.adm-card')).toHaveCount(3);
      await check('blocked');
      await page.locator('#ask-43').click();
      await check('unblock');
      await page.locator('.sure .button').first().click();
      await expect(page.locator('.adm-note .said')).toBeVisible();
      await check('unblocked');

      server.all = [];
      server.comments = [];
      server.blocked.clear();
      for (const view of ['check', 'comments', 'hidden', 'blocked']) {
        await page.goto(`/admin?view=${view}`);
        await expect(page.locator('.adm-none')).toBeVisible();
        await check(`${view}, nothing there`);
      }
      expect(problems.filter((p) => !/503|404/.test(p))).toEqual([]);
    });

test('a card says who, what, when and how often, and never an email address', async ({ page }) => {
  const server = await fake(page, [
    review(7, { flaggedAt: ago(1), disputedAt: ago(1), notTrue: 4, flags: 3, account: 58 }),
    review(6, { endsAt: ago(2), account: null, sample: true, flaggedAt: null, disputedAt: ago(1) }),
  ]);
  server.blocked.set(58, ago(1));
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
    ['Account', '58 Blocked'],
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

/** The mark stays when the account that reported it is deleted: the report can still be right. */
test('a reported warning or comment without any report left shows no number 0', async ({
  page,
}) => {
  await fake(page, [review(7, { flags: 0 }), review(6)], [comment(9, { flags: 0 }), comment(8)]);
  const facts = (id: number) =>
    card(page, id)
      .locator('dt')
      .filter({ hasText: /^Reports$/ });
  await page.goto('/admin');
  await expect(card(page, 7).locator('.state')).toHaveText(['Reported']);
  await expect(facts(6)).toHaveCount(1);
  await expect(facts(7)).toHaveCount(0);
  await page.goto('/admin?view=comments');
  await expect(card(page, 9)).toContainText('Rude words 9');
  await expect(facts(8)).toHaveCount(1);
  await expect(facts(9)).toHaveCount(0);
});

test('without the names of the areas their codes are shown', async ({ page }) => {
  await fake(page, [review(7)]);
  await page.route('**/api/v1/divisions', (route) => route.fulfill({ status: 503 }));
  await page.goto('/admin');
  await expect(card(page, 7)).toContainText('LK-1109');
});

test('hiding asks first, is sent once, and says nothing about the person', async ({ page }) => {
  const server = await fake(page, [review(9), review(8), review(7, { account: 50 })]);
  server.list.reports = [report(8)];
  server.slow = 300;
  await page.goto('/admin');
  await expect(card(page, 8).getByRole('link')).toBeVisible();
  await expect(step(page, 8, 'HIDE')).toHaveAccessibleName('Hide: Flood 8');
  await step(page, 8, 'HIDE').click();
  const sure = page.locator('#sure');
  await expect(sure).toBeFocused();
  await expect(sure).toContainText('cannot be shown again');
  expect(server.sent).toEqual([]);
  await card(page, 8).getByRole('button', { name: 'Cancel' }).click();
  await expect(step(page, 8, 'HIDE')).toBeFocused();
  await step(page, 8, 'HIDE').click();
  const asked = server.list.asked;
  // Pressed twice from script, faster than a person can.
  await (
    await sureButton(page, 8)
  ).evaluate((b: HTMLElement) => {
    b.click();
    b.click();
  });
  await expect(page.locator('.adm-note')).toContainText('The warning is hidden.');
  await expect(card(page, 8)).toHaveCount(0);
  await expect(page.locator('#card-7')).toBeFocused();
  expect(server.sent).toEqual(['PUT reports/8/hidden {}']);
  await expect(page.locator('.adm-blocked')).toHaveCount(0);
  // The public list is read again at once, not half a minute later.
  await expect.poll(() => server.list.asked).toBeGreaterThan(asked);
});

test('hiding the last card leaves an empty list', async ({ page }) => {
  await fake(page, [review(9)]);
  await page.goto('/admin');
  await step(page, 9, 'HIDE').click();
  await agree(page, 9);
  await expect(page.locator('.adm-none')).toHaveText('Nothing to check');
  await expect(page.locator('.adm-none')).toBeFocused();
});

for (const view of ['check', 'hidden'])
  test(`blocking marks every card of that person and hides no warning, ${view}`, async ({
    page,
  }) => {
    const hiddenAt = view === 'hidden' ? ago(1) : null;
    const server = await fake(page, [
      review(9, { hiddenAt }),
      review(8, { hiddenAt, account: 50 }),
      review(7, { hiddenAt }),
    ]);
    await page.goto(`/admin?view=${view}`);
    await expect(step(page, 9, 'BLOCK')).toHaveAccessibleName('Block: Account 41');
    await step(page, 9, 'BLOCK').click();
    await expect(page.locator('#sure')).toContainText('not post, vote or comment');
    expect(server.sent).toEqual([]);
    await agree(page, 9);
    await expect(page.locator('.adm-note')).toContainText('The person is blocked.');
    await expect(page.locator('#card-9')).toBeFocused();
    expect(server.sent).toEqual(['PUT blocked/41 {}']);
    await expect(page.locator('.adm-card')).toHaveCount(3);
    for (const id of [9, 7]) {
      await expect(card(page, id).locator('.adm-blocked')).toHaveText('Blocked');
      await expect(step(page, id, 'BLOCK')).toHaveCount(0);
    }
    await expect(card(page, 8).locator('.adm-blocked')).toHaveCount(0);
    await expect(step(page, 8, 'BLOCK')).toBeVisible();
    // What is hidden stays hidden: there is no way back.
    await expect(page.locator('[id$=-HIDE]')).toHaveCount(view === 'hidden' ? 0 : 3);
  });

test('blocking an account that is gone says so and keeps its warnings', async ({ page }) => {
  const server = await fake(page, [review(9), review(8)]);
  await page.goto('/admin');
  server.refuse = { status: 404, reason: 'NO_ACCOUNT' };
  await step(page, 9, 'BLOCK').click();
  await agree(page, 9);
  await expect(page.locator('.adm-note .problem')).toContainText('This account was deleted.');
  await expect(page.locator('.adm-card')).toHaveCount(2);
  for (const id of [9, 8]) {
    await expect(card(page, id)).toContainText('Deleted');
    await expect(step(page, id, 'BLOCK')).toHaveCount(0);
    await expect(step(page, id, 'HIDE')).toBeVisible();
  }
});

test('nobody can be blocked for a warning of the admin or of a deleted account', async ({
  page,
}) => {
  await fake(page, [review(9, { account: ME }), review(8, { account: null }), review(7)]);
  await page.goto('/admin');
  await expect(step(page, 7, 'BLOCK')).toBeVisible();
  for (const id of [9, 8]) {
    await expect(step(page, id, 'HIDE')).toBeVisible();
    await expect(step(page, id, 'BLOCK')).toHaveCount(0);
  }
});

test('a blocked person is a number, and is unblocked after a question', async ({ page }) => {
  const server = await fake(page);
  server.blocked.set(41, ago(1)).set(42, ago(50));
  await page.goto('/admin?view=blocked');
  await expect(page.locator('.adm-card h3')).toHaveText(['Account 41', 'Account 42']);
  expect(await page.locator('.adm-cards').innerText()).not.toContain('@');
  const unblock = (account: number) =>
    card(page, account).getByRole('button', { name: 'Unblock' }).click();
  await unblock(41);
  await expect(page.locator('#sure')).toBeFocused();
  await expect(page.locator('#sure')).toContainText(
    'Let this person post, vote and comment again?',
  );
  await card(page, 41).getByRole('button', { name: 'Cancel' }).click();
  await expect(page.locator('#ask-41')).toBeFocused();
  await unblock(41);
  await (await sureButton(page, 41)).dblclick();
  await expect(page.locator('.adm-note')).toContainText('can post, vote and comment again');
  await expect(page.locator('#card-42')).toBeFocused();
  server.refuse = { status: 404, reason: 'NOT_BLOCKED' };
  await unblock(42);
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
  await step(page, 71, 'HIDE').click();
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
    (route) =>
      route.fulfill({ json: { reports: [{ ...review(60), blocked: false }], more: true, me: ME } }),
    { times: 1 },
  );
  await page.goto('/admin');
  await step(page, 60, 'HIDE').click();
  await agree(page, 60);
  await expect(page.locator('.adm-card')).toHaveCount(2);
  await expect(page.locator('.adm-none')).toHaveCount(0);
  await expect(page.locator('#card-3')).toBeFocused();
  expect(server.read).toContain('reports?hidden=false&before=60');
});

test('a refused hiding says why and takes the old card away', async ({ page }) => {
  const server = await fake(page, [review(9), review(7)]);
  await page.goto('/admin');
  server.refuse = { status: 404, reason: 'NO_REPORT' };
  await step(page, 9, 'HIDE').click();
  await agree(page, 9);
  await expect(page.locator('.adm-note .problem')).toContainText('has ended or was deleted');
  await expect(card(page, 9)).toHaveCount(0);
  await expect(page.locator('#card-7')).toBeFocused();
});

test('a hiding whose answer is lost keeps the question and can be sent again', async ({ page }) => {
  const server = await fake(page, [review(9)]);
  await page.goto('/admin');
  await step(page, 9, 'HIDE').click();
  server.refuse = { status: 504 };
  await agree(page, 9);
  await expect(card(page, 9).locator('.problem')).toHaveText('The server is not answering');
  await card(page, 9).locator('.sure .button').first().click();
  await expect(page.locator('.adm-none')).toBeVisible();
  expect(server.sent).toHaveLength(2);
});

test('when the session has ended, nothing of the admin stays on the page', async ({ page }) => {
  const server = await fake(page, [review(9)]);
  await page.goto('/admin');
  await step(page, 9, 'HIDE').click();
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

test('reported comments: seen from the list of warnings, deleted after a question, once', async ({
  page,
}) => {
  const server = await fake(
    page,
    [review(20)],
    [comment(9, { text: '<b>Rude</b>' }), comment(8, { account: 50, report: 99 }), comment(7)],
  );
  server.list.reports = [report(20)];
  server.slow = 300;
  await page.goto('/admin');
  await page.getByRole('link', { name: 'Comments (3)' }).click();
  await expect(page).toHaveURL(/view=comments$/);
  await expect(page.locator('.adm-kinds [aria-current="page"]')).toHaveText(/^\s*Comments\s*$/);
  await expect(page.locator('.adm-views [aria-current="page"]')).toHaveText('To check');
  await expect(card(page, 9).locator('.comment-text')).toHaveText('<b>Rude</b>');
  for (const [name, value] of [
    ['Reports', '2'],
    ['Warning', 'Flood 20'],
    ['Account', '41'],
  ] as const)
    await expect(
      card(page, 9).locator('dl div').filter({ hasText: name }).locator('dd'),
    ).toHaveText(value);
  await expect(card(page, 9).getByRole('link')).toHaveAttribute('href', '/warnings/20');
  // That warning has ended, so there is no page to show.
  await expect(card(page, 8).getByRole('link')).toHaveCount(0);
  await expect(step(page, 9, 'DELETE')).toHaveAccessibleName('Delete: Comment 9');
  await step(page, 9, 'DELETE').click();
  await card(page, 9).getByRole('button', { name: 'Cancel' }).click();
  await expect(step(page, 9, 'DELETE')).toBeFocused();
  await step(page, 9, 'DELETE').click();
  await expect(page.getByLabel('Also block this person')).not.toBeChecked();
  await (
    await sureButton(page, 9)
  ).evaluate((b: HTMLElement) => {
    b.click();
    b.click();
  });
  await expect(page.locator('.adm-note')).toContainText('The comment is deleted.');
  await expect(card(page, 9)).toHaveCount(0);
  await expect(page.locator('#card-8')).toBeFocused();
  await expect(page.locator('.adm-blocked')).toHaveCount(0);
  expect(server.sent).toEqual(['DELETE comments/9']);
});

test('deleting a comment can also block its writer, whose other comments are then marked', async ({
  page,
}) => {
  const server = await fake(
    page,
    [],
    [comment(9), comment(8, { account: 50 }), comment(7), comment(6, { account: ME })],
  );
  await page.goto('/admin?view=comments');
  await step(page, 9, 'DELETE').click();
  await page.getByLabel('Also block this person').check();
  // The first answer is lost: the question stays, and sending both again does no harm.
  server.refuse = { status: 504 };
  // Not agree(): the keyboard is on the box that was ticked, not on the question.
  await card(page, 9).locator('.sure .button').first().click();
  await expect(card(page, 9).locator('.problem')).toHaveText('The server is not answering');
  await card(page, 9).locator('.sure .button').first().click();
  await expect(page.locator('.adm-note')).toContainText('deleted and the person is blocked');
  expect(server.sent).toEqual(['PUT blocked/41 {}', 'PUT blocked/41 {}', 'DELETE comments/9']);
  await expect(card(page, 7).locator('.adm-blocked')).toBeVisible();
  await expect(step(page, 7, 'BLOCK')).toHaveCount(0);
  await expect(card(page, 8).locator('.adm-blocked')).toHaveCount(0);
  // The box is not still ticked for the next person.
  await step(page, 8, 'DELETE').click();
  await expect(page.getByLabel('Also block this person')).not.toBeChecked();
  await page.locator('.sure .second').click();
  await step(page, 8, 'BLOCK').click();
  await agree(page, 8);
  await expect(card(page, 8).locator('.adm-blocked')).toBeVisible();
  // The admin's own comment can be deleted, but the admin cannot be blocked.
  await expect(step(page, 6, 'BLOCK')).toHaveCount(0);
  await step(page, 6, 'DELETE').click();
  await expect(page.locator('#sure')).toBeFocused();
  await expect(page.getByLabel('Also block this person')).toHaveCount(0);
  // Its writer was quicker.
  server.refuse = { status: 404, reason: 'NO_COMMENT' };
  await agree(page, 6);
  await expect(page.locator('.adm-note .problem')).toContainText('This comment was deleted.');
  await expect(card(page, 6)).toHaveCount(0);
});

test('a guest and a normal user see nothing and ask for nothing', async ({ page }) => {
  const server = await fake(page, [review(9)]);
  for (const email of [undefined, 'person@example.com']) {
    server.email = email;
    for (const view of ['check', 'comments', 'hidden', 'blocked', 'log']) {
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
  await fake(page, [review(9), review(8, { hiddenAt: ago(1) })]);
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
  await tabTo('#ask-9-HIDE');
  await page.keyboard.press('Enter');
  await expect(page.locator('#sure')).toBeFocused();
  await tabTo('.sure .button');
  await page.keyboard.press('Enter');
  await expect(page.locator('#card-8')).toBeFocused();
  await tabTo('#ask-8-HIDE');
  expect(server.sent).toEqual(['PUT reports/9/hidden {}']);
});
