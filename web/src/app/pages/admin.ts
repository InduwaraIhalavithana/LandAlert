import { NgTemplateOutlet } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import {
  Component,
  type ElementRef,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { Account } from '../api/account';
import { ACTIONS, type LogEntry, logPage } from '../api/admin';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';
import { sending } from '../shared/sending';
import { SignInForm } from '../shared/sign-in-form';
import { Times } from '../shared/times';
import { Trouble } from '../shared/trouble';
import { Waiting } from '../shared/waiting';

/** Sign-in and log of the one admin. The server decides who that is; this page only shows what it is given. */
@Component({
  selector: 'app-admin',
  host: { class: 'wrap' },
  imports: [Icon, NgTemplateOutlet, SignInForm, Trouble, Waiting],
  templateUrl: './admin.html',
})
export class Admin {
  protected readonly t = inject(I18n).t;
  protected readonly times = inject(Times);
  protected readonly actions = ACTIONS;
  protected readonly account = inject(Account);
  protected readonly who = this.account.who;
  protected readonly send = sending();
  protected readonly entries = signal<LogEntry[]>([]);
  protected readonly more = signal(false);

  private readonly http = inject(HttpClient);
  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

  constructor() {
    effect(() => {
      const admin = this.who()?.admin;
      untracked(() => {
        if (admin) return this.load();
        this.entries.set([]);
        this.more.set(false);
      });
    });
  }

  /** The form or the button that was pressed is gone, so the keyboard goes on from the heading. */
  protected toTop(): void {
    this.heading().nativeElement.focus();
  }

  protected leave(): void {
    this.send.run(this.account.signOut(), () => this.toTop());
  }

  /** The newest lines, or the ones after the last line shown. */
  protected load(before?: number): void {
    this.send.run(logPage(this.http, before), (page) => {
      this.entries.update((shown) => (before ? [...shown, ...page.entries] : page.entries));
      this.more.set(page.more);
    });
  }
}
