import { Component, ElementRef, computed, inject, signal, viewChild } from '@angular/core';
import { divisionsResource, nameOf, search } from '../api/divisions';
import { I18n } from '../i18n/i18n';
import { AreaMap } from '../shared/area-map';
import { Icon } from '../shared/icon';
import { Waiting } from '../shared/waiting';

@Component({
  selector: 'app-areas',
  host: { class: 'wrap' },
  imports: [AreaMap, Icon, Waiting],
  templateUrl: './areas.html',
})
export class Areas {
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly divisions = divisionsResource();
  protected readonly text = signal('');
  private readonly box = viewChild<ElementRef<HTMLInputElement>>('box');

  /** In the alphabetical order of the chosen language. */
  protected readonly shown = computed(() => {
    const all = this.divisions.hasValue() ? this.divisions.value() : [];
    const language = this.i18n.language();
    return search(all, this.text())
      .map((d) => ({ code: d.code, name: nameOf(d, language) }))
      .sort((a, b) => a.name.localeCompare(b.name, language));
  });

  /** Before anything is typed, no area is lit. */
  protected readonly lit = computed(
    () => new Set(this.text().trim() ? this.shown().map((a) => a.code) : []),
  );

  protected find(code: string | undefined): void {
    const area = this.divisions.value()?.find((d) => d.code === code);
    if (area) this.text.set(nameOf(area, this.i18n.language()));
  }

  protected clear(): void {
    this.text.set('');
    this.box()?.nativeElement.focus();
  }
}
