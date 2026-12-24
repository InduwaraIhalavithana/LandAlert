import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';

@Component({
  selector: 'app-missing',
  host: { class: 'wrap' },
  imports: [RouterLink, Icon],
  template: `
    <div class="missing">
      <app-icon name="pin" />
      <h1>{{ t().missingTitle }}</h1>
      <p class="lead">{{ t().missingText }}</p>
      <a class="button" routerLink="/">{{ t().goHome }}</a>
    </div>
  `,
})
export class Missing {
  protected readonly t = inject(I18n).t;
}
