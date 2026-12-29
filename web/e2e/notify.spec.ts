import AxeBuilder from '@axe-core/playwright';
import type { Page, Route } from '@playwright/test';
import { LANGUAGES, THEMES, WCAG, WIDTHS, choose, expect, troubles, wide } from './base';
import { test } from './people';
import { type Report, fakeReports, report } from './reports';

type Answer = Parameters<Route['fulfill']>[0];
const INBOX = process.env['MAIL_URL'] ?? 'http://127.0.0.1:8303';
const refusal = (status: number, reason: string, headers = {}): Answer => ({
  status,
  json: { reason, detail: 'English text of the server' },
  headers,
});

/** "Notify me" on warning 1 in memory, in the shape of the real server. */
async function fake(page: Page, more: Partial<Report> = {}) {
  const list = await fakeReports(page, [report(1, more), report(2, { type: 'TREE' }, 900)]);
  const state = {
    list,
    email: 'person@example.com' as string | undefined,
    follows: [] as number[],
    blocked: false,
    /** Reading the marks does not work. */
    broken: false,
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
      if (path === '/me/follows' && state.broken) return route.fulfill({ status: 503 });
      const answers: Record<string, unknown> = {
        '/me/follows': state.follows,
        '/me/standing': { blocked: state.blocked },
      };
      return route.fulfill({
        json: answers[path] ?? (path.endsWith('/comments') ? list.myComments : []),
      });
    }
    state.sent.push([method, path, request.postData()].filter(Boolean).join(' '));
    if (state.delay) await new Promise((done) => setTimeout(done, state.delay));
    const next = state.next.shift();
    if (next === 'lost') return route.abort();
    if (next) return route.fulfill(next);
    const id = Number(path.split('/')[3]);
    state.follows = state.follows.filter((f) => f !== id);
    if (method === 'PUT') state.follows.push(id);
    return route.fulfill({ status: 204 });
  });
  return state;
}

const card = (page: Page) => page.locator('.notify');
const bell = (page: Page) => card(page).locator('button[aria-pressed]');
const said = (page: Page) => page.locator('.notify-said');

for (const language of LANGUAGES)
  for (const theme of THEMES)
    test(`every state of "Notify me" is accessible and fits, ${language} ${theme}`, async ({
      page,
    }) => {
      const problems = troubles(page);
      const server = await fake(page);
      await choose(page, language, theme);
      const check = async (what: string) => {
        const { violations } = await new AxeBuilder({ page })
          .include('.notify')
          .withTags(WCAG)
          .analyze();
        expect(violations.map((v) => `${what} ${v.id}: ${v.nodes[0]?.html}`)).toEqual([]);
        for (const width of theme === 'light' ? WIDTHS : [390]) {
          await page.setViewportSize({ width, height: 900 });
          const out = await card(page).evaluate((c) => {
            const { right } = c.getBoundingClientRect();
            return [...c.querySelectorAll('*')]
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
      await page.goto('/warnings/1');
      await expect(bell(page)).toHaveAttribute('aria-pressed', 'false');
      await page.evaluate(() => document.fonts.ready);
      await check('off');
      await bell(page).click();
      await expect(bell(page)).toHaveAttribute('aria-pressed', 'true');
      await check('on');
      expect(server.sent).toEqual([`PUT /me/follows/1 {"language":"${language}"}`]);
      server.email = undefined;
      await page.reload();
      await expect(card(page).locator('.link')).toBeVisible();
      await check('guest');
      expect(problems).toEqual([]);
    });

test('on and off again, one request for a double click, and it is remembered', async ({ page }) => {
  const server = await fake(page);
  server.delay = 300;
  await page.goto('/warnings/1');
  await expect(said(page)).toBeEmpty();
  await bell(page).dblclick();
  await expect(said(page)).toHaveText('Please wait');
  await expect(said(page)).toContainText('On. We email you');
  expect(server.sent).toHaveLength(1);
  await expect(bell(page)).toBeFocused();
  await page.reload();
  await expect(bell(page)).toHaveAttribute('aria-pressed', 'true');
  await page.goto('/warnings/2');
  await expect(bell(page)).toHaveAttribute('aria-pressed', 'false');
  await page.goto('/warnings/1');
  await bell(page).press('Enter');
  await expect(said(page)).toHaveText('Off. No more emails about this warning.');
  await expect(bell(page)).toHaveAttribute('aria-pressed', 'false');
  expect(server.sent.at(-1)).toBe('DELETE /me/follows/1');
});

test('a guest signs in with the one form on the page and can then press it', async ({ page }) => {
  const server = await fake(page);
  server.email = undefined;
  await page.goto('/warnings/1');
  await expect(bell(page)).toHaveCount(0);
  await card(page).getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByLabel('Email')).toBeFocused();
  await expect(page.locator('app-sign-in-form form')).toHaveCount(1);
  await page.getByLabel('Email').fill('person@example.com');
  await page.getByLabel('Password', { exact: true }).fill('made up words');
  await page.getByLabel('Password', { exact: true }).press('Enter');
  await bell(page).click();
  await expect(said(page)).toContainText('On.');
});

test('what went wrong is said beside the button, and nothing pretends to be on', async ({
  page,
}) => {
  const server = await fake(page);
  await page.goto('/warnings/1');
  const cases: [Answer | 'lost', RegExp][] = [
    ['lost', /server is not answering|not answering/i],
    [refusal(429, 'TOO_MANY', { 'Retry-After': '1800' }), /30/],
    [refusal(404, 'NO_REPORT'), /ended|deleted/i],
  ];
  for (const [answer, text] of cases) {
    server.next = [answer];
    await bell(page).click();
    await expect(card(page).locator('app-trouble')).toContainText(text);
    await expect(bell(page)).toHaveAttribute('aria-pressed', 'false');
    await expect(said(page)).toBeEmpty();
  }
  await bell(page).click();
  await expect(bell(page)).toHaveAttribute('aria-pressed', 'true');
  await expect(card(page).locator('app-trouble')).toBeEmpty();
});

test('a warning that is over shows it only when it is still on; a blocked person may use it', async ({
  page,
}) => {
  const server = await fake(page, { state: 'CLEARED' });
  server.blocked = true;
  await page.goto('/warnings/1');
  await expect(page.locator('.vote')).toBeVisible();
  await expect(card(page)).toHaveCount(0);
  server.follows = [1];
  await page.reload();
  await bell(page).click();
  await expect(card(page)).toHaveCount(0);
  await page.goto('/warnings/2');
  await expect(page.locator('app-blocked-note')).toBeVisible();
  await bell(page).click();
  await expect(bell(page)).toHaveAttribute('aria-pressed', 'true');
});

test('when the marks cannot be read, there is a way to try again and the rest works', async ({
  page,
}) => {
  const server = await fake(page);
  server.broken = true;
  await page.goto('/warnings/1');
  await expect(bell(page)).toHaveCount(0);
  await expect(page.locator('.votes button').first()).toBeVisible();
  server.broken = false;
  await card(page).getByRole('button', { name: 'Try again' }).click();
  await expect(bell(page)).toBeVisible();
});

/** The real server, its real timer and the test inbox. In the dry zone, somewhere else each time. */
test('a real person presses it, three confirm, and one email comes', async ({
  context,
  page,
  person,
  browser,
}) => {
  test.setTimeout(150_000);
  const spot = { latitude: 8.35 + Math.random() / 10, longitude: 80.6 + Math.random() / 10 };
  const poster = await person(await browser.newContext(), 'poster');
  const made = await poster.send('POST', '/me/reports', { type: 'TREE', ...spot, different: [] });
  const { id } = (await made.json()) as { id: number };
  await person(context, 'notified');
  const { email } = (await (await context.request.get('/api/v1/session')).json()) as {
    email: string;
  };
  await page.goto(`/warnings/${id}`);
  await bell(page).click();
  await expect(said(page)).toContainText('On.');
  for (const name of ['one', 'two', 'three']) {
    const voter = await person(await browser.newContext(), name);
    const answer = await voter.send('PUT', `/me/votes/${id}`, { vote: 'SEEN' });
    expect(answer.status()).toBe(200);
  }
  const mails = async () => {
    const found = await context.request.get(`${INBOX}/api/v1/search?query=to:${email}`);
    return ((await found.json()) as { messages: { ID: string; Subject: string }[] }).messages;
  };
  // The first is the code for signing up.
  await expect.poll(async () => (await mails()).length, { timeout: 90_000 }).toBe(2);
  const [mail] = await mails();
  expect(mail?.Subject).toMatch(/^Fallen tree or power line in .+: confirmed$/);
  const text = (await (
    await context.request.get(`${INBOX}/api/v1/message/${mail?.ID}`)
  ).json()) as {
    Text: string;
  };
  const link = /https?:\S+/.exec(text.Text)?.[0] ?? '';
  expect(new URL(link).pathname).toBe(`/warnings/${id}`);
  await page.goto(new URL(link).pathname);
  await expect(page.locator('.one-state .state')).toContainText('Confirmed');
});
