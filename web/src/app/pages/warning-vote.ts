import { HttpClient } from '@angular/common/http';
import {
  Component,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { Account } from '../api/account';
import {
  type Vote,
  deleteReport,
  myFlags,
  myReports,
  myStanding,
  myVotes,
  sendFlag,
  sendVote,
} from '../api/mine';
import { type Problem, isLost } from '../api/problem';
import { type Report, Reports, metres } from '../api/reports';
import type { Messages } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';
import { overOf } from '../shared/kinds';
import { NEARBY, locateNear } from '../shared/locate';
import { Done } from '../shared/said';
import { sending } from '../shared/sending';
import { SignInForm } from '../shared/sign-in-form';
import { Trouble } from '../shared/trouble';
import { Waiting } from '../shared/waiting';
import { BlockedNote } from './blocked-note';

/** What a person can do with a warning: vote on it, report it, or take back their own. */
@Component({
  selector: 'app-warning-vote',
  imports: [BlockedNote, Icon, SignInForm, Trouble, Waiting],
  templateUrl: './warning-vote.html',
})
export class WarningVote {
  readonly report = input.required<Report>();

  protected readonly t = inject(I18n).t;
  protected readonly account = inject(Account);
  protected readonly reports = inject(Reports);
  protected readonly send = sending();
  protected readonly looking = signal(false);
  /** The question that is open now. Another warning starts without one. */
  protected readonly open = linkedSignal<number, 'signIn' | 'delete' | 'flag' | undefined>({
    source: () => this.report().id,
    computation: () => undefined,
  });

  private readonly who = () => this.account.who()?.email;
  protected readonly mine = myReports(this.who);
  protected readonly votes = myVotes(this.who);
  protected readonly standing = myStanding(this.who);
  private readonly flags = myFlags(this.who);

  protected readonly own = computed(
    () => this.mine.hasValue() && this.mine.value().some((r) => r.id === this.report().id),
  );
  protected readonly vote = computed(() =>
    this.votes.hasValue()
      ? this.votes.value().find((v) => v.report === this.report().id)
      : undefined,
  );
  protected readonly flagged = computed(
    () => this.flags.hasValue() && this.flags.value().includes(this.report().id),
  );
  protected readonly blocked = computed(() => {
    const standing = this.standing.hasValue() ? this.standing.value() : undefined;
    return standing?.blocked ? standing : undefined;
  });
  /** Whose warning it is and what was voted must be known first, or the wrong buttons would show for a moment. */
  protected readonly known = computed(() => this.mine.hasValue() && this.votes.hasValue());
  protected readonly choices = computed(() => {
    const all: { vote: Vote; icon: string; name: keyof Messages }[] = [
      { vote: 'SEEN', icon: 'eye', name: 'voteSeen' },
      { vote: 'NOT_TRUE', icon: 'eye-off', name: 'voteNotTrue' },
      { vote: 'CLEARED', icon: 'check', name: overOf(this.report().type) },
    ];
    return this.own() ? all.slice(2) : all;
  });
  private readonly leaving = signal(false);
  protected readonly busy = computed(() => this.looking() || this.send.busy() || this.leaving());

  private readonly http = inject(HttpClient);
  private readonly done = inject(Done);
  private readonly injector = inject(Injector);

  protected show(what: 'signIn' | 'delete' | 'flag' | undefined): void {
    this.send.problem.set(undefined);
    this.open.set(what);
    this.focus(what === 'signIn' ? 'email' : what ? 'sure' : 'ask');
  }

  protected say(vote: Vote): void {
    if (this.busy()) return;
    this.looking.set(true);
    this.open.set(undefined);
    this.send.problem.set(undefined);
    this.done.text.set(undefined);
    const { id, latitude, longitude } = this.report();
    locateNear()
      .then((me) => {
        if (metres({ latitude: me[0], longitude: me[1] }, { latitude, longitude }) > NEARBY)
          return this.send.problem.set({ text: 'voteFar' });
        this.send.run(
          sendVote(this.http, id, vote, me),
          (saved) => {
            this.votes.update((all) => [...(all ?? []).filter((v) => v.report !== id), saved]);
            void this.reports.refresh().then(() => this.catch());
          },
          (error) => this.failed(error),
        );
      })
      .catch((problem: Problem) => this.send.problem.set(problem))
      .finally(() => this.looking.set(false));
  }

  protected remove(): void {
    if (this.busy()) return;
    this.send.run(
      deleteReport(this.http, this.report().id),
      () => {
        this.leaving.set(true);
        void this.done.next(() => '/warnings', 'mineGone');
      },
      (error) => this.failed(error),
    );
  }

  protected flag(): void {
    const { id } = this.report();
    this.send.run(
      sendFlag(this.http, id),
      () => {
        this.flags.update((all) => [...(all ?? []), id]);
        this.open.set(undefined);
        this.focus('flagged');
      },
      (error) => this.failed(error),
    );
  }

  /** Lost: say that nothing was sent. Refused: the warning changed meanwhile, so show it as it is now. */
  private failed(error: unknown): void {
    if (isLost(error)) this.send.problem.set({ text: 'voteNotSent' });
    else void this.reports.refresh();
  }

  /** The button that was pressed can be gone, for example when one's own warning is cleared. */
  private catch(): void {
    afterNextRender(
      () => {
        if (document.activeElement === document.body) this.focus('vote');
      },
      { injector: this.injector },
    );
  }

  /** What was pressed is gone, so the keyboard goes on from here. After signing in there is no such button, only the heading. */
  private focus(id: string): void {
    afterNextRender(
      () => (document.getElementById(id) ?? document.getElementById('vote'))?.focus(),
      {
        injector: this.injector,
      },
    );
  }
}
