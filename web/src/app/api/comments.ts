import { type HttpClient, httpResource } from '@angular/common/http';
import { type Observable, timeout } from 'rxjs';
import type { components } from './schema';

type Schemas = components['schemas'];
/** `member`: the number of its writer, on this warning only. Missing: who posted the warning wrote it. Who anyone is never arrives here. */
export type Comment = Required<Omit<Schemas['Comment'], 'member'>> &
  Pick<Schemas['Comment'], 'member'>;
export type CommentPage = { comments: Comment[]; more: boolean };
/** The numbers of the comments on one warning that the signed-in person wrote and reported. */
export type MyComments = Required<Schemas['MyComments']>;

/** The same as on the server (CommentService.LONGEST). */
export const LONGEST = 300;
/** Counted as the server does: an emoji is one, although it takes the room of two. */
export const lengthOf = (text: string): number => [...text.trim()].length;

/** After this long the answer counts as lost. Longer than nginx waits for the server. */
const PATIENCE = 20_000;

/** The newest ones, or the ones after the number `before`. */
export const commentPage = (
  http: HttpClient,
  report: number,
  before?: number,
): Observable<CommentPage> =>
  http
    .get<CommentPage>(`/api/v1/reports/${report}/comments`, { params: before ? { before } : {} })
    .pipe(timeout(PATIENCE));

/** Call it where a component is created. */
export const myComments = (who: () => string | undefined, report: () => number) =>
  httpResource<MyComments>(() =>
    who() ? { url: `/api/v1/me/reports/${report()}/comments` } : undefined,
  );

/** After a lost answer it can be sent again: the server knows the same text for ten minutes. */
export const sendComment = (
  http: HttpClient,
  report: number,
  text: string,
): Observable<{ id: number }> =>
  http
    .post<{ id: number }>(`/api/v1/me/reports/${report}/comments`, { text })
    .pipe(timeout(PATIENCE));

export const deleteComment = (http: HttpClient, id: number) =>
  http.delete(`/api/v1/me/comments/${id}`).pipe(timeout(PATIENCE));

export const flagComment = (http: HttpClient, id: number) =>
  http.put(`/api/v1/me/comment-flags/${id}`, {}).pipe(timeout(PATIENCE));

/**
 * What is shown after the newest page was read again. Older ones that were opened with "Show more" stay, unless so many
 * are new that some in between are missing. One that was deleted is gone, as far as the new page reaches.
 */
export function merged(shown: CommentPage, newest: CommentPage): CommentPage {
  const last = newest.comments.at(-1)?.id;
  if (!newest.more || last === undefined) return newest;
  if (!shown.comments.some((c) => c.id >= last)) return newest;
  const older = shown.comments.filter((c) => c.id < last);
  return older.length ? { comments: [...newest.comments, ...older], more: shown.more } : newest;
}
