import type { HttpClient } from '@angular/common/http';
import { type Observable, timeout } from 'rxjs';
import type { Messages } from '../i18n/en';
import type { components } from './schema';

type Schemas = components['schemas'];
/** Some actions are about nothing in particular. */
export type LogEntry = Required<Omit<Schemas['LogEntry'], 'about'>> & { about?: number | null };
export type LogPage = { entries: LogEntry[]; more: boolean };

type Maybe = 'flaggedAt' | 'disputedAt' | 'hiddenAt' | 'account';
/** A warning as only the admin sees it. `account` is a number, never an email address, and empty once the account is gone. */
export type Review = Required<Omit<Schemas['Review'], Maybe>> & {
  [K in Maybe]?: Schemas['Review'][K] | null;
};
/** `me`: the admin's own account, the only one that cannot be blocked. `comments`: how many reported ones wait. */
export type ReviewPage = { reports: Review[]; more: boolean; me: number; comments: number };
/** A comment that was reported. */
export type FlaggedComment = Required<Schemas['FlaggedComment']>;
export type FlaggedPage = { comments: FlaggedComment[]; more: boolean; me: number };
export type Blocked = Required<Schemas['Blocked']>;

/** An action without a text here stops the build. */
export const ACTIONS: Record<LogEntry['action'], { text: keyof Messages; icon: string }> = {
  ACCOUNT_MADE: { text: 'logAccountMade', icon: 'people' },
  PASSWORD_SET: { text: 'logPasswordSet', icon: 'lock' },
  SIGNED_IN: { text: 'logSignedIn', icon: 'enter' },
  SIGNED_OUT: { text: 'logSignedOut', icon: 'leave' },
  HIDDEN: { text: 'logHidden', icon: 'eye-off' },
  BLOCKED: { text: 'logBlocked', icon: 'lock' },
  UNBLOCKED: { text: 'logUnblocked', icon: 'people' },
  COMMENT_DELETED: { text: 'logCommentDeleted', icon: 'bin' },
  // From here on only in old lines.
  HIDDEN_FAKE: { text: 'logHiddenFake', icon: 'eye-off' },
  HIDDEN_MISTAKE: { text: 'logHiddenMistake', icon: 'eye-off' },
  FAKE_CORRECTED: { text: 'logFakeCorrected', icon: 'check' },
  PUSH_APPROVED: { text: 'logPushApproved', icon: 'alert' },
};

/** After this long the answer counts as lost. Longer than nginx waits for the server. */
const PATIENCE = 20_000;
const ADMIN = '/api/v1/admin';

/** The newest ones, or the ones after the number `before`. */
export const logPage = (http: HttpClient, before?: number): Observable<LogPage> =>
  http.get<LogPage>(`${ADMIN}/log`, { params: before ? { before } : {} }).pipe(timeout(PATIENCE));

/** What waits for the admin, or what is hidden already. */
export const reviewPage = (
  http: HttpClient,
  hidden: boolean,
  before?: number,
): Observable<ReviewPage> =>
  http
    .get<ReviewPage>(`${ADMIN}/reports`, { params: before ? { hidden, before } : { hidden } })
    .pipe(timeout(PATIENCE));

/** Doing one of these twice does no harm, so after a lost answer it can be sent again. */
export const hideReport = (http: HttpClient, id: number) =>
  http.put(`${ADMIN}/reports/${id}/hidden`, {}).pipe(timeout(PATIENCE));

export const flaggedPage = (http: HttpClient, before?: number): Observable<FlaggedPage> =>
  http
    .get<FlaggedPage>(`${ADMIN}/comments`, { params: before ? { before } : {} })
    .pipe(timeout(PATIENCE));

export const deleteAnyComment = (http: HttpClient, id: number) =>
  http.delete(`${ADMIN}/comments/${id}`).pipe(timeout(PATIENCE));

export const blockedPeople = (http: HttpClient): Observable<Blocked[]> =>
  http.get<Blocked[]>(`${ADMIN}/blocked`).pipe(timeout(PATIENCE));

export const block = (http: HttpClient, account: number) =>
  http.put(`${ADMIN}/blocked/${account}`, {}).pipe(timeout(PATIENCE));

export const unblock = (http: HttpClient, account: number) =>
  http.delete(`${ADMIN}/blocked/${account}`).pipe(timeout(PATIENCE));
