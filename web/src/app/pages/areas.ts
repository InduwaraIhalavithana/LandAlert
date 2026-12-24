import { Component, computed, inject, signal } from '@angular/core';
import { divisionsResource, nameOf, search } from '../api/divisions';
import { I18n } from '../i18n/i18n';
import { Icon } from '../shared/icon';

@Component({ selector: 'app-areas', imports: [Icon], templateUrl: './areas.html' })
export class Areas {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly divisions = divisionsResource();
  protected readonly text = signal('');

  /** In the alphabetical order of the chosen language. */
  protected readonly shown = computed(() => {
    const all = this.divisions.hasValue() ? this.divisions.value() : [];
    const language = this.i18n.language();
    return search(all, this.text())
      .map((d) => ({ code: d.code, name: nameOf(d, language) }))
      .sort((a, b) => a.name.localeCompare(b.name, language));
  });
}
