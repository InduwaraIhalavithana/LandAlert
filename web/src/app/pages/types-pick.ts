import { Component, computed, inject, input, model } from '@angular/core';
import type { Report } from '../api/reports';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';
import { KINDS } from '../shared/kinds';

type Type = Report['type'];
const TYPES = Object.keys(KINDS) as Type[];

/** About which types of warning a place sends alerts. What is saved are the ones that are off. */
@Component({
  selector: 'app-types-pick',
  imports: [Icon],
  template: `
    <fieldset class="pick">
      <legend>{{ t().typesAlert }}</legend>
      <div class="pills">
        @for (type of types(); track type.code) {
          <label>
            <input
              type="checkbox"
              [name]="name()"
              [checked]="!off().includes(type.code)"
              (change)="toggle(type.code)"
            />
            <span><app-icon [name]="type.icon" />{{ type.name }}</span>
          </label>
        }
      </div>
    </fieldset>
  `,
})
export class TypesPick {
  readonly name = input.required<string>();
  readonly off = model.required<readonly string[]>();
  protected readonly t = inject(I18n).t;
  protected readonly types = computed(() =>
    TYPES.map((code) => ({ code, icon: KINDS[code].icon, name: this.t()[KINDS[code].name] })),
  );

  protected toggle(type: Type): void {
    this.off.update((off) => (off.includes(type) ? off.filter((o) => o !== type) : [...off, type]));
  }
}
