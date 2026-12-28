import { bytes, text } from './push';

describe('the keys of a push address', () => {
  it('come through both ways, in the letters the server wants', () => {
    // With 0xfb 0xff there are a "-" and a "_", and the length needs no "=".
    const key = '-_8AAQ';
    expect([...bytes(key)]).toEqual([0xfb, 0xff, 0, 1]);
    expect(text(bytes(key).buffer)).toBe(key);
  });

  it('are empty text when the browser gives none', () => {
    expect(text(null)).toBe('');
  });
});
