import type { HttpClient } from '@angular/common/http';
import { type Observable, timeout } from 'rxjs';
import type { Messages } from '../i18n/en';
import type { components } from './schema';

type Schemas = components['schemas'];
/** Some actions are about nothing in particular. */
export type LogEntry = Required<Omit<Schemas['LogEntry'], 'about'>> & { about?: number | null };
export type LogPage = { entries: LogEntry[]; more: boolean };

type Maybe = 'flaggedAt' | 'disputedAt' | 'hiddenAt' | 'hiddenReason' | 'account';
/** A warning as only the admin sees it. `account` is a number, never an email address, and empty once the account is gone. */
export type Review = Required<Omit<Schemas['Review'], Maybe>> & {
  [K in Maybe]?: Schemas['Review'][K] | null;
};
export type Reason = NonNullable<Review['hiddenReason']>;
export type ReviewPage = { reports: Review[]; more: boolean };
/** A message that never arrived. `answer`: the number the push service gave, if it said anything. */
export type FailedSend = Required<Omit<Schemas['Failed'], 'answer' | 'type'>> & {
  type: Review['type'];
  answer?: number | null;
};
export type FailedPage = { sends: FailedSend[]; more: boolean };
export type AlertAbout = Schemas['AlertAbout'];
export type Blocked = Required<Schemas['Blocked']>;

/** Three of them stop a person from posting and voting (report_rules.blocked). */
export const STRIKES = 3;

/** An action without a text here stops the build. */
export const ACTIONS: Record<LogEntry['action'], { text: keyof Messages; icon: string }> = {
  ACCOUNT_MADE: { text: 'logAccountMade', icon: 'people' },
  PASSWORD_SET: { text: 'logPasswordSet', icon: 'lock' },
  SIGNED_IN: { text: 'logSignedIn', icon: 'enter' },
  SIGNED_OUT: { text: 'logSignedOut', icon: 'leave' },
  HIDDEN_FAKE: { text: 'logHiddenFake', icon: 'eye-off' },
  HIDDEN_MISTAKE: { text: 'logHiddenMistake', icon: 'eye-off' },
  FAKE_CORRECTED: { text: 'logFakeCorrected', icon: 'check' },
  UNBLOCKED: { text: 'logUnblocked', icon: 'people' },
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
export const hideReport = (http: HttpClient, id: number, reason: Reason) =>
  http.put(`${ADMIN}/reports/${id}/hidden`, { reason }).pipe(timeout(PATIENCE));

/** It was hidden as fake but was only a mistake. */
export const correctFake = (http: HttpClient, id: number) =>
  http.delete(`${ADMIN}/reports/${id}/strike`).pipe(timeout(PATIENCE));

export const failedSends = (http: HttpClient, before?: number): Observable<FailedPage> =>
  http
    .get<FailedPage>(`${ADMIN}/failed-sends`, { params: before ? { before } : {} })
    .pipe(timeout(PATIENCE));

/** Whether people were told about a warning (GET), or tell them now (PUT). */
export const alertUrl = (id: number | string) => `${ADMIN}/reports/${id}/alert`;
export const approveAlert = (http: HttpClient, id: number) =>
  http.put(alertUrl(id), null).pipe(timeout(PATIENCE));

export const blockedPeople = (http: HttpClient): Observable<Blocked[]> =>
  http.get<Blocked[]>(`${ADMIN}/blocked`).pipe(timeout(PATIENCE));

export const unblock = (http: HttpClient, account: number) =>
  http.delete(`${ADMIN}/blocked/${account}`).pipe(timeout(PATIENCE));
