import { Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { type Division, nameOf } from '../api/divisions';
import type { Report } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { Icon } from './icon';
import { KINDS, stateOf } from './kinds';
import { Times } from './times';

/** Warnings as cards. Each one opens its own page. */
@Component({
  selector: 'app-warning-list',
  imports: [Icon, RouterLink],
  template: `
    <ul class="warnings">
      @for (w of cards(); track w.id) {
        <li class="card warning" [class.confirmed]="w.confirmed">
          <app-icon class="warning-type" [name]="w.icon" />
          <div>
            <h3>
              <a [routerLink]="['/warnings', w.id]">{{ w.name }}</a>
            </h3>
            <p>
              @if (w.areas) {
                {{ w.areas }} ·
              }
              <time [attr.datetime]="w.postedAt">{{ times.ago(w.postedAt, now()) }}</time>
            </p>
          </div>
          @if (w.sample) {
            <span class="sample">{{ t().sample }}</span>
          }
          <p class="warning-facts">
            <span class="state" [class.confirmed]="w.confirmed"
              ><app-icon [name]="w.state.icon" />{{ t()[w.state.name] }}</span
            >
            <span>{{ i18n.count(t().confirmedBy, w.confirmations) }}</span>
          </p>
        </li>
      }
    </ul>
  `,
})
export class WarningList {
  readonly reports = input.required<readonly Report[]>();
  readonly divisions = input.required<readonly Division[]>();
  readonly now = input.required<number>();

  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly times = inject(Times);
  protected readonly cards = computed(() => {
    const language = this.i18n.language();
    const names = new Map(this.divisions().map((d) => [d.code, nameOf(d, language)]));
    return this.reports().map((r) => ({
      ...r,
      icon: KINDS[r.type].icon,
      name: this.t()[KINDS[r.type].name],
      areas: r.areas.map((code) => names.get(code) ?? '').join(', '),
      confirmed: r.state === 'CONFIRMED',
      state: stateOf(r),
    }));
  });
}
