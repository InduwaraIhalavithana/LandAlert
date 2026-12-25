import { Component, computed, inject, input, signal } from '@angular/core';
import type { Division } from '../api/divisions';
import { type Place, reaches } from '../api/places';
import { Reports } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';
import { WarningList } from '../shared/warning-list';

/** Few at first, so that five places still fit on a page. */
const FIRST = 3;
const STEP = 30;

/** The warnings of one saved place. Says nothing before the list has arrived: that would look like "no warnings". */
@Component({
  selector: 'app-place-warnings',
  imports: [Icon, WarningList],
  template: `
    @if (here(); as here) {
      @if (here.length) {
        <p class="found-count">{{ i18n.count(t().warningsCount, here.length) }}</p>
        <app-warning-list
          [reports]="shown()"
          [divisions]="divisions()"
          [now]="reports.now()"
          [from]="place().reach === 'AREA' ? undefined : place()"
        />
        @if (shown().length < here.length) {
          <button
            type="button"
            class="button second"
            [attr.aria-label]="t().warningsMore + ': ' + place().name"
            (click)="more()"
          >
            <app-icon name="plus" />{{ t().warningsMore }}
          </button>
        }
      } @else {
        <p class="none">
          <strong>{{ t().noWarnings }}</strong> {{ t().noWarningsText }}
        </p>
      }
    }
  `,
})
export class PlaceWarnings {
  readonly place = input.required<Place>();
  readonly divisions = input.required<readonly Division[]>();

  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  /** The page watches the list, so it is only read here. */
  protected readonly reports = inject(Reports);
  private readonly most = signal(FIRST);

  /** In the server's order: confirmed ones first, then the newest. */
  protected readonly here = computed(() =>
    this.reports.all()?.filter((r) => reaches(this.place(), r)),
  );
  protected readonly shown = computed(() => this.here()?.slice(0, this.most()) ?? []);

  protected more(): void {
    this.most.update((n) => (n < STEP ? STEP : n + STEP));
  }
}
