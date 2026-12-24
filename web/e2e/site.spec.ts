import AxeBuilder from '@axe-core/playwright';
import { type Page, expect, test } from '@playwright/test';

const PAGES = ['/', '/areas', '/help', '/no-such-page'];
const LANGUAGES = ['en', 'si', 'ta'] as const;
const THEMES = ['light', 'dark'] as const;

async function open(page: Page, path: string, language = 'en', theme = 'light') {
  await page.addInitScript(
    ([l, t]) => {
      if (localStorage.getItem('lang')) return;
      localStorage.setItem('lang', l);
      localStorage.setItem('theme', t);
    },
    [language, theme],
  );
  await page.goto(path);
  await expect(page.locator('h1')).toBeVisible();
  if (path === '/areas') await expect(page.locator('.areas li')).toHaveCount(340);
}

for (const language of LANGUAGES) {
  for (const theme of THEMES) {
    test(`every page is accessible, ${language} ${theme}`, async ({ page }) => {
      const problems: string[] = [];
      page.on('console', (m) => {
        // The missing page itself is served with 200, so any error here is ours.
        // An antivirus can add its own code to local pages. CI has none, so there nothing is skipped.
        if (m.text().includes('kaspersky-labs.com')) return;
        if (m.type() === 'error' || m.type() === 'warning') problems.push(m.text());
      });
      page.on('pageerror', (e) => problems.push(e.message));
      for (const path of PAGES) {
        await open(page, path, language, theme);
        await expect(page.locator('html')).toHaveAttribute('lang', language);
        await expect(page.locator('html')).toHaveAttribute('data-theme', theme);
        await expect(page.locator('a[href="tel:117"]').first()).toBeVisible();
        await expect(page.locator('footer a[href="/help"]')).toBeVisible();
        const result = await new AxeBuilder({ page })
          .withTags(['wcag2a', 'wcag2aa', 'wcag21aa', 'wcag22aa'])
          .analyze();
        expect(result.violations.map((v) => `${path} ${v.id}: ${v.nodes[0]?.html}`)).toEqual([]);
      }
      expect(problems).toEqual([]);
    });
  }

  test(`nothing is wider than the screen, ${language}`, async ({ page }) => {
    for (const path of PAGES) {
      await open(page, path, language);
      for (const width of [320, 390, 768, 1024, 1280, 1536, 1745, 1920]) {
        await page.setViewportSize({ width, height: 900 });
        const wide = await page.evaluate(() =>
          [...document.querySelectorAll('body *:not(.ring):not(.skip)')]
            .filter((e) => e.getBoundingClientRect().right > window.innerWidth + 1)
            .map((e) => `${e.tagName}.${e.className}`),
        );
        expect(wide, `${path} at ${width}`).toEqual([]);
        expect(
          await page.evaluate(() => document.documentElement.scrollWidth),
          `${path} at ${width}`,
        ).toBeLessThanOrEqual(width);
      }
    }
  });
}

test('the home page says it has no warnings and shows the areas from the database', async ({
  page,
}) => {
  await open(page, '/');
  await expect(page.getByText('No warnings are collected yet')).toBeVisible();
  await expect(page.getByText('Areas loaded: 340')).toBeVisible();
});

test('changing language keeps the typed text, scroll position and theme, and is remembered', async ({
  page,
}) => {
  await open(page, '/areas', 'en', 'dark');
  await page.getByLabel('Search for an area').fill('ka');
  await page.evaluate(() => window.scrollTo(0, 200));
  // Pressed from script: a real click would scroll up to the button first.
  await page.getByRole('button', { name: 'සිංහල' }).evaluate((b: HTMLElement) => b.click());
  await expect(page.locator('h1')).toHaveText('ප්‍රදේශ');
  await expect(page.locator('#search')).toHaveValue('ka');
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark');
  // The browser moves a few pixels itself, because the Sinhala header has another height.
  expect(Math.abs((await page.evaluate(() => window.scrollY)) - 200)).toBeLessThan(30);
  await page.reload();
  await expect(page.locator('h1')).toHaveText('ප්‍රදේශ');
  await expect(page).toHaveTitle('ප්‍රදේශ | ප්‍රදේශ අනතුරු ඇඟවීම්');
});

test('a search finds an area in any language, and an unknown name can be cleared', async ({
  page,
}) => {
  await open(page, '/areas');
  const box = page.getByLabel('Search for an area');
  await box.fill('කොළඹ');
  await expect(page.locator('.areas li')).toHaveText(['Colombo']);
  await box.fill('<b>Atlantis</b>');
  await expect(page.getByText('No area has that name')).toBeVisible();
  await page.getByRole('button', { name: 'Clear the search' }).click();
  await expect(page.locator('.areas li')).toHaveCount(340);
  await expect(box).toBeFocused();
});

for (const path of ['/', '/areas']) {
  test(`${path} says so when the server is down, and can try again`, async ({ page }) => {
    let down = true;
    await page.route('**/api/v1/divisions', (route) =>
      down ? route.fulfill({ status: 503 }) : route.continue(),
    );
    await page.goto(path);
    await expect(page.getByText('The server is not answering')).toBeVisible();
    down = false;
    await page.getByRole('button', { name: 'Try again' }).click();
    await expect(
      page.getByText(path === '/' ? 'Areas loaded: 340' : 'Areas shown: 340'),
    ).toBeVisible();
  });
}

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
  for (const path of ['/', '/areas', '/api/v1/divisions', '/theme.js']) {
    const headers = (await request.get(path)).headers();
    expect(headers['content-security-policy'], path).toContain("default-src 'none'");
    expect(headers['content-security-policy'], path).not.toContain('unsafe');
    expect(headers['x-content-type-options'], path).toBe('nosniff');
    expect(headers['referrer-policy'], path).toBe('no-referrer');
    expect(headers['server'], path).not.toMatch(/\d/);
  }
  expect((await request.get('/actuator/health')).headers()['content-type']).toContain('text/html'); // not passed on
});
