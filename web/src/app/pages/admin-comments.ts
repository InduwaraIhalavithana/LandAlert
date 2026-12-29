import { HttpClient } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { switchMap } from 'rxjs';
import { type FlaggedComment, block, deleteAnyComment, flaggedPage } from '../api/admin';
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

type Step = 'DELETE' | 'BLOCK';

/** The comments that people reported. */
@Component({
  selector: 'app-admin-comments',
  imports: [AdminKinds, Icon, ListEnd, RouterLink, Trouble],
  templateUrl: './admin-comments.html',
})
export class AdminComments {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly times = inject(Times);
  protected readonly reports = inject(Reports).watch();
  /** The list and the action each have their own: while one is busy, the other must not be dropped. */
  protected readonly send = sending();
  protected readonly act = sending();
  private readonly list = signal<FlaggedComment[]>([]);
  protected readonly more = signal(false);
  /** The question that is open. */
  protected readonly open = signal<{ id: number; step: Step } | undefined>(undefined);
  /** Also block the writer. Asked together with deleting, because the card is gone afterwards. */
  protected readonly too = signal(false);
  protected readonly done = signal<keyof Messages | undefined>(undefined);
  /** The number of the last one the server sent. Not that of the last card, which can be gone. */
  private last: number | undefined;
  private readonly me = signal<number | undefined>(undefined);
  private readonly http = inject(HttpClient);
  private readonly focus = focusing();

  protected readonly cards = computed(() => {
    const active = new Set(this.reports.all()?.map((r) => r.id));
    return this.list().map((c) => ({
      ...c,
      warning: `${this.t()[KINDS[c.type].name]} ${c.report}`,
      // Its page shows only what is in the public list.
      active: active.has(c.report),
      canBlock: !c.blocked && c.account !== this.me(),
    }));
  });

  constructor() {
    this.load();
  }

  /** The newest ones, or the ones after the last that came. */
  protected load(): void {
    const last = this.last;
    this.send.run(flaggedPage(this.http, last), (page) => {
      this.me.set(page.me);
      this.list.update((shown) => [...shown, ...page.comments]);
      this.last = page.comments.at(-1)?.id ?? last;
      this.more.set(page.more);
      // The button is gone with the last page, so the keyboard goes on from the first new one.
      if (last && !page.more) this.focus(`card-${page.comments[0]?.id}`, 'none', 'note');
    });
  }

  protected show(id: number, step: Step): void {
    if (this.act.busy()) return;
    this.act.problem.set(undefined);
    this.done.set(undefined);
    this.too.set(false);
    this.open.set({ id, step });
    this.focus('sure');
  }

  protected cancel(id: number, step: Step): void {
    if (this.act.busy()) return;
    this.act.problem.set(undefined);
    this.open.set(undefined);
    this.focus(`ask-${id}-${step}`);
  }

  protected go({ id, account }: FlaggedComment, step: Step): void {
    if (step === 'BLOCK') {
      this.act.run(
        block(this.http, account),
        () => {
          this.done.set('blockDone');
          this.open.set(undefined);
          this.mark(account);
          this.focus(`card-${id}`);
        },
        // The account and all its comments are gone.
        (error) => {
          if (reasonOf(error) === 'NO_ACCOUNT') this.remove(id);
        },
      );
      return;
    }
    const too = this.too();
    const remove = deleteAnyComment(this.http, id);
    // The block first: when the second request is lost, the card is still there and both can be sent again.
    this.act.run(
      too ? block(this.http, account).pipe(switchMap(() => remove)) : remove,
      () => {
        this.done.set(too ? 'commentDeletedBlocked' : 'commentDeleted');
        if (too) this.mark(account);
        this.remove(id);
      },
      // The writer or the account was quicker. After any other answer the question stays open, and it can be sent again.
      (error) => {
        const reason = reasonOf(error);
        if (too && reason === 'NO_COMMENT') this.mark(account);
        if (reason === 'NO_COMMENT' || reason === 'NO_ACCOUNT') this.remove(id);
      },
    );
  }

  private mark(account: number): void {
    this.list.update((all) =>
      all.map((c) => (c.account === account ? { ...c, blocked: true } : c)),
    );
  }

  /** The other cards stay as they are, and the keyboard goes on from the next one. */
  private remove(id: number): void {
    const at = this.list().findIndex((c) => c.id === id);
    this.list.update((all) => all.filter((c) => c.id !== id));
    this.open.set(undefined);
    const next = this.list()[at] ?? this.list().at(-1);
    this.focus(`card-${next?.id}`, 'none', 'note');
    if (!next && this.more()) this.load();
  }
}
