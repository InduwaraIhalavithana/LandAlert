import { en, type Messages } from './en';
import { si } from './si';
import { ta } from './ta';

const keys = Object.keys(en) as (keyof Messages)[];
const slots = (text: string) => text.match(/\{\w+\}/g) ?? [];

describe.each([
  ['si', si, /\p{Script=Sinhala}/u, /\p{Script=Tamil}/u],
  ['ta', ta, /\p{Script=Tamil}/u, /\p{Script=Sinhala}/u],
] as const)('%s messages', (_language, texts, own, other) => {
  // A missing key already fails the build, because each file has the type of the English one.
  it.each(keys)('%s is translated and keeps its {slots}', (key) => {
    const text = texts[key];
    expect(text).toMatch(own);
    expect(text).not.toMatch(other);
    expect(slots(text)).toEqual(slots(en[key]));
  });
});

describe.each([
  ['en', en],
  ['si', si],
  ['ta', ta],
] as const)('%s help', (_language, texts) => {
  it('names buttons and pages as they are written on them', () => {
    expect(texts.a1).toContain(texts.warningsTitle);
    expect(texts.a1).toContain(texts.navPlaces);
    expect(texts.a1).toContain(texts.sample);
    expect(texts.notYetText).toContain(texts.sample);
    expect(texts.placesSoonText).toContain(texts.warningsTitle);
    expect(texts.a7).toContain(texts.navPlaces);
    expect(texts.a8).toContain(texts.newCode);
    expect(texts.a9).toContain(texts.accountTitle);
    expect(texts.a9).toContain(texts.deleteTitle);
  });
});
