import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, inject } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Reports, metres } from './reports';

const NOON = Date.UTC(2026, 11, 26, 12);
const HOUR = 3_600_000;
const iso = (at: number) => new Date(at).toISOString();
const ending = (id: number, at: number) => ({ id, endsAt: iso(at) });

@Component({ template: '' })
class Page {
  readonly reports = inject(Reports).watch();
}

describe('the list of warnings', () => {
  beforeEach(() => {
    vi.useFakeTimers({ now: NOON });
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
  });
  afterEach(() => vi.useRealTimers());

  function open() {
    const page = TestBed.createComponent(Page);
    const server = TestBed.inject(HttpTestingController);
    const { reports } = page.componentInstance;
    return {
      page,
      reports,
      server,
      ids: () => reports.all()?.map((r) => r.id),
      answer: (list: object[], { live = true, clock = Date.now() } = {}) =>
        server
          .expectOne('/api/v1/reports')
          .flush(
            { live, asOf: iso(clock), reports: list },
            { headers: { Date: new Date(clock).toUTCString() } },
          ),
      fail: () =>
        server.expectOne('/api/v1/reports').flush(null, { status: 503, statusText: 'Down' }),
    };
  }

  it('says nothing before the first answer, and then keeps itself up to date', () => {
    const { reports, answer, ids } = open();
    expect(reports.isLoading()).toBe(true);
    expect(reports.all()).toBeUndefined();
    answer([ending(1, NOON + HOUR)]);
    expect(reports.isLoading()).toBe(false);
    expect(ids()).toEqual([1]);
    vi.advanceTimersByTime(30_000);
    answer([ending(2, NOON + HOUR)]);
    expect(ids()).toEqual([2]);
  });

  it('without a first answer it is an error and never an empty list', () => {
    const { reports, fail, answer, ids } = open();
    fail();
    expect(reports.error()).toBeDefined();
    expect(reports.all()).toBeUndefined();
    reports.reload();
    expect(reports.isLoading()).toBe(true);
    answer([]);
    expect(reports.error()).toBeUndefined();
    expect(ids()).toEqual([]);
  });

  it('keeps the old list when the server stops, says how old it is, and recovers', () => {
    const { reports, answer, fail, ids } = open();
    answer([ending(1, NOON + HOUR)]);
    expect(reports.oldSince()).toBeUndefined();
    vi.advanceTimersByTime(30_000);
    fail();
    expect(ids()).toEqual([1]);
    expect(reports.error()).toBeUndefined();
    expect(reports.oldSince()).toBe(iso(NOON));
    vi.advanceTimersByTime(30_000);
    answer([ending(1, NOON + HOUR)]);
    expect(reports.oldSince()).toBeUndefined();
    vi.advanceTimersByTime(30_000);
    answer([ending(1, NOON + HOUR)], { live: false });
    expect(reports.oldSince()).toBe(iso(NOON + 90_000));
  });

  it('gives up on a server that never answers', () => {
    const { reports } = open();
    vi.advanceTimersByTime(20_000);
    expect(reports.error()).toBeDefined();
  });

  it('takes a warning away at its own end, also while the server is down', () => {
    const { answer, fail, ids } = open();
    answer([ending(1, NOON + 40_000), ending(2, NOON + HOUR)]);
    vi.advanceTimersByTime(30_000);
    fail();
    expect(ids()).toEqual([1, 2]);
    vi.advanceTimersByTime(10_000);
    expect(ids()).toEqual([2]);
  });

  it.each([-3, 3])('goes by the clock of the server when the device is %s hours off', (hours) => {
    const { reports, answer, ids } = open();
    const clock = NOON - hours * HOUR;
    answer([ending(1, clock + 60_000), ending(2, clock - 60_000)], { clock });
    expect(ids()).toEqual([1]);
    expect(reports.now()).toBe(clock);
  });

  it('in a tab opened in the background takes the first list at once, and a new one when somebody looks', () => {
    const hidden = vi.spyOn(document, 'hidden', 'get').mockReturnValue(true);
    const { server, answer } = open();
    answer([]);
    vi.advanceTimersByTime(120_000);
    server.expectNone('/api/v1/reports');
    hidden.mockReturnValue(false);
    document.dispatchEvent(new Event('visibilitychange'));
    answer([]);
    hidden.mockRestore();
  });

  it('stops asking when nobody looks', () => {
    const { page, server, answer } = open();
    answer([]);
    page.destroy();
    vi.advanceTimersByTime(120_000);
    server.expectNone('/api/v1/reports');
  });

  it('after a change waits for a reading that began later, and also ends when that one fails', async () => {
    const { reports, answer, fail, ids } = open();
    let done = 0;
    // The first reading is still on its way, and may not know of the change yet.
    void reports.refresh().then(() => done++);
    void reports.refresh().then(() => done++);
    answer([]);
    await vi.advanceTimersByTimeAsync(0);
    expect(done).toBe(0);
    answer([ending(5, NOON + HOUR)]);
    await vi.advanceTimersByTimeAsync(0);
    expect(done).toBe(2);
    expect(ids()).toEqual([5]);
    void reports.refresh().then(() => done++);
    fail();
    await vi.advanceTimersByTimeAsync(0);
    expect(done).toBe(3);
  });
});

describe('the distance between two spots', () => {
  const home = { latitude: 6.9, longitude: 79.98 };
  const DEGREE = 111_195;
  const north = (m: number) => ({ ...home, latitude: home.latitude + m / DEGREE });
  const east = (m: number) => ({
    ...home,
    longitude: home.longitude + m / DEGREE / Math.cos((home.latitude * Math.PI) / 180),
  });

  it('measures the same both ways', () => {
    expect(metres(home, north(2950))).toBeCloseTo(2950, 0);
    expect(metres(home, east(2950))).toBeCloseTo(2950, 0);
    expect(metres(north(700), east(700))).toBeCloseTo(metres(east(700), north(700)), 6);
  });
});
