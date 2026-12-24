import { NgTemplateOutlet } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize, type Observable } from 'rxjs';
import {
  ACTIONS,
  type LogEntry,
  type Problem,
  logPage,
  problemOf,
  sessionResource,
  signIn,
  signOut,
} from '../api/admin';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';

/** Sign-in and log of the one admin. The server decides who that is; this page only shows what it is given. */
@Component({
  selector: 'app-admin',
  host: { class: 'wrap' },
  imports: [Icon, NgTemplateOutlet],
  templateUrl: './admin.html',
})
export class Admin {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly actions = ACTIONS;
  protected readonly session = sessionResource();
  protected readonly who = computed(() =>
    this.session.hasValue() ? this.session.value() : undefined,
  );
  protected readonly entries = signal<LogEntry[]>([]);
  protected readonly more = signal(false);
  protected readonly busy = signal(false);
  protected readonly problem = signal<Problem | undefined>(undefined);
  protected readonly problemText = computed(() => {
    const p = this.problem();
    return p && this.i18n.count(this.t()[p.text], p.count ?? 0);
  });

  private readonly http = inject(HttpClient);
  private readonly gone = inject(DestroyRef);
  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');
  private readonly clock = computed(() => {
    const language = this.i18n.language();
    // Chrome knows no Sinhala dates and would show English ones. Swedish writes 2026-12-24 14:45, without words.
    const [locale, dateStyle] =
      language === 'si' ? (['sv', 'short'] as const) : ([language, 'medium'] as const);
    return new Intl.DateTimeFormat(locale, {
      dateStyle,
      timeStyle: 'short',
      timeZone: 'Asia/Colombo',
    });
  });

  constructor() {
    effect(() => {
      if (this.who()?.admin) untracked(() => this.load());
    });
  }

  protected time(at: string): string {
    return this.clock().format(new Date(at));
  }

  protected enter(email: string, password: HTMLInputElement): void {
    this.run(
      signIn(this.http, email, password.value),
      (session) => {
        this.session.set(session);
        this.heading().nativeElement.focus();
      },
      () => (password.value = ''),
    );
  }

  protected leave(): void {
    this.run(signOut(this.http), () => this.signedOut());
  }

  /** The newest lines, or the ones after the last line shown. */
  protected load(before?: number): void {
    this.run(
      logPage(this.http, before),
      (page) => {
        this.entries.update((shown) => (before ? [...shown, ...page.entries] : page.entries));
        this.more.set(page.more);
      },
      // Signed out meanwhile, on another device or by a new password.
      (error) => {
        if (error instanceof HttpErrorResponse && error.status === 401) this.signedOut();
      },
    );
  }

  private signedOut(): void {
    this.entries.set([]);
    this.more.set(false);
    this.problem.set(undefined);
    this.session.set({ admin: false });
    this.heading().nativeElement.focus();
  }

  /** One request at a time, so a double click sends one. */
  private run<T>(
    request: Observable<T>,
    done: (answer: T) => void,
    failed?: (error: unknown) => void,
  ): void {
    if (this.busy()) return;
    this.busy.set(true);
    this.problem.set(undefined);
    request
      .pipe(
        takeUntilDestroyed(this.gone),
        finalize(() => this.busy.set(false)),
      )
      .subscribe({
        next: (answer) => {
          this.busy.set(false);
          done(answer);
        },
        error: (error: unknown) => {
          this.problem.set(problemOf(error));
          failed?.(error);
        },
      });
  }
}
