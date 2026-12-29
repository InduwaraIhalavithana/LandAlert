import type { Page } from '@playwright/test';
import { LANGUAGES, expect, test, troubles } from './base';
import { fakeReports, report } from './reports';

const PAGES = [
  { path: '/', shows: '.photo.on', count: 4 },
  { path: '/warnings', shows: 'app-warning-list', count: 4 },
  // Two small parts more: the comments, which Help shares, and moving the keyboard, which the admin's page shares.
  { path: '/warnings/1', shows: '.one', count: 6 },
];

for (const { path, shows, count } of PAGES) {
  for (const language of LANGUAGES) {
    test(`${path} in ${language} asks for its files at once, and for each only once`, async ({
      page,
    }) => {
      const found = troubles(page);
      const asked: string[] = [];
      page.on('request', (r) => asked.push(new URL(r.url()).pathname));
      const broken: string[] = [];
      page.on('response', (r) => {
        if (r.status() >= 400) broken.push(r.url());
      });
      await page.addInitScript((l) => localStorage.setItem('lang', l), language);
      // The real server answers the early question for the list; its warnings do not matter here.
      const list = await fakeReports(page, [report(1)]);
      // Nothing of the main script runs yet, so whatever is asked for now was asked for early.
      let go = () => {};
      const held = new Promise<void>((done) => (go = done));
      await page.route(/\/main-[^/]+\.js$/, async (route) => {
        await held;
        await route.continue();
      });
      await page.goto(path, { waitUntil: 'commit' });
      const early = page.locator('head > link[rel=modulepreload], head > link[rel=preload]');
      await expect(early.first()).toBeAttached();
      await expect
        .poll(() => asked.filter((a) => /^\/(chunk-|media\/|api\/)/.test(a)).length)
        .toBe(await early.count());
      const files = await early.evaluateAll((links) =>
        links.map((l) => new URL((l as HTMLLinkElement).href).pathname),
      );
      // The language, the page, what the pages share, and the photo or the list.
      expect(files).toHaveLength(count);
      go();
      await expect(page.locator(shows).first()).toBeVisible();
      await page.waitForLoadState('networkidle');
      for (const file of files) expect(asked.filter((a) => a === file)).toEqual([file]);
      expect(list.asked).toBe(path === '/' ? 0 : 1);
      expect(broken).toEqual([]);
      expect(found).toEqual([]);
    });
  }
}

/** Adds up every jump the reader did not cause. */
async function jumps(page: Page): Promise<number> {
  return page.evaluate(
    () =>
      new Promise<number>((done) => {
        let sum = 0;
        new PerformanceObserver((list) => {
          for (const e of list.getEntries() as (PerformanceEntry & {
            value: number;
            hadRecentInput: boolean;
          })[])
            if (!e.hadRecentInput) sum += e.value;
        }).observe({ type: 'layout-shift', buffered: true });
        setTimeout(() => done(sum), 300);
      }),
  );
}

/** The answers come one after the other, as on a slow phone, so each one could push away what is already there. */
for (const [width, height] of [
  [360, 740],
  [412, 823],
  [768, 1024],
  [1280, 800],
  [1920, 1080],
]) {
  for (const area of [undefined, 'LK-1109']) {
    test(`nothing jumps at ${width} px while the answers come in, ${area ? 'one area' : 'the whole country'}`, async ({
      page,
    }) => {
      await page.setViewportSize({ width, height });
      if (area) await page.addInitScript((a) => localStorage.setItem('area', a), area);
      await fakeReports(
        page,
        Array.from({ length: 12 }, (_, i) => report(i + 1, { state: 'CONFIRMED', sample: true })),
      );
      const slow = async (address: string, wait: number) =>
        page.route(address, async (route) => {
          await new Promise((done) => setTimeout(done, wait));
          await route.fallback();
        });
      await slow('**/api/v1/divisions', 500);
      await slow('**/api/v1/reports', 900);
      await slow('**/map.json', 600);
      await page.goto('/warnings');
      await expect(page.locator('.map .area').first()).toBeAttached();
      await expect(page.locator('app-warning-list')).toBeVisible();
      expect(await jumps(page)).toBeLessThan(0.05);
      await page.goto('/warnings/1');
      await expect(page.locator('.one-area')).not.toBeEmpty();
      expect(await jumps(page)).toBeLessThan(0.05);
    });
  }
}
