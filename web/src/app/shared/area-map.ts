import { httpResource } from '@angular/common/http';
import {
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import type { Report } from '../api/reports';
import { type Mark, gather } from './marks';

const [WIDTH, HEIGHT] = [404, 675];

/** What the map shows: a spot in its own units, and how much of the island around it. */
export interface Around {
  x: number;
  y: number;
  width: number;
}

/** The map of all areas, from public/map.json. Decoration for a mouse or finger: every page using it also has the names as text. */
@Component({
  selector: 'app-area-map',
  template: `
    @if (map.hasValue()) {
      <svg
        class="map"
        [class.near]="around()"
        [attr.viewBox]="view()"
        [attr.preserveAspectRatio]="around() ? 'xMidYMid slice' : null"
        aria-hidden="true"
      >
        <!-- The mask keeps the outline on the sea side: the areas can be clear, so nothing may show through them. -->
        <mask id="sea" maskUnits="userSpaceOnUse" x="-20" y="-20" width="440" height="711">
          <rect x="-20" y="-20" width="440" height="711" fill="#fff" />
          <path [attr.d]="island()" fill="#000" stroke="#000" stroke-width="1" />
        </mask>
        <path class="coast" mask="url(#sea)" [attr.d]="island()" />
        @for (area of areas(); track area.code) {
          <path
            class="area"
            [class.lit]="lit().has(area.code)"
            [class.picked]="picked() === area.code"
            [attr.data-code]="area.code"
            [attr.d]="area.path"
          />
        }
        @for (area of centre(); track area.code) {
          <circle class="ring r1" [attr.r]="80 * scale()" [attr.cx]="area.x" [attr.cy]="area.y" />
          <circle class="ring r2" [attr.r]="80 * scale()" [attr.cx]="area.x" [attr.cy]="area.y" />
          <circle class="ring r3" [attr.r]="80 * scale()" [attr.cx]="area.x" [attr.cy]="area.y" />
        }
        @for (mark of marks(); track mark.key) {
          <g
            class="mark"
            [class.confirmed]="mark.confirmed"
            [attr.data-mark]="mark.key"
            [attr.transform]="'translate(' + mark.x + ' ' + mark.y + ') scale(' + scale() + ')'"
          >
            @if (mark.samples) {
              <circle class="mark-sample" r="18" />
            }
            @if (mark.confirmed) {
              <circle class="mark-shape" r="13.5" />
            } @else {
              <rect class="mark-shape" x="-12" y="-12" width="24" height="24" rx="5" />
            }
            <text dy="0.35em">{{ mark.count }}</text>
          </g>
        }
      </svg>
    }
  `,
  host: {
    '[class.near]': '!!around()',
    '(click)': 'send($event, pick)',
    '(pointerover)': 'send($event, point)',
    '(pointerleave)': 'point.emit(undefined)',
  },
})
export class AreaMap {
  /** Codes of the areas to light up. */
  readonly lit = input<ReadonlySet<string>>(new Set());
  readonly picked = input<string>();
  /** The warnings to mark: one mark with a number for each area, or for a few areas that lie too close together. */
  readonly reports = input<readonly Report[]>([]);
  /** The whole island, or a part of it. An area's code means around that area. */
  readonly around = input<Around | string>();
  readonly pick = output<string | undefined>();
  readonly point = output<string | undefined>();
  /** A mark of several areas was pressed: closer there. */
  readonly closer = output<Around>();

  /** On a phone the map is often far down, so its file waits until the reader comes close. */
  private readonly seen = signal(false);
  protected readonly map = httpResource<Record<string, [number, number, string]>>(() =>
    this.seen() ? '/map.json' : undefined,
  );
  protected readonly areas = computed(() =>
    Object.entries(this.map.hasValue() ? this.map.value() : {}).map(([code, [x, y, path]]) => ({
      code,
      x,
      y,
      path,
    })),
  );
  protected readonly island = computed(() =>
    this.areas()
      .map((a) => a.path)
      .join(''),
  );
  protected readonly centre = computed(() => this.areas().filter((a) => a.code === this.picked()));

  private readonly part = computed<Around | undefined>(() => {
    const around = this.around();
    if (typeof around !== 'string') return around;
    const area = this.areas().find((a) => a.code === around);
    return area && { x: area.x, y: area.y, width: 130 };
  });
  protected readonly scale = computed(() => (this.part()?.width ?? WIDTH) / WIDTH);
  protected readonly view = computed(() => {
    const part = this.part();
    if (!part) return `-2 -2 ${WIDTH} ${HEIGHT}`;
    const height = (part.width * HEIGHT) / WIDTH;
    return `${part.x - part.width / 2} ${part.y - height / 2} ${part.width} ${height}`;
  });
  protected readonly marks = computed(() =>
    this.reports().length ? gather(this.reports(), this.areas(), 27 * this.scale()) : [],
  );

  constructor() {
    const box = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    const over = inject(DestroyRef);
    afterNextRender(() => {
      const eye = new IntersectionObserver(
        (looks) => {
          if (!looks.some((l) => l.isIntersecting)) return;
          eye.disconnect();
          this.seen.set(true);
        },
        { rootMargin: '300px' },
      );
      eye.observe(box);
      over.onDestroy(() => eye.disconnect());
    });
  }

  protected send(event: Event, to: { emit(code: string | undefined): void }): void {
    const target = event.target as Element;
    const key = target.closest('[data-mark]')?.getAttribute('data-mark');
    const mark = key && this.marks().find((m) => m.key === key);
    if (mark) return this.press(event, mark, to);
    const code = target.getAttribute('data-code') ?? undefined;
    if (code || event.type !== 'click') to.emit(code);
  }

  private press(event: Event, mark: Mark, to: { emit(code: string | undefined): void }): void {
    if (mark.areas.length === 1) return to.emit(mark.areas[0]);
    if (event.type === 'click')
      this.closer.emit({ x: mark.x, y: mark.y, width: (this.scale() * WIDTH) / 3 });
  }
}
