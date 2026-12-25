import type { HttpResourceRef } from '@angular/common/http';
import { Component, inject, input } from '@angular/core';
import { I18n } from '../i18n/i18n';
import { Icon } from './icon';

/** The card shown while something is loading, or when the server did not answer. Empty once it is there. */
@Component({
  selector: 'app-waiting',
  imports: [Icon],
  template: `
    @if (on().isLoading()) {
      <div class="card status" role="status">
        <app-icon class="spin" name="refresh" />
        <p>
          <strong>{{ t().statusLoading }}</strong>
        </p>
      </div>
    } @else if (on().error()) {
      <div class="card status" role="alert">
        <app-icon name="alert" />
        <p>
          <strong>{{ t().statusDown }}</strong>{{ t().statusDownText }}
        </p>
        <button type="button" class="button" (click)="on().reload()">{{ t().retry }}</button>
      </div>
    }
  `,
})
export class Waiting {
  readonly on = input.required<Pick<HttpResourceRef<unknown>, 'isLoading' | 'error' | 'reload'>>();
  protected readonly t = inject(I18n).t;
}
