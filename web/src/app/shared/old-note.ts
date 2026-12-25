import { Component, computed, inject } from '@angular/core';
import { Reports } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { Icon } from './icon';
import { Times } from './times';

/** Says how old the warnings are when they are no longer kept up to date. */
@Component({
  selector: 'app-old-note',
  imports: [Icon],
  template: `
    <div role="status">
      @if (text(); as text) {
        <p class="card said old"><app-icon name="refresh" />{{ text }}</p>
      }
    </div>
  `,
})
export class OldNote {
  private readonly reports = inject(Reports);
  private readonly times = inject(Times);
  private readonly t = inject(I18n).t;
  protected readonly text = computed(() => {
    const since = this.reports.oldSince();
    return (
      since && this.t().lastUpdated.replace('{time}', this.times.short(since, this.reports.now()))
    );
  });
}
