import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { I18n } from '../i18n/i18n';
import { Icon } from './icon';
import { Kept } from './kept';
import { KINDS } from './kinds';

/** On every page: a warning still waits on this device. */
@Component({
  selector: 'app-kept-bar',
  imports: [Icon, RouterLink],
  template: `
    <div class="kept-bar" role="status">
      @if (kept.post(); as post) {
        <p class="wrap">
          <app-icon name="no-signal" />
          <span
            ><strong>{{ t().keptTitle }}: {{ t()[kinds[post.type].name] }}.</strong>
            {{ kept.online() ? t().keptAsk : t().keptOffline }}</span
          >
          <a class="button second" routerLink="/warnings/new">{{ t().keptLook }}</a>
        </p>
      }
    </div>
  `,
})
export class KeptBar {
  protected readonly t = inject(I18n).t;
  protected readonly kept = inject(Kept);
  protected readonly kinds = KINDS;
}
