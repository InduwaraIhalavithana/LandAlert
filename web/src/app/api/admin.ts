import { HttpClient, HttpErrorResponse, httpResource } from '@angular/common/http';
import type { Messages } from '../i18n/en';
import type { components } from './schema';

type Schemas = components['schemas'];
export type Session = Pick<Schemas['Session'], 'email'> &
  Required<Pick<Schemas['Session'], 'admin'>>;
export type LogEntry = Required<Schemas['LogEntry']>;
export type LogPage = { entries: LogEntry[]; more: boolean };

/** An action without a text here stops the build. */
export const ACTIONS: Record<LogEntry['action'], { text: keyof Messages; icon: string }> = {
  ACCOUNT_MADE: { text: 'logAccountMade', icon: 'people' },
  PASSWORD_SET: { text: 'logPasswordSet', icon: 'lock' },
  SIGNED_IN: { text: 'logSignedIn', icon: 'enter' },
  SIGNED_OUT: { text: 'logSignedOut', icon: 'leave' },
};

/** Who is signed in. Asking also brings the XSRF-TOKEN cookie, which every write needs. */
export function sessionResource() {
  return httpResource<Session>(() => '/api/v1/session');
}

export function signIn(http: HttpClient, email: string, password: string) {
  return http.post<Session>('/api/v1/session', { email, password });
}

export function signOut(http: HttpClient) {
  return http.delete('/api/v1/session');
}

export function logPage(http: HttpClient, before?: number) {
  return http.get<LogPage>('/api/v1/admin/log', { params: before ? { before } : {} });
}

export interface Problem {
  text: keyof Messages;
  count?: number;
}

/** What to tell the visitor, from the status and the server's reason word, never from its English text. */
export function problemOf(error: unknown): Problem {
  if (!(error instanceof HttpErrorResponse) || error.status === 0 || error.status >= 500)
    return { text: 'statusDown' };
  if (error.status === 429)
    return {
      text: 'adminTooMany',
      count: Math.ceil(Number(error.headers.get('Retry-After') ?? 60) / 60),
    };
  // 400: an address the server does not even look up, such as one without a dot.
  if (error.status === 401 || error.status === 400) return { text: 'adminWrong' };
  return { text: 'adminFailed' };
}
