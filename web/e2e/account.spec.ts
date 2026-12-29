import AxeBuilder from '@axe-core/playwright';
import type { Page, Route } from '@playwright/test';
import { LANGUAGES, THEMES, WCAG, WIDTHS, choose, expect, test, troubles, wide } from './base';

type Answer = Parameters<Route['fulfill']>[0];
const refusal = (status: number, reason: string, headers = {}): Answer => ({
  status,
  json: { reason, detail: 'English text of the server' },
  headers,
});

/** The accounts of a server in memory, in the shape of the real one, for the cases the real one cannot give on demand. */
async function fake(page: Page, email?: string) {
  const state = {
    email,
    /** The next writes get this answer. */
    answer: undefined as Answer | undefined,
    sent: [] as { method: string; path: string; body: Record<string, unknown> }[],
    delay: 0,
  };
  await page.route(
    '**/api/v1/{session,account,account/**,password,password/**,me/**}',
    async (route) => {
      const request = route.request();
      const method = request.method();
      const path = new URL(request.url()).pathname.replace('/api/v1', '');
      if (method !== 'GET') {
        state.sent.push({ method, path, body: (request.postDataJSON() ?? {}) as never });
        if (state.delay) await new Promise((done) => setTimeout(done, state.delay));
        if (state.answer) return route.fulfill(state.answer);
      }
      if (path === '/session') return route.fulfill({ json: { email: state.email, admin: false } });
      return route.fulfill({ status: path.endsWith('code') ? 202 : 204 });
    },
  );
  return state;
}

for (const language of LANGUAGES) {
  for (const theme of THEMES) {
    test(`every state of the account pages is accessible and fits, ${language} ${theme}`, async ({
      page,
    }) => {
      test.slow();
      const problems = troubles(page);
      const state = await fake(page, 'a.very.long.name.of.a.person@a-long-name.example.com');
      await choose(page, language, theme);
      const check = async (what: string) => {
        const result = await new AxeBuilder({ page }).withTags(WCAG).analyze();
        expect(result.violations.map((v) => `${what} ${v.id}: ${v.nodes[0]?.html}`)).toEqual([]);
        for (const width of theme === 'light' ? WIDTHS : [390]) {
          await page.setViewportSize({ width, height: 900 });
          expect(await wide(page), `${what} at ${width}`).toEqual([]);
        }
        await page.setViewportSize({ width: 1280, height: 900 });
      };
      await page.goto('/account');
      await expect(page.locator('.me')).toBeVisible();
      await check('account');
      await page.locator('button.link').click();
      await page.locator('.form .button').first().click();
      await expect(page.locator('.problem')).toBeVisible();
      await check('delete it?');
      state.email = undefined;
      await page.goto('/sign-up');
      await page.locator('#email').fill('a.very.long.name.of.a.person@a-long-name.example.com');
      await page.locator('.form .button').first().click();
      await page.locator('#code').fill('12');
      await page.locator('.form > .button').click();
      await expect(page.locator('.problem')).toHaveCount(2);
      await check('code');
      expect(problems).toEqual([]);
    });
  }
}

test('asking for a code waits, says when mail is down or the limit is reached, and never says who has an account', async ({
  page,
}) => {
  const state = await fake(page);
  state.delay = 200;
  for (const path of ['/sign-up', '/new-password']) {
    await page.goto(path);
    await page.getByLabel('Email').fill('  Someone@Example.com ');
    for (const [answer, text] of [
      [refusal(503, 'MAIL_DOWN'), 'The email service is not answering.'],
      [refusal(429, 'TOO_MANY', { 'Retry-After': '3000' }), 'Too many tries. Minutes to wait: 50'],
    ] as const) {
      state.answer = answer;
      await page.getByRole('button', { name: 'Send the code' }).click();
      await expect(page.getByRole('button', { name: 'Please wait' })).toBeVisible();
      await expect(page.getByText(text)).toBeVisible();
    }
    state.answer = undefined;
    await page.getByRole('button', { name: 'Send the code' }).click();
    await expect(page.getByLabel('Code from the email')).toBeFocused();
    // Leaving nothing of the address in the browser's history or storage.
    expect(page.url()).not.toContain('xample.com');
    expect(await page.evaluate(() => JSON.stringify([localStorage, sessionStorage]))).not.toContain(
      'xample',
    );
    await page.getByLabel('Code from the email').fill('123 456');
    await page
      .getByLabel(path === '/sign-up' ? 'Password' : 'New password', { exact: true })
      .fill('short');
    const finish = page.locator('.form > .button');
    state.sent = [];
    await finish.click();
    await expect(page.getByText('Use 10 characters or more')).toBeVisible();
    expect(state.sent).toEqual([]);
    await page.locator('#word').fill('long enough for this');
    state.answer = refusal(400, 'WRONG_CODE');
    await finish.click();
    await expect(page.getByText('The code is wrong or too old.')).toBeVisible();
    expect(state.sent[0]?.body['code']).toBe('123456');
    await expect(page.locator('#word')).toHaveValue('long enough for this');
    state.answer = undefined;
    await page.getByRole('button', { name: 'Send a new code' }).click();
    await expect(page.getByText('A new code was asked for.')).toBeVisible();
  }
});
