import AxeBuilder from '@axe-core/playwright';
import type { Page } from '@playwright/test';
import { LANGUAGES, THEMES, WCAG, WIDTHS, choose, expect, test, troubles, wide } from './base';

const FORMS = ['/admin', '/account', '/sign-up', '/new-password'];
const PAGES = ['/', '/warnings', '/help', '/privacy', ...FORMS, '/no-such-page'];

async function open(page: Page, path: string, language = 'en', theme = 'light') {
  await choose(page, language, theme);
  await page.goto(path);
  await expect(page.locator('h1')).toBeVisible();
  if (FORMS.includes(path)) await expect(page.locator('.form')).toBeVisible();
  if (path === '/warnings') await expect(page.locator('.warnings-page .search')).toBeVisible();
}

for (const language of LANGUAGES) {
  for (const theme of THEMES) {
    test(`every page is accessible, ${language} ${theme}`, async ({ page }) => {
      test.slow();
      // The missing page itself is served with 200, so any error here is ours.
      const problems = troubles(page);
      for (const path of PAGES) {
        await open(page, path, language, theme);
        await expect(page.locator('html')).toHaveAttribute('lang', language);
        await expect(page.locator('html')).toHaveAttribute('data-theme', theme);
        await expect(page.locator('a[href="tel:117"]').first()).toBeVisible();
        await expect(page.locator('footer a[href="/help"]')).toBeVisible();
        const result = await new AxeBuilder({ page }).withTags(WCAG).analyze();
        expect(result.violations.map((v) => `${path} ${v.id}: ${v.nodes[0]?.html}`)).toEqual([]);
      }
      expect(problems).toEqual([]);
    });
  }

  test(`nothing is wider than the screen, ${language}`, async ({ page }) => {
    test.slow();
    for (const path of PAGES) {
      await open(page, path, language);
      for (const width of WIDTHS) {
        await page.setViewportSize({ width, height: 900 });
        expect(await wide(page), `${path} at ${width}`).toEqual([]);
      }
    }
  });
}

test('the home page leads to posting and shows the areas from the database', async ({ page }) => {
  await open(page, '/');
  await expect(page.locator('.now').getByRole('link', { name: 'Post a warning' })).toHaveAttribute(
    'href',
    '/warnings/new',
  );
  await expect(page.getByText('Areas loaded: 340')).toBeVisible();
});

for (const [language, title] of [
  ['en', 'LandAlert | Disaster warnings from your community'],
  ['si', 'ලෑන්ඩ් ඇලර්ට් | ඔබේ ප්‍රජාවෙන් ආපදා අනතුරු ඇඟවීම්'],
  ['ta', 'லேண்ட் அலர்ட் | உங்கள் சமூகத்திடமிருந்து அனர்த்த எச்சரிக்கைகள்'],
]) {
  test(`the browser tab says what the site is, ${language}`, async ({ page }) => {
    await open(page, '/', language);
    await expect(page).toHaveTitle(title);
  });
}

test('an area can be chosen from the search and from the map', async ({ page }) => {
  await open(page, '/');
  await expect(page.locator('.chart .area')).toHaveCount(340);
  await expect(page.locator('.names')).toHaveCount(0);
  await page.getByLabel('Search for an area').fill('Kaduwela');
  await expect(page.locator('.chart .area.lit')).toHaveCount(1);
  await page.getByRole('button', { name: 'Kaduwela' }).click();
  // The map is further down, so the choice must bring it into view.
  await expect(page.locator('.chosen')).toBeInViewport({ ratio: 1 });
  await expect(page.locator('.names')).toContainText('Kaduwela');
  await expect(page.locator('.names')).toContainText('කඩුවෙල');
  await expect(page.locator('.chart .area.picked')).toHaveCount(1);
  // The reader's own language comes first.
  await page.getByRole('button', { name: 'සිංහල' }).click();
  await expect(page.locator('.names span').first()).toHaveText('කඩුවෙල');
  await page.getByRole('button', { name: 'English' }).click();
  // The middle of a wide area, so the click lands inside it.
  await page.locator('.chart .area[data-code="LK-7112"]').click();
  await expect(page.locator('.names')).not.toContainText('Kaduwela');
  await expect(page.getByRole('link', { name: 'See the warnings here' })).toBeVisible();
});

const PHOTOS = {
  light: ['ella', 'ella-rock', 'knuckles', 'mirissa'],
  dark: ['clouds', 'dawn', 'galle', 'storm'],
};

for (const theme of THEMES) {
  for (const [width, end] of [
    [1280, ''],
    [390, '-phone'],
  ] as const) {
    test(`with reduced motion only one ${theme} photo is loaded at ${width}`, async ({
      browser,
    }) => {
      const seen = await Promise.all(
        [0, 0.3, 0.6, 0.9].map(async (random) => {
          const page = await browser.newPage({ viewport: { width, height: 844 } });
          await page.addInitScript((r) => (Math.random = () => r), random);
          const photos: string[] = [];
          page.on('response', (r) => {
            // A missing file would be answered with the start page, so the type matters.
            if (r.url().endsWith('.webp') && r.headers()['content-type'] === 'image/webp')
              photos.push(/([a-z-]+)-[A-Z0-9]{8}/.exec(r.url())?.[1] ?? r.url());
          });
          await open(page, '/', 'en', theme);
          await page.waitForLoadState('networkidle');
          await expect(page.locator('.photo-button')).toHaveCount(0);
          await page.close();
          return photos;
        }),
      );
      // Four visits, one photo each, together all the photos of the theme.
      expect(seen.map((s) => s.length)).toEqual([1, 1, 1, 1]);
      expect(seen.flat().sort()).toEqual(PHOTOS[theme].map((p) => p + end));
    });
  }
}

for (const width of [1280, 390]) {
  test(`the photos change by themselves, and the button stops them, at ${width}`, async ({
    browser,
  }) => {
    const context = await browser.newContext({
      viewport: { width, height: 844 },
      reducedMotion: 'no-preference',
    });
    const page = await context.newPage();
    await page.clock.install();
    await open(page, '/');
    const now = () => page.locator('.photo.on').getAttribute('src');
    const next = async () => {
      // Only a loaded photo is shown, so wait for both.
      await expect
        .poll(() =>
          page.locator('.photo').evaluateAll((all) => {
            const images = all as HTMLImageElement[];
            return images.length === 2 && images.every((i) => i.naturalWidth > 0);
          }),
        )
        .toBe(true);
      await page.clock.runFor(10_000);
    };
    for (let i = 0; i < 5; i++) {
      const before = await now();
      await next();
      await expect.poll(now).not.toBe(before);
      await expect(page.locator('.photo.on')).toHaveCSS('opacity', '1');
    }
    await page.getByRole('button', { name: 'Stop changing photos' }).click();
    const stopped = await now();
    await page.clock.runFor(60_000);
    expect(await now()).toBe(stopped);
    await page.getByRole('button', { name: 'Change photos again' }).click();
    await expect(page.getByRole('button', { name: 'Stop changing photos' })).toBeVisible();
    // A new photo is picked now and may still be loading at the first turn, so keep the clock going until it is shown.
    await expect
      .poll(async () => {
        await page.clock.runFor(10_000);
        return now();
      })
      .not.toBe(stopped);
    const result = await new AxeBuilder({ page }).include('.hero').analyze();
    expect(result.violations.map((v) => v.id)).toEqual([]);
    await context.close();
  });
}

test('the quick links on a phone go to their part of the page', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await open(page, '/');
  for (const id of ['map', 'types', 'how']) {
    await page.locator(`.quick a[href="/#${id}"]`).click();
    const top = () => page.locator(`#${id}`).evaluate((e) => e.getBoundingClientRect().top);
    await expect.poll(top).toBeLessThan(50);
    await page.evaluate(() => window.scrollTo(0, 0));
    expect(await top()).toBeGreaterThan(400);
  }
});

test('changing language keeps the typed text, scroll position and theme, and is remembered', async ({
  page,
}) => {
  await open(page, '/warnings', 'en', 'dark');
  await page.getByLabel('Search for an area').fill('ka');
  await page.evaluate(() => window.scrollTo(0, 200));
  // Pressed from script: a real click would scroll up to the button first.
  await page.getByRole('button', { name: 'සිංහල' }).evaluate((b: HTMLElement) => b.click());
  await expect(page.locator('h1')).toHaveText('අනතුරු ඇඟවීම්');
  await expect(page.locator('#area')).toHaveValue('ka');
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
  // The browser moves a few pixels itself, because the Sinhala header has another height.
  expect(Math.abs((await page.evaluate(() => window.scrollY)) - 200)).toBeLessThan(30);
  await page.reload();
  await expect(page.locator('h1')).toHaveText('අනතුරු ඇඟවීම්');
  await expect(page).toHaveTitle('අනතුරු ඇඟවීම් | ලෑන්ඩ් ඇලර්ට්');
});

for (const path of ['/', '/warnings']) {
  test(`${path} says so when the server is down, and can try again`, async ({ page }) => {
    let down = true;
    await page.route('**/api/v1/divisions', (route) =>
      down ? route.fulfill({ status: 503 }) : route.continue(),
    );
    await page.goto(path);
    await expect(page.getByText('The server is not answering')).toBeVisible();
    down = false;
    await page.getByRole('button', { name: 'Try again' }).click();
    await page.getByLabel('Search for an area').fill('Kaduwela');
    await expect(page.getByRole('button', { name: 'Kaduwela' })).toBeVisible();
  });
}

// ---- the admin page ----

const ADMIN = 'admin@landalert.example';
const ACTIONS = [
  'SIGNED_OUT',
  'PASSWORD_SET',
  'UNBLOCKED',
  'SIGNED_IN',
  'HIDDEN',
  'BLOCKED',
  // Only in old lines.
  'HIDDEN_FAKE',
  'HIDDEN_MISTAKE',
  'FAKE_CORRECTED',
];

/** Fake answers in the shape of the real ones: 120 lines, newest first, 50 to a page. */
async function fakeAdmin(page: Page, email: string | undefined = ADMIN) {
  const state = { email: email as string | undefined, requests: [] as string[] };
  await page.route('**/api/v1/session', async (route) => {
    const method = route.request().method();
    state.requests.push(method);
    if (method === 'DELETE') {
      state.email = undefined;
      return route.fulfill({ status: 204 });
    }
    if (method === 'POST') state.email = ADMIN;
    return route.fulfill({ json: { email: state.email, admin: state.email === ADMIN } });
  });
  await page.route('**/api/v1/admin/log*', (route) => {
    const before = Number(new URL(route.request().url()).searchParams.get('before') ?? 121);
    const ids = Array.from({ length: Math.min(50, before - 1) }, (_, i) => before - 1 - i);
    return route.fulfill({
      json: {
        entries: ids.map((id) => {
          const action = id === 1 ? 'ACCOUNT_MADE' : (ACTIONS[id % ACTIONS.length] ?? '');
          const doneAt = new Date(Date.UTC(2026, 11, 24, 20, 0) - (120 - id) * 3_600_000);
          const about = /HIDDEN|BLOCKED|FAKE/.test(action) ? id : null;
          return { id, who: ADMIN, action, about, doneAt: doneAt.toISOString() };
        }),
        more: before - 1 > 50,
      },
    });
  });
  return state;
}

for (const language of LANGUAGES) {
  test(`the admin log is accessible and fits every screen, ${language}`, async ({ page }) => {
    await fakeAdmin(page);
    for (const theme of THEMES) {
      await page.goto('/admin?view=log');
      await page.evaluate(
        ([l, t]) => {
          localStorage.setItem('lang', l);
          localStorage.setItem('theme', t);
        },
        [language, theme],
      );
      await page.reload();
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);
      await expect(page.locator('.adm-log li')).toHaveCount(50);
      const result = await new AxeBuilder({ page }).withTags(WCAG).analyze();
      expect(result.violations.map((v) => `${v.id}: ${v.nodes[0]?.html}`)).toEqual([]);
    }
    for (const width of WIDTHS) {
      await page.setViewportSize({ width, height: 900 });
      expect(await wide(page), `at ${width}`).toEqual([]);
    }
  });
}

test('the admin log shows who, what and when, in Sri Lanka time, page by page', async ({
  browser,
}) => {
  const page = await browser.newPage({ timezoneId: 'America/New_York' });
  await fakeAdmin(page);
  await page.goto('/admin?view=log');
  const first = page.locator('.adm-log li').first();
  await expect(first).toContainText('Signed in');
  await expect(first).toContainText(ADMIN);
  await expect(page.locator('.adm-log li').nth(1)).toContainText('Unblocked: account 119');
  // 20:00 in London is 01:30 the next day in Colombo.
  await expect(first.locator('time')).toHaveText(/Dec 25, 2026, 1:30\sAM/);
  const older = page.getByRole('button', { name: 'Show older ones' });
  await older.click();
  await expect(page.locator('.adm-log li')).toHaveCount(100);
  await older.click();
  await expect(page.locator('.adm-log li')).toHaveCount(120);
  await expect(older).toHaveCount(0);
  await expect(page.locator('.adm-log li').last()).toContainText('Admin account made');
  await page.getByRole('button', { name: 'සිංහල' }).click();
  await expect(first).toContainText('පිවිසීම');
  await expect(first.locator('time')).toHaveText('2026-12-25 01:30');
  await expect(page.locator('.adm-log li')).toHaveCount(120);
  await page.close();
});

test('someone who is not the admin sees no log and can sign out', async ({ page }) => {
  const state = await fakeAdmin(page, 'person@example.com');
  await page.goto('/admin');
  await expect(page.getByText('This page is only for the admin')).toBeVisible();
  await expect(page.locator('.adm-log')).toHaveCount(0);
  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(page.locator('.form')).toBeVisible();
  expect(state.requests).toEqual(['GET', 'DELETE']);
});

test('a refused sign-in says why, keeps the email and can be tried again', async ({ page }) => {
  await page.goto('/admin');
  await expect(page.locator('.form')).toBeVisible();
  const email = page.getByLabel('Email');
  const password = page.getByLabel('Password', { exact: true });
  const send = page.getByRole('main').getByRole('button', { name: 'Sign in' });
  let answer: Parameters<import('@playwright/test').Route['fulfill']>[0] = {};
  let sent = 0;
  await page.route('**/api/v1/session', async (route) => {
    sent++;
    await new Promise((done) => setTimeout(done, 300));
    await route.fulfill(answer);
  });
  for (const [status, reason, headers, text] of [
    [401, 'WRONG_PASSWORD', {}, 'The email or password is wrong.'],
    [429, 'TOO_MANY', { 'Retry-After': '840' }, 'Too many tries. Minutes to wait: 14'],
    [403, 'NOT_KNOWN', {}, 'That did not work. Try again.'],
    [503, '', {}, 'The server is not answering'],
  ] as const) {
    answer = { status, headers, json: { reason } };
    sent = 0;
    await email.fill('someone@example.com');
    await password.fill('made up for this test');
    // Pressed twice from script, faster than a person can.
    await send.evaluate((b: HTMLElement) => {
      b.click();
      b.click();
    });
    await expect(page.getByRole('button', { name: 'Please wait' })).toBeVisible();
    await expect(page.getByRole('main').getByRole('alert')).toHaveText(text);
    await expect(email).toHaveValue('someone@example.com');
    await expect(password).toHaveValue('');
    expect(sent, 'a double click must send one request').toBe(1);
  }
});

test('the admin page says so when the server is down, and can try again', async ({ page }) => {
  let down = true;
  await page.route('**/api/v1/session', (route) =>
    down ? route.fulfill({ status: 503 }) : route.continue(),
  );
  await page.goto('/admin');
  await expect(page.getByText('The server is not answering')).toBeVisible();
  down = false;
  await page.getByRole('button', { name: 'Try again' }).click();
  await expect(page.locator('.form')).toBeVisible();
});

test('the admin log says when it is loading and when it failed, and can try again', async ({
  page,
}) => {
  await fakeAdmin(page);
  let answer: () => void = () => undefined;
  let status = 503;
  await page.route('**/api/v1/admin/log*', async (route) => {
    await new Promise<void>((done) => (answer = done));
    if (status === 503) await route.fulfill({ status });
    else await route.fallback();
  });
  await page.goto('/admin?view=log');
  const waiting = page.getByRole('status').getByText('Checking the server');
  await expect(waiting).toBeVisible();
  answer();
  await expect(page.getByRole('main').getByRole('alert')).toHaveText('The server is not answering');
  await expect(waiting).toHaveCount(0);
  status = 200;
  await page.getByRole('button', { name: 'Try again' }).click();
  await expect(waiting).toBeVisible();
  answer();
  await expect(page.locator('.adm-log li')).toHaveCount(50);
  await expect(waiting).toHaveCount(0);
});

test('when the session has ended, the admin page asks for the password again', async ({ page }) => {
  await fakeAdmin(page);
  await page.goto('/admin?view=log');
  await expect(page.locator('.adm-log li')).toHaveCount(50);
  await page.route('**/api/v1/admin/log*', (route) => route.fulfill({ status: 401 }));
  await page.getByRole('button', { name: 'Show older ones' }).click();
  await expect(page.locator('.form')).toBeVisible();
  await expect(page.locator('.adm-log')).toHaveCount(0);
});

test('only the chosen language is loaded', async ({ page }) => {
  // A sentence that is nowhere else than in the texts of its language.
  const texts = { en: 'Reading the site never', si: 'දෙවන කුකියක්', ta: 'இரண்டாவது குக்கீ' };
  const loaded: string[] = [];
  page.on('response', async (r) => {
    if (!r.url().endsWith('.js')) return;
    const script = await r.text().catch(() => '');
    for (const [language, text] of Object.entries(texts))
      if (script.includes(text)) loaded.push(language);
  });
  await open(page, '/help', 'si');
  await page.waitForLoadState('networkidle');
  expect(loaded).toEqual(['si']);
  await page.getByRole('button', { name: 'தமிழ்' }).click();
  await expect(page.locator('h1')).toHaveText('உதவி');
  await expect.poll(() => loaded).toEqual(['si', 'ta']);
});

test('an English page loads two tiny fonts for the language buttons, not the whole fonts', async ({
  page,
}) => {
  const fonts: string[] = [];
  page.on('response', (r) => {
    if (r.url().endsWith('.woff2')) fonts.push(/media\/(.+)-[A-Z0-9]{8}/.exec(r.url())?.[1] ?? '');
  });
  await open(page, '/help');
  await page.waitForLoadState('networkidle');
  expect(fonts.sort()).toEqual(['name-sinhala', 'name-tamil', 'noto-sans-latin-wght-normal']);
});

test('the footer does not jump while the page is loading', async ({ page }) => {
  await page.setViewportSize({ width: 412, height: 823 });
  await page.addInitScript(() => {
    const w = window as unknown as { moved: number };
    w.moved = 0;
    new PerformanceObserver((list) => {
      for (const e of list.getEntries()) w.moved += (e as unknown as { value: number }).value;
    }).observe({ type: 'layout-shift', buffered: true });
  });
  // The page's own file comes late, as on a slow phone.
  let late = false;
  await page.route('**/chunk-*.js', async (route) => {
    const answer = await route.fetch();
    if ((await answer.text()).includes('app-help')) {
      late = true;
      await new Promise((done) => setTimeout(done, 700));
    }
    await route.fulfill({ response: answer });
  });
  await open(page, '/help');
  await expect(page.locator('.foot')).toBeVisible();
  await page.waitForTimeout(300);
  expect(late).toBe(true);
  expect(await page.evaluate(() => (window as unknown as { moved: number }).moved)).toBeLessThan(
    0.05,
  );
});

test('a language that does not arrive is said, and the old one stays', async ({ page }) => {
  await open(page, '/help');
  await page.waitForLoadState('networkidle');
  await page.route('**/*.js', (route) => route.abort());
  await page.getByRole('button', { name: 'සිංහල' }).click();
  await expect(page.getByText('Check your internet connection, then try again.')).toBeVisible();
  await expect(page.locator('html')).toHaveAttribute('lang', 'en');
  expect(await page.evaluate(() => localStorage.getItem('lang'))).toBe('en');
});

test('without any texts the page still says to call 117', async ({ page }) => {
  await page.goto('/theme.js');
  await page.route('**/chunk-*.js', (route) => route.abort());
  await page.goto('/');
  await expect(page.getByRole('alert')).toContainText('In danger, call 117.');
});

for (const language of LANGUAGES)
  test(`Home has no empty strip above its heading on a wide screen, ${language}`, async ({
    page,
  }) => {
    await choose(page, language, 'light');
    for (const width of [1024, 1280, 1920]) {
      await page.setViewportSize({ width, height: 900 });
      await page.goto('/');
      await expect(page.locator('.choices button').first()).toBeVisible();
      await page.evaluate(() => document.fonts.ready);
      const [above = 0, below = 0] = await page.evaluate(() => {
        const at = (q: string) =>
          document.querySelector(q)?.getBoundingClientRect() ?? new DOMRect();
        const hero = at('.hero');
        return [at('.hero h1').top - hero.top, hero.bottom - at('.now').bottom];
      });
      expect(above, `at ${width}`).toBeGreaterThan(0);
      expect(Math.abs(above - below), `at ${width}`).toBeLessThan(4);
    }
  });

test('Sinhala and Tamil use our own fonts', async ({ page }) => {
  for (const [language, font] of [
    ['si', 'Noto Sans Sinhala Variable'],
    ['ta', 'Noto Sans Tamil Variable'],
  ]) {
    await page.goto('/help');
    await page.getByRole('button', { name: language === 'si' ? 'සිංහල' : 'தமிழ்' }).click();
    await expect
      .poll(() =>
        page.evaluate(
          (f) => [...document.fonts].some((x) => x.family.includes(f) && x.status === 'loaded'),
          font,
        ),
      )
      .toBe(true);
  }
});

test('the whole site works with the keyboard', async ({ page }) => {
  await open(page, '/');
  await page.keyboard.press('Tab');
  await expect(page.locator('.skip')).toBeFocused();
  await page.keyboard.press('Enter');
  await expect(page.locator('main')).toBeFocused();
});

test('every answer carries the security headers', async ({ request }) => {
  for (const path of [
    '/',
    '/warnings',
    '/admin',
    '/account',
    '/api/v1/divisions',
    '/api/v1/admin/log',
    '/theme.js',
  ]) {
    const headers = (await request.get(path)).headers();
    expect(headers['content-security-policy'], path).toContain("default-src 'none'");
    expect(headers['content-security-policy'], path).not.toContain('unsafe');
    expect(headers['x-content-type-options'], path).toBe('nosniff');
    expect(headers['referrer-policy'], path).toBe('no-referrer');
    expect(headers['server'], path).not.toMatch(/\d/);
  }
  expect((await request.get('/actuator/health')).headers()['content-type']).toContain('text/html'); // not passed on
});

test('the last card of Help and Privacy fills its row', async ({ page }) => {
  for (const [path, list] of [
    ['/help', '.asks'],
    ['/privacy', '.facts'],
  ] as const) {
    await page.goto(path);
    await expect(page.locator(`${list} > *`).first()).toBeVisible();
    for (const width of [390, 768, 1024, 1280, 1920]) {
      await page.setViewportSize({ width, height: 900 });
      const gap = await page.locator(list).evaluate((e) => {
        const right = (x: Element | null) => x?.getBoundingClientRect().right ?? 0;
        return Math.abs(right(e) - right(e.lastElementChild));
      });
      expect(gap, `${path} at ${width}`).toBeLessThan(2);
    }
  }
});
