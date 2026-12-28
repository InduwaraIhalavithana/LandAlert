import { HttpErrorResponse } from '@angular/common/http';
import { TimeoutError } from 'rxjs';
import type { Messages } from '../i18n/en';

export interface Problem {
  text: keyof Messages;
  count?: number;
}

export const NAME_LENGTH = 40;

/** Every reason word of the server (Refused.java) with its text. problem.spec.ts fails when one is missing. */
export const REASONS: Record<string, Problem> = {
  WRONG_CODE: { text: 'wrongCode' },
  WRONG_PASSWORD: { text: 'wrongSignIn' },
  WEAK_PASSWORD: { text: 'weakWord' },
  TOO_MANY: { text: 'tooMany' },
  MAIL_DOWN: { text: 'mailDown' },
  SIGNED_OUT: { text: 'signedOut' },
  BAD_TOKEN: { text: 'failed' },
  NOT_ADMIN: { text: 'adminOnly' },
  ADMIN_STAYS: { text: 'adminStays' },
  BAD_NAME: { text: 'badName', count: NAME_LENGTH },
  NAME_TAKEN: { text: 'nameTaken' },
  NO_PLACE: { text: 'noPlace' },
  OUTSIDE: { text: 'outside' },
  PLACES_FULL: { text: 'placesFull' },
  TOO_FAR: { text: 'tooFar' },
  SAME_NEARBY: { text: 'sameNearby' },
  NO_REPORT: { text: 'noReport' },
  REPORT_STAYS: { text: 'reportStays' },
  OWN_REPORT: { text: 'ownReport' },
  REPORT_CLEARED: { text: 'reportCleared' },
  BLOCKED: { text: 'blocked' },
  REPORT_HIDDEN: { text: 'reportHidden' },
  NOT_BLOCKED: { text: 'notBlocked' },
  BAD_DEVICE: { text: 'badDevice' },
  NO_ALERT: { text: 'noAlert' },
};

export function reasonOf(error: unknown): string | undefined {
  const body: unknown = error instanceof HttpErrorResponse ? error.error : undefined;
  return body && typeof body === 'object' && 'reason' in body ? String(body.reason) : undefined;
}

/** The server may never have got it, or its answer was lost on the way back. */
export const isLost = (error: unknown): boolean =>
  error instanceof TimeoutError ||
  (error instanceof HttpErrorResponse && (error.status === 0 || error.status >= 500));

/** What to tell the visitor, from the server's reason word and the status, never from its English text. */
export function problemOf(error: unknown): Problem {
  if (error instanceof TimeoutError) return { text: 'statusDown' };
  if (!(error instanceof HttpErrorResponse)) return { text: 'failed' };
  if (error.status === 429)
    return {
      text: 'tooMany',
      count: Math.ceil(Number(error.headers.get('Retry-After') ?? 60) / 60),
    };
  const reason = reasonOf(error);
  // Asked for the password alone, by someone who is signed in already.
  if (reason === 'WRONG_PASSWORD' && error.status === 400) return { text: 'wrongWord' };
  const known = reason && REASONS[reason];
  if (known) return known;
  if (isLost(error)) return { text: 'statusDown' };
  if (error.status === 401) return { text: 'signedOut' };
  if (error.status === 400) return { text: 'checkForm' };
  return { text: 'failed' };
}
