import { Component, input } from '@angular/core';

/** An icon from public/icons.svg. Always decoration: the text beside it, or the button's label, says the meaning. */
@Component({
  selector: 'app-icon',
  template: `<svg class="icon" aria-hidden="true">
    <use [attr.href]="'/icons.svg#' + name()" />
  </svg>`,
})
export class Icon {
  readonly name = input.required<string>();
}
