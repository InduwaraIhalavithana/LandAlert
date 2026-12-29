import { readFileSync } from 'node:fs';
import type { Page } from '@playwright/test';
import { expect } from './base';
import { HOME } from './reports';

const AREA = 'LK-1109';
const TILE = `<svg xmlns="http://www.w3.org/2000/svg" width="256" height="256"><rect width="256" height="256" fill="#eee"/></svg>`;

/** For the pages of a second person. The page of the test itself has `tiles` from base.ts. */
export const fakeTiles = (page: Page) =>
  page.route('https://tile.openstreetmap.org/**', (route) =>
    route.fulfill({ contentType: 'image/svg+xml', body: TILE }),
  );

/**
 * The street map opens with this spot in the middle, as if an area around it was chosen before. Only the middle in map.json is changed,
 * so the way from there to the pin is the real one. Whether the real middles are right is tested in pin.spec.ts.
 */
export async function openAt(page: Page, spot: { latitude: number; longitude: number } = HOME) {
  await page.addInitScript((area) => localStorage.setItem('area', area), AREA);
  // From the file, not fetched: a test may leave the page while it is being asked for.
  const areas = JSON.parse(readFileSync('public/map.json', 'utf8')) as Record<
    string,
    [number, number, string]
  >;
  const x = (spot.longitude - 79.521433) * 169.663993;
  const y = (9.835863 - spot.latitude) * 171.280253;
  const json = { ...areas, [AREA]: [x, y, areas[AREA]?.[2]] };
  await page.route('**/map.json', (route) => route.fulfill({ json }));
}

export const zoomOf = (page: Page) => page.locator('.street-map').getAttribute('data-zoom');

/** One step after the other: a press during the movement of the map would be lost. */
export async function zoomTo(page: Page, wanted: number) {
  await expect.poll(() => zoomOf(page)).toMatch(/^[1-9]/);
  for (let now = Number(await zoomOf(page)); now !== wanted;) {
    const closer = now < wanted;
    await page
      .locator('.street-buttons button')
      .nth(closer ? 0 : 1)
      .click();
    now += closer ? 1 : -1;
    await expect.poll(() => zoomOf(page)).toBe(String(now));
  }
}

/** Opens the map and goes closer, until the pin is exact enough. The type is chosen already. */
export async function setPin(page: Page, zoom = 14) {
  await page.locator('#where ~ button').click();
  await expect.poll(() => zoomOf(page)).toBe('12');
  await zoomTo(page, zoom);
  await expect(page.locator('.found-me')).toHaveClass(/ready/);
}
