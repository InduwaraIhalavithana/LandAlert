import { Component, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { I18n } from '../i18n/i18n';

/** The two lists that wait for the admin. Both links say where one is; the number shows that the other list is not empty. */
@Component({
  selector: 'app-admin-kinds',
  imports: [RouterLink],
  template: `
    <nav class="adm-kinds" [attr.aria-label]="t().viewCheck">
      <a routerLink="/admin" [attr.aria-current]="comments() ? null : 'page'">{{
        t().warningsTitle
      }}</a>
      <a
        routerLink="/admin"
        [queryParams]="{ view: 'comments' }"
        [attr.aria-current]="comments() ? 'page' : null"
        >{{ t().comments }}
        @if (waiting()) {
          ({{ waiting() }})
        }
      </a>
    </nav>
  `,
})
export class AdminKinds {
  /** The list of comments is open, not that of warnings. */
  readonly comments = input(false);
  /** So many reported comments. */
  readonly waiting = input(0);
  protected readonly t = inject(I18n).t;
}
