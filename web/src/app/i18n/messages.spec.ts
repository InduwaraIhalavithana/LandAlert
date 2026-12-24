import { MESSAGES } from './i18n';
import { en, type Messages } from './en';

const keys = Object.keys(en) as (keyof Messages)[];
const slots = (text: string) => text.match(/\{\w+\}/g) ?? [];

describe.each([
  ['si', /\p{Script=Sinhala}/u, /\p{Script=Tamil}/u],
  ['ta', /\p{Script=Tamil}/u, /\p{Script=Sinhala}/u],
] as const)('%s messages', (language, own, other) => {
  // A missing key already fails the build, because each file has the type of the English one.
  it.each(keys)('%s is translated and keeps its {slots}', (key) => {
    const text = MESSAGES[language][key];
    expect(text).toMatch(own);
    expect(text).not.toMatch(other);
    expect(slots(text)).toEqual(slots(en[key]));
  });
});
