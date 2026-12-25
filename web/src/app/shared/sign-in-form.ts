import { Component, inject, input, output, signal, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Account } from '../api/account';
import { I18n } from '../i18n/i18n';
import { Field, allRight, badEmail } from './field';
import { sending } from './sending';
import { Trouble } from './trouble';

@Component({
  selector: 'app-sign-in-form',
  imports: [Field, RouterLink, Trouble],
  template: `
    @if (account.note(); as note) {
      <p class="card said" role="status">{{ t()[note] }}</p>
    }
    <form class="card form" novalidate (submit)="enter(); $event.preventDefault()">
      <app-field
        #email
        name="email"
        type="email"
        autocomplete="username"
        [most]="254"
        [label]="t().email"
        [(value)]="address"
      />
      <app-field
        #word
        name="word"
        type="password"
        autocomplete="current-password"
        [label]="t().signInWord"
        [(value)]="secret"
      />
      <app-trouble [text]="send.problemText()" />
      <button type="submit" class="button" [attr.aria-disabled]="send.busy()">
        {{ send.busy() ? t().wait : t().signIn }}
      </button>
      @if (links()) {
        <p class="form-links">
          <a routerLink="/sign-up">{{ t().signUp }}</a>
          <a routerLink="/new-password">{{ t().forgot }}</a>
        </p>
      }
    </form>
  `,
})
export class SignInForm {
  /** The admin's page has none: the admin account is not made or reset here. */
  readonly links = input(true);
  readonly done = output();

  protected readonly t = inject(I18n).t;
  protected readonly account = inject(Account);
  protected readonly send = sending();
  protected readonly address = signal('');
  protected readonly secret = signal('');
  private readonly email = viewChild.required<Field>('email');
  private readonly word = viewChild.required<Field>('word');

  protected enter(): void {
    const right = allRight(
      [this.email(), badEmail(this.address())],
      [this.word(), !this.secret() && { text: 'noWord' }],
    );
    if (!right) return;
    this.send.run(
      this.account.signIn(this.address().trim(), this.secret()),
      () => this.done.emit(),
      () => this.secret.set(''),
    );
  }
}
