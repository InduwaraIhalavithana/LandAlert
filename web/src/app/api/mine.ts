import { type HttpClient, httpResource } from '@angular/common/http';
import { type Observable, timeout } from 'rxjs';
import type { Report } from './reports';
import type { components } from './schema';

type Schemas = components['schemas'];
export type Kind = Report['type'];
export type Vote = Required<Schemas['MyVote']>['vote'];
export type MyVote = Required<Schemas['MyVote']>;
type Standing = Required<Schemas['Standing']>;

/** After this long the answer counts as lost. Longer than nginx waits for the server. */
const PATIENCE = 20_000;

type Who = () => string | undefined;
const mine =
  <T>(path: string) =>
  (who: Who) =>
    httpResource<T>(() => (who() ? { url: `/api/v1/me/${path}` } : undefined));

/** What the signed-in person did, on active warnings only. Call them where a component is created. */
export const myReports = mine<{ id: number }[]>('reports');
export const myVotes = mine<MyVote[]>('votes');
export const myFlags = mine<number[]>('flags');
/** The numbers of the warnings this person gets emails about. */
export const myFollows = mine<number[]>('follows');
export const myStanding = mine<Standing>('standing');

/** The spot goes in the body, never in an address. */
export const sendReport = (
  http: HttpClient,
  report: { type: Kind; latitude: number; longitude: number; different: number[] },
): Observable<{ id: number }> =>
  http.post<{ id: number }>('/api/v1/me/reports', report).pipe(timeout(PATIENCE));

export const sendVote = (http: HttpClient, id: number, vote: Vote): Observable<MyVote> =>
  http.put<MyVote>(`/api/v1/me/votes/${id}`, { vote }).pipe(timeout(PATIENCE));

export const sendFlag = (http: HttpClient, id: number) =>
  http.put(`/api/v1/me/flags/${id}`, {}).pipe(timeout(PATIENCE));

/** "Notify me", or no more of it. The emails come in the language of the page. */
export const sendFollow = (
  http: HttpClient,
  id: number,
  on: boolean,
  language: Schemas['NewFollow']['language'],
) =>
  (on
    ? http.put(`/api/v1/me/follows/${id}`, { language })
    : http.delete(`/api/v1/me/follows/${id}`)
  ).pipe(timeout(PATIENCE));

export const deleteReport = (http: HttpClient, id: number) =>
  http.delete(`/api/v1/me/reports/${id}`).pipe(timeout(PATIENCE));
