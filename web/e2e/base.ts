import { type Page, expect, test as plain } from '@playwright/test';

export { expect };
export const LANGUAGES = ['en', 'si', 'ta'] as const;
export const THEMES = ['light', 'dark'] as const;
/** 640 is also a 1280 screen at 200% zoom. */
export const WIDTHS = [320, 360, 390, 640, 768, 1024, 1280, 1536, 1745, 1920];
export const WCAG = ['wcag2a', 'wcag2aa', 'wcag21aa', 'wcag22aa'];

const TILE = `<svg xmlns="http://www.w3.org/2000/svg" width="256" height="256"><rect width="256" height="256" fill="#eee"/><path d="M0 90 256 140M110 0 150 256" stroke="#fff" stroke-width="14"/></svg>`;

/** No test may reach another site: OpenStreetMap forbids robots, so its pictures are made here. `tiles` holds what was asked for. */
export const test = plain.extend<{
  tiles: { url: string; referer?: string }[];
  outside: undefined;
}>({
  tiles: async ({ page }, use) => {
    const tiles: { url: string; referer?: string }[] = [];
    await page.route('https://tile.openstreetmap.org/**', async (route) => {
      tiles.push({
        url: route.request().url(),
        referer: (await route.request().allHeaders())['referer'],
      });
      await route.fulfill({ contentType: 'image/svg+xml', body: TILE });
    });
    await use(tiles);
  },
  outside: [
    async ({ page, baseURL }, use) => {
      const site = new URL(baseURL ?? '').host;
      const outside: string[] = [];
      await page.route(
        (url) => url.protocol.startsWith('http') && url.host !== site,
        (route) => {
          outside.push(route.request().url());
          return route.abort();
        },
      );
      await use(undefined);
      // An antivirus can add its own code to local pages.
      const ours = outside.filter((u) => !u.includes('kaspersky'));
      if (ours.length) throw new Error(`The page asked another site: ${ours.join(', ')}`);
    },
    { auto: true },
  ],
});

/** Collects the errors and warnings of the browser's console. `allowed` is for the ones a test causes itself. */
export function troubles(page: Page) {
  const found: string[] = [];
  page.on('console', (m) => {
    const said = `${m.text()} (${m.location().url})`;
    // An antivirus can add its own code to local pages. CI has none, so there nothing is skipped.
    // "Failed to load resource" names the address only in its location.
    if (['error', 'warning'].includes(m.type()) && !said.includes('kaspersky-labs.com'))
      found.push(said);
  });
  page.on('pageerror', (e) => found.push(e.message));
  return found;
}

/** The language and theme are remembered from the first page on. */
export async function choose(page: Page, language: string, theme: string) {
  await page.addInitScript(
    ([l, t]) => {
      if (localStorage.getItem('lang')) return;
      localStorage.setItem('lang', l);
      localStorage.setItem('theme', t);
    },
    [language, theme],
  );
}

/** Everything that sticks out of the screen, words cut in the header or on a button, and a menu that slipped below the header's one row. The map's own pieces may stick out of its box. */
export function wide(page: Page) {
  return page.evaluate(() => [
    ...[...document.querySelectorAll('body *:not(.skip):not(.ring):not(.leaflet-container *)')]
      .filter((e) => e.getBoundingClientRect().right > window.innerWidth + 1)
      .map((e) => `wide: ${e.tagName}.${e.className}`),
    ...[...document.querySelectorAll('.top a, .top button, .button, .pick span, .doors a')]
      .filter((e) => e.scrollWidth > e.clientWidth + 1)
      .map((e) => `cut: ${e.textContent.trim()}`),
    ...(window.innerWidth >= 1280 &&
    (document.querySelector('.top-row')?.getBoundingClientRect().height ?? 0) > 90
      ? ['the header needs a second row']
      : []),
    ...(document.documentElement.scrollWidth > window.innerWidth ? ['the page itself'] : []),
  ]);
}
