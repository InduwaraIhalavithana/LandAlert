import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { readFileSync } from 'node:fs';
import { TimeoutError } from 'rxjs';
import { isLost, problemOf, REASONS } from './problem';

const answer = (status: number, reason?: string, headers = {}) =>
  problemOf(
    new HttpErrorResponse({
      status,
      error: reason ? { reason, detail: 'English text of the server' } : null,
      headers: new HttpHeaders(headers),
    }),
  );

describe('what the visitor is told', () => {
  it('has a text for every reason word of the server, and for no other', () => {
    const java = readFileSync('../api/src/main/java/lk/warnings/web/Refused.java', 'utf8');
    const words = /enum Reason \{([^}]+)\}/.exec(java)?.[1]?.match(/[A-Z_]+/g) ?? [];
    expect(words.length).toBeGreaterThan(10);
    expect(Object.keys(REASONS).sort()).toEqual(words.sort());
  });

  it('looks at the reason before the status', () => {
    expect(answer(503, 'MAIL_DOWN').text).toBe('mailDown');
    expect(answer(503).text).toBe('statusDown');
    expect(answer(0).text).toBe('statusDown');
    expect(answer(400, 'WEAK_PASSWORD').text).toBe('weakWord');
    expect(answer(400).text).toBe('checkForm');
  });

  it('knows a lost request from a refused one', () => {
    const lost = (status: number) => isLost(new HttpErrorResponse({ status }));
    expect([0, 500, 502, 504].map(lost)).toEqual([true, true, true, true]);
    expect([400, 401, 403, 409, 429].map(lost)).toEqual([false, false, false, false, false]);
    expect(isLost(new TimeoutError())).toBe(true);
    expect(isLost(new Error('a fault of our own'))).toBe(false);
  });

  it('tells a wrong sign-in from a wrong password of someone signed in', () => {
    expect(answer(401, 'WRONG_PASSWORD').text).toBe('wrongSignIn');
    expect(answer(400, 'WRONG_PASSWORD').text).toBe('wrongWord');
    expect(answer(401, 'SIGNED_OUT').text).toBe('signedOut');
  });

  it('says how many minutes to wait, rounded up', () => {
    expect(answer(429, 'TOO_MANY', { 'Retry-After': '61' })).toEqual({ text: 'tooMany', count: 2 });
  });
});
