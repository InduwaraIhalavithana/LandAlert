import type { Page } from '@playwright/test';

export const TYPES = [
  'FLOOD',
  'LANDSLIDE',
  'ROAD',
  'ACCIDENT',
  'TREE',
  'BUILDING',
  'POWER',
] as const;
export const STATES = ['NEW', 'CONFIRMED', 'DISPUTED', 'CLEARED'] as const;

const MINUTE = 60_000;
const DEGREE = 111_195;
/** In Kaduwela. */
export const HOME = { latitude: 6.9, longitude: 79.98 };
const iso = (at: number) => new Date(at).toISOString();

export interface Report {
  id: number;
  type: (typeof TYPES)[number];
  state: (typeof STATES)[number];
  latitude: number;
  longitude: number;
  areas: string[];
  confirmations: number;
  postedAt: string;
  lastConfirmedAt: string | null;
  endsAt: string;
  sample: boolean;
}

/** A warning so many metres north of HOME, posted 10 minutes ago, in the shape of the server's. */
export function report(id: number, more: Partial<Report> = {}, metres = 500): Report {
  const confirmed = more.state === 'CONFIRMED';
  return {
    id,
    type: 'FLOOD',
    state: 'NEW',
    latitude: HOME.latitude + metres / DEGREE,
    longitude: HOME.longitude,
    areas: ['LK-1109'],
    confirmations: confirmed ? 4 : 0,
    postedAt: iso(Date.now() - 10.5 * MINUTE),
    lastConfirmedAt: confirmed ? iso(Date.now() - 5 * MINUTE) : null,
    endsAt: iso(Date.now() + 180 * MINUTE),
    sample: false,
    ...more,
  };
}

/** Every type in every state, one after the other a sample and a real one. */
export const everyKind = () =>
  TYPES.flatMap((type, t) =>
    STATES.map((state, s) =>
      report(100 + t * STATES.length + s, { type, state, sample: (t + s) % 2 === 0 }),
    ),
  );

export interface Comment {
  id: number;
  text: string;
  postedAt: string;
  /** Missing: written by who posted the warning. */
  member?: number;
}

/** The list of warnings as the server would give it. Change the state and the next reading gets that. */
export async function fakeReports(page: Page, reports: Report[] = []) {
  const state = {
    reports,
    live: true,
    down: false,
    asOf: undefined as string | undefined,
    asked: 0,
    /** Under every warning, newest first. */
    comments: [] as Comment[],
    myComments: { own: [] as number[], flagged: [] as number[] },
    /** How far the server's clock is from that of the device. */
    ahead: 0,
  };
  await page.route('**/api/v1/reports', (route) => {
    state.asked++;
    if (state.down) return route.fulfill({ status: 503 });
    const now = Date.now() + state.ahead;
    return route.fulfill({
      headers: { Date: new Date(now).toUTCString() },
      json: { asOf: state.asOf ?? iso(now), live: state.live, reports: state.reports },
    });
  });
  await page.route(/\/api\/v1\/reports\/\d+\/comments/, (route) => {
    if (state.down) return route.fulfill({ status: 503 });
    const before = Number(new URL(route.request().url()).searchParams.get('before') ?? Infinity);
    const found = state.comments.filter((c) => c.id < before);
    return route.fulfill({ json: { comments: found.slice(0, 20), more: found.length > 20 } });
  });
  await page.route('**/api/v1/me/reports/*/comments', (route) =>
    route.fulfill({ json: state.myComments }),
  );
  return state;
}

/** Waits until the pages that also open without internet are here: the posting page, and Home when it is not the page on show. */
export async function loadedForOffline(page: Page) {
  const pages = new URL(page.url()).pathname === '/' ? 1 : 2;
  await page.waitForFunction((wanted) => {
    const atOnce = [...document.querySelectorAll<HTMLLinkElement>('link[rel=modulepreload]')];
    const later = performance
      .getEntriesByType('resource')
      .filter((r) => /\/chunk-[^/]+\.js$/.test(r.name) && !atOnce.some((l) => l.href === r.name));
    return new Set(later.map((r) => r.name)).size >= wanted;
  }, pages);
}
