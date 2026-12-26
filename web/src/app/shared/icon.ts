import { Component, input } from '@angular/core';
import address from '../../styles/icons.svg';

/** The address has a hash, so the browser keeps the file: new icons also show without internet. */
export const ICONS = new URL(address, document.baseURI).pathname;

/** An icon from src/styles/icons.svg. Always decoration: the text beside it, or the button's label, says the meaning. */
@Component({
  selector: 'app-icon',
  template: `<svg class="icon" aria-hidden="true">
    <use [attr.href]="icons + '#' + name()" />
  </svg>`,
})
export class Icon {
  readonly name = input.required<string>();
  protected readonly icons = ICONS;
}
