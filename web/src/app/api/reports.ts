import { HttpClient, type HttpResponse } from '@angular/common/http';
import { DOCUMENT, DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { timeout } from 'rxjs';
import type { components } from './schema';

type Schemas = components['schemas'];
export type Report = Omit<Required<Schemas['Report']>, 'lastConfirmedAt'> & {
  lastConfirmedAt?: string | null;
};
type ReportList = { reports: Report[] } & Required<Omit<Schemas['ReportList'], 'reports'>>;

/** What arrived last. `at` is this device's clock and `served` the server's, at the same moment. */
interface Known {
  list: ReportList;
  at: number;
  served: number;
}

const EVERY = 30_000;
const TICK = 5_000;
const PATIENCE = 20_000;

/**
 * The active community warnings, shared by every page and read again every half minute while someone looks.
 * What was read once stays when the server stops answering: an empty list would look like "no warnings".
 */
@Injectable({ providedIn: 'root' })
export class Reports {
  private readonly http = inject(HttpClient);
  private readonly page = inject(DOCUMENT);
  private readonly known = signal<Known | undefined>(undefined);
  private readonly failed = signal(false);
  private readonly clock = signal(Date.now());
  private watchers = 0;
  private timer: ReturnType<typeof setInterval> | undefined;
  private asked = 0;
  private busy = false;
  private waiting: (() => void)[] = [];

  /** The three that app-waiting needs. */
  readonly isLoading = computed(() => !this.known() && !this.failed());
  readonly error = computed(() =>
    !this.known() && this.failed() ? new Error('No warnings yet') : undefined,
  );

  /** Now by the server's clock, because the one of a phone can be hours wrong. */
  readonly now = computed(() => {
    const known = this.known();
    return known ? known.served + Math.max(0, this.clock() - known.at) : this.clock();
  });
  /** Nothing before the first answer. Each warning leaves at its own end time, also while nothing new arrives. */
  readonly all = computed(() => {
    const now = this.now();
    return this.known()?.list.reports.filter((r) => Date.parse(r.endsAt) > now);
  });
  /** Changes with every answer, so what belongs to a warning can be read again together with it. */
  readonly readAt = computed(() => this.known()?.at);
  /** When the list was read, if it is no longer kept up to date. */
  readonly oldSince = computed(() => {
    const list = this.known()?.list;
    return list && (this.failed() || !list.live) ? list.asOf : undefined;
  });

  /** Call it where a component is created: the list is kept up to date until that component is gone. */
  watch(): this {
    if (!this.watchers++) {
      this.look();
      this.timer = setInterval(() => this.look(), TICK);
      this.page.addEventListener('visibilitychange', this.look);
    }
    inject(DestroyRef).onDestroy(() => {
      if (--this.watchers) return;
      clearInterval(this.timer);
      this.page.removeEventListener('visibilitychange', this.look);
    });
    return this;
  }

  reload(): boolean {
    if (this.busy) return false;
    this.busy = true;
    this.asked = Date.now();
    // Before the first answer the page shows that it is trying again. Later the old list just stays.
    if (!this.known()) this.failed.set(false);
    this.http
      .get<ReportList>('/api/v1/reports', { observe: 'response' })
      .pipe(timeout(PATIENCE))
      .subscribe({
        next: (answer) => this.arrived(answer),
        error: () => {
          this.failed.set(true);
          this.finished();
        },
      });
    return true;
  }

  /** After a change of one's own. Done when a reading that began after it is over, also when that one failed. */
  async refresh(): Promise<void> {
    if (this.busy) await new Promise<void>((over) => this.waiting.push(over));
    // Several can wait for the same old reading: the first one asks again, the others wait for that answer.
    const over = new Promise<void>((done) => this.waiting.push(done));
    this.reload();
    await over;
  }

  private finished(): void {
    this.busy = false;
    for (const go of this.waiting.splice(0)) go();
  }

  private arrived(answer: HttpResponse<ReportList>): void {
    const at = Date.now();
    const list = answer.body;
    if (list) {
      const served = Date.parse(answer.headers.get('Date') ?? '') || at;
      this.known.set({ list, at, served });
      this.clock.set(at);
    }
    this.failed.set(!list);
    this.finished();
  }

  private readonly look = (): void => {
    // The first time also in a tab nobody looks at: theme.js already asked for that list, and later it would be an old one.
    if (this.page.hidden && this.asked) return;
    const now = Date.now();
    this.clock.set(now);
    // Also when the clock of the device was set back.
    if (Math.abs(now - this.asked) >= EVERY) this.reload();
  };
}

/** The same sum as ReportService.metres and report_rules, so the page and the server agree about a distance. */
export function metres(
  a: { latitude: number; longitude: number },
  b: { latitude: number; longitude: number },
): number {
  const degree = 111_195;
  const up = (b.latitude - a.latitude) * degree;
  const across =
    (b.longitude - a.longitude) *
    degree *
    Math.cos((((a.latitude + b.latitude) / 2) * Math.PI) / 180);
  return Math.hypot(up, across);
}
