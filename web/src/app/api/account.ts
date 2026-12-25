import { HttpClient, httpResource } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { type Observable, map, tap } from 'rxjs';
import type { Language } from '../i18n/i18n';
import type { Messages } from '../i18n/en';
import type { components } from './schema';

type Schemas = components['schemas'];
export type Session = Pick<Schemas['Session'], 'email'> &
  Required<Pick<Schemas['Session'], 'admin'>>;

/** Which of the two codes: to make an account, or to choose a new password. */
export type Purpose = 'signUp' | 'reset';

/** The server's Codes.MINUTES. */
export const CODE_MINUTES = 15;

/** Who is signed in, asked once and shared by the header and every page. */
@Injectable({ providedIn: 'root' })
export class Account {
  private readonly http = inject(HttpClient);

  /** Asking also brings the XSRF-TOKEN cookie, which every write needs. */
  readonly session = httpResource<Session>(() => '/api/v1/session');
  readonly who = computed(() => {
    const session = this.session.hasValue() ? this.session.value() : undefined;
    return session?.email ? { email: session.email, admin: session.admin } : undefined;
  });
  /** Something to say above the sign-in form, such as "your new password is saved". */
  readonly note = signal<keyof Messages | undefined>(undefined);

  signIn(email: string, password: string): Observable<void> {
    return this.http.post<Session>('/api/v1/session', { email, password }).pipe(
      tap((session) => this.begin(session)),
      map(() => undefined),
    );
  }

  signOut(): Observable<unknown> {
    return this.http.delete('/api/v1/session').pipe(tap(() => this.end()));
  }

  sendCode(purpose: Purpose, email: string, language: Language): Observable<unknown> {
    const url = purpose === 'signUp' ? '/api/v1/account/code' : '/api/v1/password/code';
    return this.http.post(url, { email, language });
  }

  signUp(email: string, code: string, password: string): Observable<void> {
    return this.http.post<Session>('/api/v1/account', { email, code, password }).pipe(
      tap((session) => this.begin(session)),
      map(() => undefined),
    );
  }

  /** The server ends every session of the account, this one too. */
  resetPassword(email: string, code: string, password: string): Observable<unknown> {
    return this.http
      .put('/api/v1/password', { email, code, password })
      .pipe(tap(() => this.end('wordSaved')));
  }

  delete(password: string): Observable<unknown> {
    return this.http
      .post('/api/v1/me/delete', { password })
      .pipe(tap(() => this.end('accountDeleted')));
  }

  /** The session is over: signed out here, on another device, or by a new password. */
  end(note?: keyof Messages): void {
    this.session.set({ admin: false });
    this.note.set(note);
  }

  private begin(session: Session): void {
    this.note.set(undefined);
    this.session.set(session);
  }
}
