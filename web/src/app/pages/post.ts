import '../shared/together';
import { HttpClient } from '@angular/common/http';
import {
  Component,
  DestroyRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { Account } from '../api/account';
import { type Kind, myReports, myStanding, sendReport, sendVote } from '../api/mine';
import { type Problem, isLost, problemOf, reasonOf } from '../api/problem';
import { type Report, Reports, metres } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { Calls } from '../shared/calls';
import { Icon } from '../shared/icon';
import { Kept, type KeptPost, endOf } from '../shared/kept';
import { KINDS } from '../shared/kinds';
import { NEARBY, locateNear } from '../shared/locate';
import { Done } from '../shared/said';
import { sending } from '../shared/sending';
import { SignInForm } from '../shared/sign-in-form';
import { STREETS, type Spot, StreetMap } from '../shared/street-map';
import { Times } from '../shared/times';
import { Trouble } from '../shared/trouble';
import { Waiting } from '../shared/waiting';
import { BlockedNote } from './blocked-note';
import { NearList } from './near-list';

const at = ([latitude, longitude]: Spot) => ({ latitude, longitude });
/** As exact as the server keeps it. */
const round = (degrees: number) => Math.round(degrees * 10_000) / 10_000;
const MINUTE = 60_000;
/** After this long the person may have walked on, so the device is asked again. */
const FRESH = 3 * MINUTE;
/** Two posts of one person are at least 10 minutes apart, so one from this shortly before is the same. */
const SAME = 5 * MINUTE;

/** Posts a warning: what, where, and "is it this one?". One that did not arrive waits here until the person sends or deletes it. */
@Component({
  selector: 'app-post',
  host: { class: 'wrap' },
  imports: [
    BlockedNote,
    Calls,
    Icon,
    NearList,
    RouterLink,
    SignInForm,
    StreetMap,
    Trouble,
    Waiting,
  ],
  templateUrl: './post.html',
})
export class Post {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly times = inject(Times);
  protected readonly account = inject(Account);
  protected readonly reports = inject(Reports).watch();
  protected readonly kept = inject(Kept);
  protected readonly send = sending();
  protected readonly kinds = Object.entries(KINDS).map(([type, k]) => ({
    type: type as Kind,
    ...k,
  }));
  protected readonly standing = myStanding(() => this.account.who()?.email);
  private readonly mine = myReports(() => this.account.who()?.email);

  protected readonly type = signal<Kind | undefined>(undefined);
  /** For an accident: help is on its way or not needed. */
  protected readonly helped = signal(false);
  protected readonly me = signal<Spot | undefined>(undefined);
  private foundAt = 0;
  protected readonly looking = signal(false);
  protected readonly byMap = signal(false);
  protected readonly pinned = signal<Spot | undefined>(undefined);
  protected readonly goTo = signal<{ spot: Spot; zoom: number } | undefined>(undefined);
  /** The warnings to ask about, and those already answered with "something else". */
  protected readonly near = signal<readonly Report[]>([]);
  private different: number[] = [];

  /** The kept post stands in place of the form, so there is only ever one. */
  protected readonly shownType = computed(() => this.kept.post()?.type ?? this.type());
  protected readonly helpFirst = computed(() => this.shownType() === 'ACCIDENT' && !this.helped());
  /** Without an answer the form still works: the server refuses a blocked person anyway. */
  protected readonly blocked = computed(() => {
    const standing = this.standing.hasValue() ? this.standing.value() : undefined;
    return standing?.blocked ? standing : undefined;
  });
  protected readonly own = computed(() =>
    this.mine.hasValue() ? this.mine.value().map((r) => r.id) : [],
  );
  protected readonly pin = computed<Spot | undefined>(() => {
    const post = this.kept.post();
    if (post) return [post.latitude, post.longitude];
    return this.byMap() ? this.pinned() : this.me();
  });
  protected readonly away = computed(() => {
    const [me, pin] = [this.me(), this.pin()];
    return me && pin ? metres(at(me), at(pin)) : 0;
  });
  protected readonly tooFar = computed(() => this.away() > NEARBY);
  protected readonly awayText = computed(() =>
    this.i18n.count(this.t().pinAway, Math.round(this.away() / 10) * 10),
  );

  private readonly http = inject(HttpClient);
  private readonly done = inject(Done);
  private readonly injector = inject(Injector);
  /** It is saved, and the next page comes as soon as the list was read again. */
  private readonly leaving = signal(false);
  protected readonly busy = computed(() => this.looking() || this.send.busy() || this.leaving());

  private readonly gone = inject(DestroyRef);

  constructor() {
    this.gone.onDestroy(() => this.kept.left());
  }

  protected choose(type: Kind): void {
    this.type.set(type);
    this.helped.set(false);
    this.askAgain();
  }

  protected goOn(): void {
    this.helped.set(true);
    this.focus('next');
  }

  protected find(): void {
    this.locate((spot) => {
      this.goTo.set({ spot, zoom: STREETS + 3 });
      this.focus('found');
    });
  }

  protected place(byMap: boolean): void {
    this.byMap.set(byMap);
    this.pinned.set(undefined);
    this.askAgain();
  }

  protected moved(spot: Spot | undefined): void {
    this.pinned.set(spot);
    this.askAgain();
  }

  protected post(): void {
    const [type, me, pin] = [this.type(), this.me(), this.pin()];
    if (this.busy() || !type || !me) return;
    if (Date.now() - this.foundAt > FRESH) return this.locate(() => this.post());
    if (!pin) return this.send.problem.set({ text: 'mapCloser' });
    if (this.tooFar()) return this.send.problem.set({ text: 'pinFar' });
    this.deliver(
      {
        type,
        latitude: round(pin[0]),
        longitude: round(pin[1]),
        at: Date.now(),
        different: this.different,
        before: this.mine.hasValue() ? this.own() : undefined,
      },
      me,
    );
  }

  /** Still there: with a new look at where the person is, because the server only takes what is near. */
  protected late(): void {
    const post = this.kept.post();
    if (!post) return;
    this.locate((me) => {
      if (this.tooFar()) return this.send.problem.set({ text: 'keptFar' });
      this.deliver(post, me);
    });
  }

  protected throwAway(): void {
    this.kept.drop();
    this.helped.set(false);
    this.askAgain();
    this.focus('title');
  }

  /** "Yes, it is this one" is a vote like any other. */
  protected yes(id: number): void {
    const me = this.me();
    if (!me || this.busy()) return;
    this.send.run(
      sendVote(this.http, id, 'SEEN', me),
      () => {
        this.kept.drop();
        this.leave(id, 'postJoined');
      },
      (error) => {
        if (isLost(error)) this.send.problem.set({ text: 'voteNotSent' });
        // Ended or cleared meanwhile: then it may be posted anew.
        else if (['NO_REPORT', 'REPORT_CLEARED'].includes(reasonOf(error) ?? '')) this.near.set([]);
      },
    );
  }

  protected no(): void {
    const me = this.me();
    if (this.busy() || !me) return;
    this.different = [...this.different, ...this.near().map((r) => r.id)];
    const post = this.kept.post();
    if (post) this.deliver({ ...post, different: this.different }, me);
    else this.post();
  }

  protected back(): void {
    this.askAgain();
    this.focus('next');
  }

  protected askAgain(): void {
    this.near.set([]);
    this.different = [];
    this.send.problem.set(undefined);
  }

  protected kindOf(post: KeptPost) {
    return KINDS[post.type];
  }

  protected endOf(post: KeptPost): string {
    return this.times.short(new Date(endOf(post)).toISOString(), Date.now());
  }

  protected keptAt(post: KeptPost): string {
    return this.times.short(new Date(post.at).toISOString(), Date.now());
  }

  private deliver(post: KeptPost, me: Spot): void {
    const { type, latitude, longitude, different } = post;
    this.kept.begin(post);
    this.send.run(
      sendReport(this.http, { type, latitude, longitude, different }, me),
      ({ id }) => {
        this.kept.drop();
        this.leave(id, 'postDone');
      },
      (error) => {
        if (isLost(error)) {
          this.kept.keep(post);
          this.near.set([]);
          this.send.problem.set({ text: 'keptNow' });
          this.focus('kept');
          return;
        }
        this.kept.refused();
        if (reasonOf(error) === 'SAME_NEARBY') void this.ask(post, nearOf(error));
        else this.send.problem.set(limit(problemOf(error)));
      },
    );
  }

  /** The ids come from the server. What they are stands in the shared list, which may be half a minute old. */
  private async ask(post: KeptPost, ids: number[]): Promise<void> {
    this.send.problem.set(undefined);
    // Opened without internet: one's own were never read, and one's own cannot be confirmed.
    if (!this.mine.hasValue()) this.mine.reload();
    if (ids.some((id) => !this.reports.all()?.some((r) => r.id === id)))
      await this.reports.refresh();
    if (this.kept.post()) {
      const arrived = await this.arrived(post, ids);
      if (arrived !== undefined) {
        this.kept.drop();
        return this.leave(arrived, 'postAlready');
      }
    }
    const all = this.reports.all() ?? [];
    const found = ids.flatMap((id) => all.find((r) => r.id === id) ?? []);
    // Only when the list cannot be read now, or the warning ended in this second.
    if (!found.length) return this.send.problem.set({ text: 'failed' });
    this.near.set(found);
    this.focus('near');
  }

  /** The first try may have reached the server although its answer was lost. Then a warning of one's own is there that is not older. */
  private arrived(post: KeptPost, ids: number[]): Promise<number | undefined> {
    return new Promise((found) =>
      this.http.get<{ id: number }[]>('/api/v1/me/reports').subscribe({
        next: (mine) => found(mine.find((r) => ids.includes(r.id) && this.isNew(r.id, post))?.id),
        error: () => found(undefined),
      }),
    );
  }

  private isNew(id: number, post: KeptPost): boolean {
    if (post.before) return !post.before.includes(id);
    // Opened without internet: nobody knows what was there before, so the time decides, by the server's clock.
    const wanted = post.at + this.reports.now() - Date.now();
    const there = this.reports.all()?.find((r) => r.id === id);
    return !!there && Date.parse(there.postedAt) > wanted - SAME;
  }

  private leave(id: number, text: 'postDone' | 'postAlready' | 'postJoined'): void {
    this.leaving.set(true);
    const there = () => this.reports.all()?.some((r) => r.id === id);
    void this.done.next(() => (there() ? `/warnings/${id}` : '/warnings'), text);
  }

  private locate(found: (spot: Spot) => void): void {
    if (this.busy()) return;
    this.looking.set(true);
    this.send.problem.set(undefined);
    locateNear()
      .then((spot) => {
        // Left meanwhile: then nothing is sent any more.
        if (this.gone.destroyed) return;
        this.me.set(spot);
        this.foundAt = Date.now();
        this.looking.set(false);
        found(spot);
      })
      .catch((problem: Problem) => this.send.problem.set(problem))
      .finally(() => this.looking.set(false));
  }

  /** The button that was pressed is often gone, so the keyboard and the screen reader go on from what came instead. */
  protected focus(id: string): void {
    afterNextRender(() => document.getElementById(id)?.focus(), { injector: this.injector });
  }
}

function nearOf(error: unknown): number[] {
  const { near } = (error as { error: { near?: unknown } }).error;
  return Array.isArray(near) ? near.filter(Number.isInteger) : [];
}

/** The limits of posting are long, so they get words of their own. */
function limit(problem: Problem): Problem {
  if (problem.text !== 'tooMany') return problem;
  const minutes = problem.count ?? 1;
  return minutes > 90
    ? { text: 'postHours', count: Math.ceil(minutes / 60) }
    : { text: 'postMinutes', count: minutes };
}
