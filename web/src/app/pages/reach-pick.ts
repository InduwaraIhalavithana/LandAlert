import { Component, computed, inject, input, model } from '@angular/core';
import { REACHES, type Reach } from '../api/places';
import { I18n } from '../i18n/i18n';

/** How near a warning must be: 3, 5 or 10 km, or anywhere in the area. */
@Component({
  selector: 'app-reach-pick',
  template: `
    <fieldset class="pick">
      <legend>{{ t().reachTitle }}</legend>
      <div class="pills">
        @for (choice of choices(); track choice.reach) {
          <label>
            <input
              type="radio"
              [name]="name()"
              [checked]="value() === choice.reach"
              (change)="value.set(choice.reach)"
            />
            <span>{{ choice.text }}</span>
          </label>
        }
      </div>
    </fieldset>
  `,
})
export class ReachPick {
  readonly name = input.required<string>();
  readonly value = model.required<Reach>();
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly choices = computed(() =>
    REACHES.map((reach) => ({
      reach,
      text: reach === 'AREA' ? this.t().reachArea : this.i18n.count(this.t().km, Number(reach)),
    })),
  );
}
