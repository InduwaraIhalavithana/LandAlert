import { HttpClient } from '@angular/common/http';
import {
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
} from '@angular/core';
import { Account } from '../api/account';
import {
  type Comment,
  type CommentPage,
  LONGEST,
  commentPage,
  deleteComment,
  flagComment,
  lengthOf,
  merged,
  myComments,
  sendComment,
} from '../api/comments';
import { myStanding } from '../api/mine';
import { type Problem, isLost, reasonOf } from '../api/problem';
import { type Report, Reports } from '../api/reports';
import type { Messages } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { focusing } from '../shared/focus';
import { Icon } from '../shared/icon';
import { sending } from '../shared/sending';
import { Times } from '../shared/times';
import { Trouble } from '../shared/trouble';
import { Waiting } from '../shared/waiting';

/** What people wrote under a warning. Everyone can read it; writing, reporting and deleting need an account. */
@Component({
  selector: 'app-warning-comments',
  imports: [Icon, Trouble, Waiting],
  templateUrl: './warning-comments.html',
})
export class WarningComments {
  readonly report = input.required<Report>();
  /** A guest wants to write. The card for voting has the form to sign in. */
  readonly signIn = output();

  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly times = inject(Times);
  protected readonly account = inject(Account);
  protected readonly reports = inject(Reports);
  protected readonly longest = LONGEST;
  protected readonly send = sending();
  /** Deleting and reporting. Apart from writing, so what went wrong stands where it was pressed. */
  protected readonly act = sending();
  private readonly older = sending();
  protected readonly olderBusy = this.older.busy;
  protected readonly olderProblem = this.older.problemText;

  private readonly id = computed(() => this.report().id);
  private readonly http = inject(HttpClient);
  private readonly focus = focusing();

  private readonly page = linkedSignal<number, CommentPage | undefined>({
    source: this.id,
    computation: () => undefined,
  });
  private readonly down = signal(false);
  private asked = 0;
  protected readonly comments = computed(() => this.page()?.comments);
  protected readonly more = computed(() => !!this.page()?.more);
  /** The three that app-waiting needs. */
  protected readonly first = {
    isLoading: computed(() => !this.page() && !this.down()),
    error: computed(() => (!this.page() && this.down() ? new Error('No comments yet') : undefined)),
    reload: () => {
      this.down.set(false);
      this.read();
      return true;
    },
  };

  protected readonly text = linkedSignal<number, string>({
    source: this.id,
    computation: () => '',
  });
  protected readonly wrong = signal<Problem | undefined>(undefined);
  protected readonly length = computed(() => lengthOf(this.text()));
  protected readonly said = signal<keyof Messages | undefined>(undefined);
  /** The question that is open now. */
  protected readonly open = linkedSignal<
    number,
    { id: number; what: 'delete' | 'flag' } | undefined
  >({ source: this.id, computation: () => undefined });

  private readonly who = () => this.account.who()?.email;
  private readonly mine = myComments(this.who, this.id);
  private readonly standing = myStanding(this.who);
  protected readonly blocked = computed(
    () => this.standing.hasValue() && this.standing.value().blocked,
  );
  protected readonly own = computed(
    () => new Set(this.mine.hasValue() ? this.mine.value().own : []),
  );
  protected readonly flagged = computed(
    () => new Set(this.mine.hasValue() ? this.mine.value().flagged : []),
  );
  /** Whose comment it is must be known first, or one's own would show "Report" for a moment. */
  protected readonly known = computed(() => this.mine.hasValue());

  constructor() {
    // Read together with the warnings, so every half minute while someone looks, and never while nobody does.
    effect(() => {
      this.reports.readAt();
      this.id();
      untracked(() => this.read());
    });
  }

  /** The newest ones. What is shown stays when this fails: an empty list would look like "nobody wrote anything". */
  private read(): void {
    const id = this.id();
    // Only the answer to the last question counts: an older one could still be without the comment that was just sent.
    const turn = ++this.asked;
    commentPage(this.http, id).subscribe({
      next: (newest) => {
        if (turn !== this.asked) return;
        this.down.set(false);
        this.page.update((shown) => (shown ? merged(shown, newest) : newest));
      },
      error: () => {
        if (turn === this.asked) this.down.set(true);
      },
    });
  }

  protected showMore(): void {
    const id = this.id();
    const last = this.comments()?.at(-1)?.id;
    this.older.run(commentPage(this.http, id, last), (next) => {
      if (id !== this.id()) return;
      this.page.update((shown) => ({
        comments: [
          ...(shown?.comments ?? []),
          ...next.comments.filter((c) => !shown?.comments.some((s) => s.id === c.id)),
        ],
        more: next.more,
      }));
      // The button moves down or is gone, so the keyboard goes on from the first older one.
      this.focus(`comment-${next.comments[0]?.id}`, 'comments');
    });
  }

  protected typed(text: string): void {
    this.text.set(text);
    this.wrong.set(undefined);
    this.said.set(undefined);
  }

  protected say(): void {
    if (this.send.busy()) return;
    this.said.set(undefined);
    this.send.problem.set(undefined);
    const long = this.length() > LONGEST;
    if (long || !this.length()) {
      this.wrong.set({ text: long ? 'commentLong' : 'commentEmpty', count: LONGEST });
      this.focus('comment');
      return;
    }
    const written = this.text();
    this.send.run(
      sendComment(this.http, this.id(), written),
      ({ id }) => {
        this.mine.update((m) => ({ own: [...(m?.own ?? []), id], flagged: m?.flagged ?? [] }));
        // Not what was typed meanwhile.
        if (this.text() === written) this.text.set('');
        this.said.set('commentSaid');
        this.read();
      },
      (error) => {
        // The text stays in the box in every case.
        if (isLost(error)) this.send.problem.set({ text: 'voteNotSent' });
        else if (reasonOf(error) === 'BLOCKED') this.standing.reload();
        else void this.reports.refresh();
      },
    );
  }

  protected show(id: number, what: 'delete' | 'flag' | undefined): void {
    if (this.act.busy()) return;
    this.act.problem.set(undefined);
    this.said.set(undefined);
    this.open.set(what && { id, what });
    this.focus(what ? 'comment-sure' : `comment-ask-${id}`);
  }

  protected go({ id }: Comment): void {
    const what = this.open()?.what;
    const gone = () => {
      this.open.set(undefined);
      this.remove(id);
    };
    this.act.run(
      what === 'delete' ? deleteComment(this.http, id) : flagComment(this.http, id),
      () => {
        if (what === 'delete') {
          this.said.set('commentDeleted');
          gone();
          return;
        }
        this.mine.update((m) => ({ own: m?.own ?? [], flagged: [...(m?.flagged ?? []), id] }));
        this.open.set(undefined);
        this.focus(`comment-${id}`);
      },
      (error) => {
        if (isLost(error)) this.act.problem.set({ text: 'voteNotSent' });
        else if (reasonOf(error) === 'NO_COMMENT') gone();
      },
    );
  }

  /** The keyboard goes on from the next one. */
  private remove(id: number): void {
    const at = this.comments()?.findIndex((c) => c.id === id) ?? -1;
    this.page.update(
      (shown) => shown && { ...shown, comments: shown.comments.filter((c) => c.id !== id) },
    );
    const next = this.comments()?.[at] ?? this.comments()?.at(-1);
    this.focus(`comment-${next?.id}`, 'comments');
  }
}
