import { Component, computed, inject, input } from '@angular/core';
import { I18n } from '../i18n/i18n';
import { Icon } from './icon';
import type { CallNumber } from './kinds';

/** Big buttons that call. */
@Component({
  selector: 'app-calls',
  imports: [Icon],
  template: `
    <ul class="call-list">
      @for (call of calls(); track call.number) {
        <li>
          <a [href]="'tel:' + call.number"
            ><app-icon name="phone" /><strong>{{ call.number }}</strong
            ><span>{{ call.name }}</span></a
          >
        </li>
      }
    </ul>
  `,
})
export class Calls {
  readonly numbers = input.required<readonly CallNumber[]>();
  private readonly t = inject(I18n).t;
  protected readonly calls = computed(() => {
    const t = this.t();
    const names = { 117: t.number117, 119: t.number119, 1990: t.number1990, 110: t.number110 };
    return this.numbers().map((number) => ({ number, name: names[number] }));
  });
}
