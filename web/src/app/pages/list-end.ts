import { Component, inject, input, output } from '@angular/core';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';
import type { Sending } from '../shared/sending';
import { Trouble } from '../shared/trouble';

/** What stands below a list of the admin: loading, what went wrong, the button for older ones, or that there is nothing. */
@Component({
  selector: 'app-list-end',
  imports: [Icon, Trouble],
  template: `
    <app-trouble [text]="send().problemText()" />
    @if (empty() && send().busy()) {
      <div class="card status" role="status">
        <app-icon class="spin" name="refresh" />
        <p>
          <strong>{{ t().statusLoading }}</strong>
        </p>
      </div>
    } @else if (empty() && send().problem()) {
      <button type="button" class="button" (click)="wanted.emit()">{{ t().retry }}</button>
    } @else if (more()) {
      <button
        type="button"
        class="button"
        [attr.aria-disabled]="send().busy()"
        (click)="wanted.emit()"
      >
        {{ send().busy() ? t().wait : t().adminOlder }}
      </button>
    } @else if (empty() && none()) {
      <p class="card adm-none" id="none" tabindex="-1">
        <app-icon name="check" /><strong>{{ none() }}</strong>
      </p>
    }
  `,
})
export class ListEnd {
  readonly send = input.required<Pick<Sending, 'busy' | 'problem' | 'problemText'>>();
  readonly empty = input.required<boolean>();
  readonly more = input(false);
  /** Said when there is nothing at all. */
  readonly none = input<string>();
  readonly wanted = output();
  protected readonly t = inject(I18n).t;
}
