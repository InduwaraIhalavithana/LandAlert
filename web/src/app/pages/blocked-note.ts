import { Component, inject } from '@angular/core';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';

/** Tells a person that the admin stopped them from posting and voting. */
@Component({
  selector: 'app-blocked-note',
  imports: [Icon],
  template: `
    <div class="panel">
      <app-icon name="lock" />
      <div>
        <strong>{{ t().blockedTitle }}</strong>
        <p>{{ t().blocked }}</p>
        <p>{{ t().blockedStill }}</p>
      </div>
    </div>
  `,
})
export class BlockedNote {
  protected readonly t = inject(I18n).t;
}
