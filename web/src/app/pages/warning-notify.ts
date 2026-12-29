import { HttpClient } from '@angular/common/http';
import { Component, computed, inject, input, linkedSignal, output } from '@angular/core';
import { Account } from '../api/account';
import { myFollows, sendFollow } from '../api/mine';
import { type Report, Reports } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';
import { sending } from '../shared/sending';
import { Trouble } from '../shared/trouble';
import { Waiting } from '../shared/waiting';

/** "Notify me": an email when this warning changes. Nothing for a warning that is over, unless it is still on: then it can be stopped. */
@Component({
  selector: 'app-warning-notify',
  imports: [Icon, Trouble, Waiting],
  template: `
    @let who = account.who();
    @if (!reports.oldSince() && (report().state !== 'CLEARED' || on())) {
      <section class="card notify" [attr.aria-label]="t().notify">
        @if (!who) {
          @if (account.session.hasValue()) {
            <p>{{ t().notifyGuest }}</p>
            <button type="button" class="link" (click)="signIn.emit()">{{ t().signIn }}</button>
          }
        } @else {
          <app-waiting [on]="follows" />
          @if (follows.hasValue()) {
            <button
              type="button"
              class="button"
              [class.second]="!on()"
              [attr.aria-pressed]="on()"
              [attr.aria-disabled]="send.busy()"
              aria-describedby="notify-hint"
              (click)="turn()"
            >
              <app-icon [name]="on() ? 'check' : 'mail'" />{{ t().notify }}
            </button>
            <p class="notify-said" role="status">
              @if (send.busy()) {
                {{ t().wait }}
              } @else if (on()) {
                {{ t().notifyOn }}
              } @else if (stopped()) {
                {{ t().notifyStopped }}
              }
            </p>
            <p class="hint" id="notify-hint">{{ t().notifyHint }}</p>
          }
        }
        <app-trouble [text]="send.problemText()" />
      </section>
    }
  `,
})
export class WarningNotify {
  readonly report = input.required<Report>();
  /** The card for voting has the form to sign in. */
  readonly signIn = output();

  private readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly account = inject(Account);
  protected readonly reports = inject(Reports);
  protected readonly send = sending();
  protected readonly follows = myFollows(() => this.account.who()?.email);
  protected readonly on = computed(
    () => this.follows.hasValue() && this.follows.value().includes(this.report().id),
  );
  /** Said once, after pressing. Another warning starts without it. */
  protected readonly stopped = linkedSignal<number, boolean>({
    source: () => this.report().id,
    computation: () => false,
  });

  private readonly http = inject(HttpClient);

  protected turn(): void {
    const { id } = this.report();
    const on = !this.on();
    this.send.run(
      sendFollow(this.http, id, on, this.i18n.language()),
      () => {
        this.follows.update((all) => [...(all ?? []).filter((f) => f !== id), ...(on ? [id] : [])]);
        this.stopped.set(!on);
      },
      // Refused: the warning is over meanwhile, so show it as it is now.
      () => void this.reports.refresh(),
    );
  }
}
