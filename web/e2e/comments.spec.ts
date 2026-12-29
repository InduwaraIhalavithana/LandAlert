import AxeBuilder from '@axe-core/playwright';
import type { Page, Route } from '@playwright/test';
import { LANGUAGES, THEMES, WCAG, WIDTHS, choose, expect, test, troubles, wide } from './base';
import { type Comment, type Report, fakeReports, report } from './reports';

type Answer = Parameters<Route['fulfill']>[0];
const MINUTE = 60_000;
const refusal = (status: number, reason: string, headers = {}): Answer => ({
  status,
  json: { reason, detail: 'English text of the server' },
  headers,
});

const comment = (id: number, more: Partial<Comment> = {}): Comment => ({
  id,
  text: `Number ${id}`,
  postedAt: new Date(Date.now() - 5.5 * MINUTE).toISOString(),
  member: 2,
  ...more,
});

/** The comments of a warning in memory, in the shape of the real server. The signed-in person is member 1. */
async function fake(page: Page, comments: Comment[] = [], more: Partial<Report> = {}) {
  const list = await fakeReports(page, [report(1, more)]);
  list.comments = comments;
  const state = {
    list,
    email: 'person@example.com' as string | undefined,
    blocked: false,
    /** Answers for the next writes. 'lost' never reaches the server. */
    next: [] as (Answer | 'lost')[],
    delay: 0,
    sent: [] as string[],
  };
  await page.route('**/api/v1/{session,me/**}', async (route) => {
    const request = route.request();
    const method = request.method();
    const path = new URL(request.url()).pathname.replace('/api/v1', '');
    if (path === '/session') {
      if (method === 'POST') state.email = 'person@example.com';
      return route.fulfill({ json: { email: state.email, admin: false } });
    }
    if (!state.email) return route.fulfill(refusal(401, 'SIGNED_OUT'));
    if (method === 'GET') {
      if (path.endsWith('/comments')) return route.fulfill({ json: list.myComments });
      return route.fulfill({ json: path === '/me/standing' ? { blocked: state.blocked } : [] });
    }
    const { text } = (request.postDataJSON() ?? {}) as { text?: string };
    state.sent.push([method, path, text].filter((s) => s !== undefined).join(' '));
    if (state.delay) await new Promise((done) => setTimeout(done, state.delay));
    const next = state.next.shift();
    if (next === 'lost') return route.abort();
    if (next) return route.fulfill(next);
    const mine = list.myComments;
    const id = Number(path.split('/')[3]);
    if (method === 'POST') {
      const made = comment(Math.max(0, ...list.comments.map((c) => c.id)) + 1, {
        text: text?.trim(),
        member: 1,
        postedAt: new Date().toISOString(),
      });
      list.comments = [made, ...list.comments];
      mine.own.push(made.id);
      return route.fulfill({ status: 201, json: { id: made.id } });
    }
    if (method === 'DELETE') list.comments = list.comments.filter((c) => c.id !== id);
    else mine.flagged.push(id);
    return route.fulfill({ status: 204 });
  });
  return state;
}

const box = (page: Page) => page.locator('#comment');
const button = (page: Page, name: string) =>
  page.locator('.comments').getByRole('button', { name, exact: true });
const all = (page: Page) => page.locator('.comments li');
const one = (page: Page, id: number) => page.locator(`#comment-${id}`);
const said = (page: Page) => page.locator('.comments .vote-said');
const many = (n: number) => Array.from({ length: n }, (_, i) => comment(n - i));

for (const language of LANGUAGES)
  for (const theme of THEMES)
    test(`every state of the comments is accessible and fits, ${language} ${theme}`, async ({
      page,
    }) => {
      test.setTimeout(120_000);
      const problems = troubles(page);
      const server = await fake(page, [
        ...[23, 22].map((id) => comment(id, { member: 1 })),
        comment(21, { text: 'w'.repeat(300), member: 123_456 }),
        comment(20, { text: 'පාර තවම වැහිලා.\n\nவீதி இன்னும் மூடப்பட்டுள்ளது.', member: undefined }),
        // Yesterday, so with the date.
        comment(19, { postedAt: new Date(Date.now() - 26 * 60 * MINUTE).toISOString() }),
        ...many(18),
      ]);
      server.list.myComments = { own: [23, 22], flagged: [19] };
      await choose(page, language, theme);
      const check = async (what: string) => {
        const { violations } = await new AxeBuilder({ page })
          .include('.comments')
          .withTags(WCAG)
          .analyze();
        expect(violations.map((v) => `${what} ${v.id}: ${v.nodes[0]?.html}`)).toEqual([]);
        for (const width of theme === 'light' ? [...WIDTHS, 960] : [390]) {
          await page.setViewportSize({ width, height: 900 });
          const out = await page.locator('.comments').evaluate((card) => {
            const { right } = card.getBoundingClientRect();
            const inside = [...card.querySelectorAll('*')];
            return inside
              .filter((e) => e.getBoundingClientRect().right > right + 1)
              .map((e) => e.outerHTML.slice(0, 80));
          });
          expect(out, `${what}, outside the card at ${width}`).toEqual([]);
          const over = (await wide(page)).filter(
            (e) => !/^wide: (path|g|circle|rect|text)\./.test(e),
          );
          expect(over, `${what} at ${width}`).toEqual([]);
        }
        await page.setViewportSize({ width: 1280, height: 900 });
      };
      const open = async () => {
        await page.goto('/warnings/1');
        await expect(all(page)).toHaveCount(20);
        await page.evaluate(() => document.fonts.ready);
      };

      await open();
      await expect(page.locator('#comment-ask-21')).toBeVisible();
      await check('signed in');
      await page.locator('.comments form .button').click();
      await expect(page.locator('#comment-wrong')).toBeVisible();
      await check('empty');
      for (const id of [23, 21]) {
        await page.locator(`#comment-ask-${id}`).click();
        await expect(page.locator('#comment-sure')).toBeFocused();
        await check(`the question of ${id}`);
      }
      server.next = ['lost'];
      await page.locator('.comments .sure .button').first().click();
      await expect(page.locator('.comments .sure .problem')).toBeVisible();
      await check('not sent');
      server.blocked = true;
      await open();
      await expect(box(page)).toHaveCount(0);
      await check('blocked');
      server.email = undefined;
      await open();
      await check('guest');
      server.list.reports = [report(1, { state: 'CLEARED' })];
      await open();
      await check('cleared');
      server.list.comments = [];
      await page.goto('/warnings/1');
      await expect(page.locator('.comments > .hint')).toBeVisible();
      await check('none');
      expect(problems.filter((p) => !p.includes('/me/comment-flags/'))).toEqual([]);
    });

test('a guest reads who wrote what and when, and signs in from here to write', async ({ page }) => {
  const now = new Date('2026-12-29T14:50:30+05:30').getTime();
  await page.clock.install({ time: now });
  const at = (minutes: number) => new Date(now - minutes * MINUTE).toISOString();
  const server = await fake(
    page,
    [
      comment(4, { postedAt: at(5.5) }),
      comment(3, { postedAt: at(125), member: undefined }),
      comment(2, { postedAt: at(24 * 60), member: 1 }),
    ],
    { postedAt: at(1500), endsAt: at(-120) },
  );
  server.list.ahead = now - Date.now();
  server.email = undefined;
  await page.goto('/warnings/1');
  await expect(all(page).locator('strong')).toHaveText([
    'Member 2',
    'Posted this warning',
    'Member 1',
  ]);
  await expect(all(page).locator('time')).toHaveText([
    /^\s*2:45\sPM,\s+5 min ago$/,
    /^\s*12:45\sPM,\s+2 h ago$/,
    /^\s*Dec 28, 2026, 2:50\sPM,\s+24 h ago$/,
  ]);
  await expect(box(page)).toHaveCount(0);
  await expect(all(page).getByRole('button')).toHaveCount(0);
  await button(page, 'Sign in').press('Enter');
  await expect(page.getByLabel('Email')).toHaveCount(1);
  await expect(page.locator('.vote').getByLabel('Email')).toBeFocused();
  await page.getByLabel('Email').fill('person@example.com');
  await page.getByLabel('Password', { exact: true }).fill('made up');
  await page.getByLabel('Password', { exact: true }).press('Enter');
  await expect(box(page)).toBeVisible();
  expect(server.sent).toEqual([]);
});

test('a comment is sent once, stands on top with a number, and is not a vote', async ({ page }) => {
  const server = await fake(page, [comment(8)]);
  server.delay = 300;
  await page.goto('/warnings/1');
  await box(page).fill('  Still closed 🌊 ');
  await expect(page.locator('.comments form .hint').last()).toHaveText('14 / 300');
  await button(page, 'Send the comment').dblclick();
  await expect(said(page)).toContainText('Your comment is saved.');
  await expect(box(page)).toHaveValue('');
  await expect(all(page)).toHaveCount(2);
  await expect(all(page).first()).toContainText('Member 1');
  await expect(all(page).first()).toContainText('You');
  await expect(all(page).first().locator('.comment-text')).toHaveText('Still closed 🌊');
  expect(server.sent).toEqual(['POST /me/reports/1/comments   Still closed 🌊 ']);
  await expect(page.locator('.votes [aria-pressed="true"]')).toHaveCount(0);
});

test('nothing and too much are not sent, and the box says why', async ({ page }) => {
  const server = await fake(page);
  await page.goto('/warnings/1');
  const send = button(page, 'Send the comment');
  await box(page).fill(' \n ');
  await send.click();
  await expect(page.locator('#comment-wrong')).toContainText('Write something first.');
  await expect(box(page)).toBeFocused();
  await expect(box(page)).toHaveAccessibleDescription(/Write something first/);
  await box(page).fill('a'.repeat(301));
  await expect(page.locator('#comment-wrong')).toHaveCount(0);
  await expect(page.locator('.comments .over')).toHaveText('301 / 300');
  await send.click();
  await expect(page.locator('#comment-wrong')).toContainText('Too long. Most characters: 300');
  expect(server.sent).toEqual([]);
  // An emoji is one character, as on the server.
  await box(page).fill('🌊'.repeat(300));
  await send.click();
  await expect(said(page)).toBeVisible();
});

test('a comment that was not saved stays in the box, whatever went wrong', async ({ page }) => {
  const server = await fake(page);
  await page.goto('/warnings/1');
  await box(page).fill('The bridge is under water');
  const problem = page.locator('.comments form app-trouble .problem');
  for (const [answer, words] of [
    ['lost', 'Not sent. Check your internet connection'],
    [{ status: 504 }, 'Not sent. Check your internet connection'],
    [refusal(429, 'TOO_MANY', { 'Retry-After': '600' }), 'Minutes to wait: 10'],
    [refusal(400, 'BAD_COMMENT'), 'signs that cannot be used'],
  ] as const) {
    server.next = [answer];
    await button(page, 'Send the comment').click();
    await expect(problem).toContainText(words);
    await expect(box(page)).toHaveValue('The bridge is under water');
  }
  // Signed out on another device: the text is still there after signing in again.
  server.email = undefined;
  await button(page, 'Send the comment').click();
  await expect(box(page)).toHaveCount(0);
  await button(page, 'Sign in').click();
  await page.getByLabel('Email').fill('person@example.com');
  await page.getByLabel('Password', { exact: true }).fill('made up');
  await page.getByLabel('Password', { exact: true }).press('Enter');
  await expect(box(page)).toHaveValue('The bridge is under water');
  await button(page, 'Send the comment').click();
  await expect(said(page)).toBeVisible();
  await expect(all(page)).toHaveCount(1);
});

test('one’s own comment is deleted after a question, and the keyboard goes on from the next', async ({
  page,
}) => {
  const server = await fake(page, [comment(9), comment(8, { member: 1 }), comment(7)]);
  server.list.myComments.own = [8];
  await page.goto('/warnings/1');
  await expect(button(page, 'Delete my comment')).toHaveCount(1);
  await button(page, 'Delete my comment').press('Enter');
  await expect(page.locator('#comment-sure')).toBeFocused();
  await button(page, 'Cancel').press('Enter');
  await expect(page.locator('#comment-ask-8')).toBeFocused();
  expect(server.sent).toEqual([]);
  await page.keyboard.press('Enter');
  server.next = ['lost'];
  await button(page, 'Delete').click();
  await expect(one(page, 8).locator('.problem')).toContainText('Not sent.');
  await button(page, 'Delete').dblclick();
  await expect(said(page)).toContainText('The comment is deleted.');
  await expect(one(page, 8)).toHaveCount(0);
  await expect(one(page, 7)).toBeFocused();
  expect(server.sent).toEqual(['DELETE /me/comments/8', 'DELETE /me/comments/8']);
});

test('a comment of somebody else is reported once, and one that is gone leaves', async ({
  page,
}) => {
  const server = await fake(page, [comment(9), comment(8, { member: 1 }), comment(7)]);
  server.list.myComments.own = [8];
  await page.goto('/warnings/1');
  await expect(button(page, 'Report this comment')).toHaveCount(2);
  await expect(one(page, 8)).not.toContainText('Report this comment');
  await page.locator('#comment-ask-9').click();
  await button(page, 'Report it').dblclick();
  await expect(one(page, 9)).toContainText('You reported this comment.');
  await expect(one(page, 9)).toBeFocused();
  expect(server.sent).toEqual(['PUT /me/comment-flags/9']);
  await page.reload();
  await expect(one(page, 9)).toContainText('You reported this comment.');
  server.list.comments = server.list.comments.filter((c) => c.id !== 7);
  server.next = [refusal(404, 'NO_COMMENT')];
  await page.locator('#comment-ask-7').click();
  await button(page, 'Report it').click();
  await expect(one(page, 7)).toHaveCount(0);
});

test('a blocked person reads, reports and deletes, but has no box', async ({ page }) => {
  const server = await fake(page, [comment(9), comment(8, { member: 1 })]);
  server.list.myComments.own = [8];
  await page.goto('/warnings/1');
  await box(page).fill('Hello');
  // Blocked while the page was open.
  server.blocked = true;
  server.next = [refusal(403, 'BLOCKED')];
  await button(page, 'Send the comment').click();
  await expect(box(page)).toHaveCount(0);
  await expect(page.locator('.comments')).toContainText('the admin has blocked you');
  await page.locator('#comment-ask-9').click();
  await button(page, 'Report it').click();
  await expect(one(page, 9)).toContainText('You reported this comment.');
  await page.locator('#comment-ask-8').click();
  await button(page, 'Delete').click();
  await expect(all(page)).toHaveCount(1);
});

test('a warning that is over can be read but not written on, a disputed one can', async ({
  page,
}) => {
  const server = await fake(page, [comment(9)], { state: 'DISPUTED' });
  await page.goto('/warnings/1');
  await box(page).fill('No water here');
  // It is over meanwhile.
  server.list.reports = [report(1, { state: 'CLEARED' })];
  server.next = [refusal(409, 'REPORT_CLEARED')];
  await button(page, 'Send the comment').click();
  await expect(page.locator('.comments')).toContainText('so nobody can write here any more');
  await expect(box(page)).toHaveCount(0);
  await expect(all(page)).toHaveCount(1);
});

test('older ones come twenty at a time and stay when new ones arrive', async ({ page }) => {
  await page.clock.install();
  const server = await fake(page, many(45));
  await page.goto('/warnings/1');
  await expect(all(page)).toHaveCount(20);
  const older = button(page, 'Show older comments');
  await older.press('Enter');
  await expect(all(page)).toHaveCount(40);
  await expect(one(page, 25)).toBeFocused();
  await older.click();
  await expect(all(page)).toHaveCount(45);
  await expect(older).toHaveCount(0);
  await box(page).fill('I am still wri');
  await box(page).press('End');
  server.list.comments = [comment(46), ...server.list.comments.filter((c) => c.id !== 44)];
  const top = () => box(page).evaluate((e) => e.getBoundingClientRect().top);
  const before = await top();
  await page.clock.runFor(35_000);
  await expect(one(page, 46)).toBeVisible();
  await expect(one(page, 44)).toHaveCount(0);
  await expect(all(page)).toHaveCount(45);
  // The box, the text and the keyboard stay where they were.
  await expect(box(page)).toBeFocused();
  await page.keyboard.type('ting');
  await expect(box(page)).toHaveValue('I am still writing');
  expect(await top()).toBe(before);
});

test('a comment is only text, and its direction and length change nothing around it', async ({
  page,
}) => {
  const problems = troubles(page);
  const script = '<script>document.title = "taken"</script><img src=x onerror="alert(1)">';
  await fake(page, [comment(9, { text: script }), comment(8, { text: 'One\n\nTwo' })]);
  await page.goto('/warnings/1');
  await expect(one(page, 9).locator('.comment-text')).toHaveText(script);
  await expect(page.locator('.comment-text *')).toHaveCount(0);
  await expect(page).not.toHaveTitle('taken');
  expect(await one(page, 8).locator('.comment-text').innerText()).toBe('One\n\nTwo');
  expect(problems).toEqual([]);
});

test('the comments stand under the map, and beside the rest on a wide screen', async ({ page }) => {
  await fake(page, many(3));
  await page.goto('/warnings/1');
  await expect(all(page)).toHaveCount(3);
  const place = (selector: string) =>
    page.locator(selector).evaluate((e) => {
      const { left, top, bottom } = e.getBoundingClientRect();
      return { left, top, bottom };
    });
  for (const width of [390, 960, 1920]) {
    await page.setViewportSize({ width, height: 900 });
    const [map, vote, talk] = [
      await place('.one-map'),
      await place('.vote'),
      await place('.comments'),
    ];
    const gap = talk.top - map.bottom;
    expect(gap, `under the map at ${width}`).toBeGreaterThan(0);
    expect(gap, `close to the map at ${width}`).toBeLessThan(40);
    expect(talk.left, `in line with the map at ${width}`).toBeCloseTo(map.left, 0);
    if (width >= 960) expect(talk.left, `beside the vote at ${width}`).toBeGreaterThan(vote.left);
  }
});

test('another language keeps what was typed, and shows the numbers in it', async ({ page }) => {
  await fake(page, [comment(9)]);
  await page.goto('/warnings/1');
  await box(page).fill('Half a sent');
  await page.getByRole('button', { name: 'සිංහල' }).click();
  await expect(one(page, 9).locator('strong')).toHaveText('සාමාජික 2');
  await page.getByRole('button', { name: 'தமிழ்' }).click();
  await expect(one(page, 9).locator('strong')).toHaveText('உறுப்பினர் 2');
  await expect(box(page)).toHaveValue('Half a sent');
});

test('when only the comments do not load, it says so and never "none"', async ({ page }) => {
  await fake(page, [comment(9)]);
  let down = true;
  await page.route('**/api/v1/reports/1/comments', (route) =>
    down ? route.fulfill({ status: 503 }) : route.fallback(),
  );
  await page.goto('/warnings/1');
  await expect(page.locator('.comments')).toContainText('The server is not answering');
  await expect(page.locator('.comments')).not.toContainText('No comments yet');
  await expect(page.locator('.one-state')).toBeVisible();
  down = false;
  await button(page, 'Try again').click();
  await expect(all(page)).toHaveCount(1);
});
