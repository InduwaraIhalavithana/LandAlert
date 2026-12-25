import { HttpClient } from '@angular/common/http';
import { DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { type Observable, catchError, finalize, switchMap, throwError } from 'rxjs';
import { Account } from '../api/account';
import { type Problem, problemOf, reasonOf } from '../api/problem';
import { I18n } from '../i18n/i18n';

/** One request at a time, so a double click sends one, and one place for what went wrong. Call it where a component is created. */
export function sending() {
  const http = inject(HttpClient);
  const account = inject(Account);
  const i18n = inject(I18n);
  const gone = inject(DestroyRef);
  const busy = signal(false);
  const problem = signal<Problem | undefined>(undefined);

  return {
    busy: busy.asReadonly(),
    problem,
    problemText: computed(() => {
      const p = problem();
      return p && i18n.count(i18n.t()[p.text], p.count ?? 0);
    }),
    run<T>(
      request: Observable<T>,
      done: (answer: T) => void,
      failed?: (error: unknown) => void,
    ): void {
      if (busy()) return;
      busy.set(true);
      problem.set(undefined);
      request
        .pipe(
          // The XSRF-TOKEN cookie was missing or old: fetch a new one and try once more.
          catchError((error: unknown) =>
            reasonOf(error) === 'BAD_TOKEN'
              ? http.get('/api/v1/session').pipe(switchMap(() => request))
              : throwError(() => error),
          ),
          takeUntilDestroyed(gone),
          finalize(() => busy.set(false)),
        )
        .subscribe({
          next: (answer) => {
            busy.set(false);
            done(answer);
          },
          error: (error: unknown) => {
            const found = problemOf(error);
            problem.set(found);
            // Signed out meanwhile, on another device or by a new password: the page shows the sign-in form again.
            if (found.text === 'signedOut') account.end('signedOut');
            failed?.(error);
          },
        });
    },
  };
}
export type Sending = ReturnType<typeof sending>;
