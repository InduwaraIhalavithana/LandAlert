import { DOCUMENT, Injectable, effect, inject, signal } from '@angular/core';
import { Account } from '../api/account';
import type { Kind } from '../api/mine';
import { HOURS } from './kinds';
import { forget, recall, remember } from './storage';

const KEY = 'not-sent';
const HOUR = 3_600_000;

/** A post that did not reach the server. Never where the person stood. */
export interface KeptPost {
  type: Kind;
  latitude: number;
  longitude: number;
  at: number;
  /** Warnings nearby that the person said are something else. */
  different: number[];
  /** The person's own warnings before the first try, if known. A new one near the pin means that it did arrive. */
  before?: number[];
}

export const endOf = (post: Pick<KeptPost, 'type' | 'at'>) => post.at + HOURS[post.type] * HOUR;

/**
 * The one post that waits on this device, for as long as such a warning would last and only while the same person is signed in.
 * It is never sent by itself: what was there an hour ago may be gone, and the server would show it as new.
 */
@Injectable({ providedIn: 'root' })
export class Kept {
  private readonly saved = signal<KeptPost | undefined>(read());
  readonly post = this.saved.asReadonly();
  readonly online = signal(true);
  private timer: ReturnType<typeof setTimeout> | undefined;
  private onItsWay: KeptPost | undefined;

  constructor() {
    const window = inject(DOCUMENT).defaultView;
    const look = () => this.online.set(window?.navigator.onLine ?? true);
    look();
    window?.addEventListener('online', look);
    window?.addEventListener('offline', look);

    const account = inject(Account);
    effect(() => {
      // Without internet nobody knows who is signed in. That is no reason to throw it away.
      if (account.session.hasValue() && !account.who()) this.drop();
    });
    this.endLater();
  }

  /** It is being sent. Stored already, so closing or reloading the page does not lose it, but not shown as "not sent". */
  begin(post: KeptPost): void {
    this.onItsWay = post;
    remember(KEY, JSON.stringify(post));
  }

  /** The server refused it, so nothing is on its way. One that was kept before stays. */
  refused(): void {
    this.onItsWay = undefined;
    if (!this.saved()) forget(KEY);
  }

  /** The person left the page before the answer came. Whether it arrived is found out at the next try. */
  left(): void {
    if (this.onItsWay) this.keep(this.onItsWay);
  }

  keep(post: KeptPost): void {
    this.onItsWay = undefined;
    this.saved.set(post);
    remember(KEY, JSON.stringify(post));
    this.endLater();
  }

  drop(): void {
    clearTimeout(this.timer);
    this.onItsWay = undefined;
    this.saved.set(undefined);
    forget(KEY);
  }

  private endLater(): void {
    clearTimeout(this.timer);
    const post = this.saved();
    if (post) this.timer = setTimeout(() => this.drop(), Math.max(0, endOf(post) - Date.now()));
  }
}

/** Anyone can change what is stored on their device, so only what looks right is used. */
function read(): KeptPost | undefined {
  try {
    const post = JSON.parse(recall(KEY) ?? 'null') as KeptPost | null;
    const ids = (list: unknown) => Array.isArray(list) && list.every(Number.isInteger);
    const now = Date.now();
    if (
      post &&
      Object.hasOwn(HOURS, post.type) &&
      [post.latitude, post.longitude, post.at].every(Number.isFinite) &&
      ids(post.different) &&
      (post.before === undefined || ids(post.before)) &&
      post.at <= now &&
      endOf(post) > now
    )
      return post;
  } catch {
    // Not ours, or half written.
  }
  forget(KEY);
  return undefined;
}
