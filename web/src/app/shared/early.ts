import { ApplicationRef, Injectable, inject, signal } from '@angular/core';
import type { PreloadingStrategy, Route } from '@angular/router';
import { EMPTY, type Observable, from, switchMap } from 'rxjs';

/** Loads the pages marked `early` once the first one is complete and drawn, so they open later without internet too. */
@Injectable({ providedIn: 'root' })
export class Early implements PreloadingStrategy {
  private readonly app = inject(ApplicationRef);
  /** The page that was asked for could not be loaded, so the old one is still there. */
  readonly stuck = signal(false);

  preload(route: Route, load: () => Observable<unknown>): Observable<unknown> {
    return route.data?.['early'] ? from(this.drawn()).pipe(switchMap(load)) : EMPTY;
  }

  /** Everything the page asked for has arrived, and the frame that shows it is over. */
  private async drawn(): Promise<void> {
    await this.app.whenStable();
    for (let frame = 0; frame < 2; frame++) await new Promise(requestAnimationFrame);
  }
}
