import { httpResource, type HttpResourceRef } from '@angular/common/http';
import type { Language } from '../i18n/i18n';
import type { components } from './schema';

export type Division = Required<components['schemas']['Division']>;

/** Call it where a component is created. The page shows its loading, error and ready states. */
export function divisionsResource(): HttpResourceRef<Division[] | undefined> {
  return httpResource<Division[]>(() => '/api/v1/divisions');
}

export function nameOf(division: Division, language: Language): string {
  return { en: division.nameEn, si: division.nameSi, ta: division.nameTa }[language];
}

const plain = (text: string) =>
  text
    .normalize('NFC')
    .toLowerCase()
    .replace(/[^\p{L}\p{M}\p{N}]/gu, '');

/** Finds a name in any of the three languages, whatever the capitals, spaces and hyphens. Names that start with the text come first. */
export function search(divisions: Division[], text: string): Division[] {
  const wanted = plain(text);
  const names = (d: Division) => [d.nameEn, d.nameSi, d.nameTa].map(plain);
  const starts = (d: Division) => names(d).some((name) => name.startsWith(wanted));
  const found = divisions.filter((d) => names(d).some((name) => name.includes(wanted)));
  return [...found.filter(starts), ...found.filter((d) => !starts(d))];
}
