import { Component, input } from '@angular/core';
import { Icon } from './icon';

/** What went wrong, read out as soon as it appears. */
@Component({
  selector: 'app-trouble',
  imports: [Icon],
  template: `
    <div role="alert">
      @if (text()) {
        <p class="problem"><app-icon name="alert" />{{ text() }}</p>
      }
    </div>
  `,
})
export class Trouble {
  readonly text = input<string>();
}
