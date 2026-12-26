import { Component, computed, inject, input, output } from '@angular/core';
import { type Report, metres } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';
import { KINDS, stateOf } from '../shared/kinds';
import { NEARBY } from '../shared/locate';
import type { Spot } from '../shared/street-map';
import { Times } from '../shared/times';

/** "Is it this one?": the warnings of the same type close to the pin. */
@Component({
  selector: 'app-near-list',
  imports: [Icon],
  template: `
    <h2 id="near" tabindex="-1">{{ t().sameNearby }}</h2>
    <ul class="warnings">
      @for (r of cards(); track r.id) {
        <li class="card warning" [class.confirmed]="r.state === 'CONFIRMED'">
          <app-icon class="warning-type" [name]="r.icon" />
          <div>
            <h3>{{ t()[r.name] }}</h3>
            <p class="near-where">
              <span>{{ r.away }}</span>
              <time [attr.datetime]="r.postedAt">{{ times.ago(r.postedAt, now()) }}</time>
            </p>
          </div>
          @if (r.sample) {
            <span class="sample">{{ t().sample }}</span>
          }
          <p class="warning-facts">
            <span class="state" [class.confirmed]="r.state === 'CONFIRMED'"
              ><app-icon [name]="r.look.icon" />{{ t()[r.look.name] }}</span
            >
            <span>{{ i18n.count(t().confirmedBy, r.confirmations) }}</span>
          </p>
          @if (r.mine) {
            <p class="near-why">{{ t().nearMine }}</p>
          } @else if (r.far) {
            <p class="near-why">{{ t().nearFar }}</p>
          } @else {
            <button
              type="button"
              class="button"
              [attr.aria-disabled]="busy()"
              (click)="yes.emit(r.id)"
            >
              <app-icon name="check" />{{ t().nearYes }}
            </button>
          }
        </li>
      }
    </ul>
    <div class="buttons">
      <button type="button" class="button second" [attr.aria-disabled]="busy()" (click)="no.emit()">
        {{ t().nearNo }}
      </button>
      <button type="button" class="link" (click)="back.emit()">{{ t().cancel }}</button>
    </div>
  `,
})
export class NearList {
  /** Nearest first. */
  readonly reports = input.required<readonly Report[]>();
  /** The ones of this person, which they cannot confirm. */
  readonly own = input.required<readonly number[]>();
  readonly pin = input.required<Spot>();
  readonly me = input.required<Spot>();
  readonly now = input.required<number>();
  readonly busy = input(false);
  readonly yes = output<number>();
  readonly no = output();
  readonly back = output();

  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly times = inject(Times);
  protected readonly cards = computed(() => {
    const at = ([latitude, longitude]: Spot) => ({ latitude, longitude });
    return this.reports().map((r) => ({
      ...r,
      ...KINDS[r.type],
      look: stateOf(r),
      mine: this.own().includes(r.id),
      far: metres(at(this.me()), r) > NEARBY,
      away: this.i18n.count(
        this.t().nearAway,
        Math.max(10, Math.round(metres(at(this.pin()), r) / 10) * 10),
      ),
    }));
  });
}
