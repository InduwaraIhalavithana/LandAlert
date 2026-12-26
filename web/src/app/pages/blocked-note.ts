import { Component, inject, input } from '@angular/core';
import type { myStanding } from '../api/mine';
import { Reports } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';
import { KINDS } from '../shared/kinds';
import { Times } from '../shared/times';

/** Tells a person who may no longer post or vote why. */
@Component({
  selector: 'app-blocked-note',
  imports: [Icon],
  template: `
    <div class="panel">
      <app-icon name="lock" />
      <div>
        <strong>{{ t().blockedTitle }}</strong>
        <p>{{ t().blocked }}</p>
        <ul>
          @for (strike of standing().strikes; track $index) {
            <li>
              {{ t()[kinds[strike.type].name] }},
              <time [attr.datetime]="strike.postedAt">{{
                times.short(strike.postedAt, reports.now())
              }}</time>
            </li>
          }
        </ul>
        <p>{{ t().blockedStill }}</p>
      </div>
    </div>
  `,
})
export class BlockedNote {
  readonly standing =
    input.required<NonNullable<ReturnType<ReturnType<typeof myStanding>['value']>>>();
  protected readonly t = inject(I18n).t;
  protected readonly times = inject(Times);
  protected readonly reports = inject(Reports);
  protected readonly kinds = KINDS;
}
