import { Injectable, signal } from '@angular/core';
import { forget, recall, remember } from './storage';

const KEY = 'area';
/** So many warnings are added to the list at a time. */
export const STEP = 30;

/** The area whose warnings the visitor wants to see, remembered on this device only. Two codes where shapes overlap, none for the whole country. */
@Injectable({ providedIn: 'root' })
export class MyArea {
  private readonly saved = signal<readonly string[]>(
    (recall(KEY) ?? '').split(',').filter((code) => /^LK-\d{4}$/.test(code)),
  );
  readonly codes = this.saved.asReadonly();
  /** How far the list is open. Kept here, so coming back from a warning finds the same place. */
  readonly most = signal(STEP);

  choose(codes: readonly string[]): void {
    this.saved.set(codes);
    this.most.set(STEP);
    if (codes.length) remember(KEY, codes.join(','));
    else forget(KEY);
  }
}
