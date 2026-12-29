import '../shared/together';
import { NgTemplateOutlet } from '@angular/common';
import { Component, type ElementRef, inject, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { Account } from '../api/account';
import type { Messages } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';
import { sending } from '../shared/sending';
import { SignInForm } from '../shared/sign-in-form';
import { Trouble } from '../shared/trouble';
import { Waiting } from '../shared/waiting';
import { AdminBlocked } from './admin-blocked';
import { AdminComments } from './admin-comments';
import { AdminLog } from './admin-log';
import { AdminReviews } from './admin-reviews';

/** In the address as ?view=, so that reload and the back button keep it. The first one needs no word there. */
const VIEWS: { view: string; icon: string; name: keyof Messages; title: keyof Messages }[] = [
  { view: 'check', icon: 'flag', name: 'viewCheck', title: 'viewCheck' },
  { view: 'hidden', icon: 'eye-off', name: 'viewHidden', title: 'viewHidden' },
  { view: 'blocked', icon: 'lock', name: 'viewBlocked', title: 'viewBlocked' },
  { view: 'log', icon: 'list', name: 'viewLog', title: 'adminLogTitle' },
];

/** The page of the one admin. The server decides who that is; this page only shows what it is given. */
@Component({
  selector: 'app-admin',
  host: { class: 'wrap' },
  imports: [
    AdminBlocked,
    AdminComments,
    AdminLog,
    AdminReviews,
    Icon,
    NgTemplateOutlet,
    RouterLink,
    SignInForm,
    Trouble,
    Waiting,
  ],
  templateUrl: './admin.html',
})
export class Admin {
  protected readonly t = inject(I18n).t;
  protected readonly account = inject(Account);
  protected readonly who = this.account.who;
  protected readonly send = sending();
  protected readonly views = VIEWS;
  /** The other list under "To check" (AdminKinds). It has no button of its own above. */
  protected readonly comments = toSignal(
    inject(ActivatedRoute).queryParamMap.pipe(map((p) => p.get('view') === 'comments')),
  );
  /** Only this one exists, so opening a view always reads it again. */
  protected readonly now = toSignal(
    inject(ActivatedRoute).queryParamMap.pipe(
      map((p) => VIEWS.find((v) => v.view === p.get('view')) ?? VIEWS[0]),
    ),
  );

  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

  /** The form or the button that was pressed is gone, so the keyboard goes on from the heading. */
  protected toTop(): void {
    this.heading().nativeElement.focus();
  }

  protected leave(): void {
    this.send.run(this.account.signOut(), () => this.toTop());
  }
}
