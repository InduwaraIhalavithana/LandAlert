import { DOCUMENT, Injectable, computed, effect, inject, signal } from '@angular/core';
import { remember } from '../shared/storage';
import { en, type Messages } from './en';
import { si } from './si';
import { ta } from './ta';

export const LANGUAGES = ['en', 'si', 'ta'] as const;
export type Language = (typeof LANGUAGES)[number];
export const MESSAGES: Record<Language, Messages> = { en, si, ta };

/** The language changes without a page load, so typed text, scroll position and theme stay. */
@Injectable({ providedIn: 'root' })
export class I18n {
  private readonly root = inject(DOCUMENT).documentElement;
  // theme.js has already set <html lang> from the saved choice.
  readonly language = signal<Language>(LANGUAGES.find((l) => l === this.root.lang) ?? 'en');
  readonly t = computed(() => MESSAGES[this.language()]);

  constructor() {
    effect(() => (this.root.lang = this.language()));
  }

  use(language: Language): void {
    this.language.set(language);
    remember('lang', language);
  }

  count(message: string, count: number): string {
    return message.replace('{count}', new Intl.NumberFormat(this.language()).format(count));
  }
}
