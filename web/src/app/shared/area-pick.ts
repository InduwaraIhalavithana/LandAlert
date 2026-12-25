import {
  Component,
  type ElementRef,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { type Division, nameOf, search } from '../api/divisions';
import { I18n } from '../i18n/i18n';
import { Icon } from './icon';

const MOST = 6;

/** Type part of a name in any language, then press one of the areas found. */
@Component({
  selector: 'app-area-pick',
  host: { class: 'search' },
  imports: [Icon],
  template: `
    <label for="area">{{ label() }}</label>
    <div class="search-box">
      <app-icon name="search" />
      <input
        #box
        id="area"
        type="search"
        autocomplete="off"
        maxlength="60"
        [value]="text()"
        (input)="text.set(box.value)"
        (keydown.enter)="first($event)"
      />
    </div>
    <p class="hidden" role="status">
      {{ text().trim() ? i18n.count(t().areasFound, found().length) : '' }}
    </p>
    @if (choices().length) {
      <ul class="choices">
        @for (choice of choices(); track choice.code) {
          <li>
            <button
              type="button"
              [attr.aria-pressed]="picked() === choice.code"
              (click)="pick.emit(choice.code)"
            >
              {{ choice.name }}
            </button>
          </li>
        }
      </ul>
    } @else if (text().trim()) {
      <p>{{ t().areasNone }}</p>
    }
  `,
})
export class AreaPick {
  readonly label = input.required<string>();
  readonly divisions = input.required<Division[]>();
  readonly picked = input<string>();
  readonly pick = output<string>();

  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly text = signal('');
  protected readonly found = computed(() =>
    this.text().trim() ? search(this.divisions(), this.text()) : [],
  );
  protected readonly choices = computed(() =>
    this.found()
      .slice(0, MOST)
      .map((d) => ({ code: d.code, name: nameOf(d, this.i18n.language()) })),
  );

  private readonly box = viewChild.required<ElementRef<HTMLInputElement>>('box');

  clear(): void {
    this.text.set('');
  }

  focus(): void {
    this.box().nativeElement.focus();
  }

  /** Enter takes the first one, and does not send the form around it. */
  protected first(event: Event): void {
    event.preventDefault();
    const first = this.choices()[0];
    if (first) this.pick.emit(first.code);
  }
}
