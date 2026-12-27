import { HttpClient } from '@angular/common/http';
import { Component, type OnInit, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  type Reason,
  type Review,
  STRIKES,
  correctFake,
  hideReport,
  reviewPage,
} from '../api/admin';
import { divisionsResource, nameOf } from '../api/divisions';
import { isLost } from '../api/problem';
import { Reports } from '../api/reports';
import type { Messages } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { focusing } from '../shared/focus';
import { Icon } from '../shared/icon';
import { KINDS } from '../shared/kinds';
import { sending } from '../shared/sending';
import { Times } from '../shared/times';
import { Trouble } from '../shared/trouble';
import { ListEnd } from './list-end';

type Text = keyof Messages;
type Whose = Pick<Review, 'id' | 'account' | 'strikes'>;
/** Hide as fake, hide as a mistake, or "this fake was only a mistake". */
type Step = Reason | 'CORRECT';

const STEPS: Record<Step, { button: Text; sure: Text; done: Text }> = {
  FAKE: { button: 'hideFake', sure: 'hideFakeSure', done: 'hideFakeDone' },
  MISTAKE: { button: 'hideMistake', sure: 'hideMistakeSure', done: 'hideMistakeDone' },
  CORRECT: { button: 'correct', sure: 'correctSure', done: 'correctDone' },
};

/** The warnings that wait for the admin, or with `hidden` the ones that were hidden. */
@Component({
  selector: 'app-admin-reviews',
  imports: [Icon, ListEnd, RouterLink, Trouble],
  templateUrl: './admin-reviews.html',
})
export class AdminReviews implements OnInit {
  readonly hidden = input(false);

  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly times = inject(Times);
  protected readonly reports = inject(Reports).watch();
  protected readonly divisions = divisionsResource();
  protected readonly steps = STEPS;
  /** The list and the action each have their own: while one is busy, the other must not be dropped. */
  protected readonly send = sending();
  protected readonly act = sending();
  private readonly list = signal<Review[]>([]);
  protected readonly more = signal(false);
  /** The question that is open. */
  protected readonly open = signal<{ id: number; step: Step } | undefined>(undefined);
  protected readonly done = signal<Text | undefined>(undefined);
  /** The number of the last one the server sent. Not that of the last card, which can be gone. */
  private last: number | undefined;
  private readonly http = inject(HttpClient);
  private readonly focus = focusing();

  protected readonly cards = computed(() => {
    const language = this.i18n.language();
    const names = new Map(
      (this.divisions.hasValue() ? this.divisions.value() : []).map((d) => [
        d.code,
        nameOf(d, language),
      ]),
    );
    const nameless = !!this.divisions.error();
    const active = new Set(this.reports.all()?.map((r) => r.id));
    return this.list().map((r) => ({
      ...r,
      icon: KINDS[r.type].icon,
      name: this.t()[KINDS[r.type].name],
      // Without the names, their codes still say which areas.
      areas: r.areas
        .map((code) => names.get(code) ?? (nameless ? code : ''))
        .filter((name) => name)
        .join(', '),
      ended: Date.parse(r.endsAt) <= this.reports.now(),
      // Its page shows only what is in the public list.
      active: active.has(r.id),
      steps: this.stepsOf(r),
    }));
  });

  ngOnInit(): void {
    this.load();
  }

  /** The newest ones, or the ones after the last that came. */
  protected load(): void {
    const last = this.last;
    this.send.run(reviewPage(this.http, this.hidden(), last), (page) => {
      this.list.update((shown) => [...shown, ...page.reports]);
      this.last = page.reports.at(-1)?.id ?? last;
      this.more.set(page.more);
      // The button is gone with the last page, so the keyboard goes on from the first new one.
      if (last && !page.more) this.focus(`card-${page.reports[0]?.id}`, 'none', 'note');
    });
  }

  /** What happens then, said before it is done. */
  protected effect(r: Whose, step: Step): Text {
    if (step === 'MISTAKE') return 'effectNoStrike';
    if (!r.account) return step === 'FAKE' ? 'effectNobody' : 'effectNobodyLeft';
    if (step === 'CORRECT') return 'effectStrikeGone';
    if (r.strikes >= STRIKES) return 'effectBlocked';
    return r.strikes === STRIKES - 1 ? 'effectThird' : 'effectStrike';
  }

  protected show(id: number, step: Step): void {
    if (this.act.busy()) return;
    this.act.problem.set(undefined);
    this.done.set(undefined);
    this.open.set({ id, step });
    this.focus('sure');
  }

  protected cancel(id: number, step: Step): void {
    if (this.act.busy()) return;
    this.act.problem.set(undefined);
    this.open.set(undefined);
    this.focus(`ask-${id}-${step}`);
  }

  protected go(r: Whose, step: Step): void {
    this.act.run(
      step === 'CORRECT' ? correctFake(this.http, r.id) : hideReport(this.http, r.id, step),
      () => {
        this.done.set(STEPS[step].done);
        if (step === 'CORRECT') {
          this.open.set(undefined);
          this.list.update((all) =>
            all.map((o) => (o.id === r.id ? { ...o, hiddenReason: 'MISTAKE' as const } : o)),
          );
          this.focus(`card-${r.id}`);
        } else {
          this.remove(r.id);
          void this.reports.refresh();
        }
        if (step !== 'MISTAKE' && r.account) this.recount(r.id, r.account);
      },
      // Refused: it was hidden for the other reason, or it is gone. Lost: the question stays open, and it can be sent again.
      (error) => {
        if (!isLost(error)) this.remove(r.id);
      },
    );
  }

  private stepsOf(r: Review): readonly Step[] {
    if (!this.hidden()) return ['FAKE', 'MISTAKE'];
    return r.hiddenReason === 'FAKE' ? ['CORRECT'] : [];
  }

  /**
   * The person's other cards say how many strikes there are, and only the server knows: after an unblocking a corrected fake takes none away.
   * If this cannot be read, the old number stays until the list is opened again. The server never goes by it.
   */
  private recount(id: number, account: number): void {
    reviewPage(this.http, true, id + 1).subscribe({
      next: ({ reports }) => {
        const strikes = reports.find((r) => r.id === id)?.strikes;
        if (strikes === undefined) return;
        this.list.update((all) => all.map((r) => (r.account === account ? { ...r, strikes } : r)));
      },
      error: () => undefined,
    });
  }

  /** The other cards stay as they are, and the keyboard goes on from the next one. */
  private remove(id: number): void {
    const at = this.list().findIndex((r) => r.id === id);
    this.list.update((all) => all.filter((r) => r.id !== id));
    this.open.set(undefined);
    const next = this.list()[at] ?? this.list().at(-1);
    this.focus(`card-${next?.id}`, 'none', 'note');
    if (!next && this.more()) this.load();
  }
}
