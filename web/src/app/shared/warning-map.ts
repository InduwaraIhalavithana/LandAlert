import { Component, computed, inject, input, linkedSignal, output } from '@angular/core';
import type { Report } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { AreaMap, type Around } from './area-map';
import { Icon } from './icon';

/** The island with a mark for the warnings of each area, what the marks mean, and whether they are only samples. */
@Component({
  selector: 'app-warning-map',
  imports: [AreaMap, Icon],
  template: `
    <div class="island">
      <app-area-map
        [reports]="reports()"
        [lit]="lit()"
        [around]="part()"
        (pick)="pick.emit($event)"
        (closer)="part.set($event)"
      />
      @if (samples()) {
        <p class="sample island-sample">{{ i18n.count(t().samplesHere, samples()) }}</p>
      }
      @if (part()) {
        <button type="button" class="button second" (click)="part.set(undefined)">
          <app-icon name="minus" />{{ t().wholeIsland }}
        </button>
      }
    </div>
    <ul class="legend">
      <li><span class="key confirmed"></span>{{ t().markConfirmed }}</li>
      <li><span class="key"></span>{{ t().markNew }}</li>
      @if (samples()) {
        <li><span class="key made-up"></span>{{ t().markSample }}</li>
      }
    </ul>
  `,
})
export class WarningMap {
  readonly reports = input.required<readonly Report[]>();
  /** The chosen areas, lit up. The map goes to the first. */
  readonly codes = input<readonly string[]>([]);
  readonly pick = output<string | undefined>();

  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly lit = computed(() => new Set(this.codes()));
  protected readonly part = linkedSignal<Around | string | undefined>(() => this.codes()[0]);
  protected readonly samples = computed(() => this.reports().filter((r) => r.sample).length);
}
