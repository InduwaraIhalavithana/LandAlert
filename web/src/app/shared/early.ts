import { Injectable, signal } from '@angular/core';
import type { PreloadingStrategy, Route } from '@angular/router';
import { EMPTY, type Observable } from 'rxjs';

/** Loads the pages marked `early` right after the first one, so they open later without internet too. */
@Injectable({ providedIn: 'root' })
export class Early implements PreloadingStrategy {
  /** The page that was asked for could not be loaded, so the old one is still there. */
  readonly stuck = signal(false);

  preload(route: Route, load: () => Observable<unknown>): Observable<unknown> {
    return route.data?.['early'] ? load() : EMPTY;
  }
}
