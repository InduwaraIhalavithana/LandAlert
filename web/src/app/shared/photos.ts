import {
  DOCUMENT,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { I18n } from '../i18n/i18n';
import { Icon } from './icon';
import { PHOTOS, type Photo } from './photo-list';
import { Theme } from './theme';

export const SECONDS = 10;

/** A random photo, never the one that is showing now. */
export function another(photos: readonly Photo[], now?: Photo): Photo | undefined {
  const others = photos.filter((p) => p !== now);
  return others[Math.floor(Math.random() * others.length)];
}

/** Photos behind the heading. They change by themselves, so there is a pause button, and with reduced motion they stay still. */
@Component({
  selector: 'app-photos',
  imports: [Icon],
  template: `
    <div class="photos">
      @for (photo of layers(); track photo.wide) {
        <picture>
          <source media="(max-width: 63.99rem)" [srcset]="photo.phone" />
          <img
            class="photo"
            alt=""
            [class.on]="photo === now()"
            [class.old]="photo === old()"
            [src]="photo.wide"
            (load)="loaded(photo)"
            (error)="failed(photo)"
            (transitionend)="old.set(undefined)"
          />
        </picture>
      }
    </div>
    @if (moves()) {
      <button
        type="button"
        class="photo-button"
        [attr.aria-label]="paused() ? t().photosPlay : t().photosPause"
        [title]="paused() ? t().photosPlay : t().photosPause"
        (click)="paused.set(!paused())"
      >
        <app-icon [name]="paused() ? 'play' : 'pause'" />
      </button>
    }
  `,
})
export class Photos {
  readonly photos = input(PHOTOS);

  protected readonly t = inject(I18n).t;
  private readonly root = inject(DOCUMENT).documentElement;
  private readonly theme = inject(Theme);
  private readonly still = inject(DOCUMENT).defaultView?.matchMedia?.(
    '(prefers-reduced-motion: reduce)',
  );

  private readonly broken = signal<readonly Photo[]>([]);
  private readonly usable = computed(() =>
    this.photos().filter(
      (p) => p.theme === (this.theme.dark() ? 'dark' : 'light') && !this.broken().includes(p),
    ),
  );
  private readonly calm = signal(this.still?.matches ?? false);
  protected readonly moves = computed(() => !this.calm() && this.usable().length > 1);
  protected readonly paused = signal(false);

  protected readonly old = signal<Photo | undefined>(undefined);
  protected readonly now = signal<Photo | undefined>(undefined);
  /** Loaded in advance, so the fade never starts on an empty picture. */
  private readonly next = signal<Photo | undefined>(undefined);
  private readonly ready = signal<ReadonlySet<Photo>>(new Set());
  /** The next photo waits for this one, so they do not share a slow connection. */
  private readonly here = computed(() => {
    const now = this.now();
    return !!now && this.ready().has(now);
  });
  protected readonly layers = computed(() => [
    ...new Set([this.old(), this.now(), this.next()].filter((p) => p !== undefined)),
  ]);

  constructor() {
    this.still?.addEventListener('change', (e) => this.calm.set(e.matches));
    // A new theme, or a photo that did not load: start again with a photo that fits.
    effect(() => {
      const usable = this.usable();
      untracked(() => {
        const now = this.now();
        if (!now || !usable.includes(now)) {
          this.old.set(undefined);
          this.now.set(this.begun(usable) ?? another(usable));
        }
        this.next.set(undefined);
      });
    });
    effect((stop) => {
      const now = this.now();
      if (!this.moves() || this.paused() || !this.here()) return;
      this.next.set(another(this.usable(), now));
      const timer = setInterval(() => {
        const next = this.next();
        if (!next || !this.ready().has(next)) return;
        this.old.set(now);
        this.now.set(next);
      }, SECONDS * 1000);
      stop(() => clearInterval(timer));
    });
  }

  protected loaded(photo: Photo): void {
    this.ready.update((r) => new Set(r).add(photo));
  }

  /** The photo that theme.js already asked for, only once. */
  private begun(usable: readonly Photo[]): Photo | undefined {
    const file = this.root.dataset['photo'];
    delete this.root.dataset['photo'];
    return usable.find((p) => file && (p.wide.endsWith(file) || p.phone.endsWith(file)));
  }

  protected failed(photo: Photo): void {
    this.broken.update((b) => [...b, photo]);
  }
}
