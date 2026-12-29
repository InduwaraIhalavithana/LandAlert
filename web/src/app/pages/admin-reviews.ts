import { HttpClient } from '@angular/common/http';
import { Component, type OnInit, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { type Review, block, hideReport, reviewPage } from '../api/admin';
import { divisionsResource, nameOf } from '../api/divisions';
import { reasonOf } from '../api/problem';
import { Reports } from '../api/reports';
import type { Messages } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { focusing } from '../shared/focus';
import { Icon } from '../shared/icon';
import { KINDS } from '../shared/kinds';
import { sending } from '../shared/sending';
import { Times } from '../shared/times';
import { Trouble } from '../shared/trouble';
import { AdminKinds } from './admin-kinds';
import { ListEnd } from './list-end';

type Text = keyof Messages;
type Card = Pick<Review, 'id' | 'account'>;
/** Hide the warning, or block the person who posted it. */
type Step = 'HIDE' | 'BLOCK';

const STEPS: Record<Step, { button: Text; sure: Text; effect: Text; done: Text }> = {
  HIDE: { button: 'hide', sure: 'hideSure', effect: 'effectHide', done: 'hideDone' },
  BLOCK: { button: 'block', sure: 'blockSure', effect: 'effectBlock', done: 'blockDone' },
};

/** The warnings that wait for the admin, or with `hidden` the ones that were hidden. */
@Component({
  selector: 'app-admin-reviews',
  imports: [AdminKinds, Icon, ListEnd, RouterLink, Trouble],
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
  /** So many reported comments are in the other list. */
  protected readonly comments = signal(0);
  /** The question that is open. */
  protected readonly open = signal<{ id: number; step: Step } | undefined>(undefined);
  protected readonly done = signal<Text | undefined>(undefined);
  /** The number of the last one the server sent. Not that of the last card, which can be gone. */
  private last: number | undefined;
  /** The admin's own account. It comes with the list, so before the cards that are made with it. */
  private me: number | undefined;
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
      this.me = page.me;
      this.comments.set(page.comments);
      this.list.update((shown) => [...shown, ...page.reports]);
      this.last = page.reports.at(-1)?.id ?? last;
      this.more.set(page.more);
      // The button is gone with the last page, so the keyboard goes on from the first new one.
      if (last && !page.more) this.focus(`card-${page.reports[0]?.id}`, 'none', 'note');
    });
  }

  protected about(r: Card & { name: string }, step: Step): string {
    return step === 'BLOCK' ? `${this.t().account} ${r.account}` : `${r.name} ${r.id}`;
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

  protected go(r: Card, step: Step): void {
    if (step === 'HIDE') this.hide(r.id);
    else if (r.account) this.stop(r.id, r.account);
  }

  private hide(id: number): void {
    this.act.run(
      hideReport(this.http, id),
      () => {
        this.done.set('hideDone');
        this.remove(id);
        void this.reports.refresh();
      },
      // It is gone. After any other answer the question stays open, and it can be sent again.
      (error) => {
        if (reasonOf(error) === 'NO_REPORT') this.remove(id);
      },
    );
  }

  /** The warning stays where it is: whether it is bad is another question. */
  private stop(id: number, account: number): void {
    const now = (change: Partial<Review>) => {
      this.open.set(undefined);
      this.list.update((all) => all.map((r) => (r.account === account ? { ...r, ...change } : r)));
      this.focus(`card-${id}`);
    };
    this.act.run(
      block(this.http, account),
      () => {
        this.done.set('blockDone');
        now({ blocked: true });
      },
      (error) => {
        if (reasonOf(error) === 'NO_ACCOUNT') now({ account: null });
      },
    );
  }

  private stepsOf(r: Review): readonly Step[] {
    const steps: Step[] = this.hidden() ? [] : ['HIDE'];
    return r.account && !r.blocked && r.account !== this.me ? [...steps, 'BLOCK'] : steps;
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
