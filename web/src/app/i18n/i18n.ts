import { DOCUMENT, Injectable, inject, signal } from '@angular/core';
import { remember } from '../shared/storage';
import type { Messages } from './en';

export const LANGUAGES = ['en', 'si', 'ta'] as const;
export type Language = (typeof LANGUAGES)[number];

/** Each language is a file of its own, so a visitor loads only the chosen one. Import the texts nowhere else, only their type. */
const LOAD: Record<Language, () => Promise<Messages>> = {
  en: () => import('./en').then((m) => m.en),
  si: () => import('./si').then((m) => m.si),
  ta: () => import('./ta').then((m) => m.ta),
};

/** The language changes without a page load, so typed text, scroll position and theme stay. */
@Injectable({ providedIn: 'root' })
export class I18n {
  private readonly root = inject(DOCUMENT).documentElement;
  private readonly texts = signal<Messages | undefined>(undefined);
  private wanted: Language = 'en';

  readonly language = signal<Language>('en');
  /** The texts of a newly chosen language did not arrive, so the old one stays. */
  readonly failed = signal(false);

  /** Ready before the first page is drawn: see start(). */
  readonly t = (): Messages => {
    const texts = this.texts();
    if (!texts) throw new Error('The texts are not loaded yet');
    return texts;
  };

  /** Loads the first language. theme.js has already set <html lang> from the saved choice. */
  start(): Promise<void> {
    return this.load(LANGUAGES.find((l) => l === this.root.lang) ?? 'en');
  }

  async use(language: Language): Promise<void> {
    try {
      await this.load(language);
      if (this.wanted === language) remember('lang', language);
    } catch (error) {
      console.error(`Could not load the language "${language}"`, error);
      if (this.wanted === language) this.failed.set(true);
    }
  }

  count(message: string, count: number): string {
    return message.replace('{count}', new Intl.NumberFormat(this.language()).format(count));
  }

  /** After two quick clicks the last one wins, whichever file comes first. */
  private async load(language: Language): Promise<void> {
    this.wanted = language;
    this.failed.set(false);
    const texts = await LOAD[language]();
    if (this.wanted !== language) return;
    this.texts.set(texts);
    this.language.set(language);
    this.root.lang = language;
  }
}
