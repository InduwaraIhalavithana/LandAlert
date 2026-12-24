import { DOCUMENT, Injectable, effect, inject, signal } from '@angular/core';
import { remember } from './storage';

@Injectable({ providedIn: 'root' })
export class Theme {
  private readonly root = inject(DOCUMENT).documentElement;
  readonly dark = signal(this.root.dataset['theme'] === 'dark');

  constructor() {
    effect(() => (this.root.dataset['theme'] = this.dark() ? 'dark' : 'light'));
  }

  toggle(): void {
    this.dark.update((d) => !d);
    remember('theme', this.dark() ? 'dark' : 'light');
  }
}
