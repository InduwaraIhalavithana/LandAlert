import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import { type AlertAbout, alertUrl, approveAlert } from '../api/admin';
import { isLost } from '../api/problem';
import type { Report } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { focusing } from '../shared/focus';
import { Icon } from '../shared/icon';
import { sending } from '../shared/sending';
import { Trouble } from '../shared/trouble';

/** For the admin only: send the alert before three people have confirmed the warning. */
@Component({
  selector: 'app-warning-push',
  imports: [Icon, Trouble],
  template: `
    @if (state() === 'POSSIBLE' || state() === 'SENT' || send.problem()) {
      <section class="card vote" aria-labelledby="push">
        <h2 id="push" tabindex="-1">{{ t().pushTitle }}</h2>
        <div role="status">
          @if (state() === 'SENT') {
            <p class="vote-said"><app-icon name="check" />{{ t().pushSent }}</p>
          }
        </div>
        @if (state() === 'POSSIBLE') {
          @if (open()) {
            <div class="sure">
              <p id="push-sure" tabindex="-1">
                <strong>{{ t().pushSure }}</strong> {{ t().pushSureText }}
              </p>
              <div class="buttons">
                <button
                  type="button"
                  class="button"
                  [attr.aria-disabled]="send.busy()"
                  (click)="approve()"
                >
                  <app-icon name="alert" />{{ send.busy() ? t().wait : t().pushNow }}
                </button>
                <button type="button" class="button second" (click)="show(false)">
                  {{ t().cancel }}
                </button>
              </div>
            </div>
          } @else {
            <p class="hint">{{ t().pushText }}</p>
            <button type="button" class="button second" id="push-ask" (click)="show(true)">
              <app-icon name="alert" />{{ t().pushNow }}
            </button>
          }
        }
        <app-trouble [text]="send.problemText()" />
      </section>
    }
  `,
})
export class WarningPush {
  readonly report = input.required<Report>();

  protected readonly t = inject(I18n).t;
  protected readonly send = sending();
  protected readonly open = signal(false);
  /** Asked again when the votes change: the third confirmation sends the alert by itself. */
  private readonly about = computed(() => {
    const { id, state, confirmations } = this.report();
    return `${id} ${state} ${confirmations}`;
  });
  private readonly alert = httpResource<AlertAbout>(() => alertUrl(this.about().split(' ')[0]));
  protected readonly state = computed(() =>
    this.alert.hasValue() ? this.alert.value().state : undefined,
  );
  private readonly http = inject(HttpClient);
  private readonly focus = focusing();

  protected show(open: boolean): void {
    if (this.send.busy()) return;
    this.send.problem.set(undefined);
    this.open.set(open);
    this.focus(open ? 'push-sure' : 'push-ask');
  }

  protected approve(): void {
    this.send.run(
      approveAlert(this.http, this.report().id),
      () => {
        this.open.set(false);
        this.alert.set({ state: 'SENT' });
        this.focus('push');
      },
      // Refused: the warning changed meanwhile. Lost: the question stays open, and sending it again does no harm.
      (error) => {
        if (isLost(error)) return;
        this.open.set(false);
        this.alert.reload();
        this.focus('push');
      },
    );
  }
}
