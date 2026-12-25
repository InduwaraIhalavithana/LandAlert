import { Component, type ElementRef, inject, input, model, signal, viewChild } from '@angular/core';
import type { Problem } from '../api/problem';
import { I18n } from '../i18n/i18n';
import { Icon } from './icon';

/** A text box with its label, a hint, and what is wrong with it. */
@Component({
  selector: 'app-field',
  host: { class: 'field' },
  imports: [Icon],
  template: `
    <label [for]="name()">{{ label() }}</label>
    <div class="field-box">
      <input
        #box
        [id]="name()"
        [type]="type() === 'password' && shown() ? 'text' : type()"
        [attr.autocomplete]="autocomplete()"
        [attr.inputmode]="digits() ? 'numeric' : null"
        [attr.maxlength]="most()"
        [attr.aria-invalid]="wrong() ? true : null"
        [attr.aria-describedby]="wrong() ? name() + '-wrong' : hint() ? name() + '-hint' : null"
        autocapitalize="none"
        [attr.spellcheck]="type() === 'text' && !digits() ? null : false"
        [value]="value()"
        (input)="value.set(box.value); wrong.set(undefined)"
      />
      @if (type() === 'password') {
        <button
          type="button"
          class="eye"
          [attr.aria-label]="shown() ? t().lettersHide : t().lettersShow"
          (click)="shown.set(!shown())"
        >
          <app-icon [name]="shown() ? 'eye-off' : 'eye'" />
        </button>
      }
    </div>
    @if (wrong(); as text) {
      <p class="problem" [id]="name() + '-wrong'">
        <app-icon name="alert" />{{ i18n.count(t()[text.text], text.count ?? 0) }}
      </p>
    } @else if (hint()) {
      <p class="hint" [id]="name() + '-hint'">{{ hint() }}</p>
    }
  `,
})
export class Field {
  readonly name = input.required<string>();
  readonly label = input.required<string>();
  readonly type = input<'text' | 'email' | 'password'>('text');
  readonly autocomplete = input('off');
  readonly digits = input(false);
  readonly most = input(200);
  readonly hint = input<string>();
  readonly value = model('');
  /** Set by the form when it is sent, gone as soon as something is typed. */
  readonly wrong = model<Problem | undefined>();

  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly shown = signal(false);
  private readonly box = viewChild.required<ElementRef<HTMLInputElement>>('box');

  focus(): void {
    this.box().nativeElement.focus();
  }
}

/** Shows what is wrong beside each field and goes to the first one. True when all is well. */
export function allRight(...checks: [Field, Problem | false][]): boolean {
  for (const [field, problem] of checks) field.wrong.set(problem || undefined);
  const first = checks.find(([, problem]) => problem);
  first?.[0].focus();
  return !first;
}

/** The same rule as on the server (AccountController.EMAIL), so a typing mistake is said beside the field. */
const EMAIL = /^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}@[A-Za-z0-9-]{1,63}(\.[A-Za-z0-9-]{1,63})+$/;
export const badEmail = (email: string): Problem | false =>
  !EMAIL.test(email.trim()) && { text: 'badEmail' };

/** Length only. The server also refuses the easy ones. */
export const weakWord = (word: string): Problem | false =>
  ([...word].length < 10 || new TextEncoder().encode(word).length > 72) && { text: 'weakWord' };
